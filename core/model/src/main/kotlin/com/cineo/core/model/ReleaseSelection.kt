package com.cineo.core.model

private class ReleaseGroup(var best: VodItem, var count: Int = 1)

/** Keep catalog order and the first source on an exact tie. */
fun groupByRelease(items: List<VodItem>, preference: LanguagePreference): List<VodItem> {
    val order = preference.order
    val ranking = compareBy<VodItem> {
        val index = order.indexOf(it.languageCode)
        when {
            index >= 0 -> index
            it.languageCode == "OTHER" -> order.size
            else -> order.size + 1
        }
    }.thenByDescending { TitleCleaner.qualityScore(it.qualityTag) }
        .thenByDescending { it.rating ?: 0.0 }
        .thenByDescending { it.addedAt }

    val groups = linkedMapOf<String, ReleaseGroup>()
    for (item in items) {
        val key = item.mergeKey
        val group = groups[key]
        if (group == null) {
            groups[key] = ReleaseGroup(item)
        } else {
            group.count++
            if (ranking.compare(item, group.best) < 0) group.best = item
        }
    }
    return groups.values.map { group ->
        if (group.best.sourceCount >= group.count) group.best
        else group.best.copy(sourceCount = group.count)
    }
}
