package org.aeronavis.renderer

import java.io.File
import java.io.FileNotFoundException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SnapshotTest {
    private fun read(path: String) = File("src/main/assets/$ROOT", path).readBytes()

    @Test fun intactSnapshot() = assertNull(verifySnapshot(::read))

    @Test fun missingHindiRangeFailsBeforeRendering() {
        assertEquals(HINDI, verifySnapshot {
            if (it == HINDI) throw FileNotFoundException(it)
            read(it)
        })
    }

    @Test fun everyMissingOrCorruptResourceIsNamed() {
        val paths = read("inventory.sha256").decodeToString().trim().lines().map { it.substringAfter("  ") }
        assertEquals(14, paths.distinct().size)
        for (path in paths + "inventory.sha256") {
            assertEquals(path, verifySnapshot { if (it == path) byteArrayOf() else read(it) })
            assertEquals(path, verifySnapshot {
                if (it == path) throw FileNotFoundException(it)
                read(it)
            })
        }
    }
}
