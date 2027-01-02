# SleepStore

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/SleepStore?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/SleepStore/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/SleepStore/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/SleepStore/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/SleepStore?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/SleepStore/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](../README.md) | [English](../README.en.md) | **한국어** | [简体中文](README.zh-CN.md) | [繁體中文](README.zh-TW.md) | [Русский](README.ru.md) | [Português (Brasil)](README.pt-BR.md) | [Bahasa Indonesia](README.id.md) | [Türkçe](README.tr.md) | [Español](README.es.md)

Galaxy의 **초절전 상태 앱** 목록에서 앱을 제거하지 않고도 Google Play 스토어 및 Galaxy Store에서 업데이트를 확인할 수 있습니다. SleepStore는 Vector에서 선택한 스토어에만 대상 앱을 표시하며, Samsung의 백그라운드 제한과 수동으로 사용 중지한 앱의 상태는 그대로 유지합니다.

[OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [서명된 APK 다운로드](https://github.com/OneUI-Mods/SleepStore/releases/latest) · [문제 신고](https://github.com/OneUI-Mods/SleepStore/issues/new)

## 지원 환경

| 항목 | 지원 내용 |
| --- | --- |
| 기기 | Samsung 자동 비활성화 API를 탑재한 Android 15(`minSdk 35`) 이상 Galaxy (`arm64-v8a`, 대상 Android 16 / `targetSdk 36`, Android 15/16/17 지원) |
| 프레임워크 | Vector 등 libxposed API 102를 지원하는 프레임워크 |
| 대상 스토어 | Google Play 스토어, Galaxy Store 및 Aurora Store, Obtainium 등 기타 스토어·업데이터 |

업데이트 제공 및 설치는 호환성 규칙이나 단계적 배포 등 각 스토어의 정책을 따릅니다. 기기 및 버전별 확인 내역은 [실기기 검증 기록](validation.md)을 참고하세요.

## 초기 설정

1. [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) 또는 [GitHub Releases](https://github.com/OneUI-Mods/SleepStore/releases/latest)에서 서명된 APK를 설치합니다.
2. Vector에서 **SleepStore**를 활성화하고 사용할 스토어를 모듈 적용 범위에 추가합니다. 여러 Android 프로필을 사용하는 경우 프로필마다 설정하세요.
3. 선택한 스토어를 한 번 강제 종료한 뒤 다시 열고 평소처럼 업데이트를 확인합니다.

연결 상태를 확인하려면 적용 범위에 **SleepStore 자체**도 추가하세요. 설정 화면의 프레임워크 연결 상태는 SleepStore 앱 프로세스의 연결 여부만 표시합니다. 각 스토어도 동일한 프로필의 적용 범위에 포함되어 있는지 Vector에서 확인하세요.

## 업데이트 및 중지

- **업데이트하려면** 서명된 APK를 덮어씌워 설치합니다. Vector의 핫 업데이트가 반영되지 않거나 Android 17에서 0.2.4 이전 버전에서 업그레이드하는 경우 대상 스토어를 한 번 강제 종료한 뒤 다시 여세요.
- **중지하려면** Vector에서 SleepStore를 비활성화한 다음 대상 스토어를 강제 종료하고 다시 엽니다.

두 작업 모두 기기 재부팅이 필요하지 않습니다. SleepStore는 Android 시스템, SystemUI, 디바이스 케어를 후킹하지 않습니다.

## 충돌 보호(CrashGuard)

동일한 스토어 프로세스가 시작 직후 3회 연속 충돌하면 SleepStore가 해당 프로세스의 후킹을 자동으로 일시 중지합니다. 이전 실행으로부터 10분 이내에 재실행된 경우 연속으로 간주하며, `ApplicationExitInfo`로 종료 사유를 확인하여 정상 종료로 인한 오탐을 방지합니다. SleepStore, 대상 스토어 또는 OS가 업데이트되면 후킹이 자동으로 재개됩니다.

수동으로 재개하려면 SleepStore 설정에서 **충돌 보호 → 충돌 보호 재설정**을 탭한 뒤 동기화가 완료되면 대상 스토어를 다시 실행하세요. 기기에만 저장된 경우 프레임워크가 다시 연결될 때 자동으로 동기화됩니다.

## 초절전 상태 복구

Android 17 Galaxy에서는 Google Play 스토어 또는 Galaxy Store에서 업데이트한 뒤 초절전 목록에 남아 있는데도 활성화 상태로 바뀐 앱을 복구할 수 있습니다. **루트 권한이 필요합니다.**

1. **초절전 복구 → 대상 앱 확인**을 탭해 현재 프로필을 검사합니다.
2. 목록을 확인하고 **비활성 상태로 복원**을 탭합니다. 다시 확인하여 조건을 충족하는 중지된 앱만 자동 비활성화 상태로 되돌립니다.

## 지원 언어

앱 UI와 README 모두 **10개 언어**를 지원합니다.

- 일본어, 영어, 한국어, 중국어 간체, 중국어 번체, 러시아어, 포르투갈어(브라질), 인도네시아어, 튀르키예어, 스페인어

기본값은 시스템 언어를 따릅니다. 설정 화면의 **SleepStore 정보 → 언어**에 있는 **앱 내 언어 선택기**에서 언제든 10개 언어 또는 시스템 기본값으로 전환할 수 있으며, Android 13 이상 OS의 **앱별 언어** 설정(`localeConfig`)도 지원합니다.

## 테마 및 라이선스

두 항목 모두 설정의 **SleepStore 정보**에서 이용할 수 있습니다.

- **Material You**를 켜면 지원 기기에서 Material 3 Dynamic Color로 배경화면에 맞춘 배색이 적용됩니다. 끄거나 미지원 기기에서는 기본 블루 테마를 사용합니다.
- **오픈소스 라이선스**에서 SleepStore 본체와 사용 라이브러리의 라이선스를 한곳에서 검색하고 전문을 열람·복사할 수 있습니다.

## 시작 성능 및 APK 크기

SleepStore는 `DexKitProvider`를 통해 DexKit으로 Android 프레임워크를 기능별로 분석하고 결과를 영구 캐시에 저장합니다. 일반적인 스토어 실행 시에는 `RemotePreferences`를 통해 캐시 결과를 재사용하며, 시스템·SleepStore 업데이트나 분석 규칙 변경 등으로 캐시가 무효화된 기능만 다시 분석합니다.

릴리스 빌드는 R8으로 DEX 코드와 리소스를 축소해 Vector 적용 범위 내 각 프로세스의 DEX 메모리 사용량을 줄입니다. 또한 `localeFilters`로 지원하는 10개 언어만 유지하고 불필요한 리소스·메타데이터를 제거하며 네이티브 라이브러리를 `arm64-v8a`로 제한해 APK 크기를 최소화했습니다.

## 개발 및 라이선스

[개발자 가이드](development.md) · [빌드 환경](build-environment.md) · [변경 이력](../CHANGELOG.md)

[MIT License](../LICENSE) · [서드파티 고지](../THIRD_PARTY_NOTICES.md) · [OneUI Mods](https://github.com/OneUI-Mods)

## 개발 후원하기

이 프로젝트가 도움이 되었다면 [GitHub Sponsors](https://github.com/sponsors/ryuya0124)를 통해 개발을 후원해 주세요.

[![개발 후원하기](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
