package com.bompotis.etesian.store.install

/**
 * What the Store decides itself about an install, kept free of Android so it is tested as it is (InstallRulesTest).
 * Whether Android installs without asking is Android's own decision: silently for a Store that holds INSTALL_PACKAGES
 * (Etesian, where it is a privileged system app), and on other phones only for an update of an app this Store
 * installed. In every other case it answers "the user must confirm", and [confirmBy] says how the Store then asks.
 */
object InstallRules {
    enum class Action { INSTALL, UPDATE, OPEN, INSTALLED }

    /** How the system's confirmation reaches the user. */
    enum class Confirm { DIALOG, NOTIFICATION }

    /**
     * The button of an app: [installed] is the version code on the phone (null: not installed), [suggested] the
     * catalogue's. A newer version signed with another key is no update: Android would refuse it.
     */
    fun action(installed: Long?, suggested: Long, signerMatches: Boolean, launchable: Boolean): Action = when {
        installed == null -> Action.INSTALL
        suggested > installed && signerMatches -> Action.UPDATE
        launchable -> Action.OPEN
        else -> Action.INSTALLED
    }

    /**
     * Android lets an app open the confirmation only while it is on screen, unless it may start activities from the
     * background (Etesian's Store). Otherwise the question waits in a notification, never lost.
     */
    fun confirmBy(onScreen: Boolean, mayStartFromBackground: Boolean): Confirm =
        if (onScreen || mayStartFromBackground) Confirm.DIALOG else Confirm.NOTIFICATION

    /**
     * Asking to own an app's updates (Android 14) makes other stores ask the user before they replace it. Only where
     * the Store is an ordinary app: Etesian's own privileged Store behaves as it always did.
     */
    fun requestsUpdateOwnership(sdk: Int, privileged: Boolean): Boolean = sdk >= 34 && !privileged
}
