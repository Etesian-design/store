package com.bompotis.etesian.store

import com.bompotis.etesian.store.install.InstallRules
import com.bompotis.etesian.store.install.InstallRules.Action
import com.bompotis.etesian.store.install.InstallRules.Confirm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallRulesTest {
    @Test fun notInstalledIsInstall() =
        assertEquals(Action.INSTALL, InstallRules.action(null, 5, signerMatches = false, launchable = false))

    @Test fun newerVersionWithTheSameKeyIsAnUpdate() =
        assertEquals(Action.UPDATE, InstallRules.action(4, 5, signerMatches = true, launchable = true))

    @Test fun newerVersionWithAnotherKeyIsNoUpdate() {
        // Android would refuse it: the button must not offer what cannot work
        assertEquals(Action.OPEN, InstallRules.action(4, 5, signerMatches = false, launchable = true))
        assertEquals(Action.INSTALLED, InstallRules.action(4, 5, signerMatches = false, launchable = false))
    }

    @Test fun sameOrOlderVersionIsNoUpdate() {
        assertEquals(Action.OPEN, InstallRules.action(5, 5, signerMatches = true, launchable = true))
        assertEquals(Action.OPEN, InstallRules.action(6, 5, signerMatches = true, launchable = true))
        assertEquals(Action.INSTALLED, InstallRules.action(5, 5, signerMatches = true, launchable = false))
    }

    @Test fun versionCodesAboveIntAreCompared() =
        assertEquals(Action.UPDATE, InstallRules.action(3_000_000_000, 3_000_000_001, signerMatches = true, launchable = true))

    @Test fun confirmationOpensOnlyWhileOnScreenOffEtesian() {
        assertEquals(Confirm.DIALOG, InstallRules.confirmBy(onScreen = true, mayStartFromBackground = false))
        assertEquals(Confirm.NOTIFICATION, InstallRules.confirmBy(onScreen = false, mayStartFromBackground = false))
    }

    @Test fun etesianStoreOpensTheConfirmationFromAnywhere() =
        assertEquals(Confirm.DIALOG, InstallRules.confirmBy(onScreen = false, mayStartFromBackground = true))

    @Test fun updateOwnershipOnlyAsAnOrdinaryAppOnAndroid14() {
        assertTrue(InstallRules.requestsUpdateOwnership(34, privileged = false))
        assertFalse(InstallRules.requestsUpdateOwnership(33, privileged = false))
        assertFalse(InstallRules.requestsUpdateOwnership(36, privileged = true))
    }
}
