/*
 * Copyright (C) 2026 YorokobiMaster
 *
 * SPDX-License-Identifier: Apache-2.0
 */

#define LOG_TAG "WakeTouch"

#include <jni.h>
#include <log/log.h>

#include <cerrno>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <fcntl.h>
#include <poll.h>
#include <sys/ioctl.h>
#include <unistd.h>

namespace {

constexpr char kTouchDevice[] = "/dev/xiaomi-touch";
constexpr int kTouchId = 0;
constexpr uint8_t kSetCurrentValue = 0;
constexpr int kTouchResume = 0;
constexpr uint16_t kTouchSuspendMode = 27;

struct CommonData {
    int8_t touchId;
    uint8_t command;
    uint16_t mode;
    uint16_t dataLength;
    int32_t data[256];
};

static_assert(offsetof(CommonData, data) == 8);
static_assert(sizeof(CommonData) == 1032);

constexpr unsigned long kSelectTouchId = _IO('T', 3);
constexpr unsigned long kCommonData = _IOWR('T', 0, CommonData);

}  // namespace

extern "C" JNIEXPORT jint JNICALL
Java_me_sandai_wake_WakeApplication_nativeOpenTouch(JNIEnv*, jclass) {
    int fd = TEMP_FAILURE_RETRY(open(kTouchDevice, O_RDWR | O_CLOEXEC));
    if (fd < 0) {
        ALOGE("Failed to open %s: %s", kTouchDevice, strerror(errno));
        return -1;
    }
    // Each open starts with no panel selected. Poll and writes use this same client.
    if (TEMP_FAILURE_RETRY(ioctl(fd, kSelectTouchId, kTouchId)) < 0) {
        ALOGE("Failed to select touch panel %d: %s", kTouchId, strerror(errno));
        close(fd);
        return -1;
    }
    return fd;
}

extern "C" JNIEXPORT void JNICALL
Java_me_sandai_wake_WakeApplication_nativeCloseTouch(JNIEnv*, jclass, jint fd) {
    close(fd);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_me_sandai_wake_WakeApplication_nativeWaitForResume(JNIEnv*, jclass, jint fd) {
    pollfd descriptor = {.fd = fd, .events = POLLRDNORM, .revents = 0};
    for (;;) {
        if (TEMP_FAILURE_RETRY(poll(&descriptor, 1, -1)) < 0 ||
            (descriptor.revents & (POLLERR | POLLHUP | POLLNVAL))) {
            return JNI_FALSE;
        }
        CommonData event;
        ssize_t length = TEMP_FAILURE_RETRY(read(fd, &event, sizeof(event)));
        if (length < 0) return JNI_FALSE;
        if (length == sizeof(event) && event.mode == kTouchSuspendMode &&
            event.command == kSetCurrentValue && event.dataLength > 0 &&
            event.data[0] == kTouchResume) {
            return JNI_TRUE;
        }
    }
}

extern "C" JNIEXPORT void JNICALL
Java_me_sandai_wake_WakeApplication_nativeSetTouchMode(
        JNIEnv*, jclass, jint fd, jint mode, jint value) {
    CommonData request = {
            .touchId = kTouchId,
            .command = kSetCurrentValue,
            .mode = static_cast<uint16_t>(mode),
            .dataLength = 1,
            .data = {value},
    };
    if (TEMP_FAILURE_RETRY(ioctl(fd, kCommonData, &request)) < 0) {
        ALOGE("Failed to set touch mode %d: %s", mode, strerror(errno));
    }
}
