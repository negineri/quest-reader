package io.github.negineri.questreader.immersive

/**
 * 没入モードの曲面パネルの寸法。
 *
 * 円筒の中心軸を頭に置き、半径を [distance] にする。こうすると首を振ってもどこでも画面までの距離が
 * 同じで、目線と画面が直角に交わる。大きさは視野角 [angleDegrees] で表すので、距離を変えても
 * 見た目の大きさは変わらない (遠ざけるとパネルの実寸が大きくなる)。
 */
data class CurvedPanelGeometry(val angleDegrees: Float, val distance: Float) {

    /** 弧の長さ (m)。 */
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
        const val LAYOUT_WIDTH_DP = 1600f
        const val LAYOUT_HEIGHT_DP = LAYOUT_WIDTH_DP / ASPECT

        const val MIN_ANGLE = 40f
        const val MAX_ANGLE = 160f
        const val MIN_DISTANCE = 0.8f
        const val MAX_DISTANCE = 3.0f
    }
}
