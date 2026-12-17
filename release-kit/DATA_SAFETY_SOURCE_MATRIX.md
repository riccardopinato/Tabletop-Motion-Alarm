# Tabletop Motion Alarm — matrice Data Safety da sorgente

**SOURCE_ONLY_DATA_FLOW_INVENTORY / NOT APPROVED.** Codice osservato: `riccardopinato/Tabletop-Motion-Alarm@aa176c981ad3d5706d6f06a3799c52c4342418b4`. Non è il modulo Data Safety compilato, una Privacy Policy pubblicata o un'analisi del traffico della build distribuita.

| Processo / dati | Evidenza e verifica mancante |
|---|---|
| Sensori accelerometro/giroscopio durante allarme armato; dimostrare assenza di trasmissione e gestione in memoria. | Sensori accelerometro/giroscopio durante allarme armato; dimostrare assenza di trasmissione e gestione in memoria. |
| Impostazioni, eventi/sessioni e sicurezza locale | Impostazioni, eventi/sessioni e sicurezza locale: ispezionare DataStore e retention e backup di sistema. |
| CAMERA e USE_BIOMETRIC sono dichiarati nel manifest | CAMERA e USE_BIOMETRIC sono dichiarati nel manifest: verificare funzionalità effettiva, disclosure e dati elaborati. |

## Condizioni obbligatorie

- Dati personali, trasferimenti a terze parti e responsabilità di SDK indiretti non si inferiscono dalla sola README.
- Inventariare dipendenze/SDK, merged manifest, traffico, log, backup, conservazione, esportazioni, cancellazione e richieste di autorizzazione sul candidato AAB identificato da SHA-256.
- Confrontare con privacy in-app e policy HTTPS approvata; il titolare decide e invia le dichiarazioni in Play Console.
- Gate `data_safety`, `privacy_public`, `physical_qa` e `play_console` restano `NOT_VERIFIED`.

Fonti: `README.md`, `app/src/main/java/com/riccardopinato/tabletopalarm/sensor/MotionDetector.kt`, `app/src/main/java/com/riccardopinato/tabletopalarm/service/AlarmForegroundService.kt`, `app/src/main/AndroidManifest.xml`, `app/build.gradle.kts`.

## Cycle 07 reconciliation

- Both backup XML rules allow backup/transfer of settings.preferences_pb; exclude security.preferences_pb and events.json. The app does not implement developer cloud sync. OS-managed backup is not described as “no backup”. Verify merged rules on final build.
- Existing About/Privacy screen covers local processing, no pictures or video, optional torch, Android backup and foreground notification. It does not replace a published privacy policy. Draft: [privacy policy](PRIVACY_POLICY_DRAFT.md).
- CAMERA is for torch; Android biometrics authenticates the user rather than providing a sensor sample to the app. Verify device permissions and privacy behavior on the candidate.
- No proprietary account, ads or in-app billing in source. Paid-upfront purchase and Play-managed payment flows are distinct. Do not submit claims until binary inventory and owner verification.
