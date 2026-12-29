// Copyright (C) 2026 YorokobiMaster
// SPDX-License-Identifier: Apache-2.0

package me.sandai.wake;

import android.content.Context;
import android.content.Intent;
import android.os.UserHandle;
import android.provider.Settings;

final class Doze {
    private Doze() {}

    static boolean tapEnabled(Context context, int user) {
        return Settings.Secure.getIntForUser(context.getContentResolver(),
                Settings.Secure.DOZE_TAP_SCREEN_GESTURE, 0, user) != 0;
    }

    static void pulse(Context context) {
        // DozeService is a singleUser service, regardless of whose settings selected the pulse.
        context.sendBroadcastAsUser(new Intent("com.android.systemui.doze.pulse")
                .setPackage("com.android.systemui"), UserHandle.SYSTEM);
    }
}
