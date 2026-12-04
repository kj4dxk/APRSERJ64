package org.aprserj64

import kotlin.test.*

class MapEngineAvailabilityTest {
    @Test fun missingLoaderSelectsFallback() {
        assertNotNull(mapEngineFailure { throw UnsatisfiedLinkError("Vulkan loader missing") })
    }
    @Test fun poisonedClassSelectsFallback() {
        assertNotNull(mapEngineFailure { throw NoClassDefFoundError("Could not initialize class org.lwjgl.vulkan.VK") })
    }
    @Test fun reflectedInitializationFailureSelectsFallback() {
        assertNotNull(mapEngineFailure { throw java.lang.reflect.InvocationTargetException(ExceptionInInitializerError("driver")) })
    }
    @Test fun healthyEngineKeepsFullMap() { assertNull(mapEngineFailure {}) }
    @Test fun fatalVmErrorIsNotHidden() {
        assertFailsWith<OutOfMemoryError> { mapEngineFailure { throw OutOfMemoryError() } }
    }
}
