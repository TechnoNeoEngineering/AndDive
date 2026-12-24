package dive

import androidx.compose.runtime.mutableStateOf

/** Conservative text estimate. Native conversation count is used when available. */
object ContextBudget {
    const val LIMIT = 4096
    const val RESPONSE = 700
    const val RESERVE = 240
    val taskUsage = mutableStateOf<Int?>(null)
    private val baseline = intArrayOf(500, 600, 256, 400, 1000, 400)

    fun estimate(text: String): Int {
        val nonAscii = text.count { it.code > 127 }
        return (text.length - nonAscii + 2) / 3 + nonAscii
    }

    /** Reclaim unused allowances for fields that need more space. */
    fun allocate(parts: List<String>): IntArray {
        require(parts.size == baseline.size)
        val used = parts.map(::estimate)
        val result = IntArray(parts.size) { minOf(used[it], baseline[it]) }
        var spare = LIMIT - RESPONSE - RESERVE - result.sum()
        for (index in used.indices) {
            val extra = minOf(spare, used[index] - result[index])
            result[index] += extra
            spare -= extra
        }
        return result
    }

    fun trim(text: String, tokens: Int): String {
        if (estimate(text) <= tokens) return text
        val suffix = "\n[Context shortened]"
        return text.take((tokens * 3 - suffix.length).coerceAtLeast(0)) + suffix
    }

    fun screen(text: String, objective: String, tokens: Int): String {
        val words = objective.lowercase().split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length > 2 }.toSet()
        val rows = text.lineSequence().map(String::trim).filter(String::isNotEmpty)
            .distinct().mapIndexed { index, line ->
                val lower = line.lowercase()
                val actionable = listOf("tap", "edit", "scroll", "warning", "permission",
                    "dialog", "error", "package=").any(lower::contains)
                val matched = words.count(lower::contains)
                val score = (if (index == 0) 100 else 0) +
                    (if (actionable) 30 else 0) + matched * 10
                score to line
            }.filter { it.first > 0 }.sortedByDescending { it.first }.map { it.second }.toList()
        val selected = ArrayList<String>()
        var left = tokens
        for (row in rows) {
            val cost = estimate(row) + 1
            if (cost <= left) {
                selected += row
                left -= cost
            }
        }
        return selected.joinToString("\n")
    }

    fun tools(objective: String, names: List<String>, tokens: Int): List<String> {
        val required = setOf("finish", "get_screen_info", "wait")
        var left = tokens
        return names.filter { name ->
            val relevant = name in required || Focus.matches(objective, name)
            val cost = estimate(name) + 12
            if (relevant && cost <= left) {
                left -= cost
                true
            } else false
        }
    }

    fun compact(objective: String, recent: List<String>, tokens: Int): String {
        val header = "Original objective: $objective\nCompleted actions and observations:\n"
        val content = recent.takeLast(6).joinToString("\n") { it.lineSequence().firstOrNull().orEmpty() }
        return trim(header + content, tokens)
    }

    fun shouldRestart(nativeTokens: Int, nextText: String): Boolean =
        nativeTokens + estimate(nextText) + RESPONSE + RESERVE >= LIMIT

    fun safeRetry(error: Throwable, alreadyRetried: Boolean): Boolean =
        !alreadyRetried && Recovery.context(error)
}
