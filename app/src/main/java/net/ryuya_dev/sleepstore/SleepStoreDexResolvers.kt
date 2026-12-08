package net.ryuya_dev.sleepstore

import org.luckypray.dexkit.DexKitBridge

/**
 * SleepStore の機能別 DexKit リゾルバー群。
 * framework.jar 内の PackageManager / PackageInstaller クラス群を機能単位で解決する。
 */
internal object SleepStoreDexResolvers {
    const val FEATURE_PM_VISIBILITY = "store_pm_visibility"
    const val FEATURE_SESSION_PRESERVATION = "store_session_preservation"

    val ALL_FEATURES = setOf(FEATURE_PM_VISIBILITY, FEATURE_SESSION_PRESERVATION)

    data class PmVisibilityBindings(
        val appGlobalsClass: String,
        val appPackageManagerClass: String,
        val listWrapperClasses: Set<String>,
    )

    data class SessionPreservationBindings(val installerProxyClass: String)

    /** 機能: store_pm_visibility */
    fun resolvePmVisibility(): PmVisibilityBindings? {
        val raw = DexFeatureCache.resolve(FEATURE_PM_VISIBILITY) ?: return null
        val globals = raw["appGlobals"] ?: return null
        val appPm = raw["appPm"] ?: return null
        val wrappers = raw["wrappers"]?.split(',')?.filter { it.isNotBlank() }?.toSet().orEmpty()
        return PmVisibilityBindings(globals, appPm, wrappers)
    }

    /** 機能: store_session_preservation */
    fun resolveSessionPreservation(): SessionPreservationBindings? {
        val raw = DexFeatureCache.resolve(FEATURE_SESSION_PRESERVATION) ?: return null
        return SessionPreservationBindings(raw["installerProxy"] ?: return null)
    }

    /** アプリプロセス側の DexKitProvider から呼び出される機能別スキャン実装。 */
    internal fun scanFeature(feature: String, bridge: DexKitBridge): Map<String, String>? =
        when (feature) {
            FEATURE_PM_VISIBILITY -> scanPmVisibility(bridge)
            FEATURE_SESSION_PRESERVATION -> scanSessionPreservation(bridge)
            else -> null
        }

    private fun scanPmVisibility(bridge: DexKitBridge): Map<String, String>? {
        val appGlobals = bridge.findClass {
            searchPackages("android.app")
            matcher {
                methods {
                    add { name = "getPackageManager"; paramCount = 0; returnType = "android.content.pm.IPackageManager" }
                    add { name = "getInitialApplication"; paramCount = 0; returnType = "android.app.Application" }
                }
            }
        }.singleOrNull()?.name ?: return null

        val appPm = bridge.findClass {
            searchPackages("android.app")
            matcher {
                superClass = "android.content.pm.PackageManager"
                methods {
                    add { name = "getApplicationEnabledSetting"; paramTypes("java.lang.String"); returnType = "int" }
                    add { name = "setApplicationEnabledSetting"; paramTypes("java.lang.String", "int", "int") }
                }
            }
        }.singleOrNull()?.name ?: return null

        val wrappers = bridge.findClass {
            searchPackages("android.content.pm")
            matcher {
                methods {
                    add { name = "getList"; paramCount = 0; returnType = "java.util.List" }
                    add { name = "<init>"; paramTypes("java.util.List") }
                }
            }
        }.map { it.name }.filter {
            it.endsWith(".ParceledListSlice") || it.endsWith(".PackageInfoList")
        }.sorted()

        return buildMap {
            put("appGlobals", appGlobals)
            put("appPm", appPm)
            if (wrappers.isNotEmpty()) put("wrappers", wrappers.joinToString(","))
        }
    }

    private fun scanSessionPreservation(bridge: DexKitBridge): Map<String, String>? {
        val candidates = bridge.findMethod {
            searchPackages("android.content.pm")
            matcher {
                name = "createSession"
                paramTypes(
                    "android.content.pm.PackageInstaller\$SessionParams",
                    "java.lang.String",
                    "java.lang.String",
                    "int",
                )
                returnType = "int"
            }
        }.map { it.declaredClassName }
        val proxy = selectInstallerProxy(candidates) ?: return null
        return mapOf("installerProxy" to proxy)
    }

    /** 曖昧一致を避けるため、$Stub$Proxy 候補が一意に定まる場合のみクラス名を返す。 */
    internal fun selectInstallerProxy(classNames: Collection<String>): String? =
        classNames.singleOrNull { it.endsWith("\$Stub\$Proxy") }
}
