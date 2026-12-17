package io.github.negineri.questreader.reader

/**
 * 固定レイアウトの本の見開きの組を、Readium の FixedWeb (LayoutResolver) と同じ規則で作る。
 * 音声をどのページの分まで続けて流すかを決めるのに使う。
 *
 * [hints] は各ページの `rendition:page-spread-*` (`"left"`, `"right"`, `"center"`, null)。
 * 戻り値はページ番号の組で、組の中は読む順。
 */
object FixedSpreads {

    fun layout(hints: List<String?>, enabled: Boolean, rtl: Boolean): List<List<Int>> {
        if (!enabled) return hints.indices.map { listOf(it) }
        // 右から左に読む本では、先に来るページが右側。left と right の役割を入れ替えると同じ規則になる。
        val first = if (rtl) "right" else "left"
        val second = if (rtl) "left" else "right"
        val result = mutableListOf<List<Int>>()
        var pending: Int? = null
        for ((index, hint) in hints.withIndex()) {
            when (hint) {
                first -> {
                    pending?.let { result += listOf(it) }
                    pending = index
                }
                second -> {
                    result += listOfNotNull(pending, index)
                    pending = null
                }
                "center" -> {
                    pending?.let { result += listOf(it) }
                    pending = null
                    result += listOf(index)
                }
                else -> if (pending == null) {
                    pending = index
                } else {
                    result += listOf(pending, index)
                    pending = null
                }
            }
        }
        pending?.let { result += listOf(it) }
        return result
    }
}
