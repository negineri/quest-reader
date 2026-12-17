package io.github.negineri.questreader.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 没入モードの操作パネルに、リーダーごとの設定を出すためのインターフェース。
 *
 * 没入モードではリーダーの上下のバーを出さないので、そこにあった設定はこの中身として
 * 没入モードの操作パネル (本のパネルとは別のパネル) に表示する。
 * リーダーと没入モードは同じプロセス・同じメインスレッドで動くので、Compose の状態をそのまま共有できる。
 */
interface ImmersiveSettingsProvider {
    @Composable
    fun ImmersiveSettings()
}

/** 操作パネルの 1 行: 見出しと、横に並ぶボタン。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsRow(label: String, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.fillMaxWidth(0.22f))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) { content() }
    }
}

/** 押すたびにオン・オフが切り替わるボタン。 */
@Composable
internal fun ToggleButton(text: String, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick) { Text(text) }
}
