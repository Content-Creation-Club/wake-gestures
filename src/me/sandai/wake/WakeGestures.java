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
import android.hardware.display.AmbientDisplayConfiguration;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.os.PowerManagerInternal;
import android.os.RemoteException;
import android.os.SystemClock;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.Log;

import com.android.server.SystemService;
import com.android.server.wm.WindowManagerInternal;

import me.sandai.touchfeature.TouchClient;
import me.sandai.touchfeature.TouchPanel;

import java.util.Collection;

/** Shared lock-screen policy for Xiaomi pickup and touch gestures. */
public abstract class WakeGestures extends SystemService implements SensorEventListener {
    private static final int PICKUP = 33171036;
    private static final int LARGE_AREA_TOUCH = 33171031;

    protected final SensorManager mSensors;
    protected Handler mHandler;
    private final PowerManager mPower;
    private final AmbientDisplayConfiguration mAmbient;
    private final Sensor mPickup;
    private final Sensor mCover;
    private TouchPanel mPanel;
    private int mUser;
    private boolean mListening;
    private boolean mCoverListening;
    private boolean mPickupWake;
    private long mPickupSince;
    private long mCoverSince;

    protected WakeGestures(Context context) {
        super(context);
        mAmbient = new AmbientDisplayConfiguration(context);
        mPower = context.getSystemService(PowerManager.class);
        mSensors = context.getSystemService(SensorManager.class);
        mPickup = mSensors.getDefaultSensor(PICKUP, true);
        mCover = mSensors.getDefaultSensor(LARGE_AREA_TOUCH);
    }

    protected abstract void initSensors();
    protected abstract void checkPocket(Runnable onClear);
    protected void cancelPocketCheck() {}
    protected abstract void onPanelConnected();

    protected boolean pickupEnabled() {
        return mAmbient.pickupGestureEnabled(mUser);
    }

    @Override
    public final void onStart() {
        HandlerThread thread = new HandlerThread("WakeGestures");
        thread.start();
        mHandler = thread.getThreadHandler();
        mHandler.post(this::start);
    }

    private void start() {
        mUser = ActivityManager.getCurrentUser();
        initSensors();
        observe(Settings.Secure.DOUBLE_TAP_TO_WAKE, () -> applyTap(DOUBLE_TAP));
        observe(Settings.Secure.DOZE_TAP_SCREEN_GESTURE, () -> applyTap(AOD_ENABLE));
        observe(Settings.Secure.DOZE_PICK_UP_GESTURE, () -> updateListening(false));
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        getContext().registerReceiverAsUser(new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                String action = intent.getAction();
                if (Intent.ACTION_USER_PRESENT.equals(action)
                        && getSendingUserId() != mUser) return;
                updateListening(!Intent.ACTION_SCREEN_ON.equals(action));
            }
        }, UserHandle.ALL, filter, null, mHandler, Context.RECEIVER_EXPORTED);
        updateListening(true);
        try {
            TouchClient.watch(mHandler, panel -> {
                mPanel = panel;
                onPanelConnected();
                syncTaps();
            });
        } catch (RemoteException e) {
            Log.w("WakeGestures", "Cannot watch TouchFeature", e);
        }
    }

    private void observe(String key, Runnable changed) {
        getContext().getContentResolver().registerContentObserver(Settings.Secure.getUriFor(key),
                false, new ContentObserver(mHandler) {
                    @Override
                    public void onChange(boolean selfChange, Collection<Uri> uris, int flags,
                            int userId) {
                        if (userId == mUser) changed.run();
                    }
                }, UserHandle.USER_ALL);
    }

    @Override
    public final void onUserSwitching(TargetUser from, TargetUser to) {
        mHandler.post(() -> {
            mUser = to.getUserIdentifier();
            updateListening(true);
            syncTaps();
        });
    }

    private boolean keyguardVisible() {
        return getLocalService(WindowManagerInternal.class).isKeyguardShowingAndNotOccluded();
    }

    private void updateListening(boolean reset) {
        if (reset) {
            mPickupWake = false;
            mPickupSince = SystemClock.elapsedRealtimeNanos();
        }
        boolean interactive = mPower.isInteractive();
        boolean keyguard = interactive && keyguardVisible();
        if (keyguard && (!mCoverListening || reset)) mCoverSince = SystemClock.elapsedRealtimeNanos();
        if (keyguard != mCoverListening) mCoverListening = listen(mCover, keyguard);

        boolean pickup = interactive ? keyguard && mPickupWake : pickupEnabled();
        if (mListening && (reset || !pickup)) cancelPocketCheck();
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
            if (event.timestamp >= mCoverSince && event.values[0] == 1f) sleepOnKeyguard();
            return;
        }
        if (event.timestamp < mPickupSince) return;
        float value = event.values[0];
        if (value == 1f && !mPickupWake) {
            checkPocket(this::onClear);
        } else if (value == 0f || value == 2f) {
            cancelPocketCheck();
            if (mPickupWake) sleepOnKeyguard();
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    private void sleepOnKeyguard() {
        if (!mPower.isInteractive() || !keyguardVisible()
                || mUser != ActivityManager.getCurrentUser()) return;
        mPickupWake = false;
        mPower.goToSleep(SystemClock.uptimeMillis());
    }

    private void onClear() {
        // The screen, user or setting can change while proximity is sampling.
        if (mPower.isInteractive() || mUser != ActivityManager.getCurrentUser()) return;
        if (mAmbient.pickupGestureAmbient(mUser)) {
            Doze.pulse(getContext());
            return;
        }
        if (!pickupEnabled()) return;

        // Only a pickup that won the wake race can authorize a later put-down.
        mPickupSince = SystemClock.elapsedRealtimeNanos();
        long time = SystemClock.uptimeMillis();
        mPower.wakeUp(time, PowerManager.WAKE_REASON_LIFT, "WakeGestures:pickup");
        PowerManager.WakeData wake = getLocalService(PowerManagerInternal.class).getLastWakeup();
        mPickupWake = wake.wakeReason == PowerManager.WAKE_REASON_LIFT && wake.wakeTime == time;
    }

    private void syncTaps() {
        applyTap(DOUBLE_TAP);
        applyTap(AOD_ENABLE);
    }

    private void applyTap(int mode) {
        if (mUser != ActivityManager.getCurrentUser()) return;
        boolean enabled = mode == AOD_ENABLE ? Doze.tapEnabled(getContext(), mUser)
                : Settings.Secure.getIntForUser(getContext().getContentResolver(),
                        Settings.Secure.DOUBLE_TAP_TO_WAKE, 0, mUser) != 0;
        setTouchMode(mode, enabled ? 1 : 0);
    }

    protected final void setTouchMode(int mode, int value) {
        if (mPanel == null) return;
        try {
            int status = mPanel.command(mode, value);
            if (status != 0) Log.w("WakeGestures", "Touch mode " + mode + " rejected: " + status);
        } catch (RemoteException e) {
            Log.w("WakeGestures", "Cannot set touch mode " + mode, e);
        }
    }
}
