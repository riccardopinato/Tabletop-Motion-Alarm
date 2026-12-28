# Tabletop Motion Alarm — Google Play App Factory compliance handoff

PDF checklist 09/12/2026 sections 1–12. Snapshot 04bb247a736289eb85de7506ae7abdd315a72a7b. **SOURCE INVENTORY / NO STORE CERTIFICATION.** Historical checklist followed by current INTERNAL evidence.

## Priorità specifiche
- [ ] Modello commerciale: app paid-upfront senza Play Billing nel pacchetto, prezzo EUR 4.99 confermato dall'owner, non attivato in Play.
- [ ] Manifest include FOREGROUND_SERVICE_SPECIAL_USE e CAMERA: descrivere avvio consapevole, scopo, stop, notifica e produrre video FGS reale.
- [ ] Widget di armamento e blocco schermo facoltativo: dichiarare avvio esplicito, solo force-lock con consenso Android, revoca e limitazioni; collaudare su due dispositivi.
- [ ] Allarme/sensori: non promettere protezione antifurto garantita, background permanente o funzionalità OEM non testate.
- [x] Riconciliazione documentale: il candidato privato INTERNAL effettivamente consegnato è 1.0.0 / versionCode 8, source `476d5973cf37647e5f38a780b1b4fa582c47dc4a`. Codici 4–7 storici. Il massimo documentato è almeno 8; prima di una nuova firma riconciliare il massimo effettivo e autorizzare il dispatch con code superiore.
- [x] Percorso INTERNAL code 8 [run 52117039691](https://github.com/riccardopinato/Tabletop-Motion-Alarm/actions/runs/52117039691) SUCCESS: identità e firma storica riportate nel run privato; [prove e limiti](ANDROID_RELEASE_GAPS.md). Verifica documentale, non nuova ispezione dei byte. Nessun gate Play App Signing, distribuzione Play o fisico chiuso da questa verifica.

## Collegamento informativa pubblica — futuro candidato

- URL informativa Tabletop: https://rp-digital-legal-portal.web.app/tabletop-motion-alarm.html (Legal Portal pubblicato; evidenza separata dal pacchetto Android).
- Il sorgente successivo aggiunge in Info e privacy un collegamento HTTPS esterno con fallback copiabile, senza permesso INTERNET o WebView. Il candidato INTERNAL code 8 già consegnato **non include questo collegamento**.
- Verificare su un nuovo candidato autorizzato con versionCode superiore, browser disponibile/non disponibile e pagina effettiva. Non promuove i gate Play, firma commerciale o Data Safety; non attesta modifiche retroattive al code 8.

## Standard comune per app monetizzabili
- [ ] Identità legale Play, merchant/pagamenti, VAT/fisco/partita IVA da verificare con professionista; status trader e supporto.
- [ ] Package stabile, versione/certificato/AAB SHA, target SDK/API 36 quando applicabile, eventuale closed testing 12 tester/14 giorni.
- [ ] Merged manifest e dependency inventory, diritti dati, SDK terzi, network e backup; non dichiarare raccolta zero da fonte parziale.
- [ ] Privacy Policy HTTPS pubblica, accessibile in-app, Data Safety nel portale e gestione cancellazione/portabilità dove dovute.
- [ ] Ads/UMP/Billing/FGS/dichiarazioni permessi solo se presenti e verificati su AAB reale.
- [ ] Scheda titolo/descrizioni, screenshot da app reale, icona 512x512, feature graphic 1024x500, diritti commerciali.
- [ ] Device QA, install da Play, revisori e supporto post-release; autorizzazione esplicita dell'owner prima del rilascio.

Flag provvisori: {"accounts":false,"ads":false,"in_app_purchases":false,"cloud_sync":false,"foreground_service":true,"sensitive_permissions":true}. L'URL privacy pubblico è osservato per il solo INTERNAL code 8; il precedente PASS del gate privacy_public resta prova storica in manifest. Per il futuro candidato con collegamento in-app il gate torna NOT_VERIFIED fino a nuova riconciliazione dell'esatto artefatto. Gli altri gate non cambiano.

## Quick Launch — 15/12/2026

Factory baseline: `App-Factory-Core@d6b081c3ba374a580bd25248e6e9efe72f5a318f` (v27 ACTIVE / Golden Index v32).
Source `fed2f15c79b934b626ef1ae3b264d1907d243216`: [Development checks PASS](https://github.com/riccardopinato/Tabletop-Motion-Alarm/actions/runs/48975040981). Artifact DEX source-only non equivale a candidato firmato. Restano aperti: identità/firmatario candidato, prove sensori e falso allarme su device (schermo spento, stop, riavvio dove previsto), FGS/camera e video reale, privacy HTTPS/in-app, Data Safety, listing/assets, prezzo confermato dal titolare, Play test e GO. Nessuna modifica runtime o promozione dei gate.

## Cycles 07–08 · release materials
- [Six storefront and release-note drafts](PLAY_LISTING_DRAFT.md) (not an assertion of runtime language parity).
- [Privacy policy draft / not published](PRIVACY_POLICY_DRAFT.md).
- [Owner QA, FGS declaration, recording procedure and Play decisions](OWNER_QA_AND_FGS.md).
- [Current signed INTERNAL 1.0.0 (8)](ANDROID_RELEASE_GAPS.md), run 52117039691, exact source and private delivery evidence. Includes #28 and the subsequent history-integrity correction. Codes 6–7 are historical. Retain package and candidate-specific certificate continuity; never use uninstall/reinstall as update validation.
- [Compiled permissions, backup rules and candidate Data Safety answers](DATA_SAFETY_SOURCE_MATRIX.md). Profilo → Info e privacy is a summary: align retention, deletion, operator and contact with the final [public policy](https://support.google.com/googleplay/android-developer/answer/10144311?hl=en) before distribution.
- [Asset specifications and provenance](store-assets/README.md). No runtime change or promotion of the 14 manifest gates.

## App content — health and financial features (draft prefill)

Source inventory at `6678ef36897ff8893083351f6e719c29f88b5d4e`; confirm against the exact commercial candidate and actual Play Console forms, including closed testing. **NOT_VERIFIED_CONSOLE.**

- **Salute (IT):** Nessuna funzionalità sanitaria e nessun accesso a dati sanitari. Accelerometro e giroscopio rilevano lo spostamento del dispositivo; la biometria Android serve esclusivamente all'autenticazione facoltativa.
- **Health (EN):** No health features or access to health data. Motion sensors detect movement of the device; optional Android biometrics authenticate access only.
- **Finanza (IT):** Nessuna funzionalità finanziaria. Il prezzo iniziale di acquisto dell'app non costituisce un servizio finanziario dell'app.
- **Financial features (EN):** No financial features. The upfront purchase price is not a financial service provided by the app.

Official forms: [Health apps declaration](https://support.google.com/googleplay/android-developer/answer/14738291) and [Financial features declaration](https://support.google.com/googleplay/android-developer/answer/13849271). These prefill notes do not complete the forms, IARC, Data Safety, or any release gate.
