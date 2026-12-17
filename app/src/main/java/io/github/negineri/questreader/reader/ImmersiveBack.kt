package io.github.negineri.questreader.reader

import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import io.github.negineri.questreader.QuestReaderApp
import io.github.negineri.questreader.immersive.ImmersiveReaderActivity

/** 没入モードの曲面パネルの中で開かれたか。そのときは上下のバーを出さない (閉じる操作は没入モードのツールバーにある)。 */
internal val ComponentActivity.isEmbeddedInImmersive: Boolean
    get() = intent.getBooleanExtra(ImmersiveReaderActivity.EXTRA_EMBEDDED, false)

/**
 * 没入モードのパネルの中で動いているときは、戻る操作で没入モードごと終える。
 * パネルの中のリーダーだけを閉じると、何もない曲面パネルが残ってしまうため。
 */
internal fun ComponentActivity.closeImmersiveOnBack() {
    if (!isEmbeddedInImmersive) return
    // コントローラーのスティックでのページ送りを、没入モードからこの Activity に届ける
    (application as QuestReaderApp).embeddedReader = java.lang.ref.WeakReference(this)
    onBackPressedDispatcher.addCallback(this) {
        (application as QuestReaderApp).closeReader(this@closeImmersiveOnBack)
    }
}
