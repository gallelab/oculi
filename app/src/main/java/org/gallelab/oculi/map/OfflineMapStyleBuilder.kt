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

        val bg = if (nightMode) "#080303" else "#DCE6DF"
        val earth = if (nightMode) "#110404" else "#EAE7DD"
        val water = if (nightMode) "#1C0808" else "#5CA4D6"
        val landuse = if (nightMode) "#140606" else "#C2DCB8"
        val road = if (nightMode) "#5E1616" else "#FFFFFF"
        val roadCasing = if (nightMode) "#2B0909" else "#4B594F"
        val building = if (nightMode) "#220A0A" else "#B8C1B6"
        val labelColor = if (nightMode) "#F06B6B" else "#142018"
        val labelHalo = if (nightMode) "#080303" else "#FFFFFF"
        val pinColor = if (nightMode) "#FF3B30" else "#0F7A49"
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
              "paint": { "fill-color": "$building", "fill-opacity": 0.78 }
            },
            {
              "id": "roads-casing",
              "type": "line",
              "source": "protomaps",
              "source-layer": "roads",
              "paint": {
                "line-color": "$roadCasing",
                "line-width": ["interpolate", ["linear"], ["zoom"], 8, 1.5, 15, 6.2]
              }
            },
            {
              "id": "roads",
              "type": "line",
              "source": "protomaps",
              "source-layer": "roads",
              "paint": {
                "line-color": "$road",
                "line-width": ["interpolate", ["linear"], ["zoom"], 8, 0.8, 15, 4.0]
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
                "text-size": ["interpolate", ["linear"], ["zoom"], 9, 11, 14, 16],
                "text-allow-overlap": false
              },
              "paint": {
                "text-color": "$labelColor",
                "text-halo-color": "$labelHalo",
                "text-halo-width": 2.0
              }
            },
            {
              "id": "$SIGHTINGS_LAYER_ID",
              "type": "circle",
              "source": "$SIGHTINGS_SOURCE_ID",
              "paint": {
                "circle-radius": 10.0,
                "circle-color": "$pinColor",
                "circle-stroke-color": "$pinStroke",
                "circle-stroke-width": 2.5
              }
            }
          ]
        }
        """.trimIndent()
    }

    fun buildSightingsGeoJson(sightings: List<SightingEntity>): String {
        val features = sightings.mapIndexed { idx, s ->
            val lat = s.latitude ?: (3.4516 + (idx % 5) * 0.0012)
            val lon = s.longitude ?: (-76.5320 + (idx % 5) * 0.0012)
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
