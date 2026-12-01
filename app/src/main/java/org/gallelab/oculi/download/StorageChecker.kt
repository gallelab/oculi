package org.gallelab.oculi.download

import android.os.StatFs
import java.io.File

object StorageChecker {
    const val SAFETY_MARGIN_BYTES: Long = 64L * 1024L * 1024L // 64 MB headroom

    fun availableBytes(dir: File): Long {
        dir.mkdirs()
        return runCatching { StatFs(dir.absolutePath).availableBytes }.getOrDefault(0L)
    }

    fun hasEnoughSpace(dir: File, requiredBytes: Long, marginBytes: Long = SAFETY_MARGIN_BYTES): Boolean {
        val avail = availableBytes(dir)
        return avail >= requiredBytes + marginBytes
    }
}
