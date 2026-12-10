# Tabletop Motion Alarm — matrice Data Safety da sorgente

**SOURCE_ONLY_DATA_FLOW_INVENTORY / NOT APPROVED.** Codice osservato: `riccardopinato/Tabletop-Motion-Alarm@425af4a2da8e9475b38f1c7935a4d4f7311ba6f6`. Non è il modulo Data Safety compilato, una Privacy Policy pubblicata o un'analisi del traffico della build distribuita.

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
