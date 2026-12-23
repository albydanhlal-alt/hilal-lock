package com.hilal.applocknative

internal class UnlockSession(
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    private var allowedPackage: String? = null
    private var hasReturnedToAllowedPackage = false
    private var pendingUntil = 0L

    fun allow(packageName: String, alreadyForeground: Boolean = false) {
        allowedPackage = packageName
        hasReturnedToAllowedPackage = alreadyForeground
        pendingUntil = if (alreadyForeground) Long.MAX_VALUE else nowMillis() + PENDING_GRANT_MS
    }

    fun isAllowed(packageName: String): Boolean = packageName == allowedPackage

    fun reset() {
        allowedPackage = null
        hasReturnedToAllowedPackage = false
        pendingUntil = 0L
    }

    fun onForegroundChanged(packageName: String) {
        if (packageName == allowedPackage) {
            hasReturnedToAllowedPackage = true
            pendingUntil = Long.MAX_VALUE
        } else if (hasReturnedToAllowedPackage || nowMillis() >= pendingUntil) {
            allowedPackage = null
            hasReturnedToAllowedPackage = false
            pendingUntil = 0L
        }
    }

    private companion object {
        const val PENDING_GRANT_MS = 15_000L
    }
}
