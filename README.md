# CityLinkTV Local

Автономный клиент CityLinkTV для Android TV — работает **без сервера**.
Приложение само синхронизируется с karelia.pro и хранит данные в локальной
SQLite: каталог, живой поиск, детальные страницы, HLS-плеер, IPTV (ТВ-плитки
+ EPG), библиотека (статусы/оценки), прогресс просмотра и «продолжить
просмотр». Прогресс/библиотека/заставки — 1:1 с серверной логикой CityLinkTV.

Проверено на **Ugoos X4Q** (Android 11, armeabi-v7a). На другом железе Android
тоже работает: IPTV на X4Q идёт через LibVLC (аппаратное декодирование в этой
ветке выключено), на остальном — ExoPlayer/Media3.

## Установка

Готовый APK — в [Releases](https://github.com/Scryptor/CityLinkPtzTv/releases).
Ставится на Android TV sideload'ом:

- через adb: `adb install app-standalone-release.apk`
- или через файловый менеджер с разрешением «установка из неизвестных источников».

Пакет: `tv.citylink.app.local` (ставится рядом с серверным клиентом, не мешая ему).

## Сборка из исходников

Нужны JDK 17 и Android SDK.

```bash
./gradlew :app:assembleStandaloneRelease
# APK: app/build/outputs/apk/standalone/release/app-standalone-release.apk
```

> **Про подпись.** Ключ подписи (`keystore/citylinktv.jks`) в этот публичный
> репозиторий намеренно **не входит** — без него не соберётся ни release,
> ни debug (оба подписываются постоянным ключом). Для своей сборки положите
> свой keystore и укажите путь/пароли в `gradle.properties`
> (`citylink.keystore`, `citylink.keystorePassword`, `citylink.keyAlias`,
> `citylink.keyPassword`), либо уберите `signingConfig` из
> `app/build.gradle.kts`, чтобы использовался дефолтный debug-ключ.

## Версия

**0.1.18** (versionCode 19).