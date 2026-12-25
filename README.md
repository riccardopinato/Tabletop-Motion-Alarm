# Tabletop Motion Alarm

Native Android utility (Kotlin + Jetpack Compose) that arms a motion alarm while the phone is resting on a table.

- Package: `com.riccardopinato.tabletopalarm`
- Current source version: `1.0.0` (`versionCode 7` in Gradle, including #28; no signed code 7 candidate yet). Code 6 is the previous private INTERNAL QA candidate; code 4–5 remain historical. See [release evidence](release-kit/ANDROID_RELEASE_GAPS.md).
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
