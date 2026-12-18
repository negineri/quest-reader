package io.github.negineri.questreader.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.negineri.questreader.data.Server
import kotlinx.coroutines.launch

@Composable
fun ServersScreen(vm: MainViewModel) {
    val servers by vm.servers.collectAsState()
    var deleting by remember { mutableStateOf<Server?>(null) }

    AppScaffold(
        title = "Shoka Reader",
        onBack = null,
        actions = { TextButton(onClick = vm::addServer) { Text("サーバーを追加") } },
    ) { modifier ->
        if (servers.isEmpty()) {
            Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("OPDS サーバーが登録されていません")
                    Button(onClick = vm::addServer) { Text("サーバーを追加") }
                }
            }
        } else {
            LazyColumn(modifier.fillMaxSize()) {
                items(servers, key = { it.id }) { server ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { vm.openServer(server) }
                            .padding(horizontal = 24.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(server.name, style = MaterialTheme.typography.titleMedium)
                            Text(server.url, style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = { vm.editServer(server) }) { Text("編集") }
                        TextButton(onClick = { deleting = server }) { Text("削除") }
                    }
                    HorizontalDivider()
                }
            }
        }
    }

    deleting?.let { server ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("サーバーを削除") },
            text = { Text("「${server.name}」を削除しますか? ダウンロード済みの本は残ります。") },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteServer(server)
                    deleting = null
                }) { Text("削除") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("キャンセル") } },
        )
    }
}

@Composable
fun EditServerScreen(vm: MainViewModel, screen: Screen.EditServer) {
    val original = screen.server
    var name by rememberSaveable { mutableStateOf(original?.name.orEmpty()) }
    var url by rememberSaveable { mutableStateOf(original?.url ?: "https://") }
    var username by rememberSaveable { mutableStateOf(original?.username.orEmpty()) }
    var password by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    AppScaffold(title = if (original == null) "サーバーを追加" else "サーバーを編集", onBack = { vm.back() }) { modifier ->
        Column(
            modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(name, { name = it }, label = { Text("名前 (省略可)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                url, { url = it },
                label = { Text("カタログの URL") },
                supportingText = { Text("例: https://shoka.example.com/opds") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(username, { username = it }, label = { Text("ユーザー名") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                password, { password = it },
                label = { Text("アプリパスワード") },
                supportingText = { if (original != null) Text("変更しない場合は空のまま (保存済みのパスワードが使えない場合は入力が必要です)") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
            if (url.trim().startsWith("http://")) {
                Text(
                    "http では接続できません。Basic 認証のパスワードを守るため https の URL を使ってください。",
                    color = MaterialTheme.colorScheme.error,
                )
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Button(
                    enabled = !saving,
                    onClick = {
                        saving = true
                        error = null
                        scope.launch {
                            error = vm.saveServer(original, name, url, username, password)
                            saving = false
                        }
                    },
                ) { Text("接続を確認して保存") }
                if (saving) CircularProgressIndicator()
            }
        }
    }
}
