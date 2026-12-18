package io.github.negineri.questreader.reader

/**
 * ページ画像を見開きにまとめる。
 *
 * - 先頭 (表紙) は常に 1 ページで表示する。
 * - 2 ページ目以降は縦長のページを 2 枚ずつ並べる。横長のページ (見開きで 1 枚の画像) は単独で表示し、
 *   その前後で組み合わせがずれないよう、次の組はその後ろから数え直す。
 * - 大きさがまだ分からないページは縦長とみなす。
 *
 * 戻り値は読む順のページ番号 (0 始まり) の組。右から左に読む本の配置は表示側で決める。
 */
object SpreadLayout {

    fun spreads(count: Int, enabled: Boolean, isLandscape: (Int) -> Boolean): List<IntArray> {
        if (!enabled) return List(count) { intArrayOf(it) }
        val result = ArrayList<IntArray>(count / 2 + 1)
        var i = 0
        while (i < count) {
            val pair = i > 0 && i + 1 < count && !isLandscape(i) && !isLandscape(i + 1)
            if (pair) {
                result += intArrayOf(i, i + 1)
                i += 2
            } else {
                result += intArrayOf(i)
                i += 1
            }
        }
        return result
    }

    /** [page] を含む組の位置。 */
    fun indexOf(spreads: List<IntArray>, page: Int): Int =
        spreads.indexOfFirst { page in it }.coerceAtLeast(0)
}
