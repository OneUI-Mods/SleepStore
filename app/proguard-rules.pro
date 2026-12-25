# ==============================================================================
# SleepStore R8 最適化ルール
# ==============================================================================

# 積極的なインライン化・アクセス最適化・内部パッケージ集約を有効化
-optimizationpasses 5
-allowaccessmodification
-repackageclasses 'o'

# Vector (libxposed API 102) のエントリーポイントとライフサイクルメソッドを保持
-keep class net.ryuya_dev.sleepstore.StoreHook {
    public <init>();
    public void onModuleLoaded(io.github.libxposed.api.XposedModuleInterface$ModuleLoadedParam);
    public void onPackageReady(io.github.libxposed.api.XposedModuleInterface$PackageReadyParam);
    public boolean onHotReloading(io.github.libxposed.api.XposedModuleInterface$HotReloadingParam);
    public void onHotReloaded(io.github.libxposed.api.XposedModuleInterface$HotReloadedParam);
}

# 画面クラスの登録はマニフェストに任せ、別のクラスローダーから参照する名前だけを固定する。
-keepclassmembers class net.ryuya_dev.sleepstore.MainActivity {
    public static boolean frameworkInjected;
}

# app_process 経由でルート修復を実行するエントリポイントを保持
-keep class net.ryuya_dev.sleepstore.DeepSleepRepairMain {
    public static void main(java.lang.String[]);
}

# libxposed service の Binder / AIDL / Parcelable 境界を保持
-keep class io.github.libxposed.service.XposedServiceHelper {
    static void onBinderReceived(android.os.IBinder);
}
-keep class io.github.libxposed.service.* implements android.os.Parcelable {
    public static final ** CREATOR;
}

# compileOnly 依存に対する警告抑止
-dontwarn io.github.libxposed.**
-dontwarn org.luckypray.dexkit.**
