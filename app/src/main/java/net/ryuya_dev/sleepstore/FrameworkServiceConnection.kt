package net.ryuya_dev.sleepstore

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import java.util.concurrent.atomic.AtomicBoolean

/**
 * アプリ側の libxposed API 102 サービス連携。
 * DexKit キャッシュおよび StoreCrashGuard の RemotePreferences 同期と事前ウォームアップを行う。
 */
object FrameworkServiceConnection {
    private const val TAG = "OneUIModsBinder"
    private val registered = AtomicBoolean()
    @Volatile internal var guardRemotePrefs: SharedPreferences? = null

    private val worker by lazy {
        BackgroundExecutors.serial("XposedServiceMetadata", daemon = true)
    }

    fun register(context: Context) {
        if (!registered.compareAndSet(false, true)) return
        val appContext = context.applicationContext ?: context
        val applicationId = appContext.packageName
        XposedServiceHelper.registerListener(
            object : XposedServiceHelper.OnServiceListener {
                override fun onServiceBind(service: XposedService) {
                    // リスナーは Vector の provider.call 内で呼ばれ得るため即座に返却し、ワーカーで同期する。
                    worker.execute {
                        try {
                            DexKitProvider.remoteCache = runCatching {
                                service.getRemotePreferences(DexFeatureCache.REMOTE_GROUP)
                            }.getOrNull()
                            val remoteGuard = runCatching {
                                service.getRemotePreferences(StoreCrashGuard.REMOTE_GROUP)
                            }.getOrNull()
                            guardRemotePrefs = remoteGuard
                            StoreCrashGuard.syncResetEpochToRemote(appContext, remoteGuard)
                            DexKitProvider.warmupAll(appContext)
                            val api = service.apiVersion
                            val framework = service.frameworkName
                            val version = service.frameworkVersionCode
                            Log.i(
                                TAG,
                                "CONNECTED $applicationId api=$api framework=$framework version=$version",
                            )
                        } catch (error: RuntimeException) {
                            Log.w(TAG, "METADATA_UNAVAILABLE $applicationId", error)
                        }
                    }
                }

                override fun onServiceDied(service: XposedService) {
                    DexKitProvider.remoteCache = null
                    guardRemotePrefs = null
                    Log.w(TAG, "DISCONNECTED $applicationId")
                }
            },
        )
    }

    /** ストア向け CrashGuard のリセット世代番号を更新し、DE ストレージと RemotePreferences へ commit() する。 */
    fun resetCrashGuard(context: Context): Long =
        StoreCrashGuard.incrementResetEpoch(context.applicationContext ?: context, guardRemotePrefs)

    /** RemotePreferences へ接続済みかどうかを返す。 */
    fun isGuardRemoteConnected(): Boolean = guardRemotePrefs != null
}
