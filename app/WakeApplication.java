/*
 * Copyright (C) 2026 YorokobiMaster
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package me.sandai.wake;

import static me.sandai.touchfeature.TouchPanel.NON_UI;

import android.app.ActivityManager;
import android.app.AppOpsManager;
import android.app.Application;
import android.app.AsyncNotedAppOp;
import android.app.KeyguardManager;
import android.app.SyncNotedAppOp;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.UserHandle;
import android.util.Log;

public final class WakeApplication extends Application implements GestureDevice, SensorEventListener {
    private static final int NONUI_SENSOR_TYPE = 33171027;

    private WakeSettings mSettings;
    private WakeGestures mGestures;
    private int mNonUi;

    @Override
    public void onCreate() {
        super.onCreate();

        // Only the system user's main process owns the device-wide sensors and touch controls.
        if (getUserId() != UserHandle.USER_SYSTEM
                || !getPackageName().equals(Application.getProcessName())) {
            return;
        }
        HandlerThread thread = new HandlerThread("WakeGestures");
        thread.start();
        Handler handler = thread.getThreadHandler();
        handler.post(() -> startGestures(handler));
    }

    private void startGestures(Handler handler) {
        mSettings = new WakeSettings(this);
        mGestures = new WakeGestures(this, handler, this, getPackageName() + ":pickup");
        SensorManager sensors = getSystemService(SensorManager.class);
        if (!sensors.registerListener(this, sensors.getDefaultSensor(NONUI_SENSOR_TYPE, true),
                SensorManager.SENSOR_DELAY_GAME, handler)) {
            Log.w("WakeGestures", "Cannot register NonUI sensor");
        }
        registerReceiverAsUser(new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                mGestures.switchUser(ActivityManager.getCurrentUser());
            }
        }, UserHandle.ALL, new IntentFilter(Intent.ACTION_USER_SWITCHED), null, handler,
                Context.RECEIVER_EXPORTED);
        mGestures.start(ActivityManager.getCurrentUser(), mSettings.pickup, mSettings.putDown);
    }

    @Override
    public boolean pickupEnabled(int userId) {
        return mSettings.enabled(mSettings.pickup, userId);
    }

    @Override
    public boolean wakeOnPickup(PowerManager power, String details) {
        // Only an actual wake transition notes TURN_SCREEN_ON in this Binder reply.
        AppOpsManager ops = getSystemService(AppOpsManager.class);
        WakeNote note = new WakeNote();
        ops.setOnOpNotedCallback(Runnable::run, note,
                AppOpsManager.OP_NOTED_CALLBACK_FLAG_IGNORE_ASYNC);
        try {
            power.wakeUp(SystemClock.uptimeMillis(), PowerManager.WAKE_REASON_LIFT, details);
            return note.mNoted;
        } finally {
            ops.setOnOpNotedCallback(null, null);
        }
    }

    private static final class WakeNote extends AppOpsManager.OnOpNotedCallback {
        private final Thread mCaller = Thread.currentThread();
        private boolean mNoted;

        @Override
        public void onNoted(SyncNotedAppOp op) {
            if (Thread.currentThread() == mCaller
                    && AppOpsManager.OPSTR_TURN_SCREEN_ON.equals(op.getOp())) {
                mNoted = true;
            }
        }

        @Override public void onSelfNoted(SyncNotedAppOp op) {}
        @Override public void onAsyncNoted(AsyncNotedAppOp op) {}
    }

    @Override
    public boolean putDownEnabled(int userId) {
        return mSettings.enabled(mSettings.putDown, userId);
    }

    @Override
    public boolean keyguardVisible() {
        return getSystemService(KeyguardManager.class).isKeyguardLocked();
    }

    @Override
    public void checkPocket(Runnable onClear) {
        if (mNonUi == 0) onClear.run();
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        // Both pocket states suppress taps; only state 2 also suppresses FOD.
        float value = event.values[0];
        if (value == mNonUi || (value != 0f && value != 1f && value != 2f)) return;
        mNonUi = (int) value;
        syncTouchMode();
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    @Override
    public void syncTouchMode() {
        mGestures.setTouchMode(NON_UI, mNonUi);
    }
}
