/*
 * Copyright (C) 2026 YorokobiMaster
 * SPDX-License-Identifier: Apache-2.0
 */

package me.sandai.wake;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.util.Log;

import java.util.function.IntConsumer;

/** Track the vendor NonUI sensor on the gesture handler, including during suspend. */
final class PocketController implements SensorEventListener {
    private static final int NONUI_SENSOR_TYPE = 33171027;
    private static final int SENSOR_PERIOD_US = 20000;

    private final IntConsumer mOnChange;
    private int mMode;

    PocketController(Context context, Handler handler, IntConsumer onChange) {
        mOnChange = onChange;
        SensorManager sensors = context.getSystemService(SensorManager.class);
        Sensor sensor = sensors.getDefaultSensor(NONUI_SENSOR_TYPE, true);
        if (sensor == null || !sensors.registerListener(this, sensor, SENSOR_PERIOD_US, handler)) {
            Log.w("WakeGestures", "NonUI sensor unavailable");
        }
    }

    int mode() {
        return mMode;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        // Both pocket states suppress taps; only state 2 also suppresses FOD.
        float value = event.values[0];
        if (value == mMode || (value != 0f && value != 1f && value != 2f)) return;
        mMode = (int) value;
        mOnChange.accept(mMode);
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}
}
