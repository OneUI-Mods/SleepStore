package net.ryuya_dev.sleepstore

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    fun dexCacheIsLocalAndDoesNotExposeAProvider() {
        assertFalse(android.content.ContentProvider::class.java.isAssignableFrom(DexKitProvider::class.java))
        assertFalse(java.io.File("src/main/AndroidManifest.xml").readText().contains(".DexKitProvider"))
    }

    @Test
    fun batchesChangesAndSkipsUnchangedRemoteEvenOnRepeatedWarmup() {
        val jar = tempFolder.newFile("framework.jar")
        val local = InMemorySharedPreferences()
        val remote = InMemorySharedPreferences()
        val features = SleepStoreDexResolvers.ALL_FEATURES
        var scans = 0
        fun warmup() = DexKitProvider.warmupWithScanner(features, jar, local, remote, batchScanner = { missing ->
            scans++
            missing.associateWith { Result.success(mapOf("feature" to it)) }
        })
        warmup()
        warmup()
        assertEquals(1, scans)
        assertEquals(1, remote.commitCount)
        assertEquals(1, local.commitCount)
        assertEquals(local.all, remote.all)
        val obsolete = features.first() + "|old"
        remote.edit().putString(obsolete, "missing").putString("other|old", "keep").commit()
        warmup()
        assertEquals(3, remote.commitCount)
        assertFalse(remote.contains(obsolete))
        assertTrue(remote.contains("other|old"))
        warmup()
        assertEquals(3, remote.commitCount)
        assertEquals(1, scans)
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
    fun concurrentWarmupsShareLockUseCommitAndNeverPersistNegativeCacheOnException() {
        val jar = tempFolder.newFile("framework.jar").apply { writeText("dex") }
        val localPrefs = InMemorySharedPreferences()
        val remotePrefs = InMemorySharedPreferences()

        // 解析全体が失敗しても負キャッシュを残さない。
        DexKitProvider.warmupWithScanner(
            SleepStoreDexResolvers.ALL_FEATURES, jar, localPrefs, remotePrefs,
            batchScanner = { throw UnsatisfiedLinkError("dexkit unavailable") },
            warnLogger = { _, _ -> },
        )
        assertTrue(localPrefs.all.isEmpty())
        assertTrue(remotePrefs.all.isEmpty())

        // 機能ごとの一時例外は未保存、正常な構造不一致(null)は STATE_MISSING を commit() 保存。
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

        // 二度目の接続処理は一度目の完了を待ち、確定したキャッシュを使う。
        val active = AtomicInteger(0)
        val overlaps = AtomicInteger(0)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val first = pool.submit {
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
            val rescans = AtomicInteger()
            val second = pool.submit {
                DexKitProvider.warmupWithScanner(
                    SleepStoreDexResolvers.ALL_FEATURES, jar, localPrefs, remotePrefs,
                    batchScanner = {
                        rescans.incrementAndGet()
                        if (active.get() > 0) overlaps.incrementAndGet()
                        emptyMap()
                    },
                    warnLogger = { _, _ -> },
                )
            }
            release.countDown()
            first.get(5, TimeUnit.SECONDS)
            second.get(5, TimeUnit.SECONDS)
            assertEquals(0, overlaps.get())
            assertEquals(0, rescans.get())
            val resolved = DexFeatureCache.decode(localPrefs.getString(pmKey, null)!!)
            assertEquals("android.app.AppGlobals", resolved?.bindings?.get("appGlobals"))
            assertEquals(2, remotePrefs.commitCount)
            assertEquals(0, localPrefs.applyCount)
            assertEquals(0, remotePrefs.applyCount)
        } finally {
            release.countDown()
            pool.shutdownNow()
        }
    }
}
