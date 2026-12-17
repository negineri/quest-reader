package io.github.negineri.questreader.immersive

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.content.IntentCompat
import com.meta.spatial.core.Entity
import com.meta.spatial.core.Pose
import com.meta.spatial.core.SpatialFeature
import com.meta.spatial.core.Vector3
import com.meta.spatial.runtime.ReferenceSpace
import com.meta.spatial.toolkit.AppSystemActivity
import com.meta.spatial.toolkit.CylinderShapeOptions
import com.meta.spatial.toolkit.DpDisplayOptions
import com.meta.spatial.toolkit.IntentPanelRegistration
import com.meta.spatial.toolkit.PanelRegistration
import com.meta.spatial.toolkit.Transform
import com.meta.spatial.toolkit.UIPanelSettings
import com.meta.spatial.toolkit.createPanelEntity
import com.meta.spatial.vr.LocomotionSystem
import com.meta.spatial.vr.VRFeature
import io.github.negineri.questreader.MainActivity
import io.github.negineri.questreader.QuestReaderApp
import io.github.negineri.questreader.R
import java.lang.ref.WeakReference

/**
 * 読書画面を、視界を囲む曲面 (円筒) のパネルに表示する没入モード。
 *
 * 中身は 2D のときと同じリーダーの Activity で、Meta Spatial SDK の [IntentPanelRegistration] が
 * パネルの中で起動する。リーダーの「閉じる」は [QuestReaderApp.closeReader] を通して
 * [exitToPanel] を呼び、Horizon のホームに 2D のカタログ画面を開き直す。
 */
class ImmersiveReaderActivity : AppSystemActivity() {

    private val app get() = application as QuestReaderApp
    private var readerIntent: Intent? = null
    private var panel: Entity? = null
    private val handler = Handler(Looper.getMainLooper())

    override fun registerFeatures(): List<SpatialFeature> = listOf(VRFeature(this))

    override fun onCreate(savedInstanceState: Bundle?) {
        readerIntent = IntentCompat.getParcelableExtra(intent, EXTRA_READER, Intent::class.java)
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
                UIPanelSettings(
                    shape = CylinderShapeOptions(radius = RADIUS, width = WIDTH, height = HEIGHT),
                    display = DpDisplayOptions(width = LAYOUT_WIDTH_DP, height = LAYOUT_WIDTH_DP * HEIGHT / WIDTH, dpi = DPI),
                )
            },
            { _, _ -> },
        ),
    )

    override fun onSceneReady() {
        super.onSceneReady()
        scene.setReferenceSpace(ReferenceSpace.LOCAL_FLOOR)
        // 本を読むあいだにスティックで視点が動かないようにする
        runCatching { systemManager.unregisterSystem<LocomotionSystem>() }

        panel = Entity.createPanelEntity(R.id.reader_panel, Transform(panelPose(Vector3(0f, DEFAULT_EYE_HEIGHT, 0f))))
        // 頭の位置は最初のフレームではまだ取れないことがあるので、少し待ってから目の高さに合わせる
        handler.postDelayed({ recenter() }, 600)
    }

    /** パネルを今の頭の位置の正面 (円筒の中心に頭が来る位置) に置き直す。 */
    fun recenter() {
        val head = runCatching { scene.getViewerPose().t }.getOrNull()
            ?.takeIf { it.y > 0.3f } // 取れていなければ (原点のまま) 既定の高さを使う
            ?: Vector3(0f, DEFAULT_EYE_HEIGHT, 0f)
        panel?.setComponent(Transform(panelPose(head)))
    }

    private fun panelPose(head: Vector3) = Pose(Vector3(head.x, head.y, head.z + RADIUS))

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

        /** 円筒の半径 (= 目からパネルまでの距離, m)。 */
        private const val RADIUS = 1.6f

        /** 弧の長さ (m)。半径 1.6 m で約 100°。Quest の視野をほぼ埋める。 */
        private const val WIDTH = 2.8f
        private const val HEIGHT = 1.5f
        private const val LAYOUT_WIDTH_DP = 1600f
        private const val DPI = 240
        private const val DEFAULT_EYE_HEIGHT = 1.2f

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
