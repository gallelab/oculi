package org.gallelab.oculi.ml

enum class ExecutionProviderMode {
    CPU,
    XNNPACK,
    NNAPI;

    companion object {
        fun fromName(raw: String?): ExecutionProviderMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: XNNPACK
    }
}
