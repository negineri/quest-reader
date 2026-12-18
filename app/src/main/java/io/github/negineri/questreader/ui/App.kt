package io.github.negineri.questreader.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.negineri.questreader.QuestReaderApp
import io.github.negineri.questreader.immersive.ImmersiveReaderActivity
import io.github.negineri.questreader.reader.FixedLayoutReaderActivity
import io.github.negineri.questreader.reader.PseReaderActivity
import io.github.negineri.questreader.reader.ReaderActivity

@Composable
fun App(vm: MainViewModel = viewModel()) {
    val activity = LocalActivity.current
    LaunchedEffect(vm) {
        vm.openReader.collect { request ->
            if (activity == null) return@collect
            val intent = when (request) {
                is ReaderRequest.Epub -> {
                    val fixed = (activity.application as QuestReaderApp).publications.current?.isFixedLayout == true
                    if (fixed) FixedLayoutReaderActivity.intent(activity, request.key)
                    else ReaderActivity.intent(activity, request.key)
                }
                is ReaderRequest.Stream ->
                    PseReaderActivity.intent(activity, request.key, request.title, request.stream, request.startPage)
            }
            val app = activity.application as QuestReaderApp
            activity.startActivity(
                if (app.books.immersive && app.supportsImmersive) ImmersiveReaderActivity.intent(activity, intent) else intent,
            )
        }
    }
    BackHandler(enabled = vm.stack.size > 1) { vm.back() }

    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
        when (val screen = vm.current) {
            Screen.Servers -> ServersScreen(vm)
            is Screen.EditServer -> EditServerScreen(vm, screen)
            is Screen.DeviceLogin -> DeviceLoginScreen(vm, screen)
            is Screen.Catalog -> CatalogScreen(vm, screen)
        }
        vm.bookDialog?.let { BookDialog(vm, it) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppScaffold(
    title: String,
    onBack: (() -> Unit)?,
    actions: @Composable () -> Unit = {},
    content: @Composable (Modifier) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { if (onBack != null) TextButton(onClick = onBack) { Text("戻る") } },
                actions = { actions() },
            )
        },
    ) { padding -> content(Modifier.padding(padding)) }
}
