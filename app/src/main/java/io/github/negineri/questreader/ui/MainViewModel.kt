package io.github.negineri.questreader.ui

import android.app.Application
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.negineri.questreader.QuestReaderApp
import io.github.negineri.questreader.data.Credentials
import io.github.negineri.questreader.data.Server
import io.github.negineri.questreader.opds.BookItem
import io.github.negineri.questreader.opds.CatalogPage
import io.github.negineri.questreader.opds.OpdsException
import io.github.negineri.questreader.opds.PseStream
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant

sealed interface Screen {
    data object Servers : Screen
    data class EditServer(val server: Server?) : Screen
    class DeviceLogin : Screen {
        var code by mutableStateOf<io.github.negineri.questreader.opds.DeviceLogin.Code?>(null)
        var busy by mutableStateOf(false)
        var error by mutableStateOf<String?>(null)
        var job: Job? = null
    }
    class Catalog(val server: Server, val url: String, val titleHint: String?) : Screen {
        var page by mutableStateOf<CatalogPage?>(null)
        var loading by mutableStateOf(true)
        var loadingMore by mutableStateOf(false)
        var error by mutableStateOf<String?>(null)
    }
}

/** 開くべきリーダー。 */
sealed interface ReaderRequest {
    /** ダウンロード済みの EPUB。[key] は [io.github.negineri.questreader.reader.PublicationHolder] に開いてある本。 */
    data class Epub(val key: String) : ReaderRequest

    /** OPDS-PSE でページ単位に読む。 */
    data class Stream(val key: String, val title: String, val stream: PseStream, val startPage: Int) : ReaderRequest
}

/** 本の詳細ダイアログの状態。 */
class BookDialogState(val server: Server, val book: BookItem, downloaded: Boolean) {
    var downloaded by mutableStateOf(downloaded)
    var progress by mutableStateOf<Float?>(null)
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var job: Job? = null
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as QuestReaderApp

    val servers: StateFlow<List<Server>> =
        app.servers.servers.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val stack = mutableStateListOf<Screen>(Screen.Servers)
    val current: Screen get() = stack.last()

    var bookDialog by mutableStateOf<BookDialogState?>(null)
        private set

    private val _openReader = Channel<ReaderRequest>(Channel.BUFFERED)
    /** 開くべきリーダー。 */
    val openReader = _openReader.receiveAsFlow()

    fun back(): Boolean {
        if (stack.size <= 1) return false
        (stack.last() as? Screen.DeviceLogin)?.job?.cancel()
        stack.removeAt(stack.lastIndex)
        if (stack.none { it is Screen.Catalog }) app.auth.clear()
        return true
    }

    // --- サーバー ---

    fun addServer() {
        stack += Screen.DeviceLogin()
    }

    fun addServerManually() {
        stack[stack.lastIndex] = Screen.EditServer(null)
    }

    /** コードで接続を始め、承認されたらサーバーを保存して一覧に戻る。 */
    fun startDeviceLogin(screen: Screen.DeviceLogin, address: String) {
        val base = io.github.negineri.questreader.opds.DeviceLogin.baseUrl(address) ?: run {
            screen.error = "アドレスが正しくありません"
            return
        }
        screen.job?.cancel()
        screen.code = null
        screen.error = null
        screen.busy = true
        screen.job = viewModelScope.launch {
            try {
                val code = app.deviceLogin.start(base, "Quest Reader (${android.os.Build.MODEL})")
                screen.code = code
                screen.busy = false
                val granted = app.deviceLogin.awaitApproval(base, code)
                // 同じサーバーが登録済みなら (パスワードを入れ直したい場合など) それを更新する
                val grantedUrl = Server("", "", granted.opdsUrl, "").httpUrl
                val existing = servers.value.firstOrNull { it.httpUrl == grantedUrl && it.username == granted.username }
                val server = app.servers.save(
                    existing ?: Server(id = "", name = base.host, url = granted.opdsUrl, username = granted.username),
                    granted.password,
                )
                if (stack.lastOrNull() === screen) {
                    stack.removeAt(stack.lastIndex)
                    openServer(server)
                }
            } catch (e: io.github.negineri.questreader.opds.DeviceLogin.Failed) {
                screen.error = e.message
            } finally {
                screen.busy = false
            }
        }
    }

    fun editServer(server: Server) {
        stack += Screen.EditServer(server)
    }

    fun deleteServer(server: Server) {
        viewModelScope.launch { app.servers.delete(server.id) }
    }

    /**
     * 接続を確かめてから保存する。失敗したら理由を返す。
     * [password] が空なら既存のパスワードを使う (新規登録では必須)。
     */
    suspend fun saveServer(original: Server?, name: String, url: String, username: String, password: String): String? {
        val trimmedUrl = url.trim()
        val draft = Server(original?.id.orEmpty(), name.trim().ifEmpty { trimmedUrl }, trimmedUrl, username.trim())
        if (draft.httpUrl == null) return "URL は http:// または https:// で始めてください"
        val credentials = when {
            password.isNotEmpty() -> Credentials(draft.username, password)
            original != null -> app.servers.credentials(original)?.copy(username = draft.username)
            else -> null
        } ?: return "アプリパスワードを入力してください"

        app.auth.setActive(draft.httpUrl, credentials)
        try {
            app.opds.fetch(draft.url)
        } catch (e: OpdsException) {
            return e.message
        } finally {
            app.auth.clear()
        }
        app.servers.save(draft, password.ifEmpty { null })
        back()
        return null
    }

    // --- カタログ ---

    fun openServer(server: Server) {
        viewModelScope.launch {
            app.auth.setActive(server.httpUrl, app.servers.credentials(server))
            push(Screen.Catalog(server, server.url, server.name))
        }
    }

    fun openNavigation(from: Screen.Catalog, url: String, title: String) {
        push(Screen.Catalog(from.server, url, title))
    }

    fun search(from: Screen.Catalog, query: String) {
        val link = from.page?.search ?: return
        if (query.isBlank()) return
        viewModelScope.launch {
            runCatching { app.opds.searchUrl(link, query) }
                .onSuccess { push(Screen.Catalog(from.server, it, "「$query」の検索結果")) }
                .onFailure { from.error = it.message }
        }
    }

    private fun push(screen: Screen.Catalog) {
        stack += screen
        reload(screen)
    }

    fun reload(screen: Screen.Catalog) {
        screen.loading = true
        screen.error = null
        viewModelScope.launch {
            runCatching { app.opds.fetch(screen.url) }
                .onSuccess { screen.page = it }
                .onFailure { screen.error = it.message }
            screen.loading = false
        }
    }

    fun loadMore(screen: Screen.Catalog) {
        val page = screen.page ?: return
        val next = page.nextUrl ?: return
        if (screen.loadingMore) return
        screen.loadingMore = true
        viewModelScope.launch {
            runCatching { app.opds.fetch(next) }
                .onSuccess {
                    screen.page = page.copy(
                        navigation = page.navigation + it.navigation,
                        books = page.books + it.books,
                        nextUrl = it.nextUrl,
                    )
                }
                .onFailure { screen.error = it.message }
            screen.loadingMore = false
        }
    }

    // --- 本 ---

    fun showBook(server: Server, book: BookItem) {
        bookDialog = BookDialogState(server, book, app.books.isDownloaded(app.books.key(server.id, book.id)))
    }

    fun dismissBook() {
        bookDialog?.job?.cancel()
        bookDialog = null
    }

    fun readBook(state: BookDialogState) {
        val epub = state.book.epub ?: run {
            state.error = "この本には EPUB 版がありません (現在は EPUB のみ対応しています)"
            return
        }
        if (state.busy) return
        val key = app.books.key(state.server.id, state.book.id)
        state.busy = true
        state.error = null
        state.job = viewModelScope.launch {
            try {
                val file = app.books.download(key, epub.url) { state.progress = it }
                state.downloaded = true
                app.publications.open(key, file)
                    .onSuccess {
                        bookDialog = null
                        _openReader.send(ReaderRequest.Epub(key))
                    }
                    .onFailure { state.error = it.message }
            } catch (e: OpdsException) {
                state.error = e.message
            } finally {
                state.busy = false
                state.progress = null
            }
        }
    }

    /**
     * ダウンロードせずに読む。
     *
     * EPUB 版があれば、サーバーの EPUB を Range リクエストで少しずつ読む (音声付き EPUB の音声も流れる)。
     * 読書位置はダウンロードした場合と共通。開けなければ OPDS-PSE のページ画像で読む。
     */
    fun streamBook(state: BookDialogState) {
        val epub = state.book.epub
        if (epub == null) {
            Log.i(TAG, "streamBook: no EPUB acquisition (${state.book.acquisitions.map { it.type }}), using PSE")
            streamPages(state)
            return
        }
        if (state.busy) return
        val key = app.books.key(state.server.id, state.book.id)
        state.busy = true
        state.error = null
        state.job = viewModelScope.launch {
            try {
                app.publications.openRemote(key, epub.url)
                    .onSuccess {
                        bookDialog = null
                        _openReader.send(ReaderRequest.Epub(key))
                    }
                    .onFailure {
                        Log.w(TAG, "openRemote failed: ${epub.url}", it)
                        if (state.book.stream != null) {
                            Toast.makeText(app, "EPUB を直接開けなかったので、ページ画像で表示しています", Toast.LENGTH_LONG).show()
                            streamPages(state)
                        } else {
                            state.error = it.message
                        }
                    }
            } finally {
                state.busy = false
            }
        }
    }

    /** OPDS-PSE のページ画像で読む。続きは端末とサーバーの記録のうち新しい方から。 */
    private fun streamPages(state: BookDialogState) {
        val stream = state.book.stream ?: return
        val key = app.books.key(state.server.id, state.book.id)
        val local = app.books.loadStreamProgress(key)
        val serverAt = stream.lastReadDate?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
        val start = when {
            local != null && (stream.lastRead == null || serverAt == null || local.savedAt >= serverAt) -> local.page
            stream.lastRead != null -> stream.lastRead - 1
            else -> 0
        }.coerceIn(0, stream.count - 1)
        bookDialog = null
        viewModelScope.launch {
            _openReader.send(ReaderRequest.Stream(key, state.book.title, stream.withFormats("webp"), start))
        }
    }

    var immersive by mutableStateOf(app.books.immersive)
        private set
    val supportsImmersive: Boolean get() = app.supportsImmersive

    fun toggleImmersive(value: Boolean) {
        immersive = value
        app.books.immersive = value
    }

    fun deleteDownload(state: BookDialogState) {
        app.books.delete(app.books.key(state.server.id, state.book.id))
        state.downloaded = false
    }
}

private const val TAG = "QuestReader"
