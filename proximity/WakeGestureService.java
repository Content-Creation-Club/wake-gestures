// SPDX-License-Identifier: Apache-2.0
package me.sandai.gestures;

import static me.sandai.touchfeature.TouchPanel.FOD_ENABLE;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.biometrics.BiometricStateListener;
import android.hardware.fingerprint.FingerprintManager;
import android.os.PowerManager;
import android.os.SystemClock;

import me.sandai.wake.WakeGestures;

public final class WakeGestureService extends WakeGestures {
    private static final int PROXIMITY_TIMEOUT_MS = 400;

    private boolean mFingerprintActive;
    private PowerManager.WakeLock mProximityLock;
    private Sensor mProximity;
    private ProximityCheck mCheck;

    public WakeGestureService(Context context) {
        super(context);
    }

    @Override
    protected void initSensors() {
        Context context = getContext();
        mProximityLock = context.getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WakeGestures:prox");
        mProximity = mSensors.getDefaultSensor(Sensor.TYPE_PROXIMITY);

        context.getSystemService(FingerprintManager.class).registerBiometricStateListener(
                new BiometricStateListener() {
                    @Override
                    public void onStateChanged(int state) {
                        mHandler.post(() -> {
                            boolean active = state != STATE_IDLE;
                            if (mFingerprintActive == active) return;
                            mFingerprintActive = active;
                            syncFod();
                        });
                    }
                });
    }

    @Override
    protected void onPanelConnected() {
        syncFod();
    }

    private void syncFod() {
        setTouchMode(FOD_ENABLE, mFingerprintActive ? 1 : 0);
    }

    @Override
    protected boolean pickupEnabled() {
        return mProximity != null && super.pickupEnabled();
    }

    @Override
    protected void checkPocket(Runnable onClear) {
        if (mCheck != null) return;
        mProximityLock.acquire(1000);
        ProximityCheck check = new ProximityCheck(onClear);
        if (!mSensors.registerListener(check, mProximity,
                SensorManager.SENSOR_DELAY_NORMAL, mHandler)) {
            mProximityLock.release();
            return;
        }
        mCheck = check;
        mHandler.postDelayed(check, PROXIMITY_TIMEOUT_MS);
    }

    @Override
    protected void cancelPocketCheck() {
        ProximityCheck check = mCheck;
        if (check == null) return;
        mCheck = null;
        mHandler.removeCallbacks(check);
        mSensors.unregisterListener(check, mProximity);
        mProximityLock.release();
    }

    private final class ProximityCheck implements SensorEventListener, Runnable {
        private final long mStarted = SystemClock.elapsedRealtimeNanos();
        private final Runnable mOnClear;

        ProximityCheck(Runnable onClear) {
            mOnClear = onClear;
        }

        @Override
        public void run() {
            cancelPocketCheck();
        }

        @Override
        public void onSensorChanged(SensorEvent event) {
            // An active on-change sensor replays its current value with its original timestamp.
            // Bound delivery time, not the age of that value.
            boolean timely = SystemClock.elapsedRealtimeNanos() - mStarted
                    < PROXIMITY_TIMEOUT_MS * 1_000_000L;
            boolean far = event.values[0] >= Math.min(5f, mProximity.getMaximumRange());
            cancelPocketCheck();
            if (timely && far) mOnClear.run();
        }

        @Override
        public void onAccuracyChanged(Sensor sensor, int accuracy) {}
    }
}
