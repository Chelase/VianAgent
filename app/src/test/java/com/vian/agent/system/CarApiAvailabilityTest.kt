package com.vian.agent.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarApiAvailabilityTest {
    @Test
    fun missingLibraryAndMissingDependenciesDoNotLoadCarReaders() {
        assertEquals(CarApiAvailability(), detectCarApis(false) { error("不应加载 $it") })
        assertEquals(CarApiAvailability(), detectCarApis(true) { throw ClassNotFoundException(it) })
        assertEquals(CarApiAvailability(), detectCarApis(true) { throw NoClassDefFoundError(it) })
        assertEquals(CarApiAvailability(), detectCarApis(true) { throw SecurityException(it) })
    }

    @Test
    fun legacyCarUsesAsyncConnectionAndKeepsItsAvailableServices() {
        val api = detectCarApis(true) {
            if (it == "android.car.Car\$CarServiceLifecycleListener") throw ClassNotFoundException(it)
        }
        assertTrue(api.properties)
        assertTrue(api.restrictions)
        assertFalse(api.lifecycle)
    }

    @Test
    fun missingUxAndPropertyServicesAreIndependent() {
        val noUx = detectCarApis(true) {
            if (it.endsWith("CarUxRestrictionsManager")) throw NoClassDefFoundError(it)
        }
        assertTrue(noUx.lifecycle)
        assertTrue(noUx.properties)
        assertFalse(noUx.restrictions)
        val noProperties = detectCarApis(true) {
            if (it.endsWith("CarPropertyConfig")) throw ClassNotFoundException(it)
        }
        assertTrue(noProperties.restrictions)
        assertFalse(noProperties.properties)
    }
}
