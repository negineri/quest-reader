package io.github.negineri.questreader.reader

import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import io.github.negineri.questreader.QuestReaderApp
import io.github.negineri.questreader.immersive.ImmersiveReaderActivity

/**
 * 没入モードのパネルの中で動いているときは、戻る操作で没入モードごと終える。
 * パネルの中のリーダーだけを閉じると、何もない曲面パネルが残ってしまうため。
 */
internal fun ComponentActivity.closeImmersiveOnBack() {
    if (!intent.getBooleanExtra(ImmersiveReaderActivity.EXTRA_EMBEDDED, false)) return
    onBackPressedDispatcher.addCallback(this) {
        (application as QuestReaderApp).closeReader(this@closeImmersiveOnBack)
    }
}
