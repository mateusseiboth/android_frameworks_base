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

// The HDMI and DisplayPort jacks of a PC's sound cards (#250): which are on, the PCM of each and
// the name of the display, for HdmiAudioJackObserver.

#define LOG_TAG "HdmiAudioJackObserver"

#include <dirent.h>
#include <fcntl.h>
#include <poll.h>
#include <sound/asound.h>
#include <stdio.h>
#include <string.h>
#include <sys/inotify.h>
#include <sys/ioctl.h>
#include <time.h>
#include <unistd.h>

#include <algorithm>
#include <memory>
#include <string>
#include <vector>

#include <android-base/stringprintf.h>
#include <android-base/unique_fd.h>
#include <nativehelper/JNIHelp.h>
#include <nativehelper/ScopedUtfChars.h>
#include <utils/Log.h>

#include "jni.h"

namespace android {

namespace {

using base::StringPrintf;
using base::unique_fd;

constexpr char kSoundDir[] = "/dev/snd";
// A control device that could not be opened yet (ueventd sets its mode and label a moment after it
// appears) is tried again this often.
constexpr int kRetryMs = 2000;
// The display's ELD: byte 4 holds the length of the monitor name, which starts at byte 20, and
// byte 5 the connection type (bits 2-3: 0 is HDMI, 1 is DisplayPort).
constexpr size_t kEldNameOffset = 20;

struct Card {
    int number;
    unique_fd fd;
};

// The PCM of an HDMI or DisplayPort jack control of an HD Audio codec (on SOF too):
// "HDMI/DP,pcm=3 Jack", or "HDMI/DP Jack" for PCM 0. -1 for any other control.
int getJackPcm(const char* name) {
    if (strcmp(name, "HDMI/DP Jack") == 0) return 0;
    int pcm = -1, end = 0;
    if (sscanf(name, "HDMI/DP,pcm=%d Jack%n", &pcm, &end) != 1 || end == 0 || name[end] != '\0') {
        return -1;
    }
    return pcm;
}

// The display's name from its ELD, or HDMI or DisplayPort by its connection.
std::string getDisplayName(int fd, int pcm) {
    snd_ctl_elem_value value{};
    value.id.iface = SNDRV_CTL_ELEM_IFACE_PCM;
    value.id.device = pcm;
    strlcpy(reinterpret_cast<char*>(value.id.name), "ELD", sizeof value.id.name);
    if (ioctl(fd, SNDRV_CTL_IOCTL_ELEM_READ, &value) < 0) return "HDMI";
    const unsigned char* eld = value.value.bytes.data;
    const unsigned char* monitorName = eld + kEldNameOffset;
    const size_t length = eld[4] & 0x1f;  // At most 31: within the control's 512 bytes.
    std::string name;
    for (size_t i = 0; i < length && monitorName[i] >= 0x20 && monitorName[i] < 0x7f; i++) {
        name += static_cast<char>(monitorName[i]);
    }
    name.erase(name.find_last_not_of(' ') + 1);
    if (!name.empty()) return name;
    return ((eld[5] >> 2) & 0x3) == 1 ? "DisplayPort" : "HDMI";
}

// One line per jack that is on: "CARD_<card>_DEV_<pcm>\t<display name>\n".
void readJacks(const Card& card, std::string* jacks) {
    snd_ctl_elem_list list{};
    if (ioctl(card.fd.get(), SNDRV_CTL_IOCTL_ELEM_LIST, &list) < 0 || list.count == 0) return;
    std::vector<snd_ctl_elem_id> ids(list.count);
    list.space = list.count;
    list.pids = ids.data();
    if (ioctl(card.fd.get(), SNDRV_CTL_IOCTL_ELEM_LIST, &list) < 0) return;
    for (unsigned i = 0; i < list.used; i++) {
        const int pcm = getJackPcm(reinterpret_cast<const char*>(ids[i].name));
        if (pcm < 0) continue;
        snd_ctl_elem_value value{};
        value.id = ids[i];
        if (ioctl(card.fd.get(), SNDRV_CTL_IOCTL_ELEM_READ, &value) < 0 ||
            !value.value.integer.value[0]) {
            continue;
        }
        *jacks += StringPrintf("CARD_%d_DEV_%d\t%s\n", card.number, pcm,
                               getDisplayName(card.fd.get(), pcm).c_str());
    }
}

// Every sound card's control device, subscribed to its events. `complete` is false when one could
// not be opened.
std::vector<Card> openCards(bool* complete) {
    std::vector<Card> cards;
    *complete = true;
    std::unique_ptr<DIR, decltype(&closedir)> dir(opendir(kSoundDir), closedir);
    if (!dir) return cards;
    while (const dirent* entry = readdir(dir.get())) {
        int number, end = 0;
        if (sscanf(entry->d_name, "controlC%d%n", &number, &end) != 1 ||
            entry->d_name[end] != '\0') {
            continue;
        }
        const std::string path = StringPrintf("%s/%s", kSoundDir, entry->d_name);
        unique_fd fd(open(path.c_str(), O_RDONLY | O_NONBLOCK | O_CLOEXEC));
        int subscribe = 1;
        if (fd < 0 || ioctl(fd.get(), SNDRV_CTL_IOCTL_SUBSCRIBE_EVENTS, &subscribe) < 0) {
            *complete = false;
            continue;
        }
        cards.push_back(Card{number, std::move(fd)});
    }
    std::sort(cards.begin(), cards.end(),
              [](const Card& a, const Card& b) { return a.number < b.number; });
    return cards;
}

int64_t nowMs() {
    timespec now{};
    clock_gettime(CLOCK_MONOTONIC, &now);
    return now.tv_sec * 1000LL + now.tv_nsec / 1000000;
}

// The jacks that are on once they differ from `last`, or when `timeoutMs` has passed (never when it
// is negative). Any event of a card, or a card that comes or goes, has them read again.
std::string waitForChange(const std::string& last, int timeoutMs) {
    unique_fd inotify(inotify_init1(IN_NONBLOCK | IN_CLOEXEC));
    if (inotify >= 0) {
        inotify_add_watch(inotify.get(), kSoundDir, IN_CREATE | IN_DELETE | IN_ATTRIB);
    }
    const int64_t deadline = timeoutMs < 0 ? -1 : nowMs() + timeoutMs;
    while (true) {
        bool complete;
        const std::vector<Card> cards = openCards(&complete);
        std::string jacks;
        for (const Card& card : cards) readJacks(card, &jacks);
        if (jacks != last) return jacks;
        int waitMs = deadline < 0 ? -1 : static_cast<int>(std::max<int64_t>(deadline - nowMs(), 0));
        if (waitMs == 0) return jacks;
        if (!complete || inotify < 0) waitMs = waitMs < 0 ? kRetryMs : std::min(waitMs, kRetryMs);
        std::vector<pollfd> fds;
        for (const Card& card : cards) fds.push_back(pollfd{card.fd.get(), POLLIN, 0});
        if (inotify >= 0) fds.push_back(pollfd{inotify.get(), POLLIN, 0});
        if (TEMP_FAILURE_RETRY(poll(fds.data(), fds.size(), waitMs)) < 0) {
            ALOGE("poll: %s", strerror(errno));
            usleep(kRetryMs * 1000);
        }
        char buffer[4096];
        while (inotify >= 0 && read(inotify.get(), buffer, sizeof buffer) > 0) {
        }
    }
}

jstring nativeWaitForChange(JNIEnv* env, jclass, jstring last, jint timeoutMs) {
    ScopedUtfChars lastJacks(env, last);
    if (lastJacks.c_str() == nullptr) return nullptr;
    const std::string jacks = waitForChange(lastJacks.c_str(), timeoutMs);
    return env->NewStringUTF(jacks.c_str());
}

const JNINativeMethod kMethods[] = {
        {"nativeWaitForChange", "(Ljava/lang/String;I)Ljava/lang/String;",
         reinterpret_cast<void*>(nativeWaitForChange)},
};

}  // namespace

int register_android_server_HdmiAudioJackObserver(JNIEnv* env) {
    return jniRegisterNativeMethods(env, "com/android/server/HdmiAudioJackObserver", kMethods,
                                    NELEM(kMethods));
}

}  // namespace android
