// Copyright (C) 2026 YorokobiMaster
// SPDX-License-Identifier: Apache-2.0

package me.sandai.wake;

/** A pickup wake can authorize put-down only within the same locked screen session. */
final class PickupSession {
    enum Action { IGNORE, CHECK_POCKET, WAKE, PULSE, SLEEP }

    private final GestureDevice mDevice;
    private int mUser;
    private long mSince;
    private boolean mPickupWake;

    PickupSession(GestureDevice device) {
        mDevice = device;
    }

    int user() {
        return mUser;
    }

    void reset(int user, long now) {
        mUser = user;
        mPickupWake = false;
        listeningSince(now);
    }

    void listeningSince(long now) {
        mSince = now;
    }

    boolean shouldListen(int currentUser, boolean interactive) {
        if (currentUser != mUser) return false;
        return interactive ? mPickupWake && mDevice.canPutDown(mUser)
                : mDevice.pickupEnabled(mUser);
    }

    Action onReading(int currentUser, boolean interactive, long timestamp, float value) {
        if (timestamp < mSince || !shouldListen(currentUser, interactive)) return Action.IGNORE;
        if (!interactive && value == 1f) return Action.CHECK_POCKET;
        if (interactive && (value == 0f || value == 2f)) {
            mPickupWake = false;
            return Action.SLEEP;
        }
        return Action.IGNORE;
    }

    Action onClear(int currentUser, boolean interactive, long timestamp, long now) {
        // The user, setting or display may have changed during a proximity check.
        if (interactive || timestamp < mSince || !shouldListen(currentUser, false)) {
            return Action.IGNORE;
        }
        if (mDevice.pulseOnPickup(mUser)) return Action.PULSE;
        mPickupWake = true;
        // Do not interpret a queued pre-wake value as a put-down.
        mSince = now;
        return Action.WAKE;
    }
}
