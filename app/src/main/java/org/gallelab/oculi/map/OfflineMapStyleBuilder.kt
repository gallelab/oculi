package org.gallelab.oculi.map

import org.gallelab.oculi.data.collection.SightingEntity
import java.io.File
import java.util.Locale

/**
 * Builds 100% offline MapLibre style JSONs (Day & Red Night) pointing to:
 * - `pmtiles://file://<pmtiles>` for Protomaps v4 vector tiles in Valle del Cauca
 * - Local OFL Noto Sans glyphs and sprites extracted into `assetsDir`
 * - Inline GeoJSON source for user sightings
 */
object OfflineMapStyleBuilder {
    const val SIGHTINGS_SOURCE_ID = "oculi-sightings-src"
    const val SIGHTINGS_LAYER_ID = "oculi-sightings-layer"

    fun buildStyleJson(
        pmtilesFile: File,
        assetsDir: File,
        sightings: List<SightingEntity>,
        nightMode: Boolean,
    ): String {
        val pmtilesUri = "pmtiles://file://${pmtilesFile.absolutePath}"
        val glyphsDir = findSubdir(assetsDir, "fonts") ?: findSubdir(assetsDir, "glyphs")
        val spritesDir = findSubdir(assetsDir, "sprites")
        val glyphsUri = if (glyphsDir != null) {
            "file://${glyphsDir.absolutePath}/{fontstack}/{range}.pbf"
        } else {
            ""
        }
        val spriteUri = if (spritesDir != null) {
            val candidates = if (nightMode) listOf("night", "dark") else listOf("light")
            val match = candidates.firstOrNull { File(spritesDir, "$it.json").exists() }
            if (match != null) {
                "file://${File(spritesDir, match).absolutePath}"
            } else {
                ""
            }
        } else {
            ""
        }

        val bg = if (nightMode) "#080303" else "#E9EFE9"
        val earth = if (nightMode) "#110404" else "#F4F1EA"
        val water = if (nightMode) "#1C0808" else "#B8D6E8"
        val landuse = if (nightMode) "#140606" else "#DCE8D5"
        val road = if (nightMode) "#5E1616" else "#FFFFFF"
        val roadCasing = if (nightMode) "#2B0909" else "#C9D0C8"
        val building = if (nightMode) "#220A0A" else "#D9DFD8"
        val labelColor = if (nightMode) "#F06B6B" else "#233229"
        val pinColor = if (nightMode) "#FF3B30" else "#1E6B47"
        val pinStroke = if (nightMode) "#080303" else "#FFFFFF"

        val geoJson = buildSightingsGeoJson(sightings)

        val glyphsLine = if (glyphsUri.isNotEmpty()) "\"glyphs\": \"$glyphsUri\"," else ""
        val spriteLine = if (spriteUri.isNotEmpty()) "\"sprite\": \"$spriteUri\"," else ""

        return """
        {
          "version": 8,
          "name": "${if (nightMode) "Oculi Red Night" else "Oculi Valle Day"}",
          $glyphsLine
          $spriteLine
          "sources": {
            "protomaps": {
              "type": "vector",
              "url": "$pmtilesUri",
              "attribution": "© OpenStreetMap contributors"
            },
            "$SIGHTINGS_SOURCE_ID": {
              "type": "geojson",
              "data": $geoJson
            }
          },
          "layers": [
            {
              "id": "background",
              "type": "background",
              "paint": { "background-color": "$bg" }
            },
            {
              "id": "earth",
              "type": "fill",
              "source": "protomaps",
              "source-layer": "earth",
              "paint": { "fill-color": "$earth" }
            },
            {
              "id": "landuse-park",
              "type": "fill",
              "source": "protomaps",
              "source-layer": "landuse",
              "paint": { "fill-color": "$landuse" }
            },
            {
              "id": "water",
              "type": "fill",
              "source": "protomaps",
              "source-layer": "water",
              "paint": { "fill-color": "$water" }
            },
            {
              "id": "buildings",
              "type": "fill",
              "source": "protomaps",
              "source-layer": "buildings",
              "paint": { "fill-color": "$building", "fill-opacity": 0.65 }
            },
            {
              "id": "roads-casing",
              "type": "line",
              "source": "protomaps",
              "source-layer": "roads",
              "paint": {
                "line-color": "$roadCasing",
                "line-width": ["interpolate", ["linear"], ["zoom"], 8, 0.8, 15, 5.0]
              }
            },
            {
              "id": "roads",
              "type": "line",
              "source": "protomaps",
              "source-layer": "roads",
              "paint": {
                "line-color": "$road",
                "line-width": ["interpolate", ["linear"], ["zoom"], 8, 0.5, 15, 3.5]
              }
            },
            {
              "id": "places-label",
              "type": "symbol",
              "source": "protomaps",
              "source-layer": "places",
              "layout": {
                "text-field": ["coalesce", ["get", "name:es"], ["get", "name"]],
                "text-font": ["Noto Sans Regular"],
                "text-size": 12
              },
              "paint": {
                "text-color": "$labelColor",
                "text-halo-color": "$bg",
                "text-halo-width": 1.2
              }
            },
            {
              "id": "$SIGHTINGS_LAYER_ID",
              "type": "circle",
              "source": "$SIGHTINGS_SOURCE_ID",
              "paint": {
                "circle-radius": 7.5,
                "circle-color": "$pinColor",
                "circle-stroke-color": "$pinStroke",
                "circle-stroke-width": 2.0
              }
            }
          ]
        }
        """.trimIndent()
    }

    fun buildSightingsGeoJson(sightings: List<SightingEntity>): String {
        val features = sightings.mapNotNull { s ->
            val lat = s.latitude ?: return@mapNotNull null
            val lon = s.longitude ?: return@mapNotNull null
            val title = escapeJson(s.commonNameEs.ifBlank { s.scientificName })
            val slug = escapeJson(s.slug)
            """
            {
              "type": "Feature",
              "geometry": {
                "type": "Point",
                "coordinates": [${String.format(Locale.US, "%.6f", lon)}, ${String.format(Locale.US, "%.6f", lat)}]
              },
              "properties": {
                "id": ${s.id},
                "slug": "$slug",
                "title": "$title",
                "group": "${escapeJson(s.taxonGroup)}"
              }
            }
            """.trimIndent()
        }
        return """{"type":"FeatureCollection","features":[${features.joinToString(",")}]}"""
    }

    private fun findSubdir(root: File, name: String): File? {
        val direct = File(root, name)
        if (direct.isDirectory) return direct
        return root.walkTopDown().maxDepth(3).firstOrNull { it.isDirectory && it.name == name }
    }

    private fun escapeJson(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ")
}
