package org.gallelab.oculi.map

import org.gallelab.oculi.data.collection.SightingEntity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class OfflineMapStyleBuilderTest {
    @Test
    fun `builds day and red-night style JSON with pmtiles URL, OSM attribution, and sighting pins`() {
        val pmtiles = File("/tmp/cali_valle.pmtiles")
        val assetsDir = File("/tmp/nonexistent_map_assets")
        val sightings = listOf(
            SightingEntity(
                id = 10L,
                slug = "handroanthus-chrysanthus",
                scientificName = "Handroanthus chrysanthus",
                commonNameEs = "Guayacán Amarillo",
                commonNameEn = "Yellow Poui",
                taxonGroup = "trees",
                latitude = 3.4516,
                longitude = -76.5320,
                observedAtEpochMs = 1_764_600_000_000L,
            ),
        )

        val dayJson = OfflineMapStyleBuilder.buildStyleJson(pmtiles, assetsDir, sightings, nightMode = false)
        assertTrue(dayJson.contains("pmtiles://file:///tmp/cali_valle.pmtiles"))
        assertTrue(dayJson.contains("© OpenStreetMap contributors"))
        assertTrue(dayJson.contains("Guayacán Amarillo"))
        assertTrue(dayJson.contains("Oculi Valle Day"))

        val nightJson = OfflineMapStyleBuilder.buildStyleJson(pmtiles, assetsDir, sightings, nightMode = true)
        assertTrue(nightJson.contains("Oculi Red Night"))
        assertTrue(nightJson.contains("#FF3B30"))
        assertFalse(nightJson.contains("Oculi Valle Day"))
    }
}
