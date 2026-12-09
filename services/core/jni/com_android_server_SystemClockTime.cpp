/*
 * Copyright (C) 2022 The Android Open Source Project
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

#define LOG_TAG "SystemClockTime"

#include <android-base/file.h>
#include <android-base/properties.h>
#include <android-base/unique_fd.h>
#include <linux/rtc.h>
#include <sys/time.h>
#include <time.h>
#include <nativehelper/JNIHelp.h>
#include <utils/Log.h>
#include <utils/String8.h>

#include "jni.h"

namespace android {

// pc (#252): Windows keeps the hardware clock (RTC) in local time, Android in UTC, so a PC that also starts Windows
// shows a clock off by the time zone. persist.sys.pc.rtc_local=1 (Settings > System > Date & time) keeps the RTC in
// local time; until Settings writes it, androidboot.pc.rtc_local=1 on the kernel command line does the same.
static bool isRtcLocal() {
    return android::base::GetBoolProperty("persist.sys.pc.rtc_local",
                                          android::base::GetBoolProperty("ro.boot.pc.rtc_local",
                                                                         false));
}

class SystemClockImpl {
public:
    SystemClockImpl(const std::string &rtc_dev) : rtc_dev{rtc_dev} {}

    int setTime(struct timeval *tv);
    int writeRtc(time_t seconds);
    int setTimeFromLocalRtc();

private:
    std::string rtc_dev;
};

int SystemClockImpl::setTime(struct timeval *tv) {
    if (settimeofday(tv, NULL) == -1) {
        ALOGV("settimeofday() failed: %s", strerror(errno));
        return -1;
    }

    return writeRtc(tv->tv_sec);
}

// The RTC gets the time in UTC, or in the time zone's local time (DST included) when it keeps local time.
int SystemClockImpl::writeRtc(time_t seconds) {
    android::base::unique_fd fd{open(rtc_dev.c_str(), O_RDWR)};
    if (!fd.ok()) {
        ALOGE("Unable to open %s: %s", rtc_dev.c_str(), strerror(errno));
        return -1;
    }

    const bool local = isRtcLocal();
    struct tm tm;
    if (!(local ? localtime_r : gmtime_r)(&seconds, &tm)) {
        ALOGV("%s() failed: %s", local ? "localtime_r" : "gmtime_r", strerror(errno));
        return -1;
    }

    struct rtc_time rtc = {};
    rtc.tm_sec = tm.tm_sec;
    rtc.tm_min = tm.tm_min;
    rtc.tm_hour = tm.tm_hour;
    rtc.tm_mday = tm.tm_mday;
    rtc.tm_mon = tm.tm_mon;
    rtc.tm_year = tm.tm_year;
    rtc.tm_wday = tm.tm_wday;
    rtc.tm_yday = tm.tm_yday;
    rtc.tm_isdst = tm.tm_isdst;
    if (ioctl(fd, RTC_SET_TIME, &rtc) == -1) {
        ALOGV("RTC_SET_TIME ioctl failed: %s", strerror(errno));
        return -1;
    }

    return 0;
}

// pc (#252): the kernel (CONFIG_RTC_HCTOSYS) set the system clock from the RTC as if it held UTC. When the RTC keeps
// local time, the clock is moved by the time zone's offset at the RTC's time. Only while the clock still matches the
// RTC read as UTC: a system_server restart, or a clock already set from the network, leaves it alone.
// Returns 1 when the clock moved, 0 when there was nothing to do, -1 on error.
int SystemClockImpl::setTimeFromLocalRtc() {
    if (!isRtcLocal()) {
        return 0;
    }

    android::base::unique_fd fd{open(rtc_dev.c_str(), O_RDONLY)};
    if (!fd.ok()) {
        ALOGE("Unable to open %s: %s", rtc_dev.c_str(), strerror(errno));
        return -1;
    }

    struct rtc_time rtc = {};
    if (ioctl(fd, RTC_RD_TIME, &rtc) == -1) {
        ALOGE("RTC_RD_TIME ioctl failed: %s", strerror(errno));
        return -1;
    }

    struct tm tm = {};
    tm.tm_sec = rtc.tm_sec;
    tm.tm_min = rtc.tm_min;
    tm.tm_hour = rtc.tm_hour;
    tm.tm_mday = rtc.tm_mday;
    tm.tm_mon = rtc.tm_mon;
    tm.tm_year = rtc.tm_year;
    struct tm local_tm = tm;
    // The RTC does not say whether DST was on: the time zone decides for that date.
    local_tm.tm_isdst = -1;
    const time_t as_utc = timegm(&tm);
    const time_t as_local = mktime(&local_tm);
    if (as_utc == -1 || as_local == -1) {
        ALOGE("The RTC holds a time that cannot be read");
        return -1;
    }

    struct timeval now;
    if (gettimeofday(&now, NULL) == -1) {
        return -1;
    }
    const time_t drift = now.tv_sec > as_utc ? now.tv_sec - as_utc : as_utc - now.tv_sec;
    if (drift > 2 || as_local == as_utc) {
        return 0;
    }

    now.tv_sec += as_local - as_utc;
    if (settimeofday(&now, NULL) == -1) {
        ALOGE("settimeofday() failed: %s", strerror(errno));
        return -1;
    }
    ALOGI("The RTC keeps local time: system clock moved by %ld s", (long)(as_local - as_utc));
    return 1;
}

static jlong com_android_server_SystemClockTime_init(JNIEnv *, jobject) {
    // Find the wall clock RTC. We expect this always to be /dev/rtc0, but
    // check the /dev/rtc symlink first so that legacy devices that don't use
    // rtc0 can add a symlink rather than need to carry a local patch to this
    // code.
    //
    // TODO: if you're reading this in a world where all devices are using the
    // GKI, you can remove the readlink and just assume /dev/rtc0.
    std::string dev_rtc;
    if (!android::base::Readlink("/dev/rtc", &dev_rtc)) {
        dev_rtc = "/dev/rtc0";
    }

    std::unique_ptr<SystemClockImpl> system_clock{new SystemClockImpl(dev_rtc)};
    return reinterpret_cast<jlong>(system_clock.release());
}

static jint com_android_server_SystemClockTime_setTime(JNIEnv *, jobject, jlong nativeData,
                                                       jlong millis) {
    SystemClockImpl *impl = reinterpret_cast<SystemClockImpl *>(nativeData);

    if (millis <= 0 || millis / 1000LL >= std::numeric_limits<time_t>::max()) {
        return -1;
    }

    struct timeval tv;
    tv.tv_sec = (millis / 1000LL);
    tv.tv_usec = ((millis % 1000LL) * 1000LL);

    ALOGD("Setting time of day to sec=%ld", tv.tv_sec);

    int ret = impl->setTime(&tv);
    if (ret < 0) {
        ALOGW("Unable to set rtc to %ld: %s", tv.tv_sec, strerror(errno));
        ret = -1;
    }
    return ret;
}

static jint com_android_server_SystemClockTime_writeRtc(JNIEnv *, jobject, jlong nativeData) {
    SystemClockImpl *impl = reinterpret_cast<SystemClockImpl *>(nativeData);
    return impl->writeRtc(time(NULL));
}

static jint com_android_server_SystemClockTime_setTimeFromLocalRtc(JNIEnv *, jobject,
                                                                   jlong nativeData) {
    SystemClockImpl *impl = reinterpret_cast<SystemClockImpl *>(nativeData);
    return impl->setTimeFromLocalRtc();
}

static const JNINativeMethod sMethods[] = {
        /* name, signature, funcPtr */
        {"init", "()J", (void *)com_android_server_SystemClockTime_init},
        {"setTime", "(JJ)I", (void *)com_android_server_SystemClockTime_setTime},
        {"writeRtc", "(J)I", (void *)com_android_server_SystemClockTime_writeRtc},
        {"setTimeFromLocalRtc", "(J)I",
         (void *)com_android_server_SystemClockTime_setTimeFromLocalRtc},
};

int register_com_android_server_SystemClockTime(JNIEnv *env) {
    return jniRegisterNativeMethods(env, "com/android/server/SystemClockTime", sMethods,
                                    NELEM(sMethods));
}

} /* namespace android */
