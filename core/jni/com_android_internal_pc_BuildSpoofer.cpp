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

#define LOG_TAG "PcMobileMode"

#include <jni.h>
#include <nativehelper/JNIHelp.h>
#include <nativehelper/ScopedUtfChars.h>
#include <utils/Log.h>

namespace android {

// Mobile mode (docs/pc-mobile-mode.md): writes a static final field of android.os.Build or
// android.os.Build$VERSION of this process. Java reflection refuses these writes on this ART
// (ArtField::IsWriteProtected, checked by Field.set); JNI does not, because
// ArtField::IsUnmodifiable returns false for the write-protected fields.
static bool lookupStaticField(JNIEnv* env, jclass owner, jstring name, const char* signature,
                              jfieldID* out) {
    ScopedUtfChars fieldName(env, name);
    if (fieldName.c_str() == nullptr) return false;
    *out = env->GetStaticFieldID(owner, fieldName.c_str(), signature);
    if (*out != nullptr) return true;
    ALOGW("Cannot find Build.%s", fieldName.c_str());
    env->ExceptionClear();
    return false;
}

static jboolean BuildSpoofer_setStaticString(JNIEnv* env, jclass, jclass owner, jstring name,
                                             jstring value) {
    jfieldID field;
    if (!lookupStaticField(env, owner, name, "Ljava/lang/String;", &field)) return JNI_FALSE;
    env->SetStaticObjectField(owner, field, value);
    return JNI_TRUE;
}

static jboolean BuildSpoofer_setStaticStringArray(JNIEnv* env, jclass, jclass owner, jstring name,
                                                  jobjectArray value) {
    jfieldID field;
    if (!lookupStaticField(env, owner, name, "[Ljava/lang/String;", &field)) return JNI_FALSE;
    env->SetStaticObjectField(owner, field, value);
    return JNI_TRUE;
}

static jboolean BuildSpoofer_setStaticBoolean(JNIEnv* env, jclass, jclass owner, jstring name,
                                              jboolean value) {
    jfieldID field;
    if (!lookupStaticField(env, owner, name, "Z", &field)) return JNI_FALSE;
    env->SetStaticBooleanField(owner, field, value);
    return JNI_TRUE;
}

static const JNINativeMethod sMethods[] = {
        {"setStaticString", "(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/String;)Z",
         (void*)BuildSpoofer_setStaticString},
        {"setStaticStringArray", "(Ljava/lang/Class;Ljava/lang/String;[Ljava/lang/String;)Z",
         (void*)BuildSpoofer_setStaticStringArray},
        {"setStaticBoolean", "(Ljava/lang/Class;Ljava/lang/String;Z)Z",
         (void*)BuildSpoofer_setStaticBoolean},
};

int register_com_android_internal_pc_BuildSpoofer(JNIEnv* env) {
    return jniRegisterNativeMethods(env, "com/android/internal/pc/BuildSpoofer", sMethods,
                                    NELEM(sMethods));
}

} // namespace android
