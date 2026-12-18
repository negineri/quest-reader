package io.github.negineri.questreader.reader

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.request.ImageRequest
import io.github.negineri.questreader.QuestReaderApp
import io.github.negineri.questreader.opds.PseStream
import kotlinx.coroutines.delay
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * OPDS-PSE でページ画像を 1 枚ずつ取得して表示する。本をダウンロードせずに読める。
 *
 * 横長のパネルでは、表紙を除く縦長のページを 2 枚並べて見開きで表示する ([SpreadLayout])。
 */
class PseReaderActivity : ComponentActivity(), ImmersiveSettingsProvider {

    private val app get() = application as QuestReaderApp

    private lateinit var key: String
    private lateinit var stream: PseStream

    /** 表示中の組に含まれるページ (0 始まり)。組の作り方が変わってもこのページを含む組を表示する。 */
    private var page by mutableIntStateOf(0)

    /** 読み込み済みのページが横長かどうか。 */
    private val landscape = mutableStateMapOf<Int, Boolean>()
    private var wide by mutableStateOf(true)
    private var spreadsEnabled by mutableStateOf(true)
    private var rtl by mutableStateOf(true)
    private var barsVisible by mutableStateOf(true)

    private val spreads by derivedStateOf {
        SpreadLayout.spreads(stream.count, spreadsEnabled && wide) { landscape[it] == true }
    }
    private val spreadIndex by derivedStateOf { SpreadLayout.indexOf(spreads, page) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        closeImmersiveOnBack()
        val template = intent.getStringExtra(EXTRA_TEMPLATE)
        val count = intent.getIntExtra(EXTRA_COUNT, 0)
        key = intent.getStringExtra(EXTRA_KEY) ?: ""
        if (template == null || count <= 0 || key.isEmpty()) {
            finish()
            return
        }
        stream = PseStream(template, count, null, null)
        page = (savedInstanceState?.getInt(STATE_PAGE) ?: intent.getIntExtra(EXTRA_START, 0)).coerceIn(0, count - 1)
        spreadsEnabled = app.books.spreads
        rtl = app.books.isRtl(key)
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize(), color = Color.Black) {
                    ReaderScreen(title)
                }
            }
        }
    }

    @Composable
    private fun ReaderScreen(title: String) {
        val context = LocalContext.current
        val current = spreads.getOrNull(spreadIndex) ?: intArrayOf(page)

        // 表示が変わったら位置を保存し、少し落ち着いてからサーバーにも伝える。
        // 前後のページを先読みしてサイズ (縦長か横長か) を調べておくと、見開きの組がずれにくい。
        LaunchedEffect(current.first(), current.last()) {
            app.books.saveStreamProgress(key, current.first())
            prefetch(context, spreadIndex)
            delay(1500)
            syncLastRead(current.last())
        }

        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            // 没入モードではバーを出さない (閉じる操作は没入モードのツールバーにある)
            val showBars = barsVisible && !isEmbeddedInImmersive
            if (showBars) TopBar(title)

            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val isWide = maxWidth > maxHeight
                SideEffect { wide = isWide }
                Spread(current)
                TapZones()
            }

            if (showBars) BottomBar(current)
        }
    }

    @Composable
    private fun TopBar(title: String) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { app.closeReader(this@PseReaderActivity) }) { Text("閉じる") }
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            TextButton(onClick = {
                spreadsEnabled = !spreadsEnabled
                app.books.spreads = spreadsEnabled
            }) { Text(if (spreadsEnabled) "見開き: 自動" else "見開き: オフ") }
            TextButton(onClick = {
                rtl = !rtl
                app.books.setRtl(key, rtl)
            }) { Text(if (rtl) "右開き" else "左開き") }
        }
    }

    @Composable
    private fun Spread(pages: IntArray) {
        // 右から左に読む本では、先のページを左に置く
        val ordered = if (rtl) pages.reversed() else pages.toList()
        Row(Modifier.fillMaxSize()) {
            if (ordered.size == 1) {
                PageImage(ordered[0], Alignment.Center, Modifier.fillMaxSize())
            } else {
                PageImage(ordered[0], Alignment.CenterEnd, Modifier.weight(1f).fillMaxHeight())
                PageImage(ordered[1], Alignment.CenterStart, Modifier.weight(1f).fillMaxHeight())
            }
        }
    }

    @Composable
    private fun PageImage(index: Int, alignment: Alignment, modifier: Modifier) {
        val context = LocalContext.current
        var attempt by remember(index) { mutableIntStateOf(0) }
        var state by remember(index) { mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty) }
        val request = remember(index, attempt) {
            ImageRequest.Builder(context)
                .data(stream.pageUrl(index))
                .build()
        }
        Box(modifier, contentAlignment = Alignment.Center) {
            AsyncImage(
                model = request,
                contentDescription = "${index + 1} ページ",
                contentScale = ContentScale.Fit,
                alignment = alignment,
                onState = { s ->
                    state = s
                    if (s is AsyncImagePainter.State.Success) {
                        val image = s.result.image
                        landscape[index] = image.width > image.height
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            when (state) {
                is AsyncImagePainter.State.Loading -> CircularProgressIndicator()
                is AsyncImagePainter.State.Error -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${index + 1} ページを読み込めませんでした", color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = { attempt++ }, modifier = Modifier.padding(top = 8.dp)) { Text("再読み込み") }
                }
                else -> Unit
            }
        }
    }

    /** 画面の左右 1/3 をタップするとページをめくる。中央はメニューの表示切り替え。 */
    @Composable
    private fun TapZones() {
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxHeight().tapWithoutRipple { if (rtl) go(1) else go(-1) })
            Box(Modifier.weight(1f).fillMaxHeight().tapWithoutRipple { barsVisible = !barsVisible })
            Box(Modifier.weight(1f).fillMaxHeight().tapWithoutRipple { if (rtl) go(-1) else go(1) })
        }
    }

    @Composable
    private fun Modifier.tapWithoutRipple(onClick: () -> Unit): Modifier =
        clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)

    @Composable
    override fun ImmersiveSettings() {
        BottomBar(spreads.getOrNull(spreadIndex) ?: intArrayOf(page))
        SettingsRow("表示") {
            ToggleButton(if (spreadsEnabled) "見開き: 自動" else "見開き: オフ") {
                spreadsEnabled = !spreadsEnabled
                app.books.spreads = spreadsEnabled
            }
            ToggleButton(if (rtl) "右開き" else "左開き") {
                rtl = !rtl
                app.books.setRtl(key, rtl)
            }
        }
    }

    @Composable
    private fun BottomBar(current: IntArray) {
        val count = stream.count
        var dragging by remember { mutableStateOf<Float?>(null) }
        val sliderValue = dragging ?: page.toFloat()

        val prev = @Composable {
            FilledTonalButton(
                enabled = spreadIndex > 0,
                onClick = { go(-1) },
                modifier = Modifier.widthIn(min = 120.dp),
            ) { Text("前") }
        }
        val next = @Composable {
            FilledTonalButton(
                enabled = spreadIndex < spreads.lastIndex,
                onClick = { go(1) },
                modifier = Modifier.widthIn(min = 120.dp),
            ) { Text("次") }
        }
        Row(
            Modifier.fillMaxWidth().background(Color.Black).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (rtl) next() else prev()
            if (count > 1) {
                Slider(
                    value = if (rtl) (count - 1) - sliderValue else sliderValue,
                    onValueChange = { v -> dragging = if (rtl) (count - 1) - v else v },
                    onValueChangeFinished = {
                        dragging?.let { page = it.toInt().coerceIn(0, count - 1) }
                        dragging = null
                    },
                    valueRange = 0f..(count - 1).toFloat(),
                    modifier = Modifier.weight(1f),
                )
            } else {
                Box(Modifier.weight(1f))
            }
            val label = dragging?.let { "${it.toInt() + 1}" }
                ?: if (current.size == 2) "${current[0] + 1}-${current[1] + 1}" else "${current[0] + 1}"
            Text("$label / $count", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.widthIn(min = 96.dp))
            if (rtl) prev() else next()
        }
    }

    /** 組単位で [delta] だけ進む (負なら戻る)。 */
    private fun go(delta: Int) {
        val target = spreads.getOrNull(spreadIndex + delta) ?: return
        page = target.first()
    }

    private fun prefetch(context: Context, from: Int) {
        val loader = SingletonImageLoader.get(context)
        val pages = (from - 1..from + PREFETCH_SPREADS)
            .mapNotNull { spreads.getOrNull(it) }
            .flatMap { it.toList() }
            .let { it + ((it.maxOrNull() ?: 0) + 1) } // 次の組の相手になるかもしれないページ
            .filter { it in 0 until stream.count && it !in landscape }
        for (p in pages) {
            loader.enqueue(
                ImageRequest.Builder(context)
                    .data(stream.pageUrl(p))
                    .listener(onSuccess = { _, result ->
                        landscape[p] = result.image.width > result.image.height
                    })
                    .build(),
            )
        }
    }

    /**
     * サーバーの「最後に読んだページ」を表示中のページに合わせる。
     *
     * shoka はページ画像の GET のたびにこれを更新する。先読みで先のページまで進んでしまうので、
     * 表示が落ち着いたところで今のページを If-Modified-Since 付きで取り直す (304 になるので画像は送られない)。
     */
    private fun syncLastRead(index: Int) {
        val now = DateTimeFormatter.RFC_1123_DATE_TIME.format(ZonedDateTime.now(ZoneOffset.UTC))
        val request = Request.Builder()
            .url(stream.pageUrl(index))
            .header("If-Modified-Since", now)
            .build()
        app.http.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = Unit
            override fun onResponse(call: Call, response: Response) = response.close()
        })
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_SPACE -> go(1)
            KeyEvent.KEYCODE_PAGE_UP -> go(-1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> go(if (rtl) -1 else 1)
            KeyEvent.KEYCODE_DPAD_LEFT -> go(if (rtl) 1 else -1)
            else -> return super.onKeyUp(keyCode, event)
        }
        return true
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_PAGE, page)
    }

    override fun onStop() {
        super.onStop()
        if (::stream.isInitialized) {
            spreads.getOrNull(spreadIndex)?.let { syncLastRead(it.last()) }
        }
    }

    companion object {
        private const val EXTRA_KEY = "key"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_TEMPLATE = "template"
        private const val EXTRA_COUNT = "count"
        private const val EXTRA_START = "start"
        private const val STATE_PAGE = "page"
        private const val PREFETCH_SPREADS = 2

        fun intent(context: Context, key: String, title: String, stream: PseStream, startPage: Int): Intent =
            Intent(context, PseReaderActivity::class.java)
                .putExtra(EXTRA_KEY, key)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_TEMPLATE, stream.template)
                .putExtra(EXTRA_COUNT, stream.count)
                .putExtra(EXTRA_START, startPage)
    }
}
