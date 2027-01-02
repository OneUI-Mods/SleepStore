# SleepStore

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/SleepStore?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/SleepStore/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/SleepStore/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/SleepStore/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/SleepStore?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/SleepStore/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](README.md) | **English** | [한국어](docs/README.ko.md) | [简体中文](docs/README.zh-CN.md) | [繁體中文](docs/README.zh-TW.md) | [Русский](docs/README.ru.md) | [Português (Brasil)](docs/README.pt-BR.md) | [Bahasa Indonesia](docs/README.id.md) | [Türkçe](docs/README.tr.md) | [Español](docs/README.es.md)

Keep apps in Samsung’s **Deep sleeping apps** list and still check for updates in Google Play Store or Galaxy Store. SleepStore makes those apps visible to the stores you select in Vector while preserving Samsung’s background restrictions and the state of manually disabled apps.

[OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [Download the signed APK](https://github.com/OneUI-Mods/SleepStore/releases/latest) · [Report a problem](https://github.com/OneUI-Mods/SleepStore/issues/new)

## Compatibility

| Requirement | Details |
| --- | --- |
| Device | Samsung Galaxy (`arm64-v8a`) running Android 15 (`minSdk 35`) or later with Samsung’s auto-disable API (targets Android 16 / `targetSdk 36`; supports Android 15, 16, and 17) |
| Framework | Vector or another framework supporting libxposed API 102 |
| Stores | Google Play Store, Galaxy Store, and other stores or updaters such as Aurora Store and Obtainium |

Each store decides which updates to offer and install based on its compatibility rules and rollout schedule. See the [device validation results](docs/validation.md) for details by device and version.

## Set up SleepStore

1. Install the signed APK from [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) or [GitHub Releases](https://github.com/OneUI-Mods/SleepStore/releases/latest).
2. In Vector, enable **SleepStore** and add the stores you use to the module’s scope. Configure the scope separately for each Android profile you use.
3. Force-stop and reopen the selected stores once, then check for updates as usual.

To check the connection status, add **SleepStore itself** to the scope. “Framework connected to this app” means Vector loaded the module into the SleepStore settings process. Check Vector to confirm that each store is also in scope for the same profile.

## Update or turn off SleepStore

- **To update**, install the signed APK over your existing copy. Force-stop and reopen the selected stores once if Vector’s hot update doesn’t take effect or if you’re upgrading from 0.2.4 or earlier on Android 17.
- **To turn it off**, disable SleepStore in Vector, then force-stop and reopen the affected stores.

Neither change requires a device restart. SleepStore leaves Android system, SystemUI, and Device Care untouched.

## Crash protection (CrashGuard)

If the same store process crashes on startup three times in a row, SleepStore automatically pauses hooks for that process. The guard counts consecutive failures when each launch is within 10 minutes of the previous one and inspects `ApplicationExitInfo` to avoid false blocks from normal exits. Hooks resume after an update to SleepStore, the affected store, or the OS.

To resume manually, open SleepStore settings, tap **Crash protection → Reset crash guard**, and wait for the reset to sync before restarting the affected store. If the reset is saved only on your device, SleepStore syncs it automatically when the framework reconnects.

## Repair deep sleep

An update from Google Play Store or Galaxy Store can re-enable an app that’s still on the deep sleep list. On Galaxy devices running Android 17, SleepStore can restore its disabled state. **This requires root.**

1. Tap **Repair deep sleep → Check for affected apps** to scan the current profile.
2. Review the list and tap **Restore disabled state**. SleepStore rechecks each app and restores the disabled state only for stopped apps that still qualify.

## Supported languages

Both the app UI and README support **10 languages**:

- Japanese, English, Korean, Simplified Chinese, Traditional Chinese, Russian, Portuguese (Brazil), Indonesian, Turkish, and Spanish

The app follows your system language by default. You can switch between all 10 languages or **System default** at any time using the **in-app language picker** under **About SleepStore → Language**, or through Android 13+ per-app language settings (`localeConfig`).

## Theme and licenses

Both options are under **About SleepStore** in settings.

- Turn on **Material You** to match the app’s colors to your wallpaper using Material 3 Dynamic Color. SleepStore uses its default blue theme when the switch is off or your device doesn’t support dynamic colors.
- Open **Open source licenses** to search the licenses for SleepStore and its libraries in one place. Select an entry to read or copy the license text.

## Startup performance and APK size

SleepStore uses `DexKitProvider` to analyze the Android framework with DexKit and persist the results for each feature. Stores normally reuse those results through `RemotePreferences` at startup. SleepStore rescans only features whose cached results are unavailable or invalid, for example after a system update, a SleepStore update, or a change to the analysis rules.

Release builds use R8 to shrink DEX code and resources, reducing DEX memory use in each process in Vector’s scope. They also keep only the 10 supported locales via `localeFilters`, remove unused resources and metadata, and include native libraries only for `arm64-v8a` to keep the APK small.

## Development and license

[Developer guide](docs/development.md) · [Build environment](docs/build-environment.md) · [Changelog](CHANGELOG.md)

[MIT License](LICENSE) · [Third-party notices](THIRD_PARTY_NOTICES.md) · [OneUI Mods](https://github.com/OneUI-Mods)

## Support development

If this project helps you, consider supporting my work on [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Support development](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
