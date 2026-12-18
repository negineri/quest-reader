package io.github.negineri.questreader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.negineri.questreader.opds.BookItem
import io.github.negineri.questreader.opds.NavigationItem

@Composable
fun CatalogScreen(vm: MainViewModel, screen: Screen.Catalog) {
    val page = screen.page
    var query by rememberSaveable(screen) { mutableStateOf("") }

    AppScaffold(
        title = page?.title ?: screen.titleHint.orEmpty(),
        onBack = { vm.back() },
        actions = {
            if (page?.search != null) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("検索") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { vm.search(screen, query) }),
                    modifier = Modifier
                        .width(280.dp)
                        .padding(end = 8.dp),
                )
            }
        },
    ) { modifier ->
        Box(modifier.fillMaxSize()) {
            when {
                page == null && screen.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                page == null -> ErrorView(screen.error ?: "読み込めませんでした") { vm.reload(screen) }
                else -> CatalogContent(vm, screen, page.navigation, page.books, page.nextUrl != null)
            }
        }
    }
}

@Composable
private fun ErrorView(message: String, onRetry: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, color = MaterialTheme.colorScheme.error)
        Button(onClick = onRetry) { Text("再読み込み") }
    }
}

@Composable
private fun CatalogContent(
    vm: MainViewModel,
    screen: Screen.Catalog,
    navigation: List<NavigationItem>,
    books: List<BookItem>,
    hasMore: Boolean,
) {
    val gridState = rememberLazyGridState()
    val nearEnd by remember {
        derivedStateOf {
            val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= gridState.layoutInfo.totalItemsCount - 6
        }
    }
    LaunchedEffect(nearEnd, hasMore) {
        if (nearEnd && hasMore) vm.loadMore(screen)
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(160.dp),
        state = gridState,
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
    ) {
        screen.error?.let { error ->
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(error, color = MaterialTheme.colorScheme.error)
            }
        }
        items(navigation, span = { GridItemSpan(maxLineSpan) }) { item ->
            Column {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { vm.openNavigation(screen, item.url, item.title) }
                        .padding(vertical = 14.dp, horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(item.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    item.count?.let { Text("$it 冊", style = MaterialTheme.typography.bodySmall) }
                }
                HorizontalDivider()
            }
        }
        items(books) { book ->
            BookCard(book) { vm.showBook(screen.server, book) }
        }
        if (navigation.isEmpty() && books.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) { Text("項目がありません") }
        }
        if (hasMore) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (screen.loadingMore) {
                        CircularProgressIndicator()
                    } else {
                        OutlinedButton(onClick = { vm.loadMore(screen) }) { Text("さらに読み込む") }
                    }
                }
            }
        }
    }
}

@Composable
private fun BookCard(book: BookItem, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick)) {
        AsyncImage(
            model = book.thumbnailUrl,
            contentDescription = book.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )
        Text(
            book.title,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
        if (book.authors.isNotEmpty()) {
            Text(
                book.authors.joinToString(", "),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun BookDialog(vm: MainViewModel, state: BookDialogState) {
    val book = state.book
    AlertDialog(
        onDismissRequest = vm::dismissBook,
        title = { Text(book.title) },
        text = {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                AsyncImage(
                    model = book.coverUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .width(160.dp)
                        .aspectRatio(2f / 3f),
                )
                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (book.authors.isNotEmpty()) Text(book.authors.joinToString(", "), style = MaterialTheme.typography.titleSmall)
                    book.summary?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    if (state.busy) {
                        val p = state.progress
                        if (p != null) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                        else LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (vm.supportsImmersive) {
                        Row(
                            Modifier.clickable { vm.toggleImmersive(!vm.immersive) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = vm.immersive, onCheckedChange = { vm.toggleImmersive(it) })
                            Text("曲面の没入モードで読む", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (book.stream != null) {
                    // ダウンロード済みなら端末の EPUB を優先し、ストリーミングは控えめに出す
                    if (state.downloaded) {
                        OutlinedButton(enabled = !state.busy, onClick = { vm.streamBook(state) }) { Text("ストリーミングで読む") }
                    } else {
                        Button(enabled = !state.busy, onClick = { vm.streamBook(state) }) { Text("ストリーミングで読む") }
                    }
                }
                if (book.epub != null) {
                    val label = if (state.downloaded) "読む" else "ダウンロードして読む"
                    if (state.downloaded || book.stream == null) {
                        Button(enabled = !state.busy, onClick = { vm.readBook(state) }) { Text(label) }
                    } else {
                        OutlinedButton(enabled = !state.busy, onClick = { vm.readBook(state) }) { Text(label) }
                    }
                } else if (book.stream == null) {
                    Button(enabled = false, onClick = {}) { Text("EPUB 版なし") }
                }
            }
        },
        dismissButton = {
            Row {
                if (state.downloaded && !state.busy) {
                    TextButton(onClick = { vm.deleteDownload(state) }) { Text("端末から削除") }
                }
                TextButton(onClick = vm::dismissBook) { Text("閉じる") }
            }
        },
    )
}
