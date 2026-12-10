# Tabletop Motion Alarm — release readiness Android (solo sorgente)

**NOT_STORE_READY / 0 PASS indipendenti.** Snapshot `425af4a2da8e9475b38f1c7935a4d4f7311ba6f6`, package dichiarato `com.riccardopinato.tabletopalarm`. Nessuna release firmata, esecuzione su telefono reale o submission Play eseguita.

## Rischi specifici da chiudere

- [ ] Gradle compila con compileSdk 37 e targetSdk 37, ma non equivale a test Android 16/17 su telefono.
- [ ] Il manifest richiede FOREGROUND_SERVICE_SPECIAL_USE con servizio specialUse: dimostrare scopo, durata, stop e notifica e produrre eventuale video Play.
- [ ] README indica versionCode 4, ma app/build.gradle.kts specifica versionCode 5: correggere la discrepanza prima della release.
- [ ] App a pagamento upfront, senza IAP secondo README; prezzo, merchant e disponibilità vanno approvati dal titolare.
- [ ] Verificare che backup Android non esporti segreti/dati indesiderati; allowBackup risulta true con regole dedicate.

## Prove necessarie (non sostituibili dalla CI)

- [ ] AAB esatto: source SHA, package, versionCode/versionName, target API, SHA-256, certificato upload, Play App Signing e signature continuity.
- [ ] Merged manifest e inventario SDK; runtime consent/permessi anche con negazione e revoca; eventuali FGS, Ads/UMP, Billing e account deletion se applicabili.
- [ ] Installazione, avvio, background/foreground, process death, backup/restore e aggiornamento **senza perdita dati** su almeno due Android reali.
- [ ] Screenshot/feature graphic dalla versione candidata, licenze e supporto; privacy pubblica, Data Safety e dashboard Play Console approvati dal titolare.
- [ ] Chiudere i gate soltanto con evidenze indipendenti. Nessuna autorizzazione alla pubblicazione.
