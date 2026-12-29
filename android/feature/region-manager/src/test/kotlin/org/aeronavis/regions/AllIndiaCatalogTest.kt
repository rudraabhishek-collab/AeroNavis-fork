package org.aeronavis.regions

import com.aeronavis.core.maps.router.RouteRequest
import com.aeronavis.core.maps.router.RouteStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.security.MessageDigest

class AllIndiaCatalogTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun catalogIncludesMajorIndianCitiesAndExternalUrls() {
        val catalog = AllIndiaCatalog.load()
        val names = catalog.map { it.name }.toSet()
        for (expected in listOf("Pune", "Mumbai", "Delhi NCR", "Bengaluru", "Hyderabad", "Chennai", "Kolkata")) {
            assertTrue("Missing $expected in catalog", expected in names)
        }
        for (entry in catalog) {
            assertTrue("Invalid bbox for ${entry.regionId}", entry.bbox.isValid())
            assertTrue("Download URL must be HTTPS for ${entry.regionId}", entry.downloadUrl.startsWith("https://"))
            assertEquals("SHA-256 hex length for ${entry.regionId}", 64, entry.sha256.length)
        }
        assertEquals("in-mh-pune-v1", AllIndiaCatalog.search("pune", catalog).first().regionId)
    }

    @Test
    fun onDemandDownloadVerifiesSha256AndStarterFixtureRoutesOffline() {
        val filesDir = tempFolder.newFolder("files").toPath()
        val pune = requireNotNull(AllIndiaCatalog.findById("in-mh-pune-v1"))

        val payload = "synthetic-pune-pack-bytes".toByteArray(Charsets.UTF_8)
        val sha = MessageDigest.getInstance("SHA-256").digest(payload).joinToString("") { "%02x".format(it) }

        val downloaded = IndiaPackService.downloadPackToFilesDir(
            entry = pune,
            filesDir = filesDir,
            expectedSha256 = sha,
            streamOpener = { ByteArrayInputStream(payload) }
        )
        assertTrue(downloaded.toFile().exists())

        val loaded = IndiaPackService.installStarterSmokeFixture(pune, filesDir)
        assertTrue(loaded.isStarterFixture)
        assertEquals("in-mh-pune-v1", loaded.viewport.regionId)
        assertFalse(loaded.viewport.centerLat.isNaN())

        val route = loaded.router.submitRequest(
            RouteRequest("trip-pune", 1L, loaded.viewport.installedVersion, "start", "end")
        )
        assertEquals(RouteStatus.SUCCESS, route.status)
        assertEquals(1000.0, route.totalDistanceM, 0.01)
    }
}
