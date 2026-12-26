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
import android.net.Uri;
import android.os.Handler;
import android.os.UserHandle;
import android.provider.Settings;

import java.util.Collection;

/** Process-lifetime controller. Call start, switchUser and refresh on the supplied handler. */
public final class WakeGestures implements SensorEventListener {
    private final Context mContext;
    private final Handler mHandler;
    private final GestureDevice mDevice;
    private final SensorManager mSensors;
    private final Sensor mPickup;
    private final PickupSession mSession;
    private boolean mListening;

    public WakeGestures(Context context, Handler handler, GestureDevice device, Sensor pickup,
            String wakeReason) {
        mContext = context;
        mHandler = handler;
        mDevice = device;
        mSensors = context.getSystemService(SensorManager.class);
        mPickup = pickup;
        mSession = new PickupSession(context, device, wakeReason);
    }

    public void start(int userId, String... pickupSettings) {
        ContentResolver resolver = mContext.getContentResolver();
        resolver.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.DOUBLE_TAP_TO_WAKE),
                false, new ContentObserver(mHandler) {
                    @Override
                    public void onChange(boolean selfChange, Collection<Uri> uris, int flags,
                            int userId) {
                        if (userId == mSession.user()) applyDoubleTap();
                    }
                }, UserHandle.USER_ALL);
        ContentObserver observer = new ContentObserver(mHandler) {
            @Override
            public void onChange(boolean selfChange, Collection<Uri> uris, int flags, int userId) {
                if (userId == mSession.user()) updateListening(userId, false);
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
                String action = intent.getAction();
                if (Intent.ACTION_USER_PRESENT.equals(action)
                        && getSendingUserId() != mSession.user()) return;
                updateListening(mSession.user(), !Intent.ACTION_SCREEN_ON.equals(action));
            }
        }, UserHandle.ALL, filter, null, mHandler, Context.RECEIVER_EXPORTED);
        switchUser(userId);
    }

    public void switchUser(int userId) {
        updateListening(userId, true);
        refresh("user-" + userId);
    }

    private void updateListening(int user, boolean reset) {
        if (reset) mSession.reset(user);
        if (mPickup == null) return;
        boolean listen = mSession.shouldListen();
        if (mListening && (reset || !listen)) mSession.cancelPocketCheck();
        if (listen == mListening) return;
        if (listen) {
            mListening = mSensors.registerListener(this, mPickup,
                    SensorManager.SENSOR_DELAY_NORMAL, mHandler);
        } else {
            mSensors.unregisterListener(this, mPickup);
            mListening = false;
        }
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        mSession.onReading(event.timestamp, event.values[0]);
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    /** Replay the active user's setting even if the driver lost state without a settings change. */
    public void refresh(String reason) {
        applyDoubleTap();
        mDevice.syncOtherTouchModes(reason);
    }

    private void applyDoubleTap() {
        int userId = mSession.user();
        if (userId != ActivityManager.getCurrentUser()) return;
        boolean enabled = Settings.Secure.getIntForUser(mContext.getContentResolver(),
                Settings.Secure.DOUBLE_TAP_TO_WAKE, 0, userId) != 0;
        mDevice.setDoubleTap(enabled);
    }
}
