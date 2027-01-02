# SleepStore

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/SleepStore?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/SleepStore/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/SleepStore/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/SleepStore/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/SleepStore?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/SleepStore/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](../README.md) | [English](../README.en.md) | [한국어](README.ko.md) | [简体中文](README.zh-CN.md) | [繁體中文](README.zh-TW.md) | [Русский](README.ru.md) | **Português (Brasil)** | [Bahasa Indonesia](README.id.md) | [Türkçe](README.tr.md) | [Español](README.es.md)

Mantenha seus apps na lista de **Apps em suspensão profunda** da Samsung e ainda verifique atualizações na Google Play Store ou na Galaxy Store. O SleepStore torna esses apps visíveis apenas para as lojas selecionadas no Vector, preservando as restrições em segundo plano da Samsung e o estado dos apps desativados manualmente.

[OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [Baixar APK assinado](https://github.com/OneUI-Mods/SleepStore/releases/latest) · [Relatar um problema](https://github.com/OneUI-Mods/SleepStore/issues/new)

## Compatibilidade

| Requisito | Detalhes |
| --- | --- |
| Dispositivo | Samsung Galaxy (`arm64-v8a`) com Android 15 (`minSdk 35`) ou superior e API de desativação automática da Samsung (destino Android 16 / `targetSdk 36`; compatível com Android 15, 16 e 17) |
| Framework | Vector ou outro framework com suporte à libxposed API 102 |
| Lojas | Google Play Store, Galaxy Store e outras lojas ou atualizadores como Aurora Store e Obtainium |

A oferta e a instalação de atualizações seguem as regras de compatibilidade e o cronograma de liberação de cada loja. Veja os detalhes por dispositivo e versão nos [resultados de validação em dispositivos](validation.md).

## Configuração inicial

1. Instale o APK assinado pelo [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) ou pelo [GitHub Releases](https://github.com/OneUI-Mods/SleepStore/releases/latest).
2. No Vector, ative o **SleepStore** e adicione as lojas que você usa ao escopo do módulo. Se usar vários perfis do Android, configure o escopo em cada perfil.
3. Force a parada das lojas selecionadas uma vez, abra-as novamente e verifique atualizações normalmente.

Para verificar o status da conexão, adicione também o **próprio SleepStore** ao escopo. O indicador de conexão nas configurações reflete apenas o processo de configurações do SleepStore; confirme no Vector se cada loja também está no escopo do mesmo perfil.

## Atualizar ou desativar

- **Para atualizar**, instale o APK assinado sobre a versão atual. Force a parada e reabra as lojas selecionadas caso a atualização a quente do Vector não entre em vigor ou se você estiver atualizando a partir da versão 0.2.4 ou anterior no Android 17.
- **Para desativar**, desmarque o SleepStore no Vector e depois force a parada e reabra as lojas afetadas.

Nenhuma das operações exige reiniciar o dispositivo. O SleepStore não modifica o sistema Android, o SystemUI nem a Assistência do aparelho.

## Proteção contra falhas (CrashGuard)

Se o mesmo processo de loja travar na inicialização três vezes seguidas, o SleepStore pausa automaticamente os hooks para esse processo. Falhas são consideradas consecutivas quando cada inicialização ocorre em até 10 minutos após a anterior, e o `ApplicationExitInfo` é verificado para evitar bloqueios indevidos em encerramentos normais. Os hooks voltam automaticamente após uma atualização do SleepStore, da loja afetada ou do sistema.

Para retomar manualmente, abra as configurações do SleepStore, toque em **Proteção contra falhas → Redefinir proteção contra falhas** e aguarde a sincronização antes de reiniciar a loja. Se a redefinição for salva apenas no dispositivo, o SleepStore sincroniza automaticamente assim que o framework reconectar.

## Reparar suspensão profunda

No Android 17 em dispositivos Galaxy, uma atualização pela Google Play Store ou Galaxy Store pode reativar um app que ainda está na lista de suspensão profunda. O SleepStore pode restaurar o estado desativado. **Requer acesso root.**

1. Toque em **Reparar suspensão profunda → Verificar apps afetados** para analisar o perfil atual.
2. Revise a lista e toque em **Restaurar estado desativado**. O SleepStore revalida cada app e restaura a desativação automática apenas para os apps parados que ainda atendem aos critérios.

## Idiomas suportados

A interface do app e o README oferecem suporte a **10 idiomas**:

- Japonês, inglês, coreano, chinês simplificado, chinês tradicional, russo, português (Brasil), indonésio, turco e espanhol

Por padrão, o app acompanha o idioma do sistema. Você pode alternar entre os 10 idiomas ou **Padrão do sistema** a qualquer momento usando o **seletor de idioma integrado** em **Sobre o SleepStore → Idioma**, além do suporte nativo à configuração de **Idiomas do app** do Android 13+ (`localeConfig`).

## Tema e licenças

Ambas as opções ficam em **Sobre o SleepStore** nas configurações.

- Ative o **Material You** para adaptar as cores do app ao seu papel de parede usando Material 3 Dynamic Color em dispositivos compatíveis. Quando desativado ou sem suporte, o app usa o tema azul padrão.
- Abra **Licenças de código aberto** para pesquisar as licenças do SleepStore e de suas bibliotecas em um só lugar, ler o texto completo e copiá-lo.

## Desempenho na inicialização e tamanho do APK

O SleepStore usa o `DexKitProvider` para analisar o framework Android com o DexKit por recurso e armazenar os resultados em cache persistente. Na inicialização normal das lojas, os resultados são reutilizados via `RemotePreferences`; apenas os recursos cujo cache ficou inválido (por exemplo, após atualização do sistema, do SleepStore ou das regras de análise) são reanalisados.

As compilações de lançamento usam R8 para reduzir o código DEX e os recursos, diminuindo o uso de memória DEX nos processos do escopo do Vector. Elas também mantêm apenas os 10 idiomas suportados via `localeFilters`, removem recursos e metadados desnecessários e incluem bibliotecas nativas somente para `arm64-v8a`.

## Desenvolvimento e licença

[Guia para desenvolvedores](development.md) · [Ambiente de compilação](build-environment.md) · [Registro de alterações](../CHANGELOG.md)

[MIT License](../LICENSE) · [Avisos de terceiros](../THIRD_PARTY_NOTICES.md) · [OneUI Mods](https://github.com/OneUI-Mods)

## Apoie o desenvolvimento

Se este projeto é útil para você, considere apoiar meu trabalho pelo [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Apoie o desenvolvimento](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
