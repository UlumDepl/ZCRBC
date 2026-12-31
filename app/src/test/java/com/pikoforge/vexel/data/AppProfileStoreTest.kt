package com.pikoforge.vexel.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AppProfileStoreTest {

    @Test
    fun saveLoadAndRemoveProfileRoundTrip() {
        val tempFile = File.createTempFile("vexel_profiles_test_", ".json")
        tempFile.delete()
        try {
            val store = AppProfileStore(tempFile)
            assertTrue(store.loadProfiles().isEmpty())

            val profile = AppProfile(
                packageName = "com.game.example",
                overrideStatus = OverrideStatus.USER_ADDED,
                preset = "performance",
                autoTweak = true,
                autoMonitor = true,
                lastUpdatedMillis = 1234567890L
            )
            store.saveProfile(profile)

            val loaded = store.loadProfiles()["com.game.example"]
            assertEquals(OverrideStatus.USER_ADDED, loaded?.overrideStatus)
            assertEquals("performance", loaded?.preset)
            assertTrue(loaded?.autoTweak == true)

            store.removeProfile("com.game.example")
            assertTrue(store.loadProfiles().isEmpty())
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun overrideStatusValuesDistinct() {
        val excluded = OverrideStatus.USER_EXCLUDED
        val added = OverrideStatus.USER_ADDED
        val auto = OverrideStatus.AUTO_DETECTED
        assertFalse(excluded == added)
        assertFalse(added == auto)
        assertFalse(auto == excluded)
    }

    @Test
    fun appProfileDefaultValues() {
        val profile = AppProfile(packageName = "com.game.example")
        assertEquals(OverrideStatus.AUTO_DETECTED, profile.overrideStatus)
        assertEquals("balanced", profile.preset)
        assertFalse(profile.autoTweak)
        assertFalse(profile.autoMonitor)
    }
}
