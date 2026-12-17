package io.github.negineri.questreader.immersive

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.meta.spatial.core.SpatialFeature
import com.meta.spatial.core.Vector3
import com.meta.spatial.runtime.PanelSceneObject
import com.meta.spatial.runtime.ReferenceSpace
import com.meta.spatial.toolkit.AppSystemActivity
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
                    shape = CylinderShapeOptions(g.distance, g.width, g.height),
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

        readerEntity = Entity.createPanelEntity(R.id.reader_panel, Transform(Pose(center)))
        toolbarEntity = Entity.createPanelEntity(R.id.toolbar_panel, Transform(toolbarPose()))
        // 頭の位置は最初のフレームではまだ取れないことがあるので、少し待ってから合わせる
        handler.postDelayed({ recenter() }, 600)
    }

    /**
     * 円筒の中心軸を今の頭の位置に合わせる。
     *
     * 円筒のパネルの位置 (OpenXR の cylinder layer の pose) は円筒の中心で、画面はそこから半径の
     * 距離に表示される。中心を頭に置くと、どこを向いても目線と画面が直角になる。
     */
    fun recenter() {
        center = runCatching { scene.getViewerPose().t }.getOrNull()
            ?.takeIf { it.y > 0.3f } // 取れていなければ (原点のまま) 既定の高さを使う
            ?: Vector3(0f, DEFAULT_EYE_HEIGHT, 0f)
        readerEntity?.setComponent(Transform(Pose(center)))
        toolbarEntity?.setComponent(Transform(toolbarPose()))
    }

    /** 操作パネルは曲面の下端のすぐ下、少し手前に置く。 */
    private fun toolbarPose(): Pose {
        val g = geometry
        val distance = (g.distance - 0.15f).coerceAtLeast(0.6f)
        // 曲面の下端と同じ見下ろし角の、少し下
        val drop = (g.height / 2) * distance / g.distance + TOOLBAR_HEIGHT / 2 + 0.04f
        return Pose(Vector3(center.x, center.y - drop, center.z + distance))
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
                config.radiusForCylinderOrSphere = g.distance
                config.width = g.width
                config.height = g.height
                panel.reshape(config)
            }
            toolbarEntity?.setComponent(Transform(toolbarPose()))
        }, RESHAPE_INTERVAL_MS)
    }

    private fun saveGeometry() {
        app.books.immersiveAngle = geometry.angleDegrees
        app.books.immersiveDistance = geometry.distance
    }

    @Composable
    private fun Toolbar() {
        MaterialTheme(colorScheme = darkColorScheme()) {
            Surface(Modifier.fillMaxSize(), color = Color(0xE0202020)) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val g = geometry
                    Text("大きさ ${g.angleDegrees.roundToInt()}°", modifier = Modifier.width(96.dp))
                    Slider(
                        value = g.angleDegrees,
                        onValueChange = { applyGeometry(geometry.copy(angleDegrees = it)) },
                        onValueChangeFinished = ::saveGeometry,
                        valueRange = CurvedPanelGeometry.MIN_ANGLE..CurvedPanelGeometry.MAX_ANGLE,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "距離 ${String.format(Locale.ROOT, "%.1f", g.distance)} m",
                        modifier = Modifier.width(96.dp),
                    )
                    Slider(
                        value = g.distance,
                        onValueChange = { applyGeometry(geometry.copy(distance = it)) },
                        onValueChangeFinished = ::saveGeometry,
                        valueRange = CurvedPanelGeometry.MIN_DISTANCE..CurvedPanelGeometry.MAX_DISTANCE,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = ::recenter) { Text("正面に戻す") }
                    TextButton(onClick = ::exitToPanel) { Text("閉じる") }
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

        private const val TOOLBAR_WIDTH = 0.9f
        private const val TOOLBAR_HEIGHT = 0.08f
        private const val TOOLBAR_WIDTH_DP = 900f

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
