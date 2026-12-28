# Tabletop Motion Alarm

Native Android utility (Kotlin + Jetpack Compose) that arms a motion alarm while the phone is resting on a table.

- Package: `com.riccardopinato.tabletopalarm`
- Current signed private INTERNAL QA candidate: `1.0.0` (`versionCode 8`), exact source `476d5973cf37647e5f38a780b1b4fa582c47dc4a`; [run 52117039691](https://github.com/riccardopinato/Tabletop-Motion-Alarm/actions/runs/52117039691) and [release evidence](release-kit/ANDROID_RELEASE_GAPS.md). Codes 4–7 are historical. The INTERNAL package is not a Play upload or approval. No new signing before reconciliation of every issued/reserved code and exact authorization.
- Android: minSdk 26 / targetSdk 37
- Premium paid app, local-first, no ads, no subscription, no account, no backend.

## Signing

The repository never stores private signing material. GitHub Actions uses the four repository secrets:
`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`.

## UI

Custom utility design system inspired by cleaner-style Android interfaces; Material 3 remains an implementation layer, not the visual identity.


## Commercial model

- Distribution: paid app on Google Play
- Reference price: EUR 4.99
- Periodic promotional price: EUR 3.99
- All features are included after purchase
- No in-app feature split and no Play Billing paywall inside the app


## Template Notion

[Catalogo di ricerca](docs/TEMPLATE_NOTION/README.md): nessun template assegnato in questa fase.
