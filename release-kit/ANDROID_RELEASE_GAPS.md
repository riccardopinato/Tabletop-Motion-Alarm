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

## Candidato sorgente code 6 · aggiornamento 23/12/2026

Source `76fa2a1daf3dfe9524d9bf9cf67ddea226dafe4d`, 1.0.0 (6), minSdk 26, targetSdk/compileSdk 37. [Development checks 51339318772](https://github.com/riccardopinato/Tabletop-Motion-Alarm/actions/runs/51339318772) verdi (test, lintRelease, assembleDebug, assembleRelease, bundleRelease). [Artefatto 17665059750](https://github.com/riccardopinato/Tabletop-Motion-Alarm/actions/runs/51339318772/artifacts/17665059750) contiene solo il resoconto DEX source-only, non l'APK/AAB. Il precedente pacchetto code 5 sopra resta evidenza storica: non include le nuove funzioni code 6.

Percorso INTERNAL esistente: `build-internal.yml` manuale su main protetto, actor/titolare autorizzato, SHA sorgente esatto, massimo versionCode precedente confermato, CI latest green; costruzione unsigned e firma isolata con certificato storico. Canary di custodia privata richiesto prima dell'accesso alla chiave. Al 23/12 non ancora eseguito: il percorso richiedeva protezione main, configurazione/autorizzazione del canale privato secondo Factory e conferma del massimo storico (code 6 richiede massimo < 6). Non usare il code 5 come prova di aggiornamento o del widget/blocco code 6.

## Evidenze storiche INTERNAL code 6 e code 7

- Code 6: sorgente `ff6987f83463ff1a506d503edcaf01aa4d0afa89`, [run INTERNAL 51571714670](https://github.com/riccardopinato/Tabletop-Motion-Alarm/actions/runs/51571714670) completato con successo il 24/12/2026, firma storica verificata e deposito privato tramite canary. ZIP privato: SHA-256 `712fea01a2d59ecbd4bfcfa7fb2b081ebec674de1d70403e87a4b97de3a0343d`. È un candidato INTERNAL storico, non contiene #28; questa voce riporta le prove del run, non un nuovo collaudo fisico.
- **Code 7 · INTERNAL historical candidate (25/12/2026).** Code 7, source `23bf4c1457cae89de6f8b46e5755a3d6506ace53`, `com.riccardopinato.tabletopalarm`, 1.0.0 (7), minSdk 26 / targetSdk 37. [Development checks 51721458099](https://github.com/riccardopinato/Tabletop-Motion-Alarm/actions/runs/51721458099) and [Build signed INTERNAL 51722096834](https://github.com/riccardopinato/Tabletop-Motion-Alarm/actions/runs/51722096834) SUCCESS on the exact source. Historical certificate SHA-256 `0ECAF920E114037CDC090E30950A130439A3F2E4FFE66F486EE41739F2BBA654`; APK 2,361,298 bytes SHA-256 `db73cd45c9c30b31a9dd52f8152d5025cc4017e73eaaa1a14068068cbd1fd964`; AAB 4,658,163 bytes SHA-256 `7a10826bc44b5fbd6aed7b7041a51da3d62d280c10bbb884bc718eff2768a79f`. Both hashes recomputed from actual privately retrieved bytes. Verified receipt: APK/AAB signer, zipalign 16 KiB, eight native ELF libraries and PAGE_ALIGNMENT_16K, matching signed/unsigned native payload. Store upload=false; physical QA=NOT_VERIFIED. No private vault URL, token or artifact bytes are disclosed.
- #28 onboarding, dashboard e status localizzati inclusi; nessun PASS su device ereditato dal code 6. Il massimo **documentato** al 25/12 era 7; per eventuali futuri candidati occorre riconciliare il massimo effettivamente installato, distribuito o riservato. Non riutilizzare versionCode su sorgente differente.
- La firma privata di code 7 non richiedeva un altro build per il collaudo allora previsto; per verifiche storiche usare esattamente l'APK sopra e verificare certificato/package/versione prima del tentativo di aggiornamento. Il run non è evidenza di Play App Signing, Store acceptance o backup/restauro fisico. [Matrice dati](DATA_SAFETY_SOURCE_MATRIX.md).
- Alla data del code 7 rimanevano aperti screenshot reali, policy HTTPS e allineamento in-app, prove fisiche e Play. Code 6 e 7 sono ora storici; non sostituiscono il candidato più recente.

## Gate ancora aperti

- [ ] Approvazione Play di package, versione, firma di upload e Play App Signing; controllare continuità con l'installato. Non riusare l'identità INTERNAL come prova della firma Store.
- [ ] [Sessione fisica, schermate e video FGS](OWNER_QA_AND_FGS.md), secondo dispositivo e verifica distribuzione separata.
- [ ] Privacy pubblica e in-app, traffico, autorizzazioni e comportamento backup/ripristino sul candidato finale; consenso alle dichiarazioni e verifica dei diritti.
- [ ] [Prezzo, test e scheda](PLAY_LISTING_DRAFT.md), QA da Play e autorizzazione esplicita di rilascio. Il merge dei materiali non esegue questi passaggi.

## INTERNAL code 8 — candidato privato attuale (27/12/2026)

Code 8, `com.riccardopinato.tabletopalarm`, 1.0.0 (8), min API 26, target API 37; esatto source `476d5973cf37647e5f38a780b1b4fa582c47dc4a`. [Development checks 52116502050](https://github.com/riccardopinato/Tabletop-Motion-Alarm/actions/runs/52116502050) SUCCESS (testDebugUnitTest FROM-CACHE, build positiva); [qualificazione privata 52116870470](https://github.com/riccardopinato/Tabletop-Motion-Alarm/actions/runs/52116870470) SUCCESS e [run firma INTERNAL 52117039691](https://github.com/riccardopinato/Tabletop-Motion-Alarm/actions/runs/52117039691) SUCCESS, con firma storica `0ECAF920E114037CDC090E30950A130439A3F2E4FFE66F486EE41739F2BBA654`, zipalign 16 KiB, otto librerie native e PAGE_ALIGNMENT_16K riportati nei log. Consegna privata effettuata; nessun APK/AAB pubblico, nessun nuovo riscontro sui byte in questa riconciliazione documentale. Store upload=false; prove fisiche code 8 NOT_VERIFIED. Le impronte binarie dei code 5–7 sopra restano esclusivamente storiche.

Il massimo documentato è almeno 8. Il preflight commerciale impone CODE > PREVIOUS_MAX, compresi i code INTERNAL già distribuiti: non riusare code 8 come nuovo candidato commerciale. Il prossimo code dovrà essere superiore al massimo effettivamente installato, distribuito, caricato o riservato, dopo verifica e specifica autorizzazione. Il blocco COMMERCIAL_CUSTODY_QUALIFICATION_HOLD resta invariato; nessun nuovo signer, qualifica commerciale, upload o pubblicazione. [Handoff commerciale](PLAY_UPLOAD_OWNER_HANDOFF.md).
