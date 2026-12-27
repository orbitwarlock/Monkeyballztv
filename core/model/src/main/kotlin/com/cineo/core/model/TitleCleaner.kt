package com.cineo.core.model

import java.util.Locale

/** VOD title normalizer; never strips a meaningful language word from a title. */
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
        // An isolated date/quality component is metadata, not part of a VOD title.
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
            else -> ""
        }
    }

    fun normalizeKey(cleanTitle: String, year: Int?, kind: MediaKind): String {
        val slug = cleanTitle.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "")
        return "${kind.name.lowercase(Locale.US)}:$slug:${year ?: 0}"
    }
}
