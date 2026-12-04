// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

/** Probe once, before a native presentation host, state or snapshotter can start. */
internal object MapEngineAvailability {
    val failure: String? by lazy { mapEngineFailure {
        Class.forName("org.lwjgl.vulkan.VK").getMethod("getInstanceVersionSupported").invoke(null)
    }.also { if (it != null) System.err.println("MAP Vulkan unavailable; using raster map: $it") } }
    val available: Boolean get() = failure == null
}

internal fun mapEngineFailure(initialize: () -> Unit): String? = try {
    initialize()
    null
} catch (e: ReflectiveOperationException) {
    val cause = (e as? java.lang.reflect.InvocationTargetException)?.targetException ?: e
    if (cause is VirtualMachineError || cause is ThreadDeath) throw cause
    cause.message ?: cause.javaClass.simpleName
} catch (e: LinkageError) {
    e.message ?: e.javaClass.simpleName
} catch (e: RuntimeException) {
    e.message ?: e.javaClass.simpleName
}
