# SleepStore

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/SleepStore?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/SleepStore/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/SleepStore/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/SleepStore/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/SleepStore?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/SleepStore/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](../README.md) | [English](../README.en.md) | [한국어](README.ko.md) | **简体中文** | [繁體中文](README.zh-TW.md) | [Русский](README.ru.md) | [Português (Brasil)](README.pt-BR.md) | [Bahasa Indonesia](README.id.md) | [Türkçe](README.tr.md) | [Español](README.es.md)

无需将应用移出三星 Galaxy 的**深度休眠应用**列表，即可在 Google Play 商店或三星应用商店中检查更新。SleepStore 仅向你在 Vector 中选择的商店显示这些应用，同时保留三星的后台限制以及手动停用应用的状态。

[OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [下载已签名 APK](https://github.com/OneUI-Mods/SleepStore/releases/latest) · [反馈问题](https://github.com/OneUI-Mods/SleepStore/issues/new)

## 兼容环境

| 项目 | 说明 |
| --- | --- |
| 设备 | 搭载三星自动停用 API 的 Android 15（`minSdk 35`）及以上 Galaxy 设备（`arm64-v8a`，目标 Android 16 / `targetSdk 36`，支持 Android 15 / 16 / 17） |
| 框架 | Vector 或其他支持 libxposed API 102 的框架 |
| 支持商店 | Google Play 商店、三星应用商店（Galaxy Store），以及 Aurora Store、Obtainium 等商店与更新工具 |

具体能否提供并安装更新取决于各商店的兼容性规则与分阶段推送策略。各机型与系统版本的实测记录请参阅[真机验证记录](validation.md)。

## 初次配置

1. 从 [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) 或 [GitHub Releases](https://github.com/OneUI-Mods/SleepStore/releases/latest) 安装已签名 APK。
2. 在 Vector 中启用 **SleepStore**，并将需要使用的商店加入模块作用域。如果使用了多个 Android 配置文件，请分别为每个配置文件设置作用域。
3. 强行停止目标商店一次并重新打开，然后像往常一样检查更新。

如需查看连接状态，请同时将 **SleepStore 自身** 加入作用域。设置页中的框架连接状态仅反映 SleepStore 自身进程的连接情况；请在 Vector 中确认目标商店也已加入同一配置文件的作用域。

## 更新与停用

- **更新**：直接覆盖安装已签名 APK。如果 Vector 热更新未生效，或在 Android 17 上从 0.2.4 及更早版本升级，请强行停止目标商店一次并重新打开。
- **停用**：在 Vector 中禁用 SleepStore，然后强行停止并重新打开受影响的商店。

上述操作均无需重启设备。SleepStore 不会 Hook Android 系统、SystemUI 或设备维护。

## 崩溃保护（CrashGuard）

如果同一商店进程在启动后连续崩溃 3 次，SleepStore 将自动暂停对该进程的 Hook。两次启动间隔在 10 分钟以内会计为连续崩溃，并通过检查 `ApplicationExitInfo` 避免普通退出导致误拦截。当 SleepStore、目标商店或系统更新后，Hook 会自动恢复。

如需手动恢复，请在 SleepStore 设置中点击 **崩溃保护 → 重置崩溃保护**，待同步完成后再重启目标商店。如果重置仅保存在本机，框架重新连接后会自动完成同步。

## 修复深度休眠状态

在运行 Android 17 的 Galaxy 设备上，通过 Google Play 商店或三星应用商店更新后，仍处于深度休眠列表中的应用可能会被重新启用。SleepStore 可以将其恢复为停用状态。**此功能需要 root 权限。**

1. 点击 **修复深度休眠 → 检查受影响的应用** 扫描当前配置文件。
2. 确认列表后点击 **恢复停用状态**。执行前会再次校验，仅将仍符合条件且已停止运行的应用恢复为自动停用状态。

## 支持语言

应用界面与 README 均支持 **10 种语言**：

- 日语、英语、韩语、简体中文、繁体中文、俄语、葡萄牙语（巴西）、印度尼西亚语、土耳其语、西班牙语

默认跟随系统语言。你可以随时在设置中的 **关于 SleepStore → 语言** 内通过**应用内语言选择器**切换这 10 种语言或“跟随系统”，同时也支持 Android 13 及以上系统的**应用语言**设置（`localeConfig`）。

## 主题与许可证

两项设置均位于设置页的 **关于 SleepStore** 中。

- 开启 **Material You** 后，支持的设备会通过 Material 3 动态取色匹配壁纸配色；关闭或设备不支持时使用默认蓝色主题。
- 在 **开源许可证** 中可一站式搜索 SleepStore 本体及所有依赖库的许可证，点开条目即可查看或复制全文。

## 启动性能与 APK 体积

SleepStore 通过 `DexKitProvider` 使用 DexKit 按功能分析 Android 框架并将结果持久化缓存。商店正常启动时经由 `RemotePreferences` 直接复用缓存结果，仅在系统更新、SleepStore 更新或分析规则变化导致缓存失效时重新分析对应功能。

发布版启用 R8 缩减 DEX 代码与资源，降低 Vector 作用域内各进程的 DEX 内存占用；同时通过 `localeFilters` 仅保留支持的 10 种语言，剔除无用资源与元数据，并仅打包 `arm64-v8a` 原生库以保持精简体积。

## 开发与许可证

[开发者指南](development.md) · [构建环境](build-environment.md) · [更新日志](../CHANGELOG.md)

[MIT License](../LICENSE) · [第三方声明](../THIRD_PARTY_NOTICES.md) · [OneUI Mods](https://github.com/OneUI-Mods)

## 支持开发

如果这个项目对你有帮助，欢迎通过 [GitHub Sponsors](https://github.com/sponsors/ryuya0124) 支持我的开发工作。

[![支持开发](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
