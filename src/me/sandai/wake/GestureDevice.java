// Copyright (C) 2026 YorokobiMaster
// SPDX-License-Identifier: Apache-2.0

package me.sandai.wake;

/** Device capabilities. Calls and asynchronous completions run on the gesture handler. */
public interface GestureDevice {
    boolean pickupEnabled(int userId);

    default boolean pulseOnPickup(int userId) { return false; }

    boolean keyguardVisible();

    default boolean putDownEnabled(int userId) { return true; }

    /** Run onClear once if uncovered, either immediately or after a sensor sample. */
    void checkPocket(Runnable onClear);

    /** End a pending sample without running its onClear callback. */
    default void cancelPocketCheck() {}

    void setTouchMode(int mode, int value);
}
