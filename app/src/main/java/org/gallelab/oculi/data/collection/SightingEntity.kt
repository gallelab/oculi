package org.gallelab.oculi.data.collection

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Local offline sighting record stored in Room for the user's collection gallery,
 * offline map pins, and eBird / Darwin Core CSV exports.
 */
@Entity(
    tableName = "sightings",
    indices = [
        Index(value = ["slug"]),
        Index(value = ["taxonGroup"]),
        Index(value = ["observedAtEpochMs"]),
    ],
)
data class SightingEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val slug: String,
    val scientificName: String,
    val commonNameEs: String,
    val commonNameEn: String,
    val taxonGroup: String,
    val count: Int = 1,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationName: String = "",
    val observedAtEpochMs: Long,
    /** Pipe-separated local media paths inside app storage. */
    val mediaPaths: String = "",
    /** Identification modality: "photo", "audio", or "manual". */
    val modality: String = "photo",
    val confidence: Float = 0f,
    val tierUsed: String = "basic",
    val notes: String = "",
    val isPersonalLearned: Boolean = false,
) {
    fun mediaPathList(): List<String> =
        mediaPaths.split('|').map { it.trim() }.filter { it.isNotEmpty() }
}
