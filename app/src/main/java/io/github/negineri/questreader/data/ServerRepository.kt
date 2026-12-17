package io.github.negineri.questreader.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * サーバー一覧とアプリパスワードを DataStore に保存する。
 * パスワードは [CredentialCipher] で暗号化したものだけを書き込む。
 */
class ServerRepository(
    private val dataStore: DataStore<Preferences>,
    private val cipher: CredentialCipher,
) {
    private val json = Json { ignoreUnknownKeys = true }

    val servers: Flow<List<Server>> = dataStore.data.map { decode(it[SERVERS]) }

    suspend fun get(id: String): Server? = servers.first().find { it.id == id }

    suspend fun credentials(server: Server): Credentials? {
        val encrypted = dataStore.data.first()[passwordKey(server.id)] ?: return null
        val password = cipher.decrypt(encrypted) ?: return null
        return Credentials(server.username, password)
    }

    /**
     * 追加または更新する。[password] が null なら既存のパスワードを保持する。
     */
    suspend fun save(server: Server, password: String?): Server {
        val saved = if (server.id.isBlank()) server.copy(id = UUID.randomUUID().toString()) else server
        val encrypted = password?.let { cipher.encrypt(it) }
        dataStore.edit { prefs ->
            val list = decode(prefs[SERVERS]).toMutableList()
            val index = list.indexOfFirst { it.id == saved.id }
            if (index >= 0) list[index] = saved else list += saved
            prefs[SERVERS] = json.encodeToString(list)
            if (encrypted != null) prefs[passwordKey(saved.id)] = encrypted
        }
        return saved
    }

    suspend fun delete(id: String) {
        dataStore.edit { prefs ->
            prefs[SERVERS] = json.encodeToString(decode(prefs[SERVERS]).filterNot { it.id == id })
            prefs.remove(passwordKey(id))
        }
    }

    private fun decode(raw: String?): List<Server> =
        raw?.let { runCatching { json.decodeFromString<List<Server>>(it) }.getOrNull() } ?: emptyList()

    private fun passwordKey(id: String) = stringPreferencesKey("password.$id")

    private companion object {
        val SERVERS = stringPreferencesKey("servers")
    }
}
