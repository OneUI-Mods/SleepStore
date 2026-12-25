package net.ryuya_dev.sleepstore

import android.content.Context
import android.content.pm.PackageManager.NameNotFoundException

// config/stores.json から tools/sync_stores.py で生成する推奨一覧。フック対象の制限には使わない。
internal object Targets {
    @JvmField
    val PACKAGES =
        arrayOf(
            arrayOf("com.android.vending"),
            arrayOf("com.sec.android.app.samsungapps"),
            arrayOf("com.aurora.store"),
            arrayOf("dev.imranr.obtainium", "dev.imranr.obtainium.fdroid"),
            arrayOf("org.fdroid.fdroid", "org.fdroid.basic"),
            arrayOf("com.looker.droidify"),
            arrayOf("com.machiav3lli.fdroid"),
            arrayOf("cm.aptoide.pt"),
            arrayOf("com.apkpure.aegon"),
            arrayOf("com.uptodown"),
            arrayOf("com.huawei.appmarket"),
            arrayOf("com.xiaomi.mipicks"),
            arrayOf("com.taptap.global", "com.taptap"),
            arrayOf("ru.vk.store"),
            arrayOf("com.amazon.venezia"),
            arrayOf("com.apkmirror.helper.prod"),
        )
    @JvmField
    val LABELS =
        intArrayOf(
            R.string.play_store,
            R.string.galaxy_store,
            R.string.aurora_store,
            R.string.obtainium,
            R.string.fdroid,
            R.string.droidify,
            R.string.neo_store,
            R.string.aptoide,
            R.string.apkpure,
            R.string.uptodown,
            R.string.appgallery,
            R.string.getapps,
            R.string.taptap,
            R.string.rustore,
            R.string.amazon_appstore,
            R.string.apkmirror,
        )

    @JvmStatic
    fun installedPackage(context: Context, index: Int): String? {
        for (pkg in PACKAGES[index]) {
            try {
                context.packageManager.getPackageInfo(pkg, 0)
                return pkg
            } catch (_: NameNotFoundException) {}
        }
        return null
    }
}
