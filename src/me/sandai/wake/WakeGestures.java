// Copyright (C) 2026 YorokobiMaster
// SPDX-License-Identifier: Apache-2.0

package me.sandai.wake;

import static me.sandai.touchfeature.TouchPanel.AOD_ENABLE;
import static me.sandai.touchfeature.TouchPanel.DOUBLE_TAP;

import android.app.ActivityManager;
import android.content.BroadcastReceiver;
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
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.UserHandle;
import android.provider.Settings;

import java.util.Collection;

/** Process-lifetime controller. All callbacks run on the gesture handler. */
public final class WakeGestures implements SensorEventListener {
    private static final int PICKUP = 33171036;
    private static final int LARGE_AREA_TOUCH = 33171031;

    private final Context mContext;
    private final Handler mHandler;
    private final GestureDevice mDevice;
    private final SensorManager mSensors;
    private final Sensor mPickup;
    private final Sensor mCover;
    private final PickupSession mSession;
    private boolean mListening;
    private boolean mCoverListening;
    private long mCoverSince;

    public WakeGestures(Context context, Handler handler, GestureDevice device, String wakeReason) {
        mContext = context;
        mHandler = handler;
        mDevice = device;
        mSensors = context.getSystemService(SensorManager.class);
        // SystemUI owns the standard one-shot sensor.
        mPickup = mSensors.getDefaultSensor(Sensor.TYPE_PICK_UP_GESTURE) == null
                ? mSensors.getDefaultSensor(PICKUP, true) : null;
        mCover = mSensors.getDefaultSensor(LARGE_AREA_TOUCH);
        mSession = new PickupSession(context, device, wakeReason);
    }

    public void start(int userId, String... pickupSettings) {
        observe(Settings.Secure.DOUBLE_TAP_TO_WAKE, () -> applyTap(DOUBLE_TAP));
        observe(Settings.Secure.DOZE_TAP_SCREEN_GESTURE, () -> applyTap(AOD_ENABLE));
        for (String key : pickupSettings) {
            observe(key, () -> updateListening(mSession.user(), false));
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
        updateListening(userId, true);
    }

    private void observe(String key, Runnable changed) {
        mContext.getContentResolver().registerContentObserver(Settings.Secure.getUriFor(key),
                false, new ContentObserver(mHandler) {
                    @Override
                    public void onChange(boolean selfChange, Collection<Uri> uris, int flags,
                            int userId) {
                        if (userId == mSession.user()) changed.run();
                    }
                }, UserHandle.USER_ALL);
    }

    public void switchUser(int userId) {
        updateListening(userId, true);
        syncTaps();
    }

    private void updateListening(int user, boolean reset) {
        if (reset) mSession.reset(user);
        boolean interactive = mContext.getSystemService(PowerManager.class).isInteractive();
        boolean keyguard = interactive && mDevice.keyguardVisible();
        boolean cover = mCover != null && keyguard;
        if (cover && (!mCoverListening || reset)) mCoverSince = SystemClock.elapsedRealtimeNanos();
        if (cover != mCoverListening) mCoverListening = listen(mCover, cover);

        if (mPickup == null) return;
        boolean pickup = interactive ? keyguard && mSession.listenForPutDown()
                : mDevice.pickupEnabled(user);
        if (mListening && (reset || !pickup)) mDevice.cancelPocketCheck();
        if (pickup != mListening) mListening = listen(mPickup, pickup);
    }

    private boolean listen(Sensor sensor, boolean enable) {
        if (enable) {
            return mSensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL, mHandler);
        }
        mSensors.unregisterListener(this, sensor);
        return false;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event.sensor == mCover) {
            // An on-change sensor may replay a press from the preceding lock screen.
            if (event.timestamp >= mCoverSince && event.values[0] == 1f) mSession.sleepOnKeyguard();
        } else {
            mSession.onReading(event.timestamp, event.values[0]);
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    public void syncTaps() {
        applyTap(DOUBLE_TAP);
        applyTap(AOD_ENABLE);
    }

    private void applyTap(int mode) {
        int user = mSession.user();
        if (user != ActivityManager.getCurrentUser()) return;
        boolean enabled = mode == AOD_ENABLE ? Doze.tapEnabled(mContext, user)
                : Settings.Secure.getIntForUser(mContext.getContentResolver(),
                        Settings.Secure.DOUBLE_TAP_TO_WAKE, 0, user) != 0;
        mDevice.setTouchMode(mode, enabled ? 1 : 0);
    }
}
