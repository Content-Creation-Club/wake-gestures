// Copyright (C) 2026 YorokobiMaster
// SPDX-License-Identifier: Apache-2.0
package me.sandai.gestures;

import static me.sandai.touchfeature.TouchPanel.NON_UI;

import android.content.Context;
import android.hardware.SensorEvent;
import android.hardware.SensorManager;
import android.util.Log;

import me.sandai.wake.WakeGestures;

public final class WakeGestureService extends WakeGestures {
    private static final int NONUI_SENSOR_TYPE = 33171027;

    private int mNonUi;

    public WakeGestureService(Context context) {
        super(context);
    }

    @Override
    protected void initSensors() {
        if (!mSensors.registerListener(this, mSensors.getDefaultSensor(NONUI_SENSOR_TYPE, true),
                SensorManager.SENSOR_DELAY_GAME, mHandler)) {
            Log.w("WakeGestures", "Cannot register NonUI sensor");
        }
    }

    @Override
    protected void checkPocket(Runnable onClear) {
        if (mNonUi == 0) onClear.run();
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event.sensor.getType() != NONUI_SENSOR_TYPE) {
            super.onSensorChanged(event);
            return;
        }
        // Both pocket states suppress taps; only state 2 also suppresses FOD.
        float value = event.values[0];
        if (value == mNonUi || (value != 0f && value != 1f && value != 2f)) return;
        mNonUi = (int) value;
        setTouchMode(NON_UI, mNonUi);
    }

    @Override
    protected void onPanelConnected() {
        setTouchMode(NON_UI, mNonUi);
    }
}
