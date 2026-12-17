package io.github.negineri.questreader.reader

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import io.github.negineri.questreader.QuestReaderApp
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.readium.navigator.common.defaultInputListener
import org.readium.navigator.web.fixedlayout.FixedWebConfiguration
import org.readium.navigator.web.fixedlayout.FixedWebGoLocation
import org.readium.navigator.web.fixedlayout.FixedWebRendition
import org.readium.navigator.web.fixedlayout.FixedWebRenditionFactory
import org.readium.navigator.web.fixedlayout.FixedWebRenditionState
import org.readium.navigator.web.fixedlayout.preferences.FixedWebPreferences
import org.readium.r2.shared.publication.Locator

/**
 * 固定レイアウトの EPUB (コミックなど) を表示する。
 *
 * Readium の従来の EpubNavigatorFragment は固定レイアウトのページを高さ wrap_content の WebView に
 * 読み込むため、`html, body { height: 100% }` のページ (KCC などが出力するコミック) では高さが 0 に
 * なって何も表示されない。新しい FixedWebRendition はページの iframe を viewport の大きさに
 * 固定するので、この形式でも表示できる。
 */
class FixedLayoutReaderActivity : ComponentActivity() {

    private val app get() = application as QuestReaderApp
    private var renditionState by mutableStateOf<FixedWebRenditionState?>(null)
    private var error by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val opened = app.publications.current
        val key = intent.getStringExtra(EXTRA_BOOK_KEY)
        if (opened == null || opened.key != key) {
            finish()
            return
        }

        lifecycleScope.launch {
            val factory = FixedWebRenditionFactory(application, opened.publication, FixedWebConfiguration())
            if (factory == null) {
                error = "この本は固定レイアウトとして開けませんでした"
                return@launch
            }
            val initialLocation = app.books.loadLocator(key)
                ?.let { runCatching { Locator.fromJSON(JSONObject(it)) }.getOrNull() }
                ?.let { FixedWebGoLocation(it) }
            factory.createRenditionState(FixedWebPreferences(), initialLocation)
                .onSuccess { renditionState = it }
                .onFailure { error = "本を表示できませんでした: ${it.message}" }
        }

        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    ReaderScreen(opened, key)
                }
            }
        }
    }

    @Composable
    private fun ReaderScreen(opened: PublicationHolder.Opened, key: String) {
        val state = renditionState
        val controller = state?.controller
        val scope = rememberCoroutineScope()

        if (controller != null) {
            LaunchedEffect(controller) {
                snapshotFlow { controller.location }
                    .debounce(500)
                    .collect { app.books.saveLocator(key, it.toLocator().toJSON().toString()) }
            }
        }

        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { finish() }) { Text("閉じる") }
                Text(
                    opened.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
            }

            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                when {
                    error != null -> Text(error!!, color = MaterialTheme.colorScheme.error)
                    state == null -> CircularProgressIndicator()
                    else -> FixedWebRendition(
                        state = state,
                        backgroundColor = Color.Black,
                        inputListener = defaultInputListener(controller),
                    )
                }
            }

            val prev = @Composable {
                FilledTonalButton(
                    enabled = controller?.canMoveBackward == true,
                    onClick = { scope.launch { controller?.moveBackward() } },
                    modifier = Modifier.widthIn(min = 160.dp),
                ) { Text("前のページ") }
            }
            val next = @Composable {
                FilledTonalButton(
                    enabled = controller?.canMoveForward == true,
                    onClick = { scope.launch { controller?.moveForward() } },
                    modifier = Modifier.widthIn(min = 160.dp),
                ) { Text("次のページ") }
            }
            Row(
                Modifier.fillMaxWidth().padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                // 右から左に読む本では「次」を左に置く
                if (opened.isRtl) next() else prev()
                Text(
                    controller?.location?.let { "${it.position.value} / ${opened.publication.readingOrder.size}" }.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (opened.isRtl) prev() else next()
            }
        }
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        val controller = renditionState?.controller ?: return super.onKeyUp(keyCode, event)
        val rtl = app.publications.current?.isRtl == true
        val forward = when (keyCode) {
            KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_SPACE -> true
            KeyEvent.KEYCODE_PAGE_UP -> false
            KeyEvent.KEYCODE_DPAD_RIGHT -> !rtl
            KeyEvent.KEYCODE_DPAD_LEFT -> rtl
            else -> return super.onKeyUp(keyCode, event)
        }
        lifecycleScope.launch { if (forward) controller.moveForward() else controller.moveBackward() }
        return true
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) app.publications.close()
    }

    companion object {
        private const val EXTRA_BOOK_KEY = "bookKey"

        fun intent(context: Context, bookKey: String): Intent =
            Intent(context, FixedLayoutReaderActivity::class.java).putExtra(EXTRA_BOOK_KEY, bookKey)
    }
}
