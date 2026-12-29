package com.cineo.core.model

import java.util.Locale

/** VOD title normalizer; preserves meaningful title words while tagging quality and language. */
object TitleCleaner {
    private val prefix = Regex("^\\s*(?:\\[[A-Za-z]{2,5}]\\s*|[A-Z]{2,3}(?:-[A-Z]{1,4}){0,3}\\s*[-|:/]\\s*)")
    private val tag = Regex("\\[(?:4K|UHD|HDR10?\\+?|HDR|DOLBY[ -]?VISION|DV|FHD|HD|SD|MULTI[- ]?SUB|SUBS?|DUB|HEVC|H\\.?265|WEB[- ]?DL|BLU[- ]?RAY|REMUX|1080P|2160P|720P)\\]", RegexOption.IGNORE_CASE)
    private val year = Regex("(?<!\\d)(?:19|20)\\d{2}(?!\\d)")
    private val spaces = Regex("\\s{2,}")

    data class CleanedTitle(val title: String, val year: Int?, val qualityTag: String)

    fun clean(raw: String): CleanedTitle {
        val detectedYear = year.findAll(raw).mapNotNull { it.value.toIntOrNull() }
            .lastOrNull { it in 1900..2099 }
        val badge = extractQuality(raw)
        var result = raw.trim()
        repeat(4) { result = prefix.replace(result, "") }
        result = tag.replace(result, " ")
        result = result.replace(Regex("(?i)[\\s|._-]*[\\[(](?:19|20)\\d{2}[\\])][\\s|._-]*"), " ")
        result = result.replace(Regex("(?i)\\s*[|]\\s*(?:19|20)\\d{2}(?=\\s*[|]|$)"), " ")
        repeat(4) { result = result.replace(Regex("(?i)\\s*[|:-]?\\s*(?:4K|UHD|2160P|HDR10\\+?|HDR|DOLBY[ -]?VISION|DV|FHD|1080P|720P|BLU[- ]?RAY|REMUX)\\s*$"), "") }
        result = result.replace(Regex("(?i)\\s*[|:-]?\\s*(?:19|20)\\d{2}\\s*$"), "")
        result = result.replace('_', ' ').replace('|', ' ').replace(spaces, " ").trim(' ', '-', ':', '•')
        return CleanedTitle(result.ifBlank { raw.trim() }, detectedYear, badge)
    }

    fun cleanCategory(raw: String): String = raw
        .replace(Regex("^[A-Za-z]{2,5}(?:-[A-Za-z]{1,8}){0,2}\\s*[-|:]\\s*"), "")
        .replace('|', ' ').replace(spaces, " ").trim().ifBlank { raw.trim() }

    fun extractQuality(raw: String): String {
        val s = raw.uppercase(Locale.US)
        return when {
            ("4K" in s || "UHD" in s || "2160P" in s) && "HDR" in s -> "4K HDR"
            "DOLBY VISION" in s || Regex("(?i)\\bDV\\b").containsMatchIn(raw) -> "Dolby Vision"
            "4K" in s || "UHD" in s || "2160P" in s -> "4K"
            "HDR" in s -> "HDR"
            "FHD" in s || "1080P" in s || "BLURAY" in s || "BLU-RAY" in s -> "1080p"
            Regex("(?i)\\bHD\\b").containsMatchIn(raw) || "720P" in s -> "HD"
            "SD" in s || "480P" in s || Regex("(?i)\\bCAM\\b").containsMatchIn(raw) -> "SD"
            else -> ""
        }
    }

    fun qualityScore(qualityTag: String): Int {
        val upper = qualityTag.uppercase(Locale.US)
        return when {
            "4K HDR" in upper || "DOLBY VISION" in upper -> 60
            "4K" in upper || "UHD" in upper || "2160P" in upper -> 50
            "HDR" in upper -> 45
            "1080P" in upper || "FHD" in upper -> 40
            "720P" in upper || upper == "HD" -> 30
            "SD" in upper || "480P" in upper -> 10
            else -> 20
        }
    }

    fun detectLanguage(rawTitle: String, categoryName: String = ""): String {
        val combined = "$categoryName | $rawTitle".uppercase(Locale.US)
        val tokens = combined.split(Regex("[^A-Z0-9]+")).filter { it.isNotBlank() }
        val tokenSet = tokens.toSet()

        val leadToken = rawTitle.trim().uppercase(Locale.US)
            .split(Regex("[^A-Z0-9]+"))
            .firstOrNull { it.isNotBlank() }
        val explicitEn = setOf("EN", "ENG", "ENGLISH", "US", "USA", "UK", "GB", "EN4K")
        val explicitEs = setOf("ES", "ESP", "SPA", "SPANISH", "LAT", "LATINO", "CAST", "CASTELLANO", "MX", "MEX", "ESPA", "SPAIN", "ARG", "COL")
        if (leadToken in explicitEn) return "EN"
        if (leadToken in explicitEs) return "ES"
        if (tokenSet.any { it in explicitEn }) return "EN"
        if (tokenSet.any { it in explicitEs }) return "ES"

        val others = mapOf(
            "FR" to setOf("FR", "FRE", "FRENCH", "VFF", "VFQ", "TRUEFRENCH"),
            "DE" to setOf("DE", "GER", "GERMAN"),
            "IT" to setOf("IT", "ITA", "ITALIAN"),
            "PT" to setOf("PT", "POR", "PORTUGUESE", "BR", "BRA", "DUBLADO"),
            "AR" to setOf("AR", "ARA", "ARABIC"),
            "TR" to setOf("TR", "TUR", "TURKISH"),
            "GR" to setOf("GR", "GRE", "GREEK"),
            "RU" to setOf("RU", "RUS", "RUSSIAN"),
            "HI" to setOf("HI", "HIN", "HINDI", "IN", "IND", "BOLLYWOOD", "PUNJABI", "TAMIL", "TELUGU"),
            "PL" to setOf("PL", "POL", "POLISH"),
            "NL" to setOf("NL", "DUTCH"),
            "RO" to setOf("RO", "ROM", "ROMANIAN"),
        )
        for ((code, markers) in others) {
            if (tokenSet.any { it in markers }) return code
        }
        return "OTHER"
    }

    fun normalizeKey(cleanTitle: String, year: Int?, kind: MediaKind): String {
        val slug = cleanTitle.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "")
        return "${kind.name.lowercase(Locale.US)}:$slug:${year ?: 0}"
    }
}
