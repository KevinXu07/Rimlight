package com.kevinxu.rimlight.scan

import com.kevinxu.rimlight.platform.withoutVariants

/**
 * Finds out which of the [titles] has been read. Rather finds none than a wrong one, so what comes out is only a title
 * and says nothing about which chart of it was played.
 */
internal class TitleIndex(titles: Collection<String>) {
    private class Entry(val key: String) {
        val titles = LinkedHashSet<String>()
    }

    private val entries: List<Entry>
    private val exact = HashMap<String, MutableSet<String>>()

    init {
        val byKey = LinkedHashMap<String, Entry>()
        for (title in titles) {
            exact.getOrPut(title.compact()) { LinkedHashSet() } += title
            val key = title.letters()
            if (key.isNotEmpty()) byKey.getOrPut(key) { Entry(key) }.titles += title
        }
        entries = byKey.values.toList()
    }

    /** What several tries to read the same line are most likely about. */
    fun find(readings: List<String>): String? {
        // Punctuation counts here. Some titles are nothing but that.
        val same = readings.map { it.compact() }.filter { it.length >= 2 }.flatMapTo(LinkedHashSet()) { exact[it].orEmpty() }
        if (same.isNotEmpty()) return same.singleOrNull()

        val scores = HashMap<Entry, Double>()
        val words = readings.map { it.letters() }.filter { it.length >= 2 }
        for (word in words) {
            entries.mapNotNull { entry ->
                // Cannot be more alike than their lengths are.
                val length = entry.key.length + word.length
                if (2.0 * minOf(entry.key.length, word.length) / length < LEAST_ALIKE) return@mapNotNull null
                val alike = 2.0 * common(entry.key, word) / length
                if (alike < LEAST_ALIKE) null else entry to alike
            }.sortedByDescending { it.second }.take(2).forEach { (entry, alike) -> scores[entry] = maxOf(alike, scores[entry] ?: 0.0) }
        }
        val (first, second) = scores.entries.sortedByDescending { it.value }.let { it.getOrNull(0) to it.getOrNull(1) }
        if (first == null || first.value < 0.65 || second != null && first.value - second.value <= 0.08) return null
        val entry = first.key
        // Most of the title has to be there, and not only most of what has been read.
        if (words.none { common(it, entry.key) * 3 >= entry.key.length * 2 }) return null
        return entry.titles.singleOrNull()
    }

    private companion object {
        const val LEAST_ALIKE = 0.54

        private fun String.compact() = withoutVariants().lowercase().filterNot { it.isWhitespace() }

        private fun String.letters() = withoutVariants().lowercase().filter { it.isLetterOrDigit() }

        /** Letters in the longest part that both have, and in turn in what is before and after it. */
        fun common(a: String, b: String): Int = common(a, 0, a.length, b, 0, b.length)

        private fun common(a: String, fromA: Int, toA: Int, b: String, fromB: Int, toB: Int): Int {
            var length = 0
            var startA = 0
            var startB = 0
            var before = IntArray(toB - fromB + 1)
            var now = IntArray(before.size)
            for (i in fromA until toA) {
                for (j in fromB until toB) {
                    val run = if (a[i] == b[j]) before[j - fromB] + 1 else 0
                    now[j - fromB + 1] = run
                    if (run > length) {
                        length = run
                        startA = i - run + 1
                        startB = j - run + 1
                    }
                }
                val last = before
                before = now
                now = last
            }
            if (length == 0) return 0
            return length + common(a, fromA, startA, b, fromB, startB) + common(a, startA + length, toA, b, startB + length, toB)
        }
    }
}
