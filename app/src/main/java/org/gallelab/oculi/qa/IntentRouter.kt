package org.gallelab.oculi.qa

import org.gallelab.oculi.data.ChecklistEntry
import org.gallelab.oculi.data.FichaStatus
import org.gallelab.oculi.data.SpeciesFicha
import java.text.Normalizer

enum class QaIntent {
    SAFETY,
    IDENTIFICATION,
    SOUND,
    HABITAT_ELEVATION,
    BEHAVIOR_ECOLOGY,
    PHENOLOGY,
    GUIDE_NOTES,
    SUMMARY,
    UNKNOWN,
}

enum class QaLanguage {
    ES,
    EN,
}

data class IntentResponse(
    val intent: QaIntent,
    val language: QaLanguage,
    val matchedSlug: String?,
    val matchedTitle: String?,
    val answer: String,
    val isSafetyFallback: Boolean = false,
)

/**
 * Deterministic 100% offline ES/EN intent router with strict safety pre-filter:
 * - Safety queries return `## Seguridad` verbatim when present and non-draft,
 *   or the exact fallback string `"No tengo ese dato confirmado en mi guía offline."`.
 * - Non-safety queries map deterministically to the verified/reviewed sections of [SpeciesFicha].
 */
class IntentRouter(
    private val checklist: List<ChecklistEntry>,
    private val fichaLoader: (String) -> SpeciesFicha,
) {
    fun route(
        rawQuery: String,
        activeSlug: String? = null,
        preferredLanguage: QaLanguage? = null,
    ): IntentResponse {
        val norm = normalize(rawQuery)
        val lang = preferredLanguage ?: detectLanguage(norm)

        if (norm.isBlank()) {
            return IntentResponse(
                intent = QaIntent.UNKNOWN,
                language = lang,
                matchedSlug = activeSlug,
                matchedTitle = null,
                answer = UNCONFIRMED_FALLBACK,
                isSafetyFallback = true,
            )
        }

        val intent = classifyIntent(norm)
        val matchedEntry = findMentionedEntry(norm) ?: activeSlug?.let { slug ->
            checklist.firstOrNull { it.slug == slug }
        }

        if (matchedEntry == null) {
            return IntentResponse(
                intent = intent,
                language = lang,
                matchedSlug = null,
                matchedTitle = null,
                answer = UNCONFIRMED_FALLBACK,
                isSafetyFallback = intent == QaIntent.SAFETY,
            )
        }

        val ficha = fichaLoader(matchedEntry.slug)
        val title = matchedEntry.commonNameEs.ifBlank { matchedEntry.scientificName }

        // Strict safety pre-filter (PLAN.md Slice 2): verbatim ## Seguridad or exact fallback
        if (intent == QaIntent.SAFETY) {
            val safetyBody = findSectionBody(ficha, listOf("seguridad", "safety"))
            val isConfirmed = ficha.status != FichaStatus.MISSING &&
                !ficha.rawStatus.equals("borrador", ignoreCase = true) &&
                !safetyBody.isNullOrBlank() &&
                !safetyBody.contains("TODO", ignoreCase = true)

            return if (isConfirmed) {
                IntentResponse(
                    intent = QaIntent.SAFETY,
                    language = lang,
                    matchedSlug = matchedEntry.slug,
                    matchedTitle = title,
                    answer = safetyBody!!,
                    isSafetyFallback = false,
                )
            } else {
                IntentResponse(
                    intent = QaIntent.SAFETY,
                    language = lang,
                    matchedSlug = matchedEntry.slug,
                    matchedTitle = title,
                    answer = UNCONFIRMED_FALLBACK,
                    isSafetyFallback = true,
                )
            }
        }

        if (ficha.status == FichaStatus.MISSING || ficha.rawStatus.equals("borrador", ignoreCase = true)) {
            return IntentResponse(
                intent = intent,
                language = lang,
                matchedSlug = matchedEntry.slug,
                matchedTitle = title,
                answer = UNCONFIRMED_FALLBACK,
                isSafetyFallback = true,
            )
        }

        val sectionBody = when (intent) {
            QaIntent.IDENTIFICATION -> findSectionBody(ficha, listOf("identificacion", "identification"))
            QaIntent.SOUND -> findSectionBody(ficha, listOf("canto", "sonido", "sound"))
            QaIntent.HABITAT_ELEVATION -> findSectionBody(ficha, listOf("habitat", "distribucion"))
            QaIntent.BEHAVIOR_ECOLOGY -> findSectionBody(ficha, listOf("comportamiento", "ecologia", "behavior"))
            QaIntent.PHENOLOGY -> findSectionBody(ficha, listOf("floracion", "fructificacion", "phenology"))
            QaIntent.GUIDE_NOTES -> findSectionBody(ficha, listOf("notas del guia", "notas"))
            QaIntent.SUMMARY, QaIntent.UNKNOWN -> {
                val idSec = findSectionBody(ficha, listOf("identificacion"))
                val habSec = findSectionBody(ficha, listOf("habitat"))
                listOfNotNull(idSec, habSec).joinToString("\n\n").ifBlank { null }
            }
            QaIntent.SAFETY -> null
        }

        if (sectionBody.isNullOrBlank() || sectionBody.contains("TODO", ignoreCase = true)) {
            return IntentResponse(
                intent = intent,
                language = lang,
                matchedSlug = matchedEntry.slug,
                matchedTitle = title,
                answer = UNCONFIRMED_FALLBACK,
                isSafetyFallback = true,
            )
        }

        return IntentResponse(
            intent = intent,
            language = lang,
            matchedSlug = matchedEntry.slug,
            matchedTitle = title,
            answer = sectionBody,
            isSafetyFallback = false,
        )
    }

    internal fun classifyIntent(normQuery: String): QaIntent {
        if (SAFETY_KEYWORDS.any { containsWordOrStem(normQuery, it) }) return QaIntent.SAFETY
        if (PHENOLOGY_KEYWORDS.any { containsWordOrStem(normQuery, it) }) return QaIntent.PHENOLOGY
        if (SOUND_KEYWORDS.any { containsWordOrStem(normQuery, it) }) return QaIntent.SOUND
        if (HABITAT_KEYWORDS.any { containsWordOrStem(normQuery, it) }) return QaIntent.HABITAT_ELEVATION
        if (BEHAVIOR_KEYWORDS.any { containsWordOrStem(normQuery, it) }) return QaIntent.BEHAVIOR_ECOLOGY
        if (GUIDE_KEYWORDS.any { containsWordOrStem(normQuery, it) }) return QaIntent.GUIDE_NOTES
        if (ID_KEYWORDS.any { containsWordOrStem(normQuery, it) }) return QaIntent.IDENTIFICATION
        return QaIntent.SUMMARY
    }

    internal fun detectLanguage(normQuery: String): QaLanguage {
        val enHits = EN_STOPWORDS.count { containsWordOrStem(normQuery, it) }
        val esHits = ES_STOPWORDS.count { containsWordOrStem(normQuery, it) }
        return if (enHits > esHits) QaLanguage.EN else QaLanguage.ES
    }

    internal fun findMentionedEntry(normQuery: String): ChecklistEntry? {
        var best: ChecklistEntry? = null
        var bestScore = 0
        for (entry in checklist) {
            val candidates = listOf(
                normalize(entry.commonNameEs),
                normalize(entry.commonNameEn),
                normalize(entry.scientificName),
                normalize(entry.slug.replace('-', ' ')),
            ).filter { it.length >= 4 }

            for (cand in candidates) {
                if (normQuery.contains(cand) && cand.length > bestScore) {
                    best = entry
                    bestScore = cand.length
                }
            }
        }
        return best
    }

    private fun findSectionBody(ficha: SpeciesFicha, headingKeywords: List<String>): String? {
        return ficha.sections.firstOrNull { sec ->
            val h = normalize(sec.heading)
            headingKeywords.any { kw -> h.contains(kw) }
        }?.body?.trim()
    }

    private fun containsWordOrStem(text: String, keyword: String): Boolean =
        Regex("(^|\\b)${Regex.escape(keyword)}").containsMatchIn(text)

    companion object {
        const val UNCONFIRMED_FALLBACK = "No tengo ese dato confirmado en mi guía offline."

        private val SAFETY_KEYWORDS = listOf(
            "venen", "toxic", "peligr", "segur", "mord", "picad", "urtic", "tocar",
            "comer", "comestib", "alucin", "toxin", "poison", "venom", "danger",
            "safe", "safety", "bite", "sting", "edible", "touch", "harmful",
        )
        private val PHENOLOGY_KEYWORDS = listOf(
            "flor", "fruct", "fruto", "semilla", "mes", "epoca", "temporada",
            "bloom", "flower", "fruit", "seed", "season", "phenolog",
        )
        private val SOUND_KEYWORDS = listOf(
            "canto", "canta", "sonido", "suena", "voz", "llamado", "trino", "croa",
            "sing", "song", "sound", "call", "voice", "vocal",
        )
        private val HABITAT_KEYWORDS = listOf(
            "donde", "habitat", "vive", "encuentra", "elevac", "altura", "metros",
            "bosque", "dagua", "farallones", "km 18", "san cipriano", "cali",
            "where", "habitat", "live", "elevat", "altitude", "forest", "range",
        )
        private val BEHAVIOR_KEYWORDS = listOf(
            "come", "aliment", "dieta", "comporta", "nido", "reproduc", "diurn", "nocturn",
            "eat", "diet", "feed", "behavior", "behaviour", "nest", "breed",
        )
        private val GUIDE_KEYWORDS = listOf(
            "nota", "guia", "consejo", "tip", "confund", "diferencia", "separar",
            "note", "guide", "confuse", "similar",
        )
        private val ID_KEYWORDS = listOf(
            "identif", "como es", "color", "tamano", "hoja", "corteza", "pico", "pluma",
            "rasgo", "look", "size", "leaf", "bark", "feather", "identify", "feature",
        )

        private val EN_STOPWORDS = listOf(
            "what", "where", "how", "is", "are", "does", "can", "this", "the", "about", "tell",
        )
        private val ES_STOPWORDS = listOf(
            "que", "donde", "como", "es", "son", "puede", "esta", "este", "sobre", "dime", "cual",
        )

        fun normalize(input: String): String {
            val decomposed = Normalizer.normalize(input.lowercase().trim(), Normalizer.Form.NFD)
            return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
        }
    }
}
