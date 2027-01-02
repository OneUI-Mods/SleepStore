# SleepStore

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/SleepStore?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/SleepStore/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/SleepStore/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/SleepStore/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/SleepStore?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/SleepStore/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](../README.md) | [English](../README.en.md) | [한국어](README.ko.md) | [简体中文](README.zh-CN.md) | [繁體中文](README.zh-TW.md) | [Русский](README.ru.md) | [Português (Brasil)](README.pt-BR.md) | [Bahasa Indonesia](README.id.md) | [Türkçe](README.tr.md) | **Español**

Mantén tus aplicaciones en la lista de **Aplicaciones en inactividad profunda** de Samsung y sigue comprobando sus actualizaciones en Google Play Store o Galaxy Store. SleepStore hace visibles esas aplicaciones solo para las tiendas que selecciones en Vector, conservando las restricciones en segundo plano de Samsung y el estado de las aplicaciones desactivadas manualmente.

[OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [Descargar APK firmado](https://github.com/OneUI-Mods/SleepStore/releases/latest) · [Informar de un problema](https://github.com/OneUI-Mods/SleepStore/issues/new)

## Compatibilidad

| Requisito | Detalles |
| --- | --- |
| Dispositivo | Samsung Galaxy (`arm64-v8a`) con Android 15 (`minSdk 35`) o posterior y la API de desactivación automática de Samsung (destino Android 16 / `targetSdk 36`; compatible con Android 15, 16 y 17) |
| Framework | Vector u otro framework compatible con libxposed API 102 |
| Tiendas | Google Play Store, Galaxy Store y otras tiendas o actualizadores como Aurora Store y Obtainium |

La disponibilidad y la instalación de actualizaciones dependen de las reglas de compatibilidad y del despliegue gradual de cada tienda. Consulta los detalles por dispositivo y versión en el [registro de validación en dispositivos](validation.md).

## Configuración inicial

1. Instala el APK firmado desde [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) o [GitHub Releases](https://github.com/OneUI-Mods/SleepStore/releases/latest).
2. En Vector, activa **SleepStore** y añade las tiendas que utilices al alcance del módulo. Si usas varios perfiles de Android, configura el alcance por separado en cada perfil.
3. Fuerza la detención de las tiendas seleccionadas una vez, vuélvelas a abrir y comprueba las actualizaciones con normalidad.

Para comprobar el estado de conexión, añade también **el propio SleepStore** al alcance. El indicador de conexión en ajustes muestra únicamente el estado del proceso de SleepStore; verifica en Vector que cada tienda también esté incluida en el alcance del mismo perfil.

## Actualizar o desactivar

- **Para actualizar**, instala el APK firmado sobre tu versión actual. Si la actualización en caliente de Vector no surte efecto o si actualizas desde la versión 0.2.4 o anterior en Android 17, fuerza la detención y vuelve a abrir las tiendas seleccionadas una vez.
- **Para desactivar**, deshabilita SleepStore en Vector y luego fuerza la detención y vuelve a abrir las tiendas afectadas.

Ninguno de estos pasos requiere reiniciar el dispositivo. SleepStore no modifica Android System, SystemUI ni Cuidado del dispositivo.

## Protección contra cierres (CrashGuard)

Si el mismo proceso de una tienda se cierra inesperadamente al iniciar tres veces seguidas, SleepStore pausa automáticamente los hooks para ese proceso. Los fallos se cuentan como consecutivos cuando cada inicio ocurre dentro de los 10 minutos posteriores al anterior, y se inspecciona `ApplicationExitInfo` para evitar falsos bloqueos por cierres normales. Los hooks se reanudan automáticamente tras actualizar SleepStore, la tienda afectada o el sistema operativo.

Para reanudar manualmente, abre los ajustes de SleepStore, toca **Protección contra cierres → Restablecer protección contra cierres** y espera a que finalice la sincronización antes de reiniciar la tienda. Si el restablecimiento solo se guardó localmente, SleepStore lo sincronizará automáticamente al reconectarse con el framework.

## Reparar inactividad profunda

En dispositivos Galaxy con Android 17, una actualización desde Google Play Store o Galaxy Store puede volver a habilitar una aplicación que sigue en la lista de inactividad profunda. SleepStore puede restaurar su estado desactivado. **Requiere acceso root.**

1. Toca **Reparar inactividad profunda → Comprobar aplicaciones afectadas** para analizar el perfil actual.
2. Revisa la lista y toca **Restaurar estado desactivado**. SleepStore vuelve a verificar cada aplicación y restaura la desactivación automática solo en las aplicaciones detenidas que sigan cumpliendo los requisitos.

## Idiomas compatibles

Tanto la interfaz de la aplicación como el README admiten **10 idiomas**:

- Japonés, inglés, coreano, chino simplificado, chino tradicional, ruso, portugués (Brasil), indonesio, turco y español

De forma predeterminada sigue el idioma del sistema. Puedes cambiar entre los 10 idiomas o **Predeterminado del sistema** en cualquier momento mediante el **selector de idioma integrado** en **Acerca de SleepStore → Idioma**, además de ser compatible con los ajustes de **Idiomas de las aplicaciones** de Android 13+ (`localeConfig`).

## Tema y licencias

Ambas opciones están disponibles en **Acerca de SleepStore** dentro de los ajustes.

- Activa **Material You** para adaptar los colores de la aplicación a tu fondo de pantalla mediante Material 3 Dynamic Color en dispositivos compatibles. Cuando está desactivado o el dispositivo no es compatible, se utiliza el tema azul predeterminado.
- Abre **Licencias de código abierto** para buscar en un solo lugar las licencias de SleepStore y sus bibliotecas, leer el texto completo o copiarlo.

## Rendimiento al iniciar y tamaño del APK

SleepStore utiliza `DexKitProvider` para analizar el framework de Android con DexKit por función y guardar los resultados en una caché persistente. En inicios normales, las tiendas reutilizan esos resultados mediante `RemotePreferences`; solo se vuelven a analizar las funciones cuya caché deja de ser válida (por ejemplo, tras una actualización del sistema, de SleepStore o de las reglas de análisis).

Las compilaciones de lanzamiento usan R8 para reducir el código DEX y los recursos, disminuyendo el uso de memoria DEX en cada proceso incluido en el alcance de Vector. Además, conservan solo los 10 idiomas compatibles mediante `localeFilters`, eliminan recursos y metadatos innecesarios e incluyen bibliotecas nativas únicamente para `arm64-v8a`.

## Desarrollo y licencia

[Guía de desarrollo](development.md) · [Entorno de compilación](build-environment.md) · [Historial de cambios](../CHANGELOG.md)

[MIT License](../LICENSE) · [Avisos de terceros](../THIRD_PARTY_NOTICES.md) · [OneUI Mods](https://github.com/OneUI-Mods)

## Apoya el desarrollo

Si este proyecto te resulta útil, puedes apoyar mi trabajo a través de [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Apoya el desarrollo](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
