# SleepStore

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/SleepStore?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/SleepStore/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/SleepStore/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/SleepStore/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/SleepStore?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/SleepStore/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](../README.md) | [English](../README.en.md) | [한국어](README.ko.md) | [简体中文](README.zh-CN.md) | [繁體中文](README.zh-TW.md) | [Русский](README.ru.md) | [Português (Brasil)](README.pt-BR.md) | [Bahasa Indonesia](README.id.md) | **Türkçe** | [Español](README.es.md)

Uygulamaları Samsung’un **Derin uyku modundaki uygulamalar** listesinden çıkarmadan Google Play Store veya Galaxy Store’da güncellemeleri kontrol edin. SleepStore bu uygulamaları yalnızca Vector’da seçtiğiniz mağazalara görünür kılar; Samsung’un arka plan kısıtlamalarını ve elle devre dışı bırakılmış uygulamaların durumunu korur.

[OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [İmzalı APK indir](https://github.com/OneUI-Mods/SleepStore/releases/latest) · [Sorun bildir](https://github.com/OneUI-Mods/SleepStore/issues/new)

## Uyumluluk

| Gereksinim | Ayrıntılar |
| --- | --- |
| Cihaz | Samsung otomatik devre dışı bırakma API’sine sahip Android 15 (`minSdk 35`) veya üzeri Samsung Galaxy (`arm64-v8a`, hedef Android 16 / `targetSdk 36`; Android 15, 16 ve 17 desteklenir) |
| Çerçeve | Vector veya libxposed API 102 destekli başka bir çerçeve |
| Mağazalar | Google Play Store, Galaxy Store ve Aurora Store, Obtainium gibi diğer mağaza/güncelleyiciler |

Güncellemelerin sunulması ve yüklenmesi her mağazanın uyumluluk kurallarına ve kademeli dağıtım takvimine bağlıdır. Cihaz ve sürüm bazlı ayrıntılar için [cihaz doğrulama kayıtlarına](validation.md) bakın.

## İlk kurulum

1. [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) veya [GitHub Releases](https://github.com/OneUI-Mods/SleepStore/releases/latest) üzerinden imzalı APK’yı yükleyin.
2. Vector’da **SleepStore** modülünü etkinleştirin ve kullandığınız mağazaları modül kapsamına ekleyin. Birden fazla Android profili kullanıyorsanız her profil için kapsamı ayrı yapılandırın.
3. Seçilen mağazaları bir kez zorla durdurup yeniden açın ve her zamanki gibi güncellemeleri kontrol edin.

Bağlantı durumunu kontrol etmek için **SleepStore’un kendisini** de kapsama ekleyin. Ayarlar ekranındaki çerçeve bağlantı göstergesi yalnızca SleepStore ayar sürecinin durumunu gösterir; her mağazanın da aynı profilin kapsamında olduğunu Vector’dan doğrulayın.

## Güncelleme veya kapatma

- **Güncellemek için** imzalı APK’yı mevcut sürümün üzerine kurun. Vector’un sıcak güncellemesi devreye girmezse veya Android 17’de 0.2.4 ya da daha eski bir sürümden yükseltiyorsanız seçilen mağazaları bir kez zorla durdurup yeniden açın.
- **Kapatmak için** Vector’da SleepStore’u devre dışı bırakın, ardından ilgili mağazaları zorla durdurup tekrar açın.

Her iki işlem için de cihazı yeniden başlatmanız gerekmez. SleepStore; Android Sistemi, SystemUI ve Cihaz Bakımı süreçlerine dokunmaz.

## Çökme koruması (CrashGuard)

Aynı mağaza süreci başlangıçta art arda üç kez çökerse SleepStore bu süreç için kancaları otomatik olarak duraklatır. Önceki başlatmadan 10 dakika içinde gerçekleşen başlatmalar ardışık sayılır ve normal çıkışların yanlış engellemeye yol açmaması için `ApplicationExitInfo` incelenir. SleepStore, ilgili mağaza veya işletim sistemi güncellendiğinde kancalar otomatik olarak devam eder.

Elle devam ettirmek için SleepStore ayarlarında **Çökme koruması → Çökme korumasını sıfırla** seçeneğine dokunun ve mağazayı yeniden başlatmadan önce senkronizasyonun tamamlanmasını bekleyin. Sıfırlama yalnızca cihazda kaydedildiyse çerçeve yeniden bağlandığında otomatik olarak senkronize edilir.

## Derin uykuyu onar

Android 17 çalıştıran Galaxy cihazlarda Google Play Store veya Galaxy Store üzerinden yapılan bir güncelleme, hâlâ derin uyku listesinde bulunan bir uygulamayı yeniden etkinleştirebilir. SleepStore devre dışı durumunu geri yükleyebilir. **Root erişimi gerektirir.**

1. Mevcut profili taramak için **Derin uykuyu onar → Etkilenen uygulamaları kontrol et** seçeneğine dokunun.
2. Listeyi inceleyin ve **Devre dışı durumunu geri yükle** seçeneğine dokunun. SleepStore her uygulamayı yeniden doğrular ve yalnızca koşulu hâlâ sağlayan durdurulmuş uygulamaları otomatik devre dışı durumuna döndürür.

## Desteklenen diller

Hem uygulama arayüzü hem de README **10 dili** destekler:

- Japonca, İngilizce, Korece, Basitleştirilmiş Çince, Geleneksel Çince, Rusça, Portekizce (Brezilya), Endonezce, Türkçe ve İspanyolca

Uygulama varsayılan olarak sistem dilini kullanır. Ayarlardaki **SleepStore hakkında → Dil** bölümünde yer alan **uygulama içi dil seçici** ile istediğiniz zaman bu 10 dil veya sistem varsayılanı arasında geçiş yapabilir, ayrıca Android 13+ işletim sisteminin **Uygulama dilleri** ayarını (`localeConfig`) kullanabilirsiniz.

## Tema ve lisanslar

Her iki seçenek de ayarlardaki **SleepStore hakkında** bölümündedir.

- Desteklenen cihazlarda Material 3 Dynamic Color ile uygulama renklerini duvar kağıdınıza uydurmak için **Material You** anahtarını açın. Kapalıyken veya desteklenmeyen cihazlarda standart mavi tema kullanılır.
- SleepStore ve kullandığı kütüphanelerin lisanslarını tek bir yerden aramak, okumak veya kopyalamak için **Açık kaynak lisansları** ekranını açın.

## Başlangıç performansı ve APK boyutu

SleepStore, Android çerçevesini özellik bazında DexKit ile analiz etmek ve sonuçları kalıcı önbelleğe yazmak için `DexKitProvider` kullanır. Mağazalar normal başlangıçta sonuçları `RemotePreferences` üzerinden yeniden kullanır; yalnızca sistem güncellemesi, SleepStore güncellemesi veya analiz kurallarındaki değişiklik nedeniyle önbelleği geçersiz kalan özellikler yeniden taranır.

Yayın derlemeleri DEX kodunu ve kaynakları küçültmek için R8 kullanarak Vector kapsamındaki süreçlerde DEX bellek kullanımını azaltır. Ayrıca `localeFilters` ile yalnızca desteklenen 10 dili tutar, gereksiz kaynak ve meta verileri çıkarır ve yerel kütüphaneleri yalnızca `arm64-v8a` ile sınırlar.

## Geliştirme ve lisans

[Geliştirici kılavuzu](development.md) · [Derleme ortamı](build-environment.md) · [Değişiklik günlüğü](../CHANGELOG.md)

[MIT License](../LICENSE) · [Üçüncü taraf bildirimleri](../THIRD_PARTY_NOTICES.md) · [OneUI Mods](https://github.com/OneUI-Mods)

## Geliştirmeye destek olun

Bu projeyi yararlı bulduysanız çalışmalarıma [GitHub Sponsors](https://github.com/sponsors/ryuya0124) üzerinden destek olabilirsiniz.

[![Geliştirmeye destek olun](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
