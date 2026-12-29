/*
 * Copyright (C) 2026 YorokobiMaster
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package me.sandai.wake;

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
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.UserHandle;

public final class WakeApplication extends Application implements GestureDevice {
    private static final String TAG = "WakeGestures";
    private static final int NON_UI = 17;
    private static final long RETRY_DELAY_MILLIS = 1000;

    private Handler mHandler;
    private WakeSettings mSettings;
    private PocketController mPocketController;
    private WakeGestures mGestures;
    private int mTouchFd = -1;

    private final BroadcastReceiver mUserReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            int user = ActivityManager.getCurrentUser();
            if (Intent.ACTION_USER_SWITCHED.equals(intent.getAction())) {
                mSettings.migrate(user);
                mGestures.switchUser(user);
            } else if (intent.getIntExtra(Intent.EXTRA_USER_HANDLE, UserHandle.USER_NULL) == user) {
                mSettings.migrate(user);
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();

        // Only the system user's main process owns the device-wide sensors and touch controls.
        if (getUserId() != UserHandle.USER_SYSTEM
                || !getPackageName().equals(Application.getProcessName())) {
            return;
        }
        System.loadLibrary("wake_touch_jni");

        HandlerThread handlerThread = new HandlerThread(TAG);
        handlerThread.start();
        mHandler = new Handler(handlerThread.getLooper());
        mHandler.post(this::startGestures);
    }

    private void startGestures() {
        mSettings = new WakeSettings(this);
        mPocketController = new PocketController(this, mHandler, this::applyNonUiMode);
        mGestures = new WakeGestures(this, mHandler, this, getPackageName() + ":pickup");

        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_USER_SWITCHED);
        filter.addAction(Intent.ACTION_USER_UNLOCKED);
        registerReceiverAsUser(mUserReceiver, UserHandle.ALL, filter,
                null, mHandler, Context.RECEIVER_EXPORTED);

        int user = ActivityManager.getCurrentUser();
        mSettings.migrate(user);
        mGestures.start(user, mSettings.pickup, mSettings.putDown);

        new Thread(this::watchTouch, TAG + "-TouchState").start();
    }

    private void watchTouch() {
        while (!Thread.currentThread().isInterrupted()) {
            int fd = nativeOpenTouch();
            if (fd >= 0) {
                mHandler.post(() -> {
                    mTouchFd = fd;
                    syncTouch();
                });
                while (nativeWaitForResume(fd)) {
                    mHandler.post(this::syncTouch);
                }
                // Poll has stopped. Serialize close with outstanding writes on the handler.
                mHandler.post(() -> {
                    mTouchFd = -1;
                    nativeCloseTouch(fd);
                });
            }
            SystemClock.sleep(RETRY_DELAY_MILLIS);
        }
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
        if (mPocketController.mode() == 0) onClear.run();
    }

    @Override
    public void setTouchMode(int mode, int value) {
        if (mTouchFd >= 0) nativeSetTouchMode(mTouchFd, mode, value);
    }

    private void syncTouch() {
        mGestures.syncTaps();
        applyNonUiMode(mPocketController.mode());
    }

    private void applyNonUiMode(int mode) {
        setTouchMode(NON_UI, mode);
    }

    private static native int nativeOpenTouch();
    private static native void nativeCloseTouch(int fd);
    private static native boolean nativeWaitForResume(int fd);
    private static native void nativeSetTouchMode(int fd, int mode, int value);
}
