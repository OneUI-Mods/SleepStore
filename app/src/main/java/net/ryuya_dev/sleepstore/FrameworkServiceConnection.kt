package net.ryuya_dev.sleepstore

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

/** 通知の順番だけをコールバック側で確定し、接続の公開と解除は同じ直列ワーカーに限定する。 */
internal class ServiceConnections<S : Any, P : Any>(private val worker: Executor) {
    private class Binding<S>(val service: S, val generation: Long)

    private var generation = 0L
    @Volatile private var announced: Binding<S>? = null
    private var active: Binding<S>? = null
    private var preferences: P? = null

    @Synchronized
    fun bind(service: S, resolve: (S) -> P, connected: (P) -> Unit) {
        val binding = Binding(service, ++generation)
        announced = binding
        worker.execute {
            // 新しい接続の処理を始めた時点で、前の世代の設定は使えない。
            active = null
            preferences = null
            if (!isCurrent(binding)) return@execute
            val resolved = resolve(service)
            synchronized(this) {
                if (!isCurrent(binding)) return@execute
                active = binding
                preferences = resolved
            }
            connected(resolved)
        }
    }

    @Synchronized
    fun died(service: S, disconnected: () -> Unit = {}) {
        val binding = announced ?: return
        if (binding.service !== service) return
        announced = null
        worker.execute {
            val previous = active ?: return@execute
            if (previous.generation == binding.generation && previous.service === service) {
                preferences = null
                active = null
                disconnected()
            }
        }
    }

    private fun isCurrent(binding: Binding<S>): Boolean {
        val latest = announced ?: return false
        return latest.generation == binding.generation && latest.service === binding.service
    }

    fun withCurrent(action: (P?) -> Unit) {
        worker.execute {
            val binding = active
            action(if (binding != null && isCurrent(binding)) preferences else null)
        }
    }
}

/** 公式のサービス接続で受け取った設定をアプリ側の直列ワーカーで同期する。 */
object FrameworkServiceConnection {
    private const val TAG = "OneUIModsBinder"
    private val registered = AtomicBoolean()
    private val worker = BackgroundExecutors.serial("XposedServiceMetadata", daemon = true)
    private data class Preferences(val guard: SharedPreferences?, val dex: SharedPreferences?)
    private val connections = ServiceConnections<XposedService, Preferences>(worker)
    private var store: StoreCrashGuard.ResetStore? = null
    private val resetting = MutableLiveData(false)
    internal val resetInProgress: LiveData<Boolean> get() = resetting
    private val status = MutableLiveData<StoreCrashGuard.ResetResult>()
    private val response = MutableLiveData<StoreCrashGuard.ResetResult?>()
    internal val resetStatus: LiveData<StoreCrashGuard.ResetResult> get() = status
    internal val resetResponse: LiveData<StoreCrashGuard.ResetResult?> get() = response

    fun register(context: Context) {
        if (!registered.compareAndSet(false, true)) return
        val app = context.applicationContext
        worker.execute {
            store = runCatching { StoreCrashGuard.resetStore(app) }
                .onFailure { Log.w(TAG, "GUARD_STORAGE_UNAVAILABLE", it) }.getOrNull()
            status.postValue(store?.current() ?: StoreCrashGuard.ResetResult(StoreCrashGuard.ResetStatus.FAILED, 0L))
        }
        XposedServiceHelper.registerListener(
            object : XposedServiceHelper.OnServiceListener {
                override fun onServiceBind(service: XposedService) {
                    connections.bind(service, resolve = { current ->
                        Preferences(
                            runCatching { current.getRemotePreferences(StoreCrashGuard.REMOTE_GROUP) }.getOrNull(),
                            runCatching { current.getRemotePreferences(DexFeatureCache.REMOTE_GROUP) }.getOrNull(),
                        )
                    }) { remote ->
                        store?.let { status.postValue(it.sync(remote.guard)) }
                        runCatching {
                            DexKitProvider.warmupAll(app, remote.dex)
                            Log.i(TAG, "CONNECTED ${app.packageName} api=${service.apiVersion} " +
                                "framework=${service.frameworkName} version=${service.frameworkVersionCode}")
                        }.onFailure { Log.w(TAG, "METADATA_UNAVAILABLE ${app.packageName}", it) }
                    }
                }

                override fun onServiceDied(service: XposedService) {
                    connections.died(service) { Log.w(TAG, "DISCONNECTED ${app.packageName}") }
                }
            },
        )
    }

    internal fun resetCrashGuard() {
        if (resetting.value == true) return
        resetting.value = true
        connections.withCurrent { remote ->
            val result = store?.reset(remote?.guard)
                ?: StoreCrashGuard.ResetResult(StoreCrashGuard.ResetStatus.FAILED, 0L)
            if (result.status != StoreCrashGuard.ResetStatus.FAILED) status.postValue(result)
            response.postValue(result)
            resetting.postValue(false)
        }
    }

    internal fun consumeResetResponse() {
        response.value = null
    }
}
