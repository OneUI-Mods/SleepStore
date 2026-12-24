package net.ryuya_dev.sleepstore

import android.util.Log
import dev.ryuya.xposedkit.HotReloadGate
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Executable

/** API 102 のフック呼び出しを前処理と後処理に分けるアダプター。 */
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
        callback: Callback,
        gate: HotReloadGate? = null,
    ): XposedInterface.HookHandle = requireModule()
        .hook(executable)
        .setId("sleepstore")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
        .intercept { chain ->
            if (gate != null) gate.invoke(chain) { callback.invoke(chain) }
            else callback.invoke(chain)
        }

    @JvmStatic
    fun deoptimize(executable: Executable): Boolean = requireModule().deoptimize(executable)

    @JvmStatic
    fun log(message: String) {
        module?.log(Log.INFO, "SleepStore", message)
    }

    abstract class Callback {
        @Throws(Throwable::class) protected open fun beforeHookedMethod(param: Param) {}

        @Throws(Throwable::class) protected open fun afterHookedMethod(param: Param) {}

        internal fun invoke(chain: XposedInterface.Chain): Any? {
            val param = Param(chain)
            beforeHookedMethod(param)
            param.proceed(chain)
            afterHookedMethod(param)
            return param.resultOrThrow()
        }
    }

    class Param(chain: XposedInterface.Chain) {
        @JvmField val thisObject: Any? = chain.thisObject
        @JvmField val args: Array<Any?> = chain.args.toTypedArray()
        private var result: Any? = null
        private var throwable: Throwable? = null
        private var returnEarly = false
        private val extras = mutableMapOf<String, Any?>()

        fun hasThrowable(): Boolean = throwable != null

        fun getResult(): Any? = result

        fun setResult(value: Any?) {
            result = value
            throwable = null
            returnEarly = true
        }

        fun setObjectExtra(key: String, value: Any?) {
            extras[key] = value
        }

        fun getObjectExtra(key: String): Any? = extras[key]

        internal fun proceed(chain: XposedInterface.Chain) {
            if (returnEarly) return
            try {
                result = chain.proceed(args)
            } catch (error: Throwable) {
                throwable = error
            }
        }

        internal fun resultOrThrow(): Any? {
            throwable?.let { throw it }
            return result
        }
    }

    @JvmStatic
    private fun requireModule(): XposedModule =
        checkNotNull(module) { "Modern Xposed module is not attached" }
}
