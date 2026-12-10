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

#define LOG_TAG "PcPropOverlay"

#include "com_android_internal_os_PcPropOverlay.h"

#include <android-base/file.h>
#include <android-base/stringprintf.h>
#include <android-base/unique_fd.h>
#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <log/log.h>
#include <property_info_parser/property_info_parser.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/mount.h>
#include <sys/stat.h>
#include <sys/system_properties.h>
#include <sys/xattr.h>
#include <unistd.h>

#include <map>
#include <string>
#include <utility>
#include <vector>

namespace android {
namespace {

// Where the overrides of a user are written by system_server (MobileModeProps): one "name=value"
// per line.
constexpr const char* kOverridesFormat = "/data/system/pc-mobile-mode/%d.props";
constexpr const char* kPropsDir = "/dev/__properties__";
constexpr const char* kPropertyInfo = "/dev/__properties__/property_info";
constexpr const char* kWorkDir = "/dev/.pc_props";
constexpr const char* kStagePrefix = ".stage.";
constexpr const char* kSelinuxXattr = "security.selinux";

// The layout of a property area, copied from bionic/libc/system_properties/include/system_properties
// (prop_area.h, prop_info.h). It is a stable on-disk format shared with init and every libc, and
// the version is checked before a file is touched.
constexpr uint32_t kAreaMagic = 0x504f5250;
constexpr uint32_t kAreaVersion = 0xfc6ed0ab;
constexpr size_t kAreaHeaderSize = 128;
constexpr size_t kValueMax = 92;
constexpr uint32_t kLongFlag = 1 << 16;
constexpr char kLongLegacyError[] = "Must use __system_property_read_callback() to read";

struct AreaHeader {
    uint32_t bytes_used;
    uint32_t serial;
    uint32_t magic;
    uint32_t version;
    uint32_t reserved[28];
};
static_assert(sizeof(AreaHeader) == kAreaHeaderSize);

struct TrieNode {
    uint32_t namelen;
    uint32_t prop;
    uint32_t left;
    uint32_t right;
    uint32_t children;
    char name[0];
};
static_assert(sizeof(TrieNode) == 20);

struct PropInfo {
    uint32_t serial;
    union {
        char value[kValueMax];
        struct {
            char error_message[56];
            uint32_t offset;
        } long_property;
    };
    char name[0];
};
static_assert(sizeof(PropInfo) == 96);

// Sets or adds properties in a private, writable copy of one property area. Nobody else maps the
// copy yet, so no dirty-serial protocol is needed.
class AreaEditor {
public:
    AreaEditor(uint8_t* base, size_t size)
          : mHeader(reinterpret_cast<AreaHeader*>(base)),
            mData(base + kAreaHeaderSize),
            mDataSize(size - kAreaHeaderSize) {}

    static bool isArea(const uint8_t* base, size_t size) {
        if (size <= kAreaHeaderSize) return false;
        const auto* header = reinterpret_cast<const AreaHeader*>(base);
        return header->magic == kAreaMagic && header->version == kAreaVersion;
    }

    bool set(const std::string& name, const std::string& value) {
        auto* current = static_cast<TrieNode*>(toObject(0));
        const char* remaining = name.c_str();
        while (current != nullptr) {
            const char* separator = strchr(remaining, '.');
            const uint32_t length = separator ? separator - remaining : strlen(remaining);
            if (length == 0) return false;
            TrieNode* root = static_cast<TrieNode*>(toObject(current->children));
            if (current->children == 0) {
                uint32_t offset;
                root = newNode(remaining, length, &offset);
                if (root == nullptr) return false;
                current->children = offset;
            }
            current = findNode(root, remaining, length);
            if (current == nullptr || separator == nullptr) break;
            remaining = separator + 1;
        }
        if (current == nullptr) return false;
        if (current->prop != 0) {
            return writeValue(static_cast<PropInfo*>(toObject(current->prop)), current->prop, value);
        }
        uint32_t offset;
        PropInfo* info = newInfo(name, value, &offset);
        if (info == nullptr) return false;
        current->prop = offset;
        return true;
    }

private:
    void* toObject(uint32_t offset) {
        return offset > mDataSize ? nullptr : mData + offset;
    }

    void* allocate(size_t size, uint32_t* offset) {
        const size_t aligned = (size + 3) & ~static_cast<size_t>(3);
        if (mHeader->bytes_used + aligned > mDataSize) return nullptr;
        *offset = mHeader->bytes_used;
        mHeader->bytes_used += aligned;
        return mData + *offset;
    }

    TrieNode* newNode(const char* name, uint32_t length, uint32_t* offset) {
        void* memory = allocate(sizeof(TrieNode) + length + 1, offset);
        if (memory == nullptr) return nullptr;
        auto* node = static_cast<TrieNode*>(memory);
        node->namelen = length;
        node->prop = node->left = node->right = node->children = 0;
        memcpy(node->name, name, length);
        node->name[length] = '\0';
        return node;
    }

    // Same order as bionic: shorter names first, then by content.
    static int compare(const char* one, uint32_t oneLength, const char* two, uint32_t twoLength) {
        if (oneLength < twoLength) return -1;
        if (oneLength > twoLength) return 1;
        return strncmp(one, two, oneLength);
    }

    TrieNode* findNode(TrieNode* trie, const char* name, uint32_t length) {
        TrieNode* current = trie;
        while (current != nullptr) {
            const int order = compare(name, length, current->name, current->namelen);
            if (order == 0) return current;
            uint32_t& next = order < 0 ? current->left : current->right;
            if (next != 0) {
                current = static_cast<TrieNode*>(toObject(next));
                continue;
            }
            uint32_t offset;
            TrieNode* node = newNode(name, length, &offset);
            if (node != nullptr) next = offset;
            return node;
        }
        return nullptr;
    }

    PropInfo* newInfo(const std::string& name, const std::string& value, uint32_t* offset) {
        void* memory = allocate(sizeof(PropInfo) + name.size() + 1, offset);
        if (memory == nullptr) return nullptr;
        auto* info = static_cast<PropInfo*>(memory);
        memcpy(info->name, name.c_str(), name.size() + 1);
        return writeValue(info, *offset, value) ? info : nullptr;
    }

    // Values of 92 bytes or more live outside the prop_info and only "ro." properties may have
    // them (as in bionic's __system_property_add).
    bool writeValue(PropInfo* info, uint32_t infoOffset, const std::string& value) {
        if (info == nullptr) return false;
        if (value.size() < kValueMax) {
            memset(info->value, 0, kValueMax);
            memcpy(info->value, value.data(), value.size());
            info->serial = static_cast<uint32_t>(value.size()) << 24;
            return true;
        }
        if (strncmp(info->name, "ro.", 3) != 0) return false;
        uint32_t longOffset;
        char* location = static_cast<char*>(allocate(value.size() + 1, &longOffset));
        if (location == nullptr) return false;
        memcpy(location, value.data(), value.size());
        location[value.size()] = '\0';
        memcpy(info->long_property.error_message, kLongLegacyError, sizeof(kLongLegacyError));
        info->long_property.offset = longOffset - infoOffset;
        info->serial = ((sizeof(kLongLegacyError) - 1) << 24) | kLongFlag;
        return true;
    }

    AreaHeader* mHeader;
    uint8_t* mData;
    size_t mDataSize;
};

using Overrides = std::vector<std::pair<std::string, std::string>>;

Overrides readOverrides(int userId) {
    Overrides out;
    std::string content;
    if (!base::ReadFileToString(base::StringPrintf(kOverridesFormat, userId), &content)) {
        return out;
    }
    size_t start = 0;
    while (start < content.size()) {
        size_t end = content.find('\n', start);
        if (end == std::string::npos) end = content.size();
        const std::string line = content.substr(start, end - start);
        start = end + 1;
        const size_t equals = line.find('=');
        if (line.empty() || line[0] == '#' || equals == std::string::npos || equals == 0) continue;
        out.emplace_back(line.substr(0, equals), line.substr(equals + 1));
    }
    return out;
}

bool bindMount(const std::string& source, const std::string& target) {
    return TEMP_FAILURE_RETRY(mount(source.c_str(), target.c_str(), nullptr, MS_BIND | MS_REC,
                                    nullptr)) == 0;
}

// The SELinux label keeps the app's access to the copy the same as to the original.
void copyLabel(int from, int to) {
    char label[256];
    const ssize_t length = fgetxattr(from, kSelinuxXattr, label, sizeof(label));
    if (length > 0) fsetxattr(to, kSelinuxXattr, label, length, 0);
}

bool isDirectory(const std::string& path) {
    struct stat info;
    return stat(path.c_str(), &info) == 0 && S_ISDIR(info.st_mode);
}

// A placeholder in the work dir with the real entry bind mounted over it: that file stays live.
bool mountRealEntry(const std::string& name) {
    const std::string real = std::string(kPropsDir) + "/" + name;
    const std::string placeholder = std::string(kWorkDir) + "/" + name;
    if (isDirectory(real)) {
        if (mkdir(placeholder.c_str(), 0755) != 0) return false;
    } else {
        base::unique_fd fd(open(placeholder.c_str(), O_CREAT | O_WRONLY | O_CLOEXEC, 0444));
        if (fd.get() < 0) return false;
    }
    return bindMount(real, placeholder);
}

// Copies the area file to the work dir under a staging name, with the overrides applied.
bool stageEditedCopy(const std::string& name, const Overrides& edits, const std::string& stageName) {
    base::unique_fd source(
            open((std::string(kPropsDir) + "/" + name).c_str(), O_RDONLY | O_NOFOLLOW | O_CLOEXEC));
    struct stat info;
    if (source.get() < 0 || fstat(source.get(), &info) != 0) return false;
    const size_t size = info.st_size;
    base::unique_fd copy(open((std::string(kWorkDir) + "/" + stageName).c_str(),
                              O_RDWR | O_CREAT | O_EXCL | O_CLOEXEC, 0600));
    if (copy.get() < 0 || ftruncate(copy.get(), size) != 0) return false;

    void* from = mmap(nullptr, size, PROT_READ, MAP_PRIVATE, source.get(), 0);
    void* to = mmap(nullptr, size, PROT_READ | PROT_WRITE, MAP_SHARED, copy.get(), 0);
    bool ok = from != MAP_FAILED && to != MAP_FAILED &&
              AreaEditor::isArea(static_cast<uint8_t*>(from), size);
    if (ok) {
        memcpy(to, from, size);
        AreaEditor editor(static_cast<uint8_t*>(to), size);
        for (const auto& [key, value] : edits) {
            if (!editor.set(key, value)) ALOGW("Cannot set %s in %s", key.c_str(), name.c_str());
        }
    }
    if (from != MAP_FAILED) munmap(from, size);
    if (to != MAP_FAILED) munmap(to, size);
    if (!ok) return false;
    copyLabel(source.get(), copy.get());
    return fchmod(copy.get(), 0444) == 0;
}

}  // namespace

bool ApplyPcPropOverlay(int user_id) {
    const Overrides overrides = readOverrides(user_id);
    if (overrides.empty()) {
        ALOGW("Mobile mode: no property overrides for user %d", user_id);
        return false;
    }
    properties::PropertyInfoAreaFile info;
    if (!info.LoadPath(kPropertyInfo)) {
        ALOGW("Mobile mode: cannot read %s", kPropertyInfo);
        return false;
    }

    // The area file of a property is named by its SELinux context.
    std::map<std::string, Overrides> byFile;
    for (const auto& entry : overrides) {
        const char* context = nullptr;
        info->GetPropertyInfo(entry.first.c_str(), &context, nullptr);
        if (context != nullptr) byFile[context].push_back(entry);
    }

    mkdir(kWorkDir, 0755);
    if (TEMP_FAILURE_RETRY(mount("tmpfs", kWorkDir, "tmpfs", MS_NOSUID | MS_NODEV | MS_NOEXEC,
                                 "mode=0755,uid=0,gid=0")) != 0) {
        ALOGW("Mobile mode: cannot mount %s: %s", kWorkDir, strerror(errno));
        return false;
    }
    auto abandon = [&](const char* why) {
        ALOGW("Mobile mode: property overlay abandoned: %s", why);
        umount2(kWorkDir, MNT_DETACH);
        return false;
    };

    // Everything that can fail is done before /dev/__properties__ is covered.
    DIR* dir = opendir(kPropsDir);
    if (dir == nullptr) return abandon("cannot list the properties");
    std::vector<std::string> entries;
    while (dirent* entry = readdir(dir)) {
        const std::string name = entry->d_name;
        if (name != "." && name != "..") entries.push_back(name);
    }
    closedir(dir);

    std::vector<std::pair<std::string, std::string>> staged;  // staging name, final name
    for (const auto& name : entries) {
        const auto edited = byFile.find(name);
        if (edited == byFile.end()) {
            if (!mountRealEntry(name)) return abandon("cannot mount a property file");
            continue;
        }
        const std::string stageName = kStagePrefix + std::to_string(staged.size());
        if (!stageEditedCopy(name, edited->second, stageName)) return abandon("cannot copy an area");
        staged.emplace_back(stageName, name);
    }

    if (!bindMount(kWorkDir, kPropsDir)) return abandon("cannot cover /dev/__properties__");
    umount2(kWorkDir, MNT_DETACH);

    // The edited files are absent for now, so libc drops its mapping of them; once they are in
    // place under their real names it opens the copies the next time a property of them is read.
    __system_properties_init();
    for (const auto& [stageName, name] : staged) {
        const std::string from = std::string(kPropsDir) + "/" + stageName;
        const std::string to = std::string(kPropsDir) + "/" + name;
        if (rename(from.c_str(), to.c_str()) != 0) {
            ALOGE("Mobile mode: cannot put %s in place: %s", name.c_str(), strerror(errno));
        }
    }
    __system_properties_init();
    ALOGI("Mobile mode: %zu properties overridden in %zu area files", overrides.size(),
          staged.size());
    return true;
}

}  // namespace android
