package com.cleartube

import android.util.Base64

/** Region hint + client-side language filter for search results (same as the Mac app). */
enum class SearchLanguage(val label: String, val region: String?) {
    ALL("All", null),
    KOREAN("Korean", "KR"),
    ENGLISH("English", "US");

    fun matches(v: Video): Boolean = when (this) {
        ALL -> true
        KOREAN -> hasHangul(if (v.kind == ResultKind.CHANNEL) v.title else "${v.title} ${v.channel}")
        ENGLISH -> !hasNonLatin(v.title) && !hasNonLatin(v.channel) &&
            v.title.any { it in 'A'..'Z' || it in 'a'..'z' }
    }

    private fun hasHangul(s: String) = s.any { c ->
        val v = c.code
        v in 0xAC00..0xD7A3 || v in 0x1100..0x11FF || v in 0x3130..0x318F
    }

    private fun hasNonLatin(s: String) = s.any { c ->
        val v = c.code
        v in 0xAC00..0xD7A3 || v in 0x1100..0x11FF || v in 0x3130..0x318F ||
            v in 0x3040..0x30FF || v in 0x4E00..0x9FFF || v in 0x3400..0x4DBF ||
            v in 0x0400..0x04FF || v in 0x0600..0x06FF || v in 0x0590..0x05FF ||
            v in 0x0900..0x097F || v in 0x0E00..0x0E7F || v in 0x0370..0x03FF
    }
}

/** One of YouTube's own search filters (read from youtube.com/results, Dec 2026). */
class FilterOption(val label: String, val bytes: IntArray)

class FilterGroup(val title: String, val options: List<FilterOption>, val multiple: Boolean, val isSort: Boolean)

/** The `sp` code is a protobuf: field 1 = sort, field 2 = filter message (date 1, type 2, duration 3, features …). */
object SearchFilters {
    private fun o(label: String, vararg b: Int) = FilterOption(label, b)

    val groups = listOf(
        FilterGroup("Type", listOf(
            o("Videos", 0x10, 1), o("Shorts", 0x10, 9), o("Channels", 0x10, 2),
            o("Playlists", 0x10, 3), o("Movies", 0x10, 4),
        ), multiple = false, isSort = false),
        FilterGroup("Duration", listOf(
            o("Under 3 minutes", 0x18, 4), o("3 - 20 minutes", 0x18, 5), o("Over 20 minutes", 0x18, 2),
        ), multiple = false, isSort = false),
        FilterGroup("Upload date", listOf(
            o("Today", 0x08, 2), o("This week", 0x08, 3), o("This month", 0x08, 4), o("This year", 0x08, 5),
        ), multiple = false, isSort = false),
        FilterGroup("Features", listOf(
            o("Live", 0x40, 1), o("4K", 0x70, 1), o("HD", 0x20, 1), o("Subtitles/CC", 0x28, 1),
            o("Creative Commons", 0x30, 1), o("360°", 0x78, 1), o("VR180", 0xD0, 1, 1), o("3D", 0x38, 1),
            o("HDR", 0xC8, 1, 1), o("Location", 0xB8, 1, 1), o("Purchased", 0x48, 1),
        ), multiple = true, isSort = false),
        FilterGroup("Prioritize", listOf(
            o("Relevance"), o("Popularity", 0x08, 3),
        ), multiple = false, isSort = true),
    )

    fun key(g: FilterGroup, o: FilterOption) = g.title + "|" + o.label

    /** Selecting an option in a single-choice group replaces the group's other option; tapping again clears it. */
    fun toggle(selected: Set<String>, g: FilterGroup, o: FilterOption): Set<String> {
        val k = key(g, o)
        if (k in selected) return selected - k
        val base = if (g.multiple) selected else selected - g.options.map { key(g, it) }.toSet()
        return base + k
    }

    /** The `sp` value for the selected options; null when nothing is selected. */
    fun params(selected: Set<String>): String? {
        val sort = ArrayList<Int>()
        val filter = ArrayList<Int>()
        for (g in groups) for (o in g.options) {
            if (key(g, o) in selected) (if (g.isSort) sort else filter).addAll(o.bytes.toList())
        }
        val msg = ArrayList(sort)
        if (filter.isNotEmpty()) { msg += 0x12; msg += filter.size; msg += filter }
        if (msg.isEmpty()) return null
        return Base64.encodeToString(ByteArray(msg.size) { msg[it].toByte() }, Base64.NO_WRAP)
    }
}
