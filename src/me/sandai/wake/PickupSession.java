// Copyright (C) 2026 YorokobiMaster
// SPDX-License-Identifier: Apache-2.0

package me.sandai.wake;

import android.app.ActivityManager;
import android.content.Context;
import android.os.PowerManager;
import android.os.SystemClock;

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

    boolean listenForPutDown() {
        return mPickupWake && mDevice.putDownEnabled(mUser);
    }

    void onReading(long timestamp, float value) {
        if (timestamp < mSince) return;
        if (value == 1f && !mPickupWake) {
            mDevice.checkPocket(this::onClear);
        } else if ((value == 0f || value == 2f) && listenForPutDown()) {
            sleepOnKeyguard();
        }
    }

    void sleepOnKeyguard() {
        if (!mPower.isInteractive() || !mDevice.keyguardVisible()
                || mUser != ActivityManager.getCurrentUser()) return;
        mPickupWake = false;
        mPower.goToSleep(SystemClock.uptimeMillis());
    }

    private void onClear() {
        // The screen, user or setting can change while proximity is sampling.
        if (mPower.isInteractive() || mUser != ActivityManager.getCurrentUser()) return;
        // AmbientDisplayConfiguration already checks pickupEnabled for a pulse.
        if (mDevice.pulseOnPickup(mUser)) {
            Doze.pulse(mContext);
            return;
        }
        if (!mDevice.pickupEnabled(mUser)) return;

        mPickupWake = true;
        // Ignore put-downs queued before this wake.
        mSince = SystemClock.elapsedRealtimeNanos();
        mPower.wakeUp(SystemClock.uptimeMillis(), PowerManager.WAKE_REASON_GESTURE, mWakeReason);
    }
}
