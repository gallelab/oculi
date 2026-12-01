package org.gallelab.oculi.download

enum class ModelTier(val id: String, val displayName: String) {
    BASIC("basic", "BASIC"),
    PRO("pro", "PRO");

    companion object {
        fun fromId(raw: String): ModelTier =
            entries.firstOrNull { it.id.equals(raw.trim(), ignoreCase = true) } ?: BASIC
    }
}
