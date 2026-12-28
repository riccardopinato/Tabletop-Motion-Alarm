# Tabletop Motion Alarm · dati e permessi

**NOT_VERIFIED lato Store.** Confronto tra sorgente `aa176c981ad3d5706d6f06a3799c52c4342418b4` e [APK/AAB INTERNAL code 5](ANDROID_RELEASE_GAPS.md); non è un'analisi di traffico né il modulo approvato. Percorsi Kotlin da `app/src/main/java/com/riccardopinato/tabletopalarm/`.

## Delta sorgente code 8 · 27/12/2026

Source `476d5973cf37647e5f38a780b1b4fa582c47dc4a`, private INTERNAL [run 52117039691](https://github.com/riccardopinato/Tabletop-Motion-Alarm/actions/runs/52117039691). Confronto sorgente con code 7 `23bf4c1457cae89de6f8b46e5755a3d6506ace53`: nessuna modifica al manifest app, alle regole XML di backup o alle dipendenze; cambia versionCode. EventRepository: parser strict, FIFO, AtomicFile e readback dello stato committato prima della pubblicazione UI; conserva eventi illeggibili e non li tratta come cronologia vuota, trattiene add/clear, segnala historyUnavailable/clearFailed. Nessun nuovo dato o limite di conservazione introdotto (MAX_EVENTS=200). Fonte: data/EventRepository.kt, ui/screens/EventsScreen.kt, test EventRepositoryOrderingTest. [Development checks 52116502050](https://github.com/riccardopinato/Tabletop-Motion-Alarm/actions/runs/52116502050) SUCCESS con testDebugUnitTest FROM-CACHE. Questa è riconciliazione sorgente; l'evidenza binaria di code 7 sotto è storica. L'identità di tre risorse compilate del code 8 è verificata separatamente qui sotto; comportamento OEM, traffico, candidato commerciale e Data Safety PASS restano non verificati.

## Riscontro binario mirato del candidato INTERNAL code 8 · 28/12/2026

Riuso delle prove già effettuate sullo ZIP privato esatto del run [52117039691](https://github.com/riccardopinato/Tabletop-Motion-Alarm/actions/runs/52117039691), source `476d5973cf37647e5f38a780b1b4fa582c47dc4a`. CRC ZIP e SHA-256 APK/AAB verificati dai byte, non dal solo receipt. L’AAB INTERNAL (4.662.707 byte) ha SHA-256 `6e36bc5725d7b7227054a93aa6471690f4c8772dd323e670f81bb934dd1a75f7`. I tre elementi del bundle che seguono sono risultati byte-identici alle risorse già ispezionate del code 7:

- `BUNDLE-METADATA/com.android.tools.build.libraries/dependencies.pb`: 12.302 byte, SHA-256 `e9628dafefba0ceba511c8c61ee6e13912ea0ff7fa17193b8bda82c43639d04a`.
- `base/res/xml/backup_rules.xml`: SHA-256 `0c80458b890dfbff4fa49ba31a20e9237208e9232bae2f7692881aab73fc3193`.
- `base/res/xml/data_extraction_rules.xml`: SHA-256 `4ab24da426782b1fa53dfa6054b95ef67f782c2f1aa7e75f8d790caa5c88225a`.

Questa equivalenza sostiene il riuso della precedente decodifica delle sole dipendenze e regole di backup per il code 8 effettivamente consegnato. Non è un confronto completo dei manifest compilati, non prova un backup/ripristino reale, i flussi runtime, una dichiarazione Console o identità di un futuro AAB commerciale. Non promuove alcun gate.

## Differenza storica verificata sul candidato INTERNAL code 7 · 25/12/2026

Source `23bf4c1457cae89de6f8b46e5755a3d6506ace53`, run [51722096834](https://github.com/riccardopinato/Tabletop-Motion-Alarm/actions/runs/51722096834), APK/AAB [impronte esatte](ANDROID_RELEASE_GAPS.md). Manifest APK decodificato conferma package, versione 1.0.0 (7), minSdk 26, targetSdk 37, assenza INTERNET e riferimenti `fullBackupContent` / `dataExtractionRules`; permessi sensore/torcia/FGS già inventariati. La differenza sorgente dal code 6 non cambia manifest, XML di backup o dipendenze; Gradle cambia soltanto versionCode, le modifiche a servizio/status sono localizzazioni. Nel bundle code 7:

- `BUNDLE-METADATA/com.android.tools.build.libraries/dependencies.pb`: 12.302 byte, SHA-256 `e9628dafefba0ceba511c8c61ee6e13912ea0ff7fa17193b8bda82c43639d04a`, byte-identico al precedente inventario 134 coordinate Maven (non 134 SDK attivi). Nessun SDK ads/analytics/Billing identificato nell'inventario già decodificato.
- `base/res/xml/backup_rules.xml`: SHA-256 `0c80458b890dfbff4fa49ba31a20e9237208e9232bae2f7692881aab73fc3193`; compilato protobuf, verificato include solo `datastore/settings.preferences_pb` (file); esclude `datastore/security.preferences_pb`, `events.json` (file) e `auto_lock_consent.xml` (sharedpref).
- `base/res/xml/data_extraction_rules.xml`: SHA-256 `4ab24da426782b1fa53dfa6054b95ef67f782c2f1aa7e75f8d790caa5c88225a`; decodificato protobuf, entrambe le sezioni cloud-backup e device-transfer applicano le medesime selezioni; `disableIfNoEncryptionCapabilities=false`. Non promettere cifratura o riuscita del backup.

Questi riscontri chiudono solo la verifica statica delle dichiarazioni tecniche sul code 7. Non provano traffico, ripristino OEM, firma Play, successo del consenso o esito di Data Safety. Il resto della matrice legacy è preservato; dove la verifica del bundle code 6 era richiesta, l'evidenza sopra è riferita al code 7, non retroattiva.


| Dati e finalità | Conservazione e controllo | Traccia |
|---|---|---|
| Accelerazione, rotazione se disponibile, soglie di movimento | Elaborazione sul telefono. Non solo RAM: valori di calibrazione e dettagli sintetici dell'evento possono essere persistiti. | sensor/MotionDetector.kt, service/AlarmForegroundService.kt |
| Stato della sessione, fase, tempi, riferimento di avvio, baseline, rumore, uscite abilitate | SharedPreferences private e marcatore di generazione in noBackupFilesDir. Ripresa condizionata allo stesso avvio; pulizia al disarmo, possibile residuo in caso di errore di scrittura. Nessun recupero garantito dopo reboot. | data/SessionStateRepository.kt |
| ID, orario, tipo, dettagli (anche sensibilità, rumore, accelerazione/rotazione) | events.json: fino agli ultimi 200 eventi, non 200 giorni. Eventi → Cancella. Storicamente scrittura locale best effort; dal code 8, parsing rigoroso e stato committato verificato prima della pubblicazione; preservazione e messaggio esplicito in caso di storico illeggibile o cancellazione fallita (delta sorgente sopra). | data/EventRepository.kt, ui/screens/EventsScreen.kt |
| Countdown, sensibilità, uscite, scelta biometria, onboarding | DataStore settings: persistono finché modificati o rimossi, idonei a backup e trasferimento Android. La preferenza biometria non è il modello biometrico. | data/SettingsRepository.kt |
| Verifica PIN e biometria facoltativa | DataStore security: sale e hash PBKDF2, non PIN in chiaro; sostituzione tramite Profilo. Biometria gestita da Android, l'app riceve l'esito. | data/SecurityRepository.kt, ui/TabletopAlarmRoot.kt |
| Acquisto iniziale | Gestito da Google Play, senza registrazione proprietaria o livello di entitlement nell'app. Nessuna cancellazione dei registri Play tramite l'app. | ROADMAP.md, app/build.gradle.kts |

Le due risorse XML **lette nel bundle** (`base/res/xml/backup_rules.xml`, `base/res/xml/data_extraction_rules.xml`) includono solo `datastore/settings.preferences_pb`; escludono `datastore/security.preferences_pb` ed `events.json`. La whitelist non include le preferenze di sessione. Cloud backup e device transfer hanno le stesse selezioni; `disableIfNoEncryptionCapabilities=false`: non promettere cifratura end-to-end. Controllare il comportamento di ripristino OEM e l'assenza di riarmo implicito.

## Permessi effettivi

I due manifest compilati contengono le stesse **9** richieste, non solo le 7 dichiarate dall'app.

| Permessi | Motivo / limite |
|---|---|
| FOREGROUND_SERVICE, FOREGROUND_SERVICE_SPECIAL_USE, WAKE_LOCK | Servizio non esportato, specialUse, stopWithTask=false e wake lock parziale per la sessione scelta. Verificare avvio, arresto e batteria. |
| POST_NOTIFICATIONS | Stato e allarme. Su Android 13+ il rifiuto non equivale al blocco del servizio: controllare visibilità effettiva. |
| CAMERA, VIBRATE | Torcia opzionale e vibrazione, anche in diagnostica; nessuna acquisizione foto/video. Verificare rifiuto, revoca e hardware assente. |
| USE_BIOMETRIC, USE_FINGERPRINT | Sblocco opzionale tramite Android; il secondo compare nel manifest unito. |
| com.riccardopinato.tabletopalarm.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION | Aggiunto nel manifest unito, protezione signature, non una richiesta runtime all'utente. |

Accelerometro richiesto, giroscopio/fotocamera/flash esplicitamente opzionali. Nessun INTERNET, RECORD_AUDIO, localizzazione, AD_ID o BILLING nei due manifest. Il ricevitore AndroidX ProfileInstallReceiver è protetto da android.permission.DUMP: non è una richiesta di DUMP dell'app.

## Delta sorgente code 6 · 23/12/2026

Sorgente `76fa2a1daf3dfe9524d9bf9cf67ddea226dafe4d`, [Development checks 51339318772](https://github.com/riccardopinato/Tabletop-Motion-Alarm/actions/runs/51339318772): build/lint/test verdi, ma il solo artefatto conservato del run è un resoconto DEX, non un APK/AAB firmato. Le 9 richieste sopra descrivono il binario storico code 5, da ricontrollare nel manifest unito del nuovo candidato.

| Dato/capacità aggiunta | Conservazione / limite | Evidenza sorgente |
|---|---|---|
| Consenso esplicito al blocco schermo dopo armamento | SharedPreferences private `auto_lock_consent`, predefinito disattivato. Revoca rimuove il consenso e richiede rimozione dell'admin. Entrambe le nuove regole XML escludono `auto_lock_consent.xml` dal backup e trasferimento; da verificare nel bundle. | security/AutoLockAfterArm.kt, res/xml/auto_lock_admin.xml, backup_rules.xml, data_extraction_rules.xml |
| Widget di avvio | Intent immutabile per ID widget; Activity privata. Usa il medesimo flusso di PIN, countdown e calibrazione, non un armamento nascosto. | widget/ArmWidgetProvider.kt, AndroidManifest.xml |
| Cancellazione eventi | Operazioni serializzate; verifica del contenuto sul disco prima di mostrare cronologia vuota; in caso di errore mantiene gli eventi e segnala il fallimento. | data/EventRepository.kt |

Il nuovo receiver esportato `AutoLockAdminReceiver` è protetto da `android.permission.BIND_DEVICE_ADMIN`: è una protezione del receiver, **non** una nuova richiesta uses-permission. Dichiara soltanto `force-lock`. Il codice limita la funzione a Android 11+, dispositivo non managed profile, supporto admin, consenso e grant specifico; richiede una nuova sessione visibile, stato ARMED persistito, output e notifica consentiti. Android governa il blocco effettivo e lo sblocco: nessuna prova fisica al momento. Nessun nuovo gate promosso.

## Risposte candidate, non inviate

- **Raccolta/condivisione**: proposta “No” limitata ai flussi locali identificati, non una dichiarazione definitiva. [Play](https://support.google.com/googleplay/android-developer/answer/10787469?hl=en) distingue elaborazione locale da trasferimento fuori dispositivo, inclusi eventuali SDK. Verificare sul candidato pubblicabile tutti i percorsi, backup gestiti dal sistema, log, traffico e le altre versioni distribuite prima di confermare. Non derivare un PASS dalla sola assenza di INTERNET.
- **Account:** nessuna creazione di account nell'app; il PIN è locale. **Annunci e acquisti in-app:** non presenti nel candidato; l'acquisto iniziale resta distinto. Nessuna certificazione di sicurezza dichiarata.
- **Accesso:** Profilo → Info e privacy descrive sensori, torcia, backup e servizio. L’informativa pubblica è stata osservata HTTPS il 28/12/2026 ([evidenza Legal Portal](https://github.com/riccardopinato/App-Factory-Core/blob/4e2a89aee0cc66833024adfd7093108ad66ca83c/release-kit/legal-portal/phase2/README.md#prima-pubblicazione-legale-osservata--28-dicembre-2026)); il documento locale [bozza storica](PRIVACY_POLICY_DRAFT.md) non è la versione pubblicata. Il code 8 congelato non incorpora il nuovo link pubblico. Verificare link e coerenza sul futuro candidato commerciale; nessun gate promosso.
