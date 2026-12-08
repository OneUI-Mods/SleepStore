package net.ryuya_dev.sleepstore

import android.content.SharedPreferences
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DexKitAndContractTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Before
    fun setUp() {
        DexFeatureCache.clearMemoryForTest()
    }

    @Test
    fun enforceCallerSelfRejectsAllOtherUidsIncludingSystem() {
        DexKitProvider.enforceCallerSelf(callingUid = 10300, myUid = 10300)
        for (otherUid in listOf(0, 1000, 2000, 10301, 1010300)) {
            try {
                DexKitProvider.enforceCallerSelf(callingUid = otherUid, myUid = 10300)
                fail("外部 UID=$otherUid が許可された")
            } catch (_: SecurityException) {
                // 期待通り拒否
            }
        }
    }

    @Test
    fun selectInstallerProxyRequiresSingleUnambiguousStubProxy() {
        assertEquals(
            "android.content.pm.IPackageInstaller\$Stub\$Proxy",
            SleepStoreDexResolvers.selectInstallerProxy(
                listOf(
                    "android.content.pm.IPackageInstaller",
                    "android.content.pm.IPackageInstaller\$Stub\$Proxy",
                ),
            ),
        )
        // 複数の $Stub$Proxy が一致する曖昧状態では null を返す。
        assertNull(
            SleepStoreDexResolvers.selectInstallerProxy(
                listOf(
                    "android.content.pm.IPackageInstaller\$Stub\$Proxy",
                    "android.content.pm.OtherInstaller\$Stub\$Proxy",
                ),
            ),
        )
        // 一致なしでも null を返す。
        assertNull(SleepStoreDexResolvers.selectInstallerProxy(listOf("android.content.pm.IPackageInstaller")))
    }

    @Test
    fun sdkAndContractChecksDoNotDependOnManufacturerName() {
        assertFalse(Eligibility.isSdkSupported(34))
        assertTrue(Eligibility.isSdkSupported(35))
        assertTrue(Eligibility.isSdkSupported(36))
        assertTrue(Eligibility.isSdkSupported(37))
        assertTrue(Eligibility.isSdkSupported(38))

        assertFalse(DeepSleepRepair.isSupported(sdkInt = 36, contractCheck = { true }))
        assertFalse(DeepSleepRepair.isSupported(sdkInt = 37, contractCheck = { false }))
        assertTrue(DeepSleepRepair.isSupported(sdkInt = 37, contractCheck = { true }))
        assertTrue(DeepSleepRepair.isSupported(sdkInt = 38, contractCheck = { true }))
    }

    @Test
    fun buildKeyIncludesSchemaVersionModuleVersionAndFingerprint() {
        val jar = tempFolder.newFile("framework.jar").apply { writeText("dex") }
        val base = DexFeatureCache.buildKey(
            feature = SleepStoreDexResolvers.FEATURE_PM_VISIBILITY,
            jar = jar,
            schemaVersion = DexFeatureCache.SCHEMA_VERSION,
            moduleVersion = 20,
            fingerprint = "vendor/model/17",
        )
        val diffSchema = DexFeatureCache.buildKey(
            feature = SleepStoreDexResolvers.FEATURE_PM_VISIBILITY,
            jar = jar,
            schemaVersion = DexFeatureCache.SCHEMA_VERSION + 1,
            moduleVersion = 20,
            fingerprint = "vendor/model/17",
        )
        val diffFingerprint = DexFeatureCache.buildKey(
            feature = SleepStoreDexResolvers.FEATURE_PM_VISIBILITY,
            jar = jar,
            schemaVersion = DexFeatureCache.SCHEMA_VERSION,
            moduleVersion = 20,
            fingerprint = "vendor/model/17-ota",
        )
        assertTrue(base.contains("|s${DexFeatureCache.SCHEMA_VERSION}|"))
        assertTrue(base.contains("|vendor/model/17|"))
        assertNotEquals(base, diffSchema)
        assertNotEquals(base, diffFingerprint)
    }

    @Test
    fun warmupAndResolveShareLockUseCommitAndNeverPersistNegativeCacheOnException() {
        val jar = tempFolder.newFile("framework.jar").apply { writeText("dex") }
        val localPrefs = InMemorySharedPreferences()
        val remotePrefs = InMemorySharedPreferences()

        // 1. resolveWithScanner で一時例外が発生しても STATE_MISSING を保存しない。
        assertNull(
            DexKitProvider.resolveWithScanner(
                feature = SleepStoreDexResolvers.FEATURE_PM_VISIBILITY,
                jar = jar,
                prefs = localPrefs,
                remote = remotePrefs,
                scanner = { throw UnsatisfiedLinkError("dexkit unavailable") },
                warnLogger = { _, _ -> },
            ),
        )
        assertTrue(localPrefs.all.isEmpty())
        assertTrue(remotePrefs.all.isEmpty())

        // 2. warmupWithScanner でも一時例外は未保存、正常な構造不一致(null)は STATE_MISSING を commit() 保存。
        DexKitProvider.warmupWithScanner(
            features = SleepStoreDexResolvers.ALL_FEATURES,
            jar = jar,
            prefs = localPrefs,
            remote = remotePrefs,
            batchScanner = { missing ->
                mapOf(
                    SleepStoreDexResolvers.FEATURE_PM_VISIBILITY to Result.failure(RuntimeException("temp error")),
                    SleepStoreDexResolvers.FEATURE_SESSION_PRESERVATION to Result.success(null),
                ).filterKeys { it in missing }
            },
            warnLogger = { _, _ -> },
        )

        val pmKey = DexFeatureCache.buildKey(SleepStoreDexResolvers.FEATURE_PM_VISIBILITY, jar)
        val sessionKey = DexFeatureCache.buildKey(SleepStoreDexResolvers.FEATURE_SESSION_PRESERVATION, jar)
        assertNull(localPrefs.getString(pmKey, null))
        assertEquals("missing", localPrefs.getString(sessionKey, null))
        assertEquals("missing", remotePrefs.getString(sessionKey, null))
        assertEquals(0, localPrefs.applyCount)
        assertEquals(0, remotePrefs.applyCount)
        assertEquals(1, localPrefs.commitCount)
        assertEquals(1, remotePrefs.commitCount)

        // 3. warmupWithScanner と resolveWithScanner が共通ロックで排他同期されることを検証する。
        val active = AtomicInteger(0)
        val overlaps = AtomicInteger(0)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val f1 = pool.submit {
                DexKitProvider.warmupWithScanner(
                    features = setOf(SleepStoreDexResolvers.FEATURE_PM_VISIBILITY),
                    jar = jar,
                    prefs = localPrefs,
                    remote = remotePrefs,
                    batchScanner = {
                        if (active.incrementAndGet() > 1) overlaps.incrementAndGet()
                        entered.countDown()
                        release.await(5, TimeUnit.SECONDS)
                        active.decrementAndGet()
                        mapOf(
                            SleepStoreDexResolvers.FEATURE_PM_VISIBILITY to Result.success(
                                mapOf("appGlobals" to "android.app.AppGlobals", "appPm" to "android.app.ApplicationPackageManager"),
                            ),
                        )
                    },
                    warnLogger = { _, _ -> },
                )
            }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val f2 = pool.submit<Map<String, String>?> {
                DexKitProvider.resolveWithScanner(
                    feature = SleepStoreDexResolvers.FEATURE_PM_VISIBILITY,
                    jar = jar,
                    prefs = localPrefs,
                    remote = remotePrefs,
                    scanner = {
                        if (active.incrementAndGet() > 1) overlaps.incrementAndGet()
                        active.decrementAndGet()
                        fail("warmup のキャッシュ結果を再利用するため再スキャンされない想定")
                        null
                    },
                    warnLogger = { _, _ -> },
                )
            }
            Thread.sleep(50)
            release.countDown()
            f1.get(5, TimeUnit.SECONDS)
            val resolved = f2.get(5, TimeUnit.SECONDS)
            assertEquals(0, overlaps.get())
            assertEquals("android.app.AppGlobals", resolved?.get("appGlobals"))
            assertEquals(0, localPrefs.applyCount)
            assertEquals(0, remotePrefs.applyCount)
        } finally {
            release.countDown()
            pool.shutdownNow()
        }
    }

    /** ユニットテスト用のインメモリ SharedPreferences（commit / apply 呼び出し回数を追跡）。 */
    private class InMemorySharedPreferences : SharedPreferences {
        private val data = LinkedHashMap<String, Any?>()
        var commitCount: Int = 0
            private set
        var applyCount: Int = 0
            private set

        @Synchronized
        override fun getAll(): MutableMap<String, *> = LinkedHashMap(data)

        @Synchronized
        override fun getString(key: String?, defValue: String?): String? =
            (data[key] as? String) ?: defValue

        @Synchronized
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? {
            @Suppress("UNCHECKED_CAST")
            return (data[key] as? Set<String>)?.toMutableSet() ?: defValues
        }

        @Synchronized
        override fun getInt(key: String?, defValue: Int): Int = (data[key] as? Int) ?: defValue

        @Synchronized
        override fun getLong(key: String?, defValue: Long): Long = (data[key] as? Long) ?: defValue

        @Synchronized
        override fun getFloat(key: String?, defValue: Float): Float = (data[key] as? Float) ?: defValue

        @Synchronized
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = (data[key] as? Boolean) ?: defValue

        @Synchronized
        override fun contains(key: String?): Boolean = data.containsKey(key)

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val updates = LinkedHashMap<String, Any?>()
            private val removals = HashSet<String>()
            private var clearAll = false

            override fun putString(key: String?, value: String?) = apply {
                if (key != null) updates[key] = value
            }

            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply {
                if (key != null) updates[key] = values?.toSet()
            }

            override fun putInt(key: String?, value: Int) = apply {
                if (key != null) updates[key] = value
            }

            override fun putLong(key: String?, value: Long) = apply {
                if (key != null) updates[key] = value
            }

            override fun putFloat(key: String?, value: Float) = apply {
                if (key != null) updates[key] = value
            }

            override fun putBoolean(key: String?, value: Boolean) = apply {
                if (key != null) updates[key] = value
            }

            override fun remove(key: String?) = apply {
                if (key != null) removals.add(key)
            }

            override fun clear() = apply { clearAll = true }

            override fun commit(): Boolean {
                flush(isCommit = true)
                return true
            }

            override fun apply() {
                flush(isCommit = false)
            }

            private fun flush(isCommit: Boolean) = synchronized(this@InMemorySharedPreferences) {
                if (clearAll) data.clear()
                for (k in removals) data.remove(k)
                for ((k, v) in updates) {
                    if (v == null) data.remove(k) else data[k] = v
                }
                if (isCommit) commitCount++ else applyCount++
            }
        }

        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    }
}
