# SleepStore

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/SleepStore?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/SleepStore/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/SleepStore/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/SleepStore/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/SleepStore?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/SleepStore/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%2B-168454?style=flat-square&logo=android&logoColor=white)

**日本語** | [English](README.en.md) | [한국어](docs/README.ko.md) | [简体中文](docs/README.zh-CN.md) | [繁體中文](docs/README.zh-TW.md) | [Русский](docs/README.ru.md) | [Português (Brasil)](docs/README.pt-BR.md) | [Bahasa Indonesia](docs/README.id.md) | [Türkçe](docs/README.tr.md) | [Español](docs/README.es.md)

Galaxy の **ディープスリープ中のアプリ** を一覧から外さずに、Google Play ストアや Galaxy Store で更新を確認できます。SleepStore は Vector で選んだストアにだけ対象アプリを表示し、Samsung のバックグラウンド制限と手動で無効にしたアプリの状態を維持します。

[OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [署名済み APK をダウンロード](https://github.com/OneUI-Mods/SleepStore/releases/latest) · [不具合を報告](https://github.com/OneUI-Mods/SleepStore/issues/new)

## 対応環境

| 項目 | 対応内容 |
| --- | --- |
| 端末 | Samsung の自動無効化 API を搭載した Android 15（`minSdk 35`）以降の Galaxy（`arm64-v8a`、ターゲットは Android 16 / `targetSdk 36`、Android 15／16／17 対応） |
| フレームワーク | Vector など、libxposed API 102 に対応したもの |
| 対象ストア | Google Play ストア、Galaxy Store のほか、Aurora Store や Obtainium などのストア・更新アプリ |

更新の提供やインストールは、互換性や段階配信など、各ストアの条件に従います。端末やバージョンごとの確認内容は[実機検証の記録](docs/validation.md)を参照してください。

## 初回設定

1. [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) または [GitHub Releases](https://github.com/OneUI-Mods/SleepStore/releases/latest) から署名済み APK をインストールします。
2. Vector で **SleepStore** を有効にし、利用するストアをモジュールの適用範囲に追加します。複数の Android プロファイルを使う場合は、プロファイルごとに設定します。
3. 対象ストアを一度強制停止して開き直し、普段どおり更新を確認します。

接続状態を確認するには、適用範囲に **SleepStore 自身** も追加します。設定画面の「このアプリとフレームワークが接続済み」は、SleepStore 自身の接続状態だけを示します。対象ストアも同じプロファイルの適用範囲に入っているか、Vector で確認してください。

## 更新・停止

- **更新するには**、署名済み APK を上書きインストールします。Vector のホット更新が反映されない場合や、Android 17 で 0.2.4 以前から更新する場合は、対象ストアを一度強制停止して開き直します。
- **停止するには**、Vector で SleepStore を無効にしてから、対象ストアを強制停止して開き直します。

いずれも端末の再起動は不要です。Android システム、SystemUI、デバイスケアはフックの対象外です。

## クラッシュ保護（CrashGuard）

対象ストアの同じプロセスが起動直後に 3 回連続でクラッシュすると、SleepStore はそのプロセスへのフックを自動停止します。前回の起動から 10 分以内に再起動した場合に連続と判定し、`ApplicationExitInfo` で終了理由を確認することで通常終了による誤検知を防ぎます。SleepStore、対象ストア、OS のいずれかが更新されると、フックが再開します。

手動で再開するには、SleepStore の設定で **クラッシュ保護 → クラッシュ保護をリセット** をタップしてください。端末への保存のみ完了した場合は、フレームワークへの再接続時に自動で同期されます。同期が完了してから対象ストアを再起動してください。

## 自動無効化の修復

Android 17 の Galaxy では、Google Play ストアや Galaxy Store での更新後に、ディープスリープの一覧に残ったまま有効になったアプリを修復できます。**root 権限が必要です。**

1. **ディープスリープを修復 → 修復対象を確認** をタップして、現在のプロファイルを調べます。
2. 一覧を確認し、**無効状態に戻す** をタップします。再確認時も条件を満たす停止中のアプリだけを自動無効化の状態に戻します。

## 対応言語

アプリ UI と README は以下の **全 10 言語** に対応しています。

- 日本語、English、한국어、简体中文、繁體中文、Русский、Português (Brasil)、Bahasa Indonesia、Türkçe、Español

初期設定では端末の言語に従います。設定画面の **SleepStore について → 言語** にある **アプリ内言語ピッカー** からいつでも 10 言語または「端末の設定に合わせる」を切り替えられるほか、Android 13 以降の OS 設定（**アプリごとの言語**）にも対応しています。

## テーマとライセンス

設定画面の **SleepStore について** から利用できます。

- **Material You** をオンにすると、対応端末では Material 3 の Dynamic Color で壁紙に合わせた配色になります。オフにした場合や非対応端末では、標準のブルーテーマを使います。
- **オープンソースライセンス** では、SleepStore 本体と使用ライブラリのライセンスをまとめて検索できます。項目を開くと、本文を閲覧・コピーできます。

## 起動時の負荷と APK サイズ

SleepStore は DexKit で Android のフレームワークを機能ごとに解析し、`DexKitProvider` が結果を永続キャッシュに保存します。通常のストア起動時は `RemotePreferences` 経由で結果を再利用します。システムや SleepStore の更新、解析ルールの変更などでキャッシュが使えなくなった機能だけを再解析します。

配布版では R8 で DEX とリソースを縮小し、Vector の適用範囲に含まれる各プロセスの DEX メモリ使用量を抑えています。さらに、`localeFilters` で対応する 10 言語のみを保持して不要なリソースとメタデータを除外し、ネイティブライブラリを `arm64-v8a` に絞って APK を小さくしています。

## 開発・ライセンス

[開発者向けガイド](docs/development.md) · [ビルド環境](docs/build-environment.md) · [変更履歴](CHANGELOG.md)

[MIT License](LICENSE) · [第三者ライセンス](THIRD_PARTY_NOTICES.md) · [OneUI Mods](https://github.com/OneUI-Mods)

## 開発を応援する

このプロジェクトが役に立ったら、[GitHub Sponsors](https://github.com/sponsors/ryuya0124) で開発を応援していただけるとうれしいです。

[![開発を応援する](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
