package io.github.negineri.questreader.reader

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.fragment.app.commitNow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.negineri.questreader.QuestReaderApp
import io.github.negineri.questreader.R
import io.github.negineri.questreader.databinding.ActivityReaderBinding
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.util.DirectionalNavigationAdapter
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.util.AbsoluteUrl

/**
 * EPUB を Readium の EpubNavigatorFragment で表示する。
 *
 * Quest ではコントローラーのポインターで操作するため、画面下にページ送りボタンと文字サイズの
 * ボタンを常に出す。左右端のタップと矢印キーでもページを送れる。
 */
class ReaderActivity : AppCompatActivity(), EpubNavigatorFragment.Listener, ImmersiveSettingsProvider {

    private val app get() = application as QuestReaderApp
    private lateinit var binding: ActivityReaderBinding
    private lateinit var navigator: EpubNavigatorFragment
    private lateinit var bookKey: String
    private var fontSize = 1.0

    override fun onCreate(savedInstanceState: Bundle?) {
        val opened = app.publications.current
        val key = intent.getStringExtra(EXTRA_BOOK_KEY)
        if (opened == null || opened.key != key) {
            // プロセスが再生成されて本が手元にない。前の画面に戻る。
            supportFragmentManager.fragmentFactory = EpubNavigatorFragment.createDummyFactory()
            super.onCreate(savedInstanceState)
            finish()
            return
        }
        bookKey = key
        fontSize = app.books.fontSize
        fontSizeLabel = "%.0f%%".format(fontSize * 100)

        val initialLocator = app.books.loadLocator(key)
            ?.let { runCatching { Locator.fromJSON(JSONObject(it)) }.getOrNull() }

        supportFragmentManager.fragmentFactory = EpubNavigatorFactory(opened.publication)
            .createFragmentFactory(
                initialLocator = initialLocator,
                initialPreferences = preferences(),
                listener = this,
            )

        super.onCreate(savedInstanceState)
        closeImmersiveOnBack()
        binding = ActivityReaderBinding.inflate(layoutInflater)
        setContentView(binding.root)
        title = opened.title
        binding.title.text = opened.title

        if (savedInstanceState == null) {
            supportFragmentManager.commitNow {
                add(R.id.reader_container, EpubNavigatorFragment::class.java, Bundle(), NAVIGATOR_TAG)
            }
        }
        navigator = supportFragmentManager.findFragmentByTag(NAVIGATOR_TAG) as EpubNavigatorFragment
        navigator.addInputListener(DirectionalNavigationAdapter(navigator, animatedTransition = true))

        // 右から左に読む本 (縦書き) では左のボタンを「次のページ」にする
        // binding.prev は画面左、binding.next は画面右のボタン
        rtl = opened.isRtl
        val (backButton, forwardButton) =
            if (opened.isRtl) binding.next to binding.prev else binding.prev to binding.next
        backButton.setText(R.string.reader_prev)
        forwardButton.setText(R.string.reader_next)
        backButton.setOnClickListener { navigator.goBackward(animated = true) }
        forwardButton.setOnClickListener { navigator.goForward(animated = true) }
        binding.fontSmaller.setOnClickListener { changeFontSize(-0.1) }
        binding.fontLarger.setOnClickListener { changeFontSize(+0.1) }
        binding.close.setOnClickListener { app.closeReader(this) }
        if (isEmbeddedInImmersive) {
            // 没入モードでは上下のバーを出さない (閉じる操作は没入モードのツールバーにある)
            (binding.close.parent as View).visibility = View.GONE
            (binding.prev.parent as View).visibility = View.GONE
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                navigator.currentLocator.debounce(500).collect { locator ->
                    app.books.saveLocator(bookKey, locator.toJSON().toString())
                    val progression = locator.locations.totalProgression
                    binding.progress.text = progression?.let { "%.0f%%".format(it * 100) } ?: ""
                }
            }
        }
    }

    private var rtl = false

    /** 没入モードの操作パネルに出す文字の大きさ。Compose から読めるよう状態として持つ。 */
    private var fontSizeLabel by mutableStateOf("")

    @Composable
    override fun ImmersiveSettings() {
        SettingsRow("ページ") {
            val back = @Composable { ToggleButton("前のページ") { navigator.goBackward(animated = true) } }
            val forward = @Composable { ToggleButton("次のページ") { navigator.goForward(animated = true) } }
            if (rtl) forward() else back()
            if (rtl) back() else forward()
        }
        SettingsRow("文字") {
            ToggleButton("小さく") { changeFontSize(-0.1) }
            Text(fontSizeLabel, modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp))
            ToggleButton("大きく") { changeFontSize(+0.1) }
        }
    }

    private fun preferences() = EpubPreferences(fontSize = fontSize)

    private fun changeFontSize(delta: Double) {
        fontSize = (fontSize + delta).coerceIn(0.5, 3.0)
        fontSizeLabel = "%.0f%%".format(fontSize * 100)
        app.books.fontSize = fontSize
        navigator.submitPreferences(preferences())
    }

    /** ページ送りのキーは WebView に渡す前に処理する (渡すと WebView が自分でスクロールする)。 */
    // ComponentActivity の dispatchKeyEvent は RestrictTo 付きだが、Activity の公開 API を上書きしているだけ
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val forward = when (event.keyCode) {
            KeyEvent.KEYCODE_PAGE_DOWN -> true
            KeyEvent.KEYCODE_PAGE_UP -> false
            // 右から左に読む本では左が「次」
            KeyEvent.KEYCODE_DPAD_LEFT -> rtl
            KeyEvent.KEYCODE_DPAD_RIGHT -> !rtl
            else -> return super.dispatchKeyEvent(event)
        }
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (forward) navigator.goForward(animated = true) else navigator.goBackward(animated = true)
        }
        return true
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) app.publications.close()
    }

    override fun onExternalLinkActivated(url: AbsoluteUrl) {
        if (!url.isHttp) return
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, url.toString().toUri())) }
    }

    companion object {
        private const val EXTRA_BOOK_KEY = "bookKey"
        private const val NAVIGATOR_TAG = "navigator"

        fun intent(context: Context, bookKey: String): Intent =
            Intent(context, ReaderActivity::class.java).putExtra(EXTRA_BOOK_KEY, bookKey)
    }
}
