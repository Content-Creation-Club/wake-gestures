// Copyright (C) 2026 YorokobiMaster
// SPDX-License-Identifier: Apache-2.0

package me.sandai.wake;

import android.app.ActivityManager;
import android.content.Context;
import android.os.PowerManager;
import android.view.InputDevice;
import android.view.KeyEvent;

import com.android.internal.os.BackgroundThread;
import com.android.internal.os.DeviceKeyHandler;

/** The panel reports single tap as Linux KEY_GOTO. */
abstract class SingleTap implements DeviceKeyHandler {
    private static final int KEY_GOTO = 354;
    private final Context mContext;

    SingleTap(Context context) {
        mContext = context;
    }

    @Override
    public final KeyEvent handleKeyEvent(KeyEvent event) {
        if (event.getScanCode() != KEY_GOTO) return event;
        InputDevice device = event.getDevice();
        if (device == null || device.isExternal()
                || !device.supportsSource(InputDevice.SOURCE_TOUCHSCREEN)) return event;
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            onTap();
        }
        return null;
    }

    void onTap() {
        BackgroundThread.getHandler().post(this::pulse);
    }

    private void pulse() {
        if (!mContext.getSystemService(PowerManager.class).isInteractive()
                && Doze.tapEnabled(mContext, ActivityManager.getCurrentUser())) {
            Doze.pulse(mContext);
        }
    }
}
