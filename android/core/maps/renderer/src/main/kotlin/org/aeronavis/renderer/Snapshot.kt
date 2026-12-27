package org.aeronavis.renderer

import java.io.IOException
import java.security.MessageDigest

internal const val ROOT = "pilot-v1"
internal const val HINDI = "fonts/Pilot/2304-2559.pbf"
private const val PIN = "c4f6baf6d47ca2e8593e28f149e0cba353946089c1d180d97749cc313e251150"

private fun ByteArray.digest() = MessageDigest.getInstance("SHA-256")
    .digest(this).joinToString("") { "%02x".format(it) }

// Only the pinned inventory can select paths. The APK is immutable during a session.
internal fun verifySnapshot(read: (String) -> ByteArray): String? {
    var path = "inventory.sha256"
    try {
        val inventory = read(path)
        if (inventory.digest() != PIN) return path
        for (row in inventory.decodeToString().lines().filter(String::isNotBlank)) {
            path = row.substringAfter("  ")
            if (read(path).digest() != row.substringBefore("  ")) return path
        }
    } catch (_: IOException) {
        return path
    }
    return null
}
