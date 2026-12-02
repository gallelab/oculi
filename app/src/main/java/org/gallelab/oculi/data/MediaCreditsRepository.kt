package org.gallelab.oculi.data

import android.content.res.AssetManager

data class MediaCredit(
    val slug: String,
    val source: String,
    val license: String,
    val author: String,
    val url: String,
    val localAsset: String,
)

object MediaCreditsRepository {
    @Volatile
    private var cached: Map<String, MediaCredit>? = null

    fun getCredit(assets: AssetManager, slug: String): MediaCredit? {
        val map = cached ?: synchronized(this) {
            cached ?: loadAll(assets).also { cached = it }
        }
        return map[slug]
    }

    private fun loadAll(assets: AssetManager): Map<String, MediaCredit> = runCatching {
        val out = LinkedHashMap<String, MediaCredit>()
        assets.open("media_credits.csv").bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.drop(1).forEach { line ->
                val parts = parseCsvLine(line)
                if (parts.size >= 8) {
                    val slug = parts[0].trim()
                    val source = parts[3].trim()
                    val license = parts[4].trim()
                    if (slug.isNotEmpty() && source != "none" && license != "none") {
                        out[slug] = MediaCredit(
                            slug = slug,
                            source = source,
                            license = license,
                            author = parts[5].trim(),
                            url = parts[6].trim(),
                            localAsset = parts[7].trim(),
                        )
                    }
                }
            }
        }
        out
    }.getOrDefault(emptyMap())

    private fun parseCsvLine(line: String): List<String> {
        val result = ArrayList<String>(8)
        val sb = StringBuilder()
        var inQuotes = false
        for (ch in line) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                ch == ',' && !inQuotes -> {
                    result.add(sb.toString())
                    sb.setLength(0)
                }
                else -> sb.append(ch)
            }
        }
        result.add(sb.toString())
        return result
    }
}
