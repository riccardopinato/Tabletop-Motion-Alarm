# Tabletop Motion Alarm · una sessione per collaudo, immagini e video

**Stato: da eseguire sul nuovo candidato INTERNAL code 8.** Firmato e identificato dal [run 52117039691](https://github.com/riccardopinato/Tabletop-Motion-Alarm/actions/runs/52117039691), source `476d5973cf37647e5f38a780b1b4fa582c47dc4a`; usare il pacchetto già consegnato privatamente e la relativa ricevuta per verificare l'impronta APK. [Evidenze e limiti](ANDROID_RELEASE_GAPS.md). Il precedente code 6 ha solo una prova fisica preliminare, non comprende #28 e non sostituisce le prove code 8; code 7 è storico. Prima di ogni aggiornamento: stesso package, firma compatibile e codice ammissibile; in caso di conflitto fermati, niente disinstallazione o rifirma. La sessione non prova la distribuzione Play; l'upgrade resta una prova distinta da registrare. Il code 5 resta storico e privo di widget e blocco schermo.

## Un solo passaggio sul telefono di prova

Usa un ambiente tranquillo, volume sicuro, dati sintetici e batteria OEM standard. Nascondi notifiche personali e identificativi. Niente flash in presenza di persone fotosensibili. Usa un secondo dispositivo per riprendere anche lo schermo spento. Non filmare il PIN, il volto o dati biometrici.

1. **Prima delle riprese.** Annota modello, versione Android, build, impostazione batteria e autorizzazioni. Imposta un PIN temporaneo locale (4–6 cifre) in Profilo, senza mostrarlo. Verifica Diagnostica hardware, poi cattura **01-Profilo**. Scegli un avviso disponibile, ad esempio vibrazione e sirena; disattiva il flash per la prima prova. Cattura **02-Allarme** con timer e sensibilità visibili.
2. **Inizio video.** Appoggia il telefono e mostra il tocco su **ATTIVA ALLARME**. Consenti le notifiche se richiesto. Lascia terminare conto alla rovescia e calibrazione senza toccarlo. Mostra protezione e notifica attive. Evita gesti che spostino il telefono. Se si attiva prima dello spostamento previsto, annota il falso allarme: non nasconderlo nel risultato.
3. **Prova reale.** Spegni lo schermo senza sollevare il dispositivo. Aspetta alcuni minuti, misura l'intervallo. Sollevalo deliberatamente e annota latenza e avvisi effettivi. Torna nell'app e mostra **Movimento rilevato**. Cattura **03-Allarme-attivo** senza mascherare difetti o alterare testi.
4. **Fine video.** Mostra **SBLOCCA E DISATTIVA**, oscura solo le credenziali, poi mostra stato inattivo, scomparsa della notifica e assenza di nuovi avvisi allo spostamento. Verifica la sequenza in **Eventi** e cattura **04-Eventi**. Se il PIN viene rifiutato, il servizio resta attivo o mancano avvisi, riporta esattamente il punto di arresto.
5. **Negativi, fuori dal filmato.** Con solo flash e Fotocamera negata, nessun armamento se non rimane alcun avviso; con un'altra uscita disponibile, nessun flash non autorizzato. Su Android 13+ prova il rifiuto delle notifiche: il servizio può partire con uscite valide, il cassetto può non mostrare l'avviso. Verifica stato nell'app, arresto e indicazione di sistema. Prova annullamento prima della calibrazione e PIN errato seguito da quello giusto. Segna hardware assente come non testato.

**Consegna unica:** 4 schermate originali, filmato, modello/Android, codice e impronta, tempi, esiti o anomalie. Per il listing telefono servono almeno 2 schermate reali, JPEG o PNG RGB senza alpha, 320–3840 px, lato lungo ≤2,3× il corto. Non forzare un rapporto diverso deformando la UI. Per i formati promozionali: 4 immagini 9:16 da almeno 1080×1920 se prodotte nativamente. [Specifiche](https://support.google.com/googleplay/android-developer/answer/9866151?hl=en).

## Matrice code 8 · widget, blocco e sensibilità (NOT VERIFIED fisicamente)

Prima di riprendere la matrice: su una installazione di test compatibile, annotare SHA e versione del nuovo candidato, verificare onboarding (cinque passaggi, salta, indietro, testo leggibile) e schermata Allarme, senza armamento o concessioni automatiche. Catturare soltanto schermate effettive del nuovo APK con dati sintetici e lingua identificata; verificare IT/EN/DE/ES/FR/PT rispetto alla scheda Store. Non riutilizzare screenshot o video dei code 6–7 come prova del code 8.

Ripetere su due modelli Android (ad es. Redmi/Samsung), con build/package/certificato/SHA annotati e dati sintetici. Verificare anche la configurazione predefinita con blocco facoltativo disattivato.

| Prova | Evidenza richiesta |
|---|---|
| Widget 2×1, PIN non impostato, avvio/annullamento | Nessun bypass di setup PIN, countdown, calibrazione o permessi. Rimozione del widget non deve lasciare una scorciatoia operativa. |
| Blocco OFF, rifiuto/revoca Device Admin, app senza supporto | Nessun blocco automatico, nessun armamento nascosto; verifica disponibilità e istruzioni di revoca. |
| Android 11+ supportato, consenso esplicito e grant force-lock | Dopo l'armamento persistito e calibrato, notifica visibile e app in primo piano: annotare se lo schermo si blocca davvero. Il ritorno di lockNow non prova che lo schermo sia spento. Sbloccare con credenziale Android, non mostrare PIN. |
| Countdown annullato, calibrazione fallita, notifiche negate/canale disabilitato, background o recovery | Nessun nuovo blocco automatico; annotare separatamente lo stato dell'allarme e degli avvisi. |
| Sensibilità media, superficie stabile, schermo bloccato/spento | Tre prove per modello: 10 minuti fermi, 0 falsi allarmi come criterio; un sollevamento per prova e un solo evento/allarme atteso (3/3). Registrare latenza, suono/vibrazione/flash consentiti, anomalie. |
| PIN app errato poi corretto | PIN errato non disarma; quello corretto arresta avviso e rimuove la notifica. |
| Cronologia: evento → chiusura/riapertura → Cancella → riavvio (solo eventi sintetici) | Ogni evento atteso della sequenza persistito una sola volta, cancellazione effettiva senza riapparizione; in caso di errore reale, preservare lo stato e segnalare l'errore. Nessuna iniezione distruttiva su dati personali. |
| Consumo | Facoltativo confronto 30 min inattivo / 30 min armato con condizioni uguali; riportare letture e limiti dello strumento, non dedurre garanzie di autonomia. |

Il secondo dispositivo Android per ripetibilità, la prova di interruzione/recupero nello stesso avvio, il riavvio a freddo, backup/ripristino e l'aggiornamento firmato restano separati. Una ripresa dopo interruzione non prova ripartenza dopo arresto forzato o reboot. Non imporre eccezioni batteria per far passare il primo test.

## Play Console · bozza FGS in inglese

Type: **specialUse** (`FOREGROUND_SERVICE_SPECIAL_USE`). [Requisiti dichiarazione](https://support.google.com/googleplay/android-developer/answer/13392821?hl=en).

- **Purpose and user initiation:** The user sets a local PIN, selects alerts and taps ATTIVA ALLARME while the app is visible. Following a countdown and calibration, the service monitors movement of the resting phone using its accelerometer and, where available, gyroscope. This is a local motion alarm, not fitness tracking, location tracking or camera streaming. No scheduled job can observe the exact moment the phone is moved.
- **Visibility, duration and control:** The app displays protection status and posts an ongoing notification subject to system notification settings. The user can cancel setup or authenticate in the app to stop an armed or triggered alarm. The service is needed during this selected session even when the screen is off. A previous active session can be recovered after process loss on the same boot. Optional torch alerts do not capture images.
- **If deferred:** The user would leave the phone unattended without a calibrated motion detector during the intended protection window. Earlier movement cannot be reconstructed later.
- **If interrupted:** A movement during the gap could go undetected or an active warning could stop. Recovery cannot replace missed sensor readings.
- **Optional screen lock:** A separate explicit Device Admin opt-in allows Android force-lock after a new successful visible arming session with permitted notification. It is not required for motion monitoring and can be revoked; it does not hide the notification or provide additional admin policies. The home widget launches the same visible arming flow.
- **Evidence:** video URL pending. Supply a reviewer-accessible link to the real sequence above only after consent and review. No simulated recording or automatic upload.

## Classificazione dei contenuti (IARC) · da verificare in Console

- Nessuna classificazione attribuita: il titolare compila il questionario reale in Contenuti app, verifica categoria e target di età separatamente, conserva ricevuta e revisione.
- Inventario di supporto: allarme locale attivato dall’utente con PIN e avvisi audio, vibrazione e flash; eventuale blocco schermo consensuale. Vedere [matrice dati e permessi](DATA_SAFETY_SOURCE_MATRIX.md) e protocollo fisico sopra; non inferire risposte IARC o idoneità minori dai soli permessi.
- [Procedura ufficiale Play](https://support.google.com/googleplay/android-developer/answer/9859655?hl=it). Nessun questionario inviato o rating previsto.

## Decisioni accorpate del titolare

Confermare identità, supporto e policy pubblica; prezzo a pagamento e mercati; lingua UI rispetto alla scheda; diritti asset; accesso revisore (nessun account, PIN creato in locale); pubblico, IARC, Data Safety, FGS e video. Verificare chiavi Play, requisiti di test e successivo candidato Play separatamente. [Note di versione](PLAY_LISTING_DRAFT.md). Nessuna dichiarazione inviata.
