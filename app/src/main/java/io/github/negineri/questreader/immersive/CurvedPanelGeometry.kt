package io.github.negineri.questreader.immersive

/**
 * 没入モードの曲面パネルの寸法。
 *
 * 円筒の半径を [distance] の [CURVE_RATIO] 倍にする。比が 1 なら中心軸が頭に来て、首を振っても
 * 目線と画面が直角に交わる。1 より大きいと曲がりがゆるくなり、中心軸は頭の後ろ
 * ([axisOffset] だけ後ろ) に来る。大きさは視野角 [angleDegrees] で表すので、距離を変えても
 * 見た目の大きさはほぼ変わらない (遠ざけるとパネルの実寸が大きくなる)。
 */
data class CurvedPanelGeometry(val angleDegrees: Float, val distance: Float) {

    /** 円筒の半径 (m)。 */
    val radius: Float get() = distance * CURVE_RATIO

    /** 円筒の中心軸を頭からどれだけ後ろに置くか (m)。 */
    val axisOffset: Float get() = radius - distance

    /** 弧の長さ (m)。頭から見た横の視野角が [angleDegrees] になるよう、距離で近似する。 */
    val width: Float get() = Math.toRadians(angleDegrees.toDouble()).toFloat() * distance

    /** 高さ (m)。中の画面の縦横比 [ASPECT] を保つ。 */
    val height: Float get() = width / ASPECT

    /** 上下方向の視野角 (度)。 */
    val verticalAngleDegrees: Float
        get() = Math.toDegrees(2 * kotlin.math.atan(height / 2.0 / distance)).toFloat()

    fun clamped() = CurvedPanelGeometry(
        angleDegrees.coerceIn(MIN_ANGLE, MAX_ANGLE),
        distance.coerceIn(MIN_DISTANCE, MAX_DISTANCE),
    )

    companion object {
        /** 中の画面 (dp) の縦横比。見開きに合わせて横長。 */
        const val ASPECT = 1.8f

        /** 半径 / 距離。大きいほど曲がりがゆるい (1 で頭が中心)。 */
        const val CURVE_RATIO = 1.5f
        const val LAYOUT_WIDTH_DP = 1600f
        const val LAYOUT_HEIGHT_DP = LAYOUT_WIDTH_DP / ASPECT

        const val MIN_ANGLE = 40f
        const val MAX_ANGLE = 160f
        const val MIN_DISTANCE = 0.8f
        const val MAX_DISTANCE = 3.0f
    }
}
