// Copyright (C) 2026 YorokobiMaster
// SPDX-License-Identifier: Apache-2.0

package me.sandai.wake;

import android.content.ContentResolver;
import android.content.Context;
import android.provider.Settings;

final class WakeSettings {
    final String pickup;
    final String putDown;
    private final ContentResolver mResolver;

    WakeSettings(Context context) {
        pickup = context.getString(R.string.pickup_wake_key);
        putDown = context.getString(R.string.putdown_sleep_key);
        mResolver = context.getContentResolver();
    }

    boolean enabled(String key, int user) {
        return Settings.Secure.getIntForUser(mResolver, key, 1, user) != 0;
    }

    boolean setEnabled(String key, int user, boolean enabled) {
        return Settings.Secure.putIntForUser(mResolver, key, enabled ? 1 : 0, user);
    }

    void migrate(int user) {
        String oldKey = Settings.Secure.DOZE_PICK_UP_GESTURE;
        if (Settings.Secure.getStringForUser(mResolver, pickup, user) == null) {
            int value = Settings.Secure.getIntForUser(mResolver, oldKey, 1, user);
            if (!Settings.Secure.putIntForUser(mResolver, pickup, value, user)) return;
        }
        if (Settings.Secure.getStringForUser(mResolver, oldKey, user) != null) {
            Settings.Secure.putStringForUser(mResolver, oldKey, null, user);
        }
    }
}
