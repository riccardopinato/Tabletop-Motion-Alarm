# Tabletop Motion Alarm · handoff del candidato Play

Stato: NO-GO produzione. La lane proposta genera soltanto un AAB per
revisione, non accede a Play Console e non pubblica. Il primo run
commerciale va autorizzato separatamente sullo SHA esatto.

## Tre identità da non confondere

1. **Sorgente**: package storico `com.riccardopinato.tabletopalarm`,
   1.0.0 (5), min API 26, target API 37. Non incrementare
   automaticamente il versionCode: verificare prima lo storico in Console.
2. **INTERNAL**: candidato 1.0.0 (5) già disponibile su [run 49803278822](https://github.com/riccardopinato/Tabletop-Motion-Alarm/actions/runs/49803278822).
   Usarlo per il collaudo esistente, non come prova di aggiornamento o per Play.
3. **Play**: fingerprint di upload distinto da INTERNAL e fingerprint della
   chiave di firma app che Play usa per la distribuzione. Confrontarli con
   Console e con eventuali installazioni precedenti; non assumere compatibilità.

## Unica decisione del proprietario, prima del dispatch

- Su Console confermare package, versione ammissibile, certificato di upload
  e certificato Play App Signing; preservare chiave e backup recuperabile.
- Prima di ogni firma approvare una destinazione **privata e accessibile solo
  ai soggetti autorizzati**, con conservazione/revoca definite. Questo
  repository è pubblico: una sessione GitHub e accesso in lettura possono
  bastare per scaricare gli artifact. L'environment protegge workflow e
  secret, non la visibilità dell'archivio. I due controlli REST (prima del
  job protetto e immediatamente prima dell'archiviazione) bloccano
  l'uso di GitHub Actions Artifact quando la visibilità non è verificata come
  privata. La visibilità privata non sostituisce la convalida ACL. Non
  cambiare visibilità o aggiungere hosting senza autorizzazione distinta.
  [Accesso agli artifact GitHub](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/download-workflow-artifacts).
- Dopo review del sorgente, approvazione della custodia e gate verdi, predisporre l'environment
  `tabletop-play-release`, limitato a main e con le approvazioni disponibili.
  Inserire solo nell'environment i quattro secret `TABLETOP_PLAY_KEYSTORE_BASE64`,
  `TABLETOP_PLAY_KEYSTORE_PASSWORD`, `TABLETOP_PLAY_KEY_ALIAS`,
  `TABLETOP_PLAY_KEY_PASSWORD`. Registrare il valore pubblico
  `TABLETOP_PLAY_UPLOAD_CERT_SHA256` in esadecimale maiuscolo senza separatori.
  Non comunicare password, Base64 o chiave in chat. Lasciare assente/falsa la
  variabile repository `TABLETOP_PLAY_SIGNING_ENABLED` fino a decisione esplicita.
- Dispatch manuale, solo su main, con fonte approvata e custodia privata; dopo il run verificare
  il report di package, versione e SDK estratti dal manifest AAB e verificare la conformità al track.
  Firma verificata non equivale a rilascio o certificazione Store.
- Confermare contatti, URL HTTPS legale, prezzo paid-upfront (riferimento
  €4,99), pubblici/mercati e autorizzazioni. Riutilizzare [listing](PLAY_LISTING_DRAFT.md),
  [privacy](PRIVACY_POLICY_DRAFT.md), [inventario](DATA_SAFETY_SOURCE_MATRIX.md)
  e [bozza FGS](OWNER_QA_AND_FGS.md). Nessuna dichiarazione già inviata.

## Collaudo fisico da accorpare a foto e video

Mantenere sistema standard, notifiche personali nascoste, PIN sintetico; non
disinstallare un'installazione esistente per risolvere differenze di certificato.
Per modello/Android registrare codice, SHA, stato batteria, sensibilità, durata,
numero allarmi spontanei, tempo al primo avviso e canali percepiti.

- **Falsi positivi**: telefono fermo 10 minuti a sensibilità media, schermo
  spento, per tre prove. Attesi 0 avvisi spontanei su 3; ripetere su un secondo
  modello senza forzare eccezioni batteria. Annotare urti al tavolo separatamente.
- **Rilevamento**: dopo ogni tratto fermo, sollevare una sola volta e cronometrare
  l'avviso. Attesi 3/3 eventi rilevati e un solo evento per sessione; annotare
  latenza effettiva senza inventare un limite di prodotto. Ripetere con
  vibrazione, suono e torcia quando disponibili; niente riprese del PIN.
- **Consumo**: stesso modello, batteria e condizioni, due finestre da 30 minuti
  con schermo spento (inattivo e armato). Registrare variazione percentuale e,
  se disponibile, profilo energetico. Non dedurre runtime in ore da una singola
  lettura arrotondata: ripetere se segnale indistinguibile o anomalo.
- **Chiusura**: PIN errato non disarma; quello valido interrompe monitoraggio e
  avvisi e rimuove la notifica. Conservare esito e anomalie. La ripresa sullo
  stesso boot, reboot, ripristino backup e prima installazione Play restano
  prove distinte, secondo [protocollo esistente](OWNER_QA_AND_FGS.md).

Nessuna prova fisica, nuova firma o upload a Play effettuati da questa PR.
