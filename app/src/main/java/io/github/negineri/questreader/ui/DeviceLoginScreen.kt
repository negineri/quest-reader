package io.github.negineri.questreader.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** サーバーのアドレスだけ入れて、PC やスマホで承認して接続する画面。 */
@Composable
fun DeviceLoginScreen(vm: MainViewModel, screen: Screen.DeviceLogin) {
    var address by rememberSaveable { mutableStateOf("") }

    AppScaffold(title = "コードで接続", onBack = { vm.back() }) { modifier ->
        Column(
            modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val code = screen.code
            if (code == null) {
                Text("shoka のアドレスを入力してください。パスワードは、このあと PC やスマホで承認するだけで自動的に設定されます。")
                OutlinedTextField(
                    address, { address = it },
                    label = { Text("サーバーのアドレス") },
                    placeholder = { Text("shoka.example.com") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { vm.startDeviceLogin(screen, address) }),
                    modifier = Modifier.fillMaxWidth(),
                )
                screen.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Button(enabled = !screen.busy && address.isNotBlank(), onClick = { vm.startDeviceLogin(screen, address) }) {
                        Text("コードを表示")
                    }
                    if (screen.busy) CircularProgressIndicator()
                }
                TextButton(onClick = { vm.addServerManually() }) { Text("ユーザー名とアプリパスワードで登録する") }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("PC かスマホで次のページを開き、コードを入力して「接続する」を押してください。")
                        Text(code.verificationUri, style = MaterialTheme.typography.titleMedium)
                        Text(
                            code.userCode,
                            fontSize = 48.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                        )
                        Text("スマホなら右の QR コードを読み取ると、コード入力済みのページが開きます。", style = MaterialTheme.typography.bodySmall)
                        screen.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (screen.error == null) {
                                CircularProgressIndicator()
                                Text("承認を待っています…")
                            } else {
                                Button(onClick = { vm.startDeviceLogin(screen, address) }) { Text("やり直す") }
                            }
                        }
                    }
                    QrCode(code.verificationUriComplete ?: code.verificationUri, size = 240.dp)
                }
            }
        }
    }
}
