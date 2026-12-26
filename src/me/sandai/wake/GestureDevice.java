// Copyright (C) 2026 YorokobiMaster
// SPDX-License-Identifier: Apache-2.0

package me.sandai.wake;

/** Device capabilities. Calls and asynchronous completions run on the gesture handler. */
public interface GestureDevice {
    boolean pickupEnabled(int userId);

    default boolean pulseOnPickup(int userId) { return false; }

    /** Only devices with a put-down signal and a locked keyguard may opt in. */
    default boolean canPutDown(int userId) { return false; }

    /** Run onClear once if uncovered, either immediately or after a sensor sample. */
    void checkPocket(Runnable onClear);

    /** End a pending sample without running its onClear callback. */
    default void cancelPocketCheck() {}

    /** The device owns replay on reconnect. Return false if a connected device rejected it. */
    boolean setDoubleTap(boolean enabled);

    default void syncOtherTouchModes(String reason) {}
}
