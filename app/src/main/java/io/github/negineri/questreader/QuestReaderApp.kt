package io.github.negineri.questreader

import android.app.Activity
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import android.app.Application
import androidx.datastore.preferences.preferencesDataStore
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import io.github.negineri.questreader.data.BookStore
import io.github.negineri.questreader.data.CredentialCipher
import io.github.negineri.questreader.data.ServerRepository
import io.github.negineri.questreader.immersive.ImmersiveReaderActivity
import io.github.negineri.questreader.opds.AuthInterceptor
import io.github.negineri.questreader.opds.DeviceLogin
import io.github.negineri.questreader.opds.OpdsClient
import io.github.negineri.questreader.reader.PublicationHolder
import okhttp3.OkHttpClient
import java.lang.ref.WeakReference
import java.util.concurrent.TimeUnit

private val Application.dataStore by preferencesDataStore(name = "settings")

/** アプリ全体で共有するオブジェクト。小さいアプリなので DI フレームワークは使わない。 */
class QuestReaderApp : Application(), SingletonImageLoader.Factory {

    val auth = AuthInterceptor()

    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(auth)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    val servers by lazy { ServerRepository(dataStore, CredentialCipher()) }
    val opds by lazy { OpdsClient(http) }
    val deviceLogin by lazy { DeviceLogin(http) }
    val books by lazy { BookStore(this, http) }
    val publications by lazy { PublicationHolder(this) }

    /** Quest (Horizon OS) なら没入モードを使える。 */
    val supportsImmersive: Boolean by lazy {
        // Quest 2 (Horizon OS v210) は android.hardware.vr.headtracking を名乗らない
        listOf("oculus.hardware.standalone_vr", "horizonos.software.horizon_os", "android.hardware.vr.headtracking")
            .any { packageManager.hasSystemFeature(it) }
    }

    /** 没入モードのパネルの中で動いているリーダー。 */
    var embeddedReader: WeakReference<Activity>? by androidx.compose.runtime.mutableStateOf(null)

    /** 動いている没入モード (曲面パネル) の Activity。 */
    var immersiveHost: WeakReference<ImmersiveReaderActivity>? = null

    /**
     * リーダーを閉じる。没入モードのパネルの中で動いていれば、没入モードごと終えて 2D に戻る。
     */
    fun closeReader(reader: Activity) {
        val embedded = reader.intent.getBooleanExtra(ImmersiveReaderActivity.EXTRA_EMBEDDED, false)
        reader.finish()
        if (embedded) immersiveHost?.get()?.exitToPanel()
    }

    /** 表紙も同じ OkHttpClient で取得し、Basic 認証を付ける。 */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { http })) }
            .build()
}
