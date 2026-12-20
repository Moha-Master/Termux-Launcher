package cafe.jiahui.terminallauncher.search

import cafe.jiahui.terminallauncher.model.Action
import cafe.jiahui.terminallauncher.model.LaunchableItem
import kotlin.math.ln
import kotlin.math.min

class AppSearcher {

    fun search(
        items: List<LaunchableItem>,
        query: String,
        frequency: (String) -> Long = { 0L },
    ): List<LaunchableItem> {
        if (query.isBlank()) return items
        val q = query.trim()
        val ql = q.lowercase()

        data class Scored(val item: LaunchableItem, val score: Int)

        val scored = items.mapNotNull { item ->
            val score = scoreItem(item, q, ql)
            score?.let { Scored(item, it) }
        }
        return scored
            .sortedWith(
                compareBy<Scored>(
                    { rankKey(it.score, frequency(it.item.id)) },
                    { -(frequency(it.item.id)) },
                    { it.score },
                    { it.item.label.lowercase() },
                ),
            )
            .map { it.item }
    }

    companion object {
        /**
         * Scores one item against the query. Lower is better; null = no match.
         *
         * @param q the trimmed query in original case
         * @param ql the lowercased query
         */
        fun scoreItem(item: LaunchableItem, q: String, ql: String): Int? {
            val ll = item.label.lowercase()
            return when {
                ll == ql -> 0
                ll.startsWith(ql) -> 1
                ll.contains(ql) -> 2
                item.initials == ql -> 3
                item.initials.startsWith(ql) -> 4
                item.initials.contains(ql) -> 5
                item.pinyin.startsWith(ql) -> 6
                item.pinyin.contains(ql) -> 7
                ll.startsWith(q) -> 8
                ll.contains(q) -> 9
                else -> null
            }
        }

        /**
         * Whether a bare-name Enter should launch this match (launcher intercept confidence).
         */
        fun isConfidentLaunch(score: Int?, query: String): Boolean = when (score) {
            0 -> true
            1, 3, 6 -> query.length >= 2
            else -> false
        }

        fun rankByFrequency(items: List<LaunchableItem>, frequency: (String) -> Long): List<LaunchableItem> {
            return items.sortedWith(
                compareBy<LaunchableItem>({ -(frequency(it.id)) }, { it.label.lowercase() })
            )
        }

        /**
         * Composite ranking key (lower is better): match quality minus a usage
         * bonus. The bonus is logarithmic and capped, so frequently launched
         * items can climb across match-quality tiers, but relevance still
         * dominates for moderate usage — an item used ~15 times can overtake
         * one match step, and the cap keeps a very popular weak match from
         * beating every exact match forever.
         */
        fun rankKey(score: Int, frequency: Long): Double {
            val bonus = min(0.25 * ln(frequency.toDouble() + 1) / ln(2.0), 2.5)
            return score - bonus
        }

        fun scoreTier(score: Int): Int = when (score) {
            0, 1 -> 0
            2 -> 1
            in 3..9 -> 2
            else -> 3
        }

        fun searchActions(actions: List<Action>, query: String): List<Action> {
            if (query.isBlank()) return actions
            val ql = query.trim().lowercase()
            return actions.filter { action ->
                val ll = action.label.lowercase()
                ll.contains(ql) ||
                    action.pinyin.contains(ql) ||
                    action.initials.contains(ql)
            }.sortedBy { it.label.lowercase() }
        }
    }
}
