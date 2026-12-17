# Tabletop Motion Alarm · candidato tecnico e limiti

**NOT_STORE_READY.** Preparazione confinata al release-kit; nessuna nuova firma. [Run INTERNAL 49803278822](https://github.com/riccardopinato/Tabletop-Motion-Alarm/actions/runs/49803278822), [artefatto 17004267253](https://github.com/riccardopinato/Tabletop-Motion-Alarm/actions/runs/49803278822/artifacts/17004267253), sorgente `2fb216fbc2e35f21d7d26b48855128234473e87a`, corrispondente al tree integrato su `aa176c981ad3d5706d6f06a3799c52c4342418b4`. Riuso QA, non candidato Play.

## Riscontri binari sullo ZIP esistente

SHA-256 archivio: `b8fe907b12565bae387651e8458d1f887ff8b752cc8b3da23f9a37eda6787813`.

| Contenuto | Byte | SHA-256 |
|---|---:|---|
| APK INTERNAL | 2160902 | `778857dbbf88306744de5cb9fd185341e996f7e666169a1bca3b506093875ebd` |
| AAB INTERNAL | 4579790 | `e2c78567b28d47e52ab82392a5fe97e5dfb10c2b8c39ec9ebe1352e055810955` |
| AAB BUNDLE-METADATA/com.android.tools.build.libraries/dependencies.pb | 12302 | `e9628dafefba0ceba511c8c61ee6e13912ea0ff7fa17193b8bda82c43639d04a` |

- [x] Manifest APK (AXML) e AAB (base/manifest/AndroidManifest.xml protobuf) decodificati separatamente: 38 elementi ciascuno, package `com.riccardopinato.tabletopalarm`, versione 1.0.0 (5), min API 26, target e compile API 37. README e Gradle coerenti; code 4 è storico.
- [x] 9 richieste di permesso concordi, un solo servizio FGS specialUse e due risorse di backup controllate nel bundle. [Dati e permessi](DATA_SAFETY_SOURCE_MATRIX.md).
- [x] dependencies.pb: 134 coordinate Maven distinte, comprese BOM e varianti, **non** 134 SDK attivi. 119 AndroidX (tra cui biometric 1.1.0 e datastore-preferences 1.2.1), 10 Kotlin/Kotlinx, 2 Okio, 1 Guava listenablefuture, 1 JetBrains annotations, 1 JSpecify. Non risultano SDK di pubblicità, analytics o Play Billing in questo inventario. Non equivale a prova di rete o assenza di ogni possibile flusso.
- Riproduzione: verificare gli hash prima di aprire l'archivio, confrontare `apkanalyzer manifest print` sull'APK e `bundletool dump manifest --module=base` sull'AAB. Per le coordinate: nel protobuf dependencies.pb leggere i record library (campo 1), relativi identificativi Maven (campo 1), quindi gruppo, artefatto e versione (1, 2, 5); contare le triple distinte.

## Gate ancora aperti

- [ ] Approvazione Play di package, versione, firma di upload e Play App Signing; controllare continuità con l'installato. Non riusare l'identità INTERNAL come prova della firma Store.
- [ ] [Sessione fisica, schermate e video FGS](OWNER_QA_AND_FGS.md), secondo dispositivo e verifica distribuzione separata.
- [ ] Privacy pubblica e in-app, traffico, autorizzazioni e comportamento backup/ripristino sul candidato finale; consenso alle dichiarazioni e verifica dei diritti.
- [ ] [Prezzo, test e scheda](PLAY_LISTING_DRAFT.md), QA da Play e autorizzazione esplicita di rilascio. Il merge dei materiali non esegue questi passaggi.
