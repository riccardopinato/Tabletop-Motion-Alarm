# Tabletop Motion Alarm · handoff del candidato Play

Stato: NO-GO produzione / SOURCE_ONLY. Aggiornamento tecnico della proposta #17, non eseguito. Nessuna nuova firma, segreto, distribuzione o upload Store. Non equivale a qualificazione commerciale.

## Tre identità distinte

1. **Sorgente**: package storico `com.riccardopinato.tabletopalarm`, 1.0.0 (8), min API 26, target API 37, source `476d5973cf37647e5f38a780b1b4fa582c47dc4a`. Code 8 è già distribuito INTERNAL. Il massimo documentato è almeno 8; verificare massimo effettivo tra Console, installazioni, distribuzioni e riserve. Il preflight commerciale esige CODE > PREVIOUS_MAX: il prossimo candidato deve avere code superiore al massimo effettivo, con nuova review e autorizzazione distinta.
2. **INTERNAL**: code 8, source `476d5973cf37647e5f38a780b1b4fa582c47dc4a`, [run 52117039691](https://github.com/riccardopinato/Tabletop-Motion-Alarm/actions/runs/52117039691), certificato storico `0ECAF920E114037CDC090E30950A130439A3F2E4FFE66F486EE41739F2BBA654`; [evidenze e limiti](ANDROID_RELEASE_GAPS.md). Non prova firma commerciale, Play App Signing, collaudo fisico o aggiornabilità da Play.
3. **Play**: fingerprint di upload distinto da INTERNAL e fingerprint della chiave app signing usata da Play. Confrontare con Console e installazioni; non trasferire o sostituire chiavi automaticamente. Se richiesto, completare la prova di proprietà del package preesistente via [Android developer verification](https://developer.android.com/developer-verification/guides/google-play-console). [Play App Signing](https://support.google.com/googleplay/android-developer/answer/9842756).

## Condizioni obbligatorie prima del primo dispatch

- Qualificare e revisionare l'esatto workflow e la custodia commerciale con ACL, conservazione, revoca e verifica privata del medesimo repository autorizzato. Il job di build unsigned e quello protetto di firma sono runner separati: nessun materiale di firma nella build e nessuna esecuzione Gradle nel signer. Il trasferimento strettamente privato dell'AAB unsigned riusa la stessa custodia con lane distinta `play-unsigned`, canary sintetico, identità, SHA e readback; deve essere qualificato prima di abilitare il primo dispatch. Non inviare APK, né AAB tramite artifact Actions. Il gate resta HOLD fino a revisione e qualifica di questo percorso.
- L'environment esistente `private-delivery` serve soltanto il token di custodia nella build unsigned. Prima di ogni uso del token: checkout immutabile, integrità del helper tramite blob Git, nessun file sorgente non tracciato, Python isolato e percorso eseguibili fisso. Questo riduce i rischi di shadowing, ma lo stesso runner ha eseguito Gradle; non dimostra l'assenza di processi persistenti o dipendenze malevole. Qualificare la fiducia nella build e l'ACL minima del token (solo il repository privato destinazione, nessun permesso di firma), preservare lo stop incondizionato finché la minaccia residua e il canary non sono verificati. La chiave di upload rimane su runner fresco senza Gradle. L'environment `tabletop-play-release` deve essere limitato a main protetto con le approvazioni obbligatorie e permessi minimi. Solo dopo qualificazione e autorizzazione separata configurare i quattro secret `TABLETOP_PLAY_KEYSTORE_BASE64`, `TABLETOP_PLAY_KEYSTORE_PASSWORD`, `TABLETOP_PLAY_KEY_ALIAS`, `TABLETOP_PLAY_KEY_PASSWORD`, e il token di custodia autorizzato `FACTORY_PRIVATE_DELIVERY_TOKEN` nell'environment dedicato. Non leggere/esportare chiavi o comunicare credenziali in chat. La variabile pubblica `TABLETOP_PLAY_UPLOAD_CERT_SHA256` è il fingerprint di upload in esadecimale maiuscolo senza separatori; deve differire da INTERNAL. Non confonderlo con il certificato app signing.
- Conservare `TABLETOP_PLAY_SIGNING_ENABLED` assente o falsa. Questa proposta contiene inoltre uno stop incondizionato all'inizio del preflight (`COMMERCIAL_CUSTODY_QUALIFICATION_HOLD`), quindi non è eseguibile per firma anche se la variabile fosse impostata accidentalmente. La rimozione dello stop richiede una modifica sorgente separata e revisionata, dopo qualificazione autorizzata dei canary e ACL; non include l'autorizzazione al primo run commerciale sull'esatto SHA. Main protetto, actor/titolare autorizzato, SHA sorgente e workflow coincidenti, latest Development checks exact-main verdi, massimo versionCode confermato, custodia canary sintetica prima della firma.
- Dopo il run autorizzato, confrontare firma JAR, package, code, SDK, contenuto unsigned/signed e alignment nativa. Consegna un AAB con soli due receipt, nessun APK, tramite modalità esplicita play-upload della custodia privata con readback verificato; nessun upload Play. Un AAB firmato non è un APK installabile né una certificazione Store.
- Confermare contatti, URL HTTPS legale, prezzo paid-upfront (riferimento €4,99), pubblici/mercati, verifica Console e dichiarazioni. I 14 gate del release-kit non cambiano. Riutilizzare [listing](PLAY_LISTING_DRAFT.md), [privacy](PRIVACY_POLICY_DRAFT.md), [inventario](DATA_SAFETY_SOURCE_MATRIX.md) e [bozza FGS](OWNER_QA_AND_FGS.md).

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
