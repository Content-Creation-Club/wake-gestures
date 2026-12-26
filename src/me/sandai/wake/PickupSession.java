// Copyright (C) 2026 YorokobiMaster
// SPDX-License-Identifier: Apache-2.0

package me.sandai.wake;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.UserHandle;

/** Only a pickup wake can authorize put-down in the same locked screen session. */
final class PickupSession {
    private final Context mContext;
    private final GestureDevice mDevice;
    private final PowerManager mPower;
    private final String mWakeReason;
    private int mUser;
    private long mSince;
    private boolean mPickupWake;

    PickupSession(Context context, GestureDevice device, String wakeReason) {
        mContext = context;
        mDevice = device;
        mPower = context.getSystemService(PowerManager.class);
        mWakeReason = wakeReason;
    }

    int user() {
        return mUser;
    }

    void reset(int user) {
        mUser = user;
        mPickupWake = false;
        mSince = SystemClock.elapsedRealtimeNanos();
    }

    boolean shouldListen() {
        return mPower.isInteractive() ? mPickupWake && mDevice.canPutDown(mUser)
                : mDevice.pickupEnabled(mUser);
    }

    void cancelPocketCheck() {
        if (!mPickupWake) mDevice.cancelPocketCheck();
    }

    void onReading(long timestamp, float value) {
        if (timestamp < mSince) return;
        if (value == 1f && !mPickupWake) {
            mDevice.checkPocket(this::onClear);
        } else if (value == 2f && mPickupWake && mPower.isInteractive()
                && mUser == ActivityManager.getCurrentUser() && mDevice.canPutDown(mUser)) {
            mPickupWake = false;
            mPower.goToSleep(SystemClock.uptimeMillis());
        }
    }

    private void onClear() {
        // The screen, user or setting can change while proximity is sampling.
        if (mPower.isInteractive() || mUser != ActivityManager.getCurrentUser()) return;
        // AmbientDisplayConfiguration already checks pickupEnabled for a pulse.
        if (mDevice.pulseOnPickup(mUser)) {
            mContext.sendBroadcastAsUser(new Intent("com.android.systemui.doze.pulse")
                    .setPackage("com.android.systemui"), UserHandle.of(mUser));
            return;
        }
        if (!mDevice.pickupEnabled(mUser)) return;

        mPickupWake = true;
        // Dash keeps the listener across wake. Ignore put-downs queued before it.
        mSince = SystemClock.elapsedRealtimeNanos();
        mPower.wakeUp(SystemClock.uptimeMillis(), PowerManager.WAKE_REASON_GESTURE, mWakeReason);
    }
}
