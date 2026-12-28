package org.aeronavis.regions

import org.aeronavis.storage.transfer.RegionTransfer
import java.security.MessageDigest

/** Exact fixture allowlist for the synthetic pilot. No signing secret in the client. */
object PilotCatalog {
    val offers = (1L..2L).map { Offer("in-del-pragati-v1", "pilot-$it", it, 4783, 1823) }
    private val signatures = mapOf(
        "04eb19e5d985c8a72f1087720ebe31b1909b72998d7b573e584d0bf821f2ae5c" to
            "bbeeec72a48f65bbc69159aa928662fd2bd5d69a63883b4a8787da2940aa73a3",
        "88ac095d5f99dea464b2b5534b903d71a82f5f38db4ba4d38cbc1a18e3cb090c" to
            "0b62efbbac974233bc39023152a97dc6c5ac84ed4a439ee4ba809e24a3df9d8a"
    )
    val verifier = RegionTransfer.SignatureVerifier { key, raw, signature ->
        val hash = MessageDigest.getInstance("SHA-256").digest(raw).joinToString("") { "%02x".format(it) }
        key == "local-demo" && signatures[hash] == signature
    }
}
