// SPDX-License-Identifier: Apache-2.0
package me.sandai.gestures;

import static me.sandai.touchfeature.TouchPanel.FOD_AUTH_STATE;
import static me.sandai.touchfeature.TouchPanel.FOD_ENABLE;

import android.os.Handler;
import android.os.RemoteException;
import android.util.Slog;

import me.sandai.touchfeature.TouchClient;
import me.sandai.touchfeature.TouchPanel;

/** Keep the latest gesture requests on the worker and replay them when the HAL registers. */
final class TouchFeature {
    private static final String TAG = "WakeGestures";
    private TouchPanel mPanel;
    private boolean mFingerprint;

    void watch(Handler handler, Runnable syncTaps) {
        try {
            TouchClient.watch(handler, panel -> {
                mPanel = panel;
                applyFingerprint();
                syncTaps.run();
            });
        } catch (RemoteException | SecurityException e) {
            Slog.w(TAG, "Cannot watch TouchFeature", e);
        }
    }

    void setFingerprintActive(boolean active) {
        if (mFingerprint == active) return;
        mFingerprint = active;
        applyFingerprint();
    }

    private void applyFingerprint() {
        // The vendor daemon owns physical contact. Enable the panel before authentication
        // and release it even if the authentication command fails.
        if (mFingerprint) {
            if (setMode(FOD_ENABLE, 1)) setMode(FOD_AUTH_STATE, 1);
        } else {
            setMode(FOD_AUTH_STATE, 0);
            setMode(FOD_ENABLE, 0);
        }
    }

    boolean setMode(int mode, int value) {
        if (mPanel == null) return false;
        try {
            int status = mPanel.command(mode, value);
            if (status == 0) return true;
            Slog.w(TAG, "Touch mode " + mode + " rejected: " + status);
        } catch (RemoteException | RuntimeException e) {
            Slog.w(TAG, "Cannot set touch mode " + mode, e);
        }
        return false;
    }
}
