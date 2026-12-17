package io.github.negineri.questreader.immersive

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import androidx.compose.foundation.layout.Arrangement
import kotlin.math.sqrt
import io.github.negineri.questreader.reader.SettingsRow
import io.github.negineri.questreader.reader.ImmersiveSettingsProvider
import com.meta.spatial.toolkit.Visible
import com.meta.spatial.core.Quaternion
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Button
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import com.meta.spatial.compose.ComposeFeature
import com.meta.spatial.compose.ComposeViewPanelRegistration
import com.meta.spatial.core.Entity
import com.meta.spatial.core.Pose
import com.meta.spatial.core.Query
import com.meta.spatial.core.SpatialFeature
import com.meta.spatial.core.Vector3
import com.meta.spatial.runtime.ButtonBits
import com.meta.spatial.runtime.PanelSceneObject
import com.meta.spatial.runtime.ReferenceSpace
import com.meta.spatial.toolkit.AppSystemActivity
import com.meta.spatial.toolkit.Controller
import com.meta.spatial.toolkit.CylinderShapeOptions
import com.meta.spatial.toolkit.DpDisplayOptions
import com.meta.spatial.toolkit.IntentPanelRegistration
import com.meta.spatial.toolkit.PanelRegistration
import com.meta.spatial.toolkit.PanelStyleOptions
import com.meta.spatial.toolkit.QuadShapeOptions
import com.meta.spatial.toolkit.Transform
import com.meta.spatial.toolkit.UIPanelSettings
import com.meta.spatial.toolkit.createPanelEntity
import com.meta.spatial.vr.LocomotionSystem
import com.meta.spatial.vr.VRFeature
import io.github.negineri.questreader.MainActivity
import io.github.negineri.questreader.QuestReaderApp
import io.github.negineri.questreader.R
import java.lang.ref.WeakReference
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 読書画面を、視界を囲む曲面 (円筒) のパネルに表示する没入モード。
 *
 * 中身は 2D のときと同じリーダーの Activity で、Meta Spatial SDK の [IntentPanelRegistration] が
 * パネルの中で起動する。円筒の中心軸を頭に置くので、首を振っても目線と画面は直角に交わる
 * ([CurvedPanelGeometry])。パネルの下の操作パネルで大きさ (視野角) と距離を無段階に変えられ、
 * 値は次に開いたときも使う。
 *
 * リーダーの「閉じる」は [QuestReaderApp.closeReader] を通して [exitToPanel] を呼び、
 * Horizon のホームに 2D のカタログ画面を開き直す。
 */
class ImmersiveReaderActivity : AppSystemActivity() {

    private val app get() = application as QuestReaderApp
    private var readerIntent: Intent? = null
    private val handler = Handler(Looper.getMainLooper())

    private var readerEntity: Entity? = null
    private var toolbarEntity: Entity? = null
    private var readerPanel: PanelSceneObject? = null

    /** 円筒の中心 (= 頭の位置)。 */
    private var center = Vector3(0f, DEFAULT_EYE_HEIGHT, 0f)

    private var geometry by mutableStateOf(CurvedPanelGeometry(100f, 1.6f))
    private var reshapePending = false

    /** 操作パネル (A / X ボタンで出し入れ) を出しているか。 */
    private var settingsVisible = false

    override fun registerFeatures(): List<SpatialFeature> = listOf(VRFeature(this), ComposeFeature())

    override fun onCreate(savedInstanceState: Bundle?) {
        readerIntent = IntentCompat.getParcelableExtra(intent, EXTRA_READER, Intent::class.java)
        geometry = CurvedPanelGeometry(app.books.immersiveAngle, app.books.immersiveDistance).clamped()
        super.onCreate(savedInstanceState)
        if (readerIntent == null) {
            exitToPanel()
            return
        }
        app.immersiveHost = WeakReference(this)
    }

    override fun registerPanels(): List<PanelRegistration> = listOf(
        IntentPanelRegistration(
            R.id.reader_panel,
            { readerIntent ?: Intent(this, MainActivity::class.java) },
            {
                val g = geometry
                UIPanelSettings(
                    shape = CylinderShapeOptions(g.radius, g.width, g.height),
                    display = DpDisplayOptions(
                        CurvedPanelGeometry.LAYOUT_WIDTH_DP,
                        CurvedPanelGeometry.LAYOUT_HEIGHT_DP,
                        DPI,
                    ),
                )
            },
            { panel, _ -> readerPanel = panel },
        ),
        ComposeViewPanelRegistration(
            R.id.toolbar_panel,
            { _, context -> ComposeView(context).apply { setContent { Toolbar() } } },
            {
                UIPanelSettings(
                    shape = QuadShapeOptions(TOOLBAR_WIDTH, TOOLBAR_HEIGHT),
                    style = PanelStyleOptions(R.style.Theme_QuestReader),
                    display = DpDisplayOptions(TOOLBAR_WIDTH_DP, TOOLBAR_WIDTH_DP * TOOLBAR_HEIGHT / TOOLBAR_WIDTH),
                )
            },
            { _, _, _ -> },
        ),
    )

    override fun onSceneReady() {
        super.onSceneReady()
        scene.setReferenceSpace(ReferenceSpace.LOCAL_FLOOR)
        // 本を読むあいだにスティックで視点が動かないようにする
        runCatching { systemManager.unregisterSystem<LocomotionSystem>() }

        readerEntity = Entity.createPanelEntity(R.id.reader_panel, Transform(readerPose()))
        toolbarEntity = Entity.createPanelEntity(R.id.toolbar_panel, Transform(toolbarPose()), Visible(false))
        // 頭の位置は最初のフレームではまだ取れないことがあるので、少し待ってから合わせる
        handler.postDelayed({ recenter() }, 600)
    }

    /**
     * 円筒の中心軸を今の頭の位置に合わせる。
     *
     * 円筒のパネルの位置 (OpenXR の cylinder layer の pose) は円筒の中心で、画面はそこから半径の
     * 距離に表示される。中心軸は頭の真後ろ、[CurvedPanelGeometry.axisOffset] の位置に置く。
     */
    fun recenter() {
        center = runCatching { scene.getViewerPose().t }.getOrNull()
            ?.takeIf { it.y > 0.3f } // 取れていなければ (原点のまま) 既定の高さを使う
            ?: Vector3(0f, DEFAULT_EYE_HEIGHT, 0f)
        readerEntity?.setComponent(Transform(readerPose()))
        if (settingsVisible) toolbarEntity?.setComponent(Transform(toolbarPose()))
    }

    /** 円筒の中心軸は頭の後ろ (曲がりをゆるくした分だけ) に置く。 */
    private fun readerPose() = Pose(Vector3(center.x, center.y, center.z - geometry.axisOffset))

    /**
     * 操作パネルは、出したときに見ている方向の少し下、手が届く距離に置き、こちらを向ける。
     * 本のパネルより手前に来るので、本に重なってもパネルのほうが前に見える。
     */
    private fun toolbarPose(): Pose {
        val viewer = runCatching { scene.getViewerPose() }.getOrNull()
        val head = viewer?.t?.takeIf { it.y > 0.3f } ?: center
        val forward = viewer?.forward() ?: Vector3(0f, 0f, 1f)
        val length = sqrt(forward.x * forward.x + forward.z * forward.z)
        val (dx, dz) = if (length > 0.01f) forward.x / length to forward.z / length else 0f to 1f
        val position = Vector3(
            head.x + dx * SETTINGS_DISTANCE,
            head.y - SETTINGS_DROP,
            head.z + dz * SETTINGS_DISTANCE,
        )
        return Pose(position, Quaternion.lookRotationAroundY(Vector3(dx, 0f, dz)))
    }

    /** 操作パネルを出す・隠す。出すときは今見ている方向に置き直す。 */
    private fun toggleSettings() {
        val entity = toolbarEntity ?: return
        settingsVisible = !settingsVisible
        if (settingsVisible) entity.setComponent(Transform(toolbarPose()))
        entity.setComponent(Visible(settingsVisible))
    }

    /** 大きさや距離を変えたら曲面を作り直す。スライダーを動かすたびに作り直さないよう間引く。 */
    private fun applyGeometry(newGeometry: CurvedPanelGeometry) {
        geometry = newGeometry.clamped()
        if (reshapePending) return
        reshapePending = true
        handler.postDelayed({
            reshapePending = false
            val g = geometry
            val panel = readerPanel
            val config = panel?.panelShapeConfig
            if (panel != null && config != null) {
                config.radiusForCylinderOrSphere = g.radius
                config.width = g.width
                config.height = g.height
                panel.reshape(config)
            }
            readerEntity?.setComponent(Transform(readerPose()))
        }, RESHAPE_INTERVAL_MS)
    }

    // --- コントローラー ---
    //
    // スティック上下: 大きさ / グリップを握りながらスティック上下: 距離 / スティック左右: ページ送り

    private var lastTickNanos = 0L
    private var stickAdjusting = false
    private var pageDirection = 0
    private var stickAxis = StickAxis.NONE

    private enum class StickAxis { NONE, VERTICAL, HORIZONTAL }
    private var pageRepeatAt = 0L
    private var settingsButtonHeld = false

    override fun onSceneTick() {
        super.onSceneTick()
        val now = System.nanoTime()
        val dt = if (lastTickNanos == 0L) 0f else ((now - lastTickNanos) / 1e9f).coerceAtMost(0.1f)
        lastTickNanos = now

        var buttons = 0
        for (entity in Query.where { has(Controller.id) }.eval()) {
            val controller = entity.getComponent<Controller>()
            if (controller.isActive) buttons = buttons or controller.buttonState
        }
        fun held(vararg bits: Int) = bits.any { buttons and it != 0 }

        val up = held(ButtonBits.ButtonThumbLU, ButtonBits.ButtonThumbRU)
        val down = held(ButtonBits.ButtonThumbLD, ButtonBits.ButtonThumbRD)
        val grip = held(ButtonBits.ButtonSqueezeL, ButtonBits.ButtonSqueezeR)
        val left = held(ButtonBits.ButtonThumbLL, ButtonBits.ButtonThumbRL)
        val right = held(ButtonBits.ButtonThumbLR, ButtonBits.ButtonThumbRR)
        val rawVertical = (if (up) 1 else 0) - (if (down) 1 else 0)
        val rawHorizontal = (if (right) 1 else 0) - (if (left) 1 else 0)

        // 斜めに倒しても上下と左右が同時に効かないよう、最初に入った向きに固定する。
        // 固定した向きの入力がなくなるまで固定は解けない。斜めから入ったときは片方だけになるまで待つ。
        stickAxis = when {
            rawVertical == 0 && rawHorizontal == 0 -> StickAxis.NONE
            stickAxis == StickAxis.VERTICAL && rawVertical != 0 -> StickAxis.VERTICAL
            stickAxis == StickAxis.HORIZONTAL && rawHorizontal != 0 -> StickAxis.HORIZONTAL
            rawHorizontal == 0 -> StickAxis.VERTICAL
            rawVertical == 0 -> StickAxis.HORIZONTAL
            else -> StickAxis.NONE
        }
        // 操作パネルを出している間は、スティックで本を動かさない (パネルの操作に集中できるように)
        val vertical = if (stickAxis == StickAxis.VERTICAL && !settingsVisible) rawVertical else 0
        val horizontal = if (stickAxis == StickAxis.HORIZONTAL && !settingsVisible) rawHorizontal else 0

        if (vertical != 0 && dt > 0f) {
            stickAdjusting = true
            applyGeometry(
                if (grip) {
                    geometry.copy(distance = geometry.distance + vertical * DISTANCE_SPEED * dt)
                } else {
                    geometry.copy(angleDegrees = geometry.angleDegrees + vertical * ANGLE_SPEED * dt)
                },
            )
        } else if (stickAdjusting) {
            stickAdjusting = false
            saveGeometry()
        }

        // 倒した瞬間に 1 ページ。倒したままなら少し待ってから一定の間隔で続けて送る。
        val nowMs = now / 1_000_000
        if (horizontal == 0) {
            pageDirection = 0
        } else if (horizontal != pageDirection) {
            pageDirection = horizontal
            pageRepeatAt = nowMs + PAGE_REPEAT_DELAY_MS
            turnPage(horizontal)
        } else if (nowMs >= pageRepeatAt) {
            pageRepeatAt = nowMs + PAGE_REPEAT_INTERVAL_MS
            turnPage(horizontal)
        }

        // A / X ボタンで操作パネルを出し入れする。押した瞬間に 1 回だけ。
        val settingsButton = held(ButtonBits.ButtonA, ButtonBits.ButtonX)
        if (settingsButton && !settingsButtonHeld) toggleSettings()
        settingsButtonHeld = settingsButton
    }

    /** パネルの中のリーダーに左右キーを送る。右から左に読む本ではリーダー側で左が「次」になる。 */
    private fun turnPage(direction: Int) {
        sendKey(if (direction < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)
    }

    private fun sendKey(code: Int) {
        val reader = app.embeddedReader?.get() ?: return
        reader.runOnUiThread {
            reader.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            reader.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
    }

    private fun saveGeometry() {
        app.books.immersiveAngle = geometry.angleDegrees
        app.books.immersiveDistance = geometry.distance
    }

    /**
     * 操作パネルの中身。曲面パネルの大きさ・距離と、パネルの中で開いているリーダーの設定
     * ([ImmersiveSettingsProvider]) をまとめて出す。
     */
    @Composable
    private fun Toolbar() {
        MaterialTheme(colorScheme = darkColorScheme()) {
            Surface(Modifier.fillMaxSize(), color = Color(0xF0202020), shape = RoundedCornerShape(16.dp)) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val g = geometry
                    SettingsRow("大きさ") {
                        Slider(
                            value = g.angleDegrees,
                            onValueChange = { applyGeometry(geometry.copy(angleDegrees = it)) },
                            onValueChangeFinished = ::saveGeometry,
                            valueRange = CurvedPanelGeometry.MIN_ANGLE..CurvedPanelGeometry.MAX_ANGLE,
                            modifier = Modifier.width(440.dp),
                        )
                        Text("${g.angleDegrees.roundToInt()}°", modifier = Modifier.padding(vertical = 12.dp))
                    }
                    SettingsRow("距離") {
                        Slider(
                            value = g.distance,
                            onValueChange = { applyGeometry(geometry.copy(distance = it)) },
                            onValueChangeFinished = ::saveGeometry,
                            valueRange = CurvedPanelGeometry.MIN_DISTANCE..CurvedPanelGeometry.MAX_DISTANCE,
                            modifier = Modifier.width(440.dp),
                        )
                        Text(
                            "${String.format(Locale.ROOT, "%.1f", g.distance)} m",
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    }

                    (app.embeddedReader?.get() as? ImmersiveSettingsProvider)?.ImmersiveSettings()

                    HorizontalDivider()
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FilledTonalButton(onClick = ::recenter) { Text("本を正面に戻す") }
                        FilledTonalButton(onClick = ::toggleSettings) { Text("パネルを隠す") }
                        Spacer(Modifier.weight(1f))
                        Button(onClick = ::exitToPanel) { Text("本を閉じる") }
                    }
                    Text(
                        "A / X ボタンでこのパネルを出し入れできます",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    /** 没入モードを終えて、ホームに 2D のカタログ画面を開く。 */
    // ホーム (CATEGORY_HOME) を開く暗黙的 Intent。自分の VR 用 Activity に向けたものではない。
    @SuppressLint("UnsafeImplicitIntentLaunch")
    fun exitToPanel() {
        val panelIntent = Intent(applicationContext, MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pending = PendingIntent.getActivity(
            applicationContext,
            0,
            panelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        startActivity(
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("extra_launch_in_home_pending_intent", pending),
        )
        finish()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (app.immersiveHost?.get() === this) app.immersiveHost = null
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_READER = "reader"
        private const val DPI = 240
        private const val DEFAULT_EYE_HEIGHT = 1.2f
        private const val RESHAPE_INTERVAL_MS = 80L

        /** スティックを倒し続けたときの変化の速さ (度/秒, m/秒)。 */
        private const val ANGLE_SPEED = 40f
        private const val DISTANCE_SPEED = 0.6f
        private const val PAGE_REPEAT_DELAY_MS = 600L
        private const val PAGE_REPEAT_INTERVAL_MS = 300L

        /** 操作パネルの大きさ (m) と、置く距離・目の高さからの下げ幅 (m)。 */
        private const val TOOLBAR_WIDTH = 0.8f
        private const val TOOLBAR_HEIGHT = 0.5f
        private const val TOOLBAR_WIDTH_DP = 800f
        private const val SETTINGS_DISTANCE = 0.75f
        private const val SETTINGS_DROP = 0.15f

        /** [reader] (2D 用のリーダーの Intent) を曲面パネルの中で開く Intent。 */
        fun intent(context: Context, reader: Intent): Intent =
            Intent(context, ImmersiveReaderActivity::class.java)
                .setAction(Intent.ACTION_MAIN)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(EXTRA_READER, reader.putExtra(EXTRA_EMBEDDED, true))

        /** リーダーが没入モードのパネルの中で動いているかを示す Intent の extra。 */
        const val EXTRA_EMBEDDED = "immersive"
    }
}
