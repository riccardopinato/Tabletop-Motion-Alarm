# Tabletop Motion Alarm — Google Play App Factory compliance handoff

PDF checklist 09/12/2026 sections 1–12. Snapshot 04bb247a736289eb85de7506ae7abdd315a72a7b. **SOURCE INVENTORY / ZERO VERIFIED PASS.**

## Priorità specifiche
- [ ] Modello commerciale: app paid-upfront senza Play Billing nel pacchetto, prezzo EUR 4.99 da confermare in Play prima della prima pubblicazione.
- [ ] Manifest include FOREGROUND_SERVICE_SPECIAL_USE e CAMERA: descrivere avvio consapevole, scopo, stop, notifica e produrre video FGS reale.
- [ ] Allarme/sensori: non promettere protezione antifurto garantita, background permanente o funzionalità OEM non testate.
- [ ] README menziona versionCode 4 ma app/build.gradle.kts dichiara 5; riconciliare identificazione e firma nel candidate finale.

## Standard comune per app monetizzabili
- [ ] Identità legale Play, merchant/pagamenti, VAT/fisco/partita IVA da verificare con professionista; status trader e supporto.
- [ ] Package stabile, versione/certificato/AAB SHA, target SDK/API 36 quando applicabile, eventuale closed testing 12 tester/14 giorni.
- [ ] Merged manifest e dependency inventory, diritti dati, SDK terzi, network e backup; non dichiarare raccolta zero da fonte parziale.
- [ ] Privacy Policy HTTPS pubblica, accessibile in-app, Data Safety nel portale e gestione cancellazione/portabilità dove dovute.
- [ ] Ads/UMP/Billing/FGS/dichiarazioni permessi solo se presenti e verificati su AAB reale.
- [ ] Scheda titolo/descrizioni, screenshot da app reale, icona 512x512, feature graphic 1024x500, diritti commerciali.
- [ ] Device QA, install da Play, revisori e supporto post-release; autorizzazione esplicita dell'owner prima del rilascio.

Flag provvisori: {"accounts":false,"ads":false,"in_app_purchases":false,"cloud_sync":false,"foreground_service":true,"sensitive_permissions":true}. Link legali null; nessun PASS.
