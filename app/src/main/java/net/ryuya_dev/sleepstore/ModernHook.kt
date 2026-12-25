package net.ryuya_dev.sleepstore

import android.util.Log
import dev.ryuya.xposedkit.HotReloadGate
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Executable

/** API 102 のフック登録と引数を変更する場合の呼び出しをまとめる。 */
object ModernHook {
    @Volatile private var module: XposedModule? = null

    @JvmStatic
    fun attach(value: XposedModule) {
        check(value.apiVersion >= XposedInterface.API_102) { "Xposed API 102 is required" }
        module = value
    }

    @JvmStatic fun apiVersion(): Int = requireModule().apiVersion

    @JvmStatic
    fun frameworkDescription(): String =
        requireModule().let {
            "${it.frameworkName} ${it.frameworkVersion}"
        }

    @JvmStatic
    @Throws(ClassNotFoundException::class)
    fun findClass(name: String, loader: ClassLoader?): Class<*> = Class.forName(name, false, loader)

    @JvmStatic
    fun hookMethod(
        executable: Executable,
        gate: HotReloadGate,
        callback: Callback,
    ): XposedInterface.HookHandle = requireModule()
        .hook(executable)
        .setId("sleepstore")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
        .intercept { chain -> gate.invoke(chain) { callback.invoke(chain) } }

    @JvmStatic
    fun log(message: String) {
        module?.log(Log.INFO, "SleepStore", message)
    }

    fun interface Callback {
        @Throws(Throwable::class)
        fun invoke(chain: XposedInterface.Chain): Any?
    }

    /** 通常の読み取りでは元の引数をそのまま使い、例外時は変換しない。 */
    internal inline fun read(chain: XposedInterface.Chain, transform: (Any?) -> Any?): Any? =
        transform(chain.proceed())

    /** セッションを差し替えるときだけ引数を配列に複製する。 */
    internal fun replaceSession(chain: XposedInterface.Chain, session: Any): Any? {
        val arguments = chain.args.toTypedArray()
        arguments[0] = session
        return chain.proceed(arguments)
    }

    @JvmStatic
    private fun requireModule(): XposedModule =
        checkNotNull(module) { "Modern Xposed module is not attached" }
}
