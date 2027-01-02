# SleepStore

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/SleepStore?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/SleepStore/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/SleepStore/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/SleepStore/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/SleepStore?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/SleepStore/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](../README.md) | [English](../README.en.md) | [한국어](README.ko.md) | [简体中文](README.zh-CN.md) | **繁體中文** | [Русский](README.ru.md) | [Português (Brasil)](README.pt-BR.md) | [Bahasa Indonesia](README.id.md) | [Türkçe](README.tr.md) | [Español](README.es.md)

無需將應用程式移出 Samsung Galaxy 的**深度休眠應用程式**清單，即可在 Google Play 商店或 Galaxy Store 中檢查更新。SleepStore 僅會向你在 Vector 中選擇的商店顯示這些應用程式，同時維持 Samsung 的背景限制以及手動停用應用程式的狀態。

[OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [下載已簽章 APK](https://github.com/OneUI-Mods/SleepStore/releases/latest) · [回報問題](https://github.com/OneUI-Mods/SleepStore/issues/new)

## 相容環境

| 項目 | 說明 |
| --- | --- |
| 裝置 | 具備 Samsung 自動停用 API 的 Android 15（`minSdk 35`）以上 Galaxy 裝置（`arm64-v8a`，目標 Android 16 / `targetSdk 36`，支援 Android 15 / 16 / 17） |
| 框架 | Vector 或其他支援 libxposed API 102 的框架 |
| 支援商店 | Google Play 商店、Galaxy Store，以及 Aurora Store、Obtainium 等其他商店與更新工具 |

更新的提供與安裝取決於各商店的相容性規則與分階段推送機制。各裝置與系統版本的實測結果請參閱[實機驗證紀錄](validation.md)。

## 初次設定

1. 從 [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) 或 [GitHub Releases](https://github.com/OneUI-Mods/SleepStore/releases/latest) 安裝已簽章 APK。
2. 在 Vector 中啟用 **SleepStore**，並將你要使用的商店加入模組作用域。若使用多個 Android 設定檔，請分別為每個設定檔進行設定。
3. 將目標商店強制停止一次再重新開啟，即可如常檢查更新。

如需檢視連線狀態，請一併將 **SleepStore 本身** 加入作用域。設定畫面的框架連線狀態僅代表 SleepStore 本身程序的連線狀態；請在 Vector 中確認各商店也已加入同一設定檔的作用域。

## 更新與停用

- **更新**：直接覆蓋安裝已簽章 APK。若 Vector 熱更新未生效，或在 Android 17 上從 0.2.4 或更早版本升級，請將目標商店強制停止一次並重新開啟。
- **停用**：在 Vector 中停用 SleepStore，然後強制停止並重新開啟受影響的商店。

上述操作皆無需重新啟動裝置。SleepStore 不會 Hook Android 系統、SystemUI 或裝置維護。

## 崩潰保護（CrashGuard）

若同一個商店程序在啟動後連續崩潰 3 次，SleepStore 會自動暫停對該程序的 Hook。前後啟動間隔在 10 分鐘以內會計為連續失敗，並透過 `ApplicationExitInfo` 檢查結束原因，避免正常結束造成誤判。當 SleepStore、目標商店或系統更新時，Hook 會自動恢復。

若要手動恢復，請開啟 SleepStore 設定並點擊 **崩潰保護 → 重設崩潰保護**，待同步完成後再重新啟動目標商店。若重設僅儲存在本機，框架重新連線時會自動同步。

## 修復深度休眠狀態

在 Android 17 的 Galaxy 裝置上，透過 Google Play 商店或 Galaxy Store 更新後，仍留在深度休眠清單中的應用程式可能會被重新啟用。SleepStore 可將其恢復為停用狀態。**此功能需要 root 權限。**

1. 點擊 **修復深度休眠 → 檢查受影響的應用程式** 以掃描目前設定檔。
2. 檢視清單後點擊 **恢復停用狀態**。執行前會再次確認，僅將仍符合條件且已停止的應用程式恢復為自動停用狀態。

## 支援語言

應用程式介面與 README 均支援 **10 種語言**：

- 日語、英語、韓語、簡體中文、繁體中文、俄語、葡萄牙語（巴西）、印尼語、土耳其語、西班牙語

預設跟隨系統語言。你可以隨時在設定的 **關於 SleepStore → 語言** 透過**應用程式內語言選擇器**切換這 10 種語言或「系統預設」，同時也支援 Android 13 以上系統的**應用程式語言**設定（`localeConfig`）。

## 主題與授權條款

這兩項設定都位於設定頁的 **關於 SleepStore** 中。

- 開啟 **Material You** 後，支援的裝置會使用 Material 3 動態配色配合桌布顏色；關閉或裝置不支援時則使用預設藍色主題。
- 開啟 **開放原始碼授權** 可一次搜尋 SleepStore 本體與所有相依函式庫的授權條款，點選項目即可檢視或複製全文。

## 啟動效能與 APK 大小

SleepStore 透過 `DexKitProvider` 使用 DexKit 依功能分析 Android 框架並將結果持久化快取。商店一般啟動時會經由 `RemotePreferences` 重用快取結果，僅在系統更新、SleepStore 更新或分析規則變更導致快取失效時重新分析對應功能。

發行版本透過 R8 縮減 DEX 程式碼與資源，減少 Vector 作用域內各程序的 DEX 記憶體占用；並透過 `localeFilters` 僅保留支援的 10 種語言、移除多餘資源與中繼資料，且原生函式庫僅保留 `arm64-v8a` 以縮小 APK 體積。

## 開發與授權

[開發者指南](development.md) · [建置環境](build-environment.md) · [變更紀錄](../CHANGELOG.md)

[MIT License](../LICENSE) · [第三方聲明](../THIRD_PARTY_NOTICES.md) · [OneUI Mods](https://github.com/OneUI-Mods)

## 支持開發

如果這個專案對你有幫助，歡迎透過 [GitHub Sponsors](https://github.com/sponsors/ryuya0124) 支持我的開發工作。

[![支持開發](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
