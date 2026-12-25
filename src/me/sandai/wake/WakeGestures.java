// Copyright (C) 2026 YorokobiMaster
// SPDX-License-Identifier: Apache-2.0

package me.sandai.wake;

import android.app.ActivityManager;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.Log;

/** Process-lifetime controller. Call start, switchUser and refresh on the supplied handler. */
public final class WakeGestures implements SensorEventListener {
    private static final String TAG = "WakeGestures";

    private final Context mContext;
    private final Handler mHandler;
    private final GestureDevice mDevice;
    private final SensorManager mSensors;
    private final PowerManager mPower;
    private final Sensor mPickup;
    private final String mWakeReason;
    private final PickupSession mSession;
    private boolean mListening;

    public WakeGestures(Context context, Handler handler, GestureDevice device, Sensor pickup,
            String wakeReason) {
        mContext = context;
        mHandler = handler;
        mDevice = device;
        mSensors = context.getSystemService(SensorManager.class);
        mPower = context.getSystemService(PowerManager.class);
        mPickup = pickup;
        mWakeReason = wakeReason;
        mSession = new PickupSession(device);
    }

    public void start(int userId, String... pickupSettings) {
        ContentResolver resolver = mContext.getContentResolver();
        resolver.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.DOUBLE_TAP_TO_WAKE),
                false, new ContentObserver(mHandler) {
                    @Override
                    public void onChange(boolean selfChange) {
                        applyDoubleTap();
                    }
                }, UserHandle.USER_ALL);
        ContentObserver observer = new ContentObserver(mHandler) {
            @Override
            public void onChange(boolean selfChange) {
                updateListening();
            }
        };
        for (String key : pickupSettings) {
            resolver.registerContentObserver(Settings.Secure.getUriFor(key),
                    false, observer, UserHandle.USER_ALL);
        }
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        mContext.registerReceiverAsUser(new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (Intent.ACTION_USER_PRESENT.equals(intent.getAction())
                        && getSendingUserId() != mSession.user()) return;
                if (!Intent.ACTION_SCREEN_ON.equals(intent.getAction())) {
                    resetPickup(mSession.user());
                }
                updateListening();
            }
        }, UserHandle.ALL, filter, null, mHandler, Context.RECEIVER_EXPORTED);
        switchUser(userId);
    }

    public void switchUser(int userId) {
        resetPickup(userId);
        refresh("user-" + userId);
    }

    private void resetPickup(int userId) {
        mDevice.cancelPocketCheck();
        mSession.reset(userId, SystemClock.elapsedRealtimeNanos());
    }

    private void updateListening() {
        if (mPickup == null) return;
        boolean interactive = mPower.isInteractive();
        boolean listen = mSession.shouldListen(ActivityManager.getCurrentUser(), interactive);
        if (interactive || !listen) mDevice.cancelPocketCheck();
        if (listen == mListening) return;
        if (listen) {
            mSession.listeningSince(SystemClock.elapsedRealtimeNanos());
            mListening = mSensors.registerListener(this, mPickup,
                    SensorManager.SENSOR_DELAY_NORMAL, mHandler);
        } else {
            mSensors.unregisterListener(this, mPickup);
            mListening = false;
        }
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        // SensorEvent is pooled. Retain only the original timestamp for delayed checks.
        long timestamp = event.timestamp;
        switch (mSession.onReading(ActivityManager.getCurrentUser(), mPower.isInteractive(),
                timestamp, event.values[0])) {
            case CHECK_POCKET:
                mDevice.checkPocket(() -> onClear(timestamp));
                break;
            case SLEEP:
                mPower.goToSleep(SystemClock.uptimeMillis());
                break;
            default:
                break;
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    private void onClear(long timestamp) {
        if (!mListening) return;
        switch (mSession.onClear(ActivityManager.getCurrentUser(), mPower.isInteractive(),
                timestamp, SystemClock.elapsedRealtimeNanos())) {
            case WAKE:
                mPower.wakeUp(SystemClock.uptimeMillis(), PowerManager.WAKE_REASON_GESTURE,
                        mWakeReason);
                updateListening();
                break;
            case PULSE:
                mContext.sendBroadcastAsUser(new Intent("com.android.systemui.doze.pulse")
                        .setPackage("com.android.systemui"), UserHandle.of(mSession.user()));
                break;
            default:
                break;
        }
    }

    /** Replay the active user's setting even if the driver lost state without a settings change. */
    public void refresh(String reason) {
        updateListening();
        applyDoubleTap();
        mDevice.syncOtherTouchModes(reason);
    }

    private void applyDoubleTap() {
        int userId = mSession.user();
        if (userId != ActivityManager.getCurrentUser()) return;
        boolean enabled = Settings.Secure.getIntForUser(mContext.getContentResolver(),
                Settings.Secure.DOUBLE_TAP_TO_WAKE, 0, userId) != 0;
        if (!mDevice.setDoubleTap(enabled)) {
            Log.w(TAG, "Cannot set double tap for user " + userId);
        }
    }
}
