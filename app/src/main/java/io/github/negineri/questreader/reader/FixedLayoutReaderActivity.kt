package io.github.negineri.questreader.reader

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.runtime.SideEffect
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
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.mediatype.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.page

/**
 * 固定レイアウトの EPUB (コミックなど) を表示する。
 *
 * Readium の従来の EpubNavigatorFragment は固定レイアウトのページを高さ wrap_content の WebView に
 * 読み込むため、`html, body { height: 100% }` のページ (KCC などが出力するコミック) では高さが 0 に
 * なって何も表示されない。新しい FixedWebRendition はページの iframe を viewport の大きさに
 * 固定するので、この形式でも表示できる。
 */
class FixedLayoutReaderActivity : ComponentActivity(), ImmersiveSettingsProvider {

    private val app get() = application as QuestReaderApp
    private var renditionState by mutableStateOf<FixedWebRenditionState?>(null)
    private var error by mutableStateOf<String?>(null)
    private var wide by mutableStateOf(true)
    private var spreadsEnabled by mutableStateOf(true)

    // 音声付きの本 (EPUB 3 Media Overlays)
    private var overlays by mutableStateOf<Map<Int, List<OverlayClip>>>(emptyMap())
    private var audioEnabled by mutableStateOf(true)
    private var autoAdvance by mutableStateOf(true)
    private var player: OverlayPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        closeImmersiveOnBack()
        val opened = app.publications.current
        val key = intent.getStringExtra(EXTRA_BOOK_KEY)
        if (opened == null || opened.key != key) {
            finish()
            return
        }

        spreadsEnabled = app.books.spreads
        audioEnabled = app.books.overlayAudio
        autoAdvance = app.books.overlayAutoAdvance
        player = OverlayPlayer(
            this,
            lifecycleScope,
            load = { path ->
                Url.fromDecodedPath(path)?.let { url -> opened.publication.get(url)?.read()?.getOrNull() }
            },
            onFinished = {
                val controller = renditionState?.controller
                if (autoAdvance && controller?.canMoveForward == true) {
                    lifecycleScope.launch { controller.moveForward() }
                }
            },
        ).also { it.clearCache() }
        lifecycleScope.launch {
            val factory = FixedWebRenditionFactory(application, opened.publication, FixedWebConfiguration())
            if (factory == null) {
                error = "この本は固定レイアウトとして開けませんでした"
                return@launch
            }
            overlays = loadOverlays(opened)
            val initialLocation = app.books.loadLocator(key)
                ?.let { runCatching { Locator.fromJSON(JSONObject(it)) }.getOrNull() }
                ?.let { FixedWebGoLocation(it) }
            // 見開きは横長のパネルのときだけ。最初は表示の大きさが分からないので単ページで始め、
            // 画面の向きが分かった時点で切り替える。
            factory.createRenditionState(FixedWebPreferences(spreads = false), initialLocation, readingOrder(opened))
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
            LaunchedEffect(controller, wide, spreadsEnabled) {
                controller.preferences = FixedWebPreferences(spreads = spreadsEnabled && wide)
            }
            // 表示中のページ (見開きなら 2 ページ分を読む順に) の音声を流す
            val pageIndex = controller.location.href.let { href ->
                opened.publication.readingOrder.indexOfFirst { it.url().path == href.path }
            }
            LaunchedEffect(pageIndex, spreadsEnabled && wide, audioEnabled, overlays) {
                if (!audioEnabled || overlays.isEmpty() || pageIndex < 0) {
                    player?.play(emptyList())
                    return@LaunchedEffect
                }
                val hints = readingOrder(opened).map { it.properties.page?.name?.lowercase() }
                val group = FixedSpreads.layout(hints, spreadsEnabled && wide, opened.isRtl)
                    .firstOrNull { pageIndex in it } ?: listOf(pageIndex)
                player?.play(group.flatMap { overlays[it].orEmpty() })
            }
            LaunchedEffect(controller) {
                snapshotFlow { controller.location }
                    .debounce(500)
                    .collect { app.books.saveLocator(key, it.toLocator().toJSON().toString()) }
            }
        }

        val showBars = !isEmbeddedInImmersive
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            if (showBars) Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { app.closeReader(this@FixedLayoutReaderActivity) }) { Text("閉じる") }
                Text(
                    opened.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                TextButton(onClick = {
                    spreadsEnabled = !spreadsEnabled
                    app.books.spreads = spreadsEnabled
                }) { Text(if (spreadsEnabled) "見開き: 自動" else "見開き: オフ") }
                if (overlays.isNotEmpty()) {
                    val p = player
                    if (audioEnabled && p != null) {
                        TextButton(onClick = { p.togglePause() }) { Text(if (p.playing) "一時停止" else "再生") }
                    }
                    TextButton(onClick = {
                        audioEnabled = !audioEnabled
                        app.books.overlayAudio = audioEnabled
                    }) { Text(if (audioEnabled) "音声: オン" else "音声: オフ") }
                    TextButton(onClick = {
                        autoAdvance = !autoAdvance
                        app.books.overlayAutoAdvance = autoAdvance
                    }) { Text(if (autoAdvance) "自動めくり: オン" else "自動めくり: オフ") }
                }
            }

            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val isWide = maxWidth > maxHeight
                SideEffect { wide = isWide }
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
            if (showBars) Row(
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

    @Composable
    override fun ImmersiveSettings() {
        val controller = renditionState?.controller
        SettingsRow("ページ") {
            val rtl = app.publications.current?.isRtl == true
            val prev = @Composable {
                ToggleButton("前のページ") { lifecycleScope.launch { controller?.moveBackward() } }
            }
            val next = @Composable {
                ToggleButton("次のページ") { lifecycleScope.launch { controller?.moveForward() } }
            }
            if (rtl) next() else prev()
            Text(
                controller?.location?.let { "${it.position.value} / ${app.publications.current?.publication?.readingOrder?.size}" }.orEmpty(),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
            )
            if (rtl) prev() else next()
        }
        SettingsRow("表示") {
            ToggleButton(if (spreadsEnabled) "見開き: 自動" else "見開き: オフ") {
                spreadsEnabled = !spreadsEnabled
                app.books.spreads = spreadsEnabled
            }
        }
        if (overlays.isNotEmpty()) {
            SettingsRow("音声") {
                val p = player
                if (audioEnabled && p != null) {
                    ToggleButton(if (p.playing) "一時停止" else "再生") { p.togglePause() }
                }
                ToggleButton(if (audioEnabled) "音声: オン" else "音声: オフ") {
                    audioEnabled = !audioEnabled
                    app.books.overlayAudio = audioEnabled
                }
                ToggleButton(if (autoAdvance) "自動めくり: オン" else "自動めくり: オフ") {
                    autoAdvance = !autoAdvance
                    app.books.overlayAutoAdvance = autoAdvance
                }
            }
        }
    }

    /** 各ページ (readingOrder の位置) の音声の区間。Media Overlays のない本は空。 */
    private suspend fun loadOverlays(opened: PublicationHolder.Opened): Map<Int, List<OverlayClip>> =
        withContext(Dispatchers.IO) {
            val publication = opened.publication
            val pageIndex = publication.readingOrder
                .mapIndexedNotNull { i, link -> link.url().path?.let { it to i } }
                .toMap()
            val smilLinks = publication.readingOrder
                .flatMap { it.alternates }
                .filter { it.mediaType?.matches(MediaType.SMIL) == true }
                .distinctBy { it.url().toString() }
            val result = mutableMapOf<Int, MutableList<OverlayClip>>()
            for (smil in smilLinks) {
                val path = smil.url().path ?: continue
                val bytes = publication.get(smil.url())?.read()?.getOrNull() ?: continue
                for ((page, clips) in MediaOverlayParser.parse(bytes, path)) {
                    val index = pageIndex[page] ?: continue
                    result.getOrPut(index) { mutableListOf() } += clips
                }
            }
            result
        }

    /**
     * ページの左右の指定 (rendition:page-spread-*) が 1 つもない本は、Readium が表紙と 2 ページ目を
     * 組にしてしまう。表紙を単独で表示するよう、先頭に center の指定を足す。
     */
    private fun readingOrder(opened: PublicationHolder.Opened): List<Link> {
        val links = opened.publication.readingOrder
        if (links.isEmpty() || links.any { it.properties.page != null }) return links
        val cover = links.first()
        return listOf(cover.copy(properties = cover.properties.add(mapOf("page" to "center")))) + links.drop(1)
    }

    /**
     * ページ送りと再生のキーは、画面の中の View (ページの WebView やページャー) に渡す前にここで処理する。
     * 渡すと WebView が左右キーでページの中をスクロールしてしまう。押した瞬間 (DOWN) に 1 回だけ動かす。
     */
    // ComponentActivity の dispatchKeyEvent は RestrictTo 付きだが、Activity の公開 API を上書きしているだけ
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val keyCode = event.keyCode
        if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || keyCode == KeyEvent.KEYCODE_BUTTON_A) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) player?.togglePause()
            return true
        }
        val rtl = app.publications.current?.isRtl == true
        val forward = when (keyCode) {
            KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_SPACE -> true
            KeyEvent.KEYCODE_PAGE_UP -> false
            KeyEvent.KEYCODE_DPAD_RIGHT -> !rtl
            KeyEvent.KEYCODE_DPAD_LEFT -> rtl
            else -> return super.dispatchKeyEvent(event)
        }
        if (event.action == KeyEvent.ACTION_DOWN) {
            val controller = renditionState?.controller ?: return true
            lifecycleScope.launch { if (forward) controller.moveForward() else controller.moveBackward() }
        }
        return true
    }

    override fun onStop() {
        super.onStop()
        player?.stop()
    }

    override fun onDestroy() {
        player?.release()
        player?.clearCache()
        super.onDestroy()
        if (isFinishing) app.publications.close()
    }

    companion object {
        private const val EXTRA_BOOK_KEY = "bookKey"

        fun intent(context: Context, bookKey: String): Intent =
            Intent(context, FixedLayoutReaderActivity::class.java).putExtra(EXTRA_BOOK_KEY, bookKey)
    }
}
