package org.gallelab.oculi.data

import android.content.res.AssetManager

enum class FichaStatus {
    VERIFIED,
    DRAFT,
    MISSING,
}

data class FichaSection(
    val heading: String,
    val body: String,
)

data class SpeciesFicha(
    val slug: String,
    val status: FichaStatus,
    val rawStatus: String,
    val sources: List<String>,
    val reviewedBy: String,
    val sections: List<FichaSection>,
) {
    val isGated: Boolean
        get() = status != FichaStatus.VERIFIED
}

object FichaParser {
    private val HTML_COMMENT_REGEX = Regex("<!--.*?-->", setOf(RegexOption.DOT_MATCHES_ALL))

    fun parse(slug: String, markdown: String): SpeciesFicha {
        val trimmed = markdown.trimStart()
        var frontmatterLines: List<String> = emptyList()
        var bodyText = trimmed

        if (trimmed.startsWith("---")) {
            val endIndex = trimmed.indexOf("\n---", startIndex = 3)
            if (endIndex != -1) {
                frontmatterLines = trimmed.substring(3, endIndex).lines()
                bodyText = trimmed.substring(endIndex + 4)
            }
        }

        var parsedSlug = slug
        var rawStatus = "borrador"
        var reviewedBy = ""
        val sources = mutableListOf<String>()
        var inSourcesList = false

        for (rawLine in frontmatterLines) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (inSourcesList && line.startsWith("- ")) {
                sources.add(line.removePrefix("- ").trim().trim('"', '\''))
                continue
            } else {
                inSourcesList = false
            }

            val colonIdx = line.indexOf(':')
            if (colonIdx <= 0) continue
            val key = line.substring(0, colonIdx).trim().lowercase()
            val value = line.substring(colonIdx + 1).trim()

            when (key) {
                "slug" -> if (value.isNotBlank()) parsedSlug = value.trim('"', '\'')
                "status" -> rawStatus = value.trim('"', '\'').lowercase()
                "reviewed_by" -> reviewedBy = value.trim('"', '\'')
                "sources" -> {
                    if (value.isEmpty()) {
                        inSourcesList = true
                    } else if (value.startsWith("[") && value.endsWith("]")) {
                        val inner = value.substring(1, value.length - 1).trim()
                        if (inner.isNotEmpty()) {
                            inner.split(',').map { it.trim().trim('"', '\'') }
                                .filter { it.isNotEmpty() }
                                .forEach { sources.add(it) }
                        }
                    } else {
                        sources.add(value.trim('"', '\''))
                    }
                }
            }
        }

        val status = when (rawStatus) {
            "verificada", "verified", "revision", "revisada" -> FichaStatus.VERIFIED
            else -> FichaStatus.DRAFT
        }

        val cleanedBody = HTML_COMMENT_REGEX.replace(bodyText, "")
        val sections = mutableListOf<FichaSection>()
        var currentHeading: String? = null
        val currentLines = mutableListOf<String>()

        fun flushSection() {
            val heading = currentHeading ?: return
            val content = currentLines.joinToString("\n").trim()
            sections.add(FichaSection(heading = heading, body = content))
            currentLines.clear()
        }

        for (line in cleanedBody.lines()) {
            if (line.startsWith("## ")) {
                flushSection()
                currentHeading = line.removePrefix("## ").trim()
            } else if (currentHeading != null) {
                currentLines.add(line)
            }
        }
        flushSection()

        return SpeciesFicha(
            slug = parsedSlug,
            status = status,
            rawStatus = rawStatus,
            sources = sources,
            reviewedBy = reviewedBy,
            sections = sections,
        )
    }

    fun missing(slug: String): SpeciesFicha = SpeciesFicha(
        slug = slug,
        status = FichaStatus.MISSING,
        rawStatus = "missing",
        sources = emptyList(),
        reviewedBy = "",
        sections = emptyList(),
    )
}

class FichaRepository(private val assets: AssetManager) {
    fun loadFicha(slug: String): SpeciesFicha {
        val assetPath = "species/$slug.md"
        val content = runCatching {
            assets.open(assetPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrNull() ?: return FichaParser.missing(slug)
        return FichaParser.parse(slug, content)
    }
}
