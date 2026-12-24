/*
 * Copyright (C) 2026 The LineageOS for PCs Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

// Native side of com.android.internal.os.NativeServiceHost: runs an android:nativeService service
// (ANativeService) inside a managed process, where its library may go through the native bridge.
// It mirrors what native_activity_thread does in the native app zygote (#505).

#define LOG_TAG "NativeServiceHost"

#include <android/binder_ibinder.h>
#include <android/binder_ibinder_jni.h>
#include <dlfcn.h>
#include <log/log.h>
#include <nativehelper/JNIHelp.h>
#include <nativehelper/ScopedUtfChars.h>
#include <private/native_service_private.h>
#include <string.h>

#include <memory>

#include "core_jni_helpers.h"
#include "nativebridge/native_bridge.h"
#include "nativeloader/native_loader.h"

namespace android {

namespace {

// libnativebridge_lazy forwards only the calls the platform made before. The ones below are in
// the same libnativebridge.so of the ART module, reached the same way (dlopen + dlsym).
template <typename F>
F findBridgeFunction(const char* name) {
    static void* const handle = dlopen("libnativebridge.so", RTLD_NOW);
    if (handle == nullptr) {
        ALOGE("Cannot open libnativebridge.so: %s", dlerror());
        return nullptr;
    }
    F function = reinterpret_cast<F>(dlsym(handle, name));
    ALOGE_IF(function == nullptr, "libnativebridge.so has no %s", name);
    return function;
}

// A callback the translated code stored. The translator's libandroid normally hands the host a
// host callable wrapper already; a raw guest address gets a trampoline here instead.
struct CallbackSlot {
    const void* raw = nullptr;
    void* host = nullptr;
};

struct HostedService {
    ANativeService service{};
    bool bridged = false;
    CallbackSlot onBind;
    CallbackSlot onUnbind;
    CallbackSlot onRebind;
    CallbackSlot onDestroy;
    CallbackSlot onTrimMemory;
};

// The callbacks take plain C arguments, so they are wrapped as @CriticalNative style functions
// (no JNIEnv, no jclass). Pointers and uint64_t are 'J'.
template <typename F>
F hostCallable(const HostedService& hosted, CallbackSlot& slot, F callback, const char* shorty) {
    const void* raw = reinterpret_cast<const void*>(callback);
    if (!hosted.bridged || raw == nullptr) {
        return callback;
    }
    if (slot.raw == raw) {
        return reinterpret_cast<F>(slot.host);
    }
    static const auto isGuest =
            findBridgeFunction<decltype(&NativeBridgeIsNativeBridgeFunctionPointer)>(
                    "NativeBridgeIsNativeBridgeFunctionPointer");
    static const auto wrap =
            findBridgeFunction<decltype(&NativeBridgeGetTrampolineForFunctionPointer)>(
                    "NativeBridgeGetTrampolineForFunctionPointer");
    void* host = const_cast<void*>(raw);
    if (isGuest != nullptr && wrap != nullptr && isGuest(raw)) {
        host = wrap(raw, shorty, static_cast<uint32_t>(strlen(shorty)), kJNICallTypeCriticalNative);
    }
    slot.raw = raw;
    slot.host = host;
    return reinterpret_cast<F>(host);
}

ANativeService_createFunc* findCreateFunction(void* handle, const char* name, bool bridged) {
    if (!bridged) {
        return reinterpret_cast<ANativeService_createFunc*>(dlsym(handle, name));
    }
    // void entry(ANativeService*): one pointer argument, no JNIEnv and no jclass.
    static const auto getTrampoline =
            findBridgeFunction<decltype(&NativeBridgeGetTrampoline2)>("NativeBridgeGetTrampoline2");
    if (getTrampoline == nullptr) {
        return nullptr;
    }
    return reinterpret_cast<ANativeService_createFunc*>(
            getTrampoline(handle, name, "VJ", 2, kJNICallTypeCriticalNative));
}

HostedService* toHosted(jlong service) {
    return reinterpret_cast<HostedService*>(service);
}

jlong NativeServiceHost_nativeCreate(JNIEnv* env, jclass, jobject classLoader, jstring libraryPath,
                                     jint targetSdkVersion, jstring libraryName,
                                     jstring functionName) {
    ScopedUtfChars library(env, libraryName);
    ScopedUtfChars function(env, functionName);
    bool bridged = false;
    char* error = nullptr;
    void* handle = OpenNativeLibrary(env, targetSdkVersion, library.c_str(), classLoader,
                                     nullptr, libraryPath, &bridged, &error);
    if (handle == nullptr) {
        ALOGE("Cannot load %s: %s", library.c_str(), error != nullptr ? error : "unknown error");
        NativeLoaderFreeErrorMessage(error);
        return 0;
    }

    ANativeService_createFunc* create = findCreateFunction(handle, function.c_str(), bridged);
    if (create == nullptr) {
        ALOGE("%s has no %s: %s", library.c_str(), function.c_str(),
              bridged ? NativeBridgeGetError() : dlerror());
        return 0;
    }

    auto hosted = std::make_unique<HostedService>();
    hosted->bridged = bridged;
    ALOGI("Starting %s of %s%s", function.c_str(), library.c_str(),
          bridged ? " through the native bridge" : "");
    create(&hosted->service);
    return reinterpret_cast<jlong>(hosted.release());
}

jobject NativeServiceHost_nativeBind(JNIEnv* env, jclass, jlong service, jlong bindToken,
                                     jstring action, jstring data) {
    HostedService* hosted = toHosted(service);
    ANativeService_onBindCallback onBind = hostCallable(*hosted, hosted->onBind,
                                                        hosted->service.callbacks.onBind, "JJJJJ");
    if (onBind == nullptr) {
        ALOGE("The native service has no onBind");
        return nullptr;
    }
    const char* actionChars = action != nullptr ? env->GetStringUTFChars(action, nullptr) : nullptr;
    const char* dataChars = data != nullptr ? env->GetStringUTFChars(data, nullptr) : nullptr;
    AIBinder* binder =
            onBind(&hosted->service, static_cast<uint64_t>(bindToken), actionChars, dataChars);
    if (dataChars != nullptr) env->ReleaseStringUTFChars(data, dataChars);
    if (actionChars != nullptr) env->ReleaseStringUTFChars(action, actionChars);
    if (binder == nullptr) {
        ALOGE("onBind returned no binder");
        return nullptr;
    }
    // onBind hands over one strong reference, as native_activity_thread takes it.
    jobject javaBinder = AIBinder_toJavaBinder(env, binder);
    AIBinder_decStrong(binder);
    return javaBinder;
}

jboolean NativeServiceHost_nativeUnbind(JNIEnv*, jclass, jlong service, jlong bindToken) {
    HostedService* hosted = toHosted(service);
    ANativeService_onUnbindCallback onUnbind =
            hostCallable(*hosted, hosted->onUnbind, hosted->service.callbacks.onUnbind, "ZJJ");
    if (onUnbind == nullptr) {
        return JNI_FALSE;
    }
    return onUnbind(&hosted->service, static_cast<uint64_t>(bindToken)) ? JNI_TRUE : JNI_FALSE;
}

void NativeServiceHost_nativeRebind(JNIEnv*, jclass, jlong service, jlong bindToken) {
    HostedService* hosted = toHosted(service);
    ANativeService_onRebindCallback onRebind =
            hostCallable(*hosted, hosted->onRebind, hosted->service.callbacks.onRebind, "VJJ");
    if (onRebind != nullptr) {
        onRebind(&hosted->service, static_cast<uint64_t>(bindToken));
    }
}

void NativeServiceHost_nativeTrimMemory(JNIEnv*, jclass, jlong service, jint level) {
    HostedService* hosted = toHosted(service);
    ANativeService_onTrimMemoryCallback onTrimMemory =
            hostCallable(*hosted, hosted->onTrimMemory, hosted->service.callbacks.onTrimMemory,
                         "VJI");
    if (onTrimMemory != nullptr) {
        onTrimMemory(&hosted->service, static_cast<ANativeServiceTrimMemoryLevel>(level));
    }
}

void NativeServiceHost_nativeDestroy(JNIEnv*, jclass, jlong service) {
    std::unique_ptr<HostedService> hosted(toHosted(service));
    if (hosted == nullptr) {
        return;
    }
    ANativeService_onDestroyCallback onDestroy =
            hostCallable(*hosted, hosted->onDestroy, hosted->service.callbacks.onDestroy, "VJ");
    if (onDestroy != nullptr) {
        onDestroy(&hosted->service);
    }
}

const JNINativeMethod gMethods[] = {
        {"nativeCreate",
         "(Ljava/lang/ClassLoader;Ljava/lang/String;ILjava/lang/String;Ljava/lang/String;)J",
         (void*)NativeServiceHost_nativeCreate},
        {"nativeBind", "(JJLjava/lang/String;Ljava/lang/String;)Landroid/os/IBinder;",
         (void*)NativeServiceHost_nativeBind},
        {"nativeUnbind", "(JJ)Z", (void*)NativeServiceHost_nativeUnbind},
        {"nativeRebind", "(JJ)V", (void*)NativeServiceHost_nativeRebind},
        {"nativeTrimMemory", "(JI)V", (void*)NativeServiceHost_nativeTrimMemory},
        {"nativeDestroy", "(J)V", (void*)NativeServiceHost_nativeDestroy},
};

}  // namespace

int register_com_android_internal_os_NativeServiceHost(JNIEnv* env) {
    return RegisterMethodsOrDie(env, "com/android/internal/os/NativeServiceHost", gMethods,
                                NELEM(gMethods));
}

}  // namespace android
