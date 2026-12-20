package com.codefathers.knot.ui.settings

/**
 * Settings rules with no Android in them, so they can be tested.
 * A switch must never say ON while Android blocks the thing it needs.
 */
object SettingsLogic {
    enum class Untie {
        /** Switched off. */
        Off,
        /** On, and Knot can read credit SMS. */
        BySms,
        /** On, SMS blocked, but Knot sees bank and messages notifications, which is enough. */
        ByNotifications,
        /** Switched on, but Android lets Knot see neither SMS nor notifications: it can't work. */
        Blocked,
    }

    fun untie(featureOn: Boolean, smsGranted: Boolean, listenerOn: Boolean): Untie = when {
        !featureOn -> Untie.Off
        smsGranted -> Untie.BySms
        listenerOn -> Untie.ByNotifications
        else -> Untie.Blocked
    }

    /** What the switch shows: on only when untie can really happen. */
    fun untieChecked(state: Untie): Boolean = state == Untie.BySms || state == Untie.ByNotifications

    /** Switching untie on: true when it can be turned on right away, false when Android must ask first. */
    fun untieReadyNow(smsGranted: Boolean, listenerOn: Boolean): Boolean = smsGranted || listenerOn

    /** Spotting promises needs notification access; the switch shows on only when it has it. */
    fun spotterChecked(featureOn: Boolean, listenerOn: Boolean): Boolean = featureOn && listenerOn
}
