# CityLinkTV Local

Фильмы, сериалы, аниме, мультфильмы, прямой эфир и дворовые камеры Ситилинка на **Android TV, планшетах и телефонах Android**. Приложение работает напрямую с сервисами провайдера. Библиотека, списки просмотра и прогресс хранятся на устройстве.

**[Скачать APK](https://github.com/Scryptor/CityLinkPtzTv/releases/latest/download/app-standalone-release.apk)** · [Что нового](https://github.com/Scryptor/CityLinkPtzTv/releases/latest) · [Установка](#установка) · [Боковое меню](#боковое-меню-на-тв-и-планшетах) · [Выбор версии фильма](#выбор-версии-фильма) · [Пульт](https://github.com/Scryptor/CityLinkPtzTv/wiki/Пульт) · [Телефон](#на-телефоне) · [Руководство](https://github.com/Scryptor/CityLinkPtzTv/wiki)

[![Главная CityLinkTV Local с начатыми фильмами и продолжением по спискам](screenshots/home.jpg)](https://github.com/Scryptor/CityLinkPtzTv/wiki/CityLinkTV)

## Установка

Один APK подходит для Android TV, планшета и телефона. Нужны **Android 8.0 или новее** и доступ к сервисам Ситилинка. Отдельный сервер не требуется.

1. Скачайте [app-standalone-release.apk](https://github.com/Scryptor/CityLinkPtzTv/releases/latest/download/app-standalone-release.apk) на телефон или планшет. Для установки на телевизор или приставку перенесите туда файл, например на флешке.
2. Откройте APK через файловый менеджер. Если Android запросит разрешение на установку из этого источника, дайте его файловому менеджеру.
3. Выберите **Установить** или **Обновить**. Для сохранения библиотеки и прогресса устанавливайте новый APK поверх предыдущей официальной версии.

## Обновление из приложения

С версии 0.1.26 приложение проверяет релизы на GitHub, загружает обновление в фоне и сверяет контрольную сумму и подпись. Установку подтверждаете вы. Чтобы проверить обновления вручную, откройте **Настройки** и нажмите кнопку в строке **Версия**, даже если там написано **Версия актуальна**.

[Установка через ADB, проверка SHA-256 и обновление старых версий](https://github.com/Scryptor/CityLinkPtzTv/wiki/Установка-и-обновление) · [SHA256SUMS](https://github.com/Scryptor/CityLinkPtzTv/releases/latest/download/SHA256SUMS)

## Ключ для AI-обзоров с телефона или компьютера

В [версии 1.1.0](https://github.com/Scryptor/CityLinkPtzTv/releases/tag/v1.1.0) длинный ключ Сбера или Cloud.ru можно вставить в браузере. На ТВ откройте **Настройки → AI-обзоры → Настроить GigaChat → Добавить ключ**. Отсканируйте QR-код или наберите в браузере адрес под ним и введите шесть цифр с телевизора. Оставьте окно на ТВ открытым до конца проверки.

[![Пример окна добавления ключа на телевизоре с демонстрационным QR-кодом](screenshots/ai-key-tv.png)](https://github.com/Scryptor/CityLinkPtzTv/wiki/GigaChat)

Локальная страница доступна, пока окно настройки ключа открыто на ТВ. Используйте адрес со своего телевизора и только доверенную домашнюю сеть. [Как подключить ключ и что делать, если связь прервалась](https://github.com/Scryptor/CityLinkPtzTv/wiki/GigaChat).

## Прямой эфир на приставках

В [версии 1.0.0](https://github.com/Scryptor/CityLinkPtzTv/releases/tag/v1.0.0) для [превью и просмотра телеканалов](https://github.com/Scryptor/CityLinkPtzTv/wiki/ТВ) на ARM-приставках используется встроенный LibVLC. Программное декодирование помогает, когда на некоторых каналах замирает изображение. Устанавливать VLC отдельно или менять настройки не нужно. Плеер фильмов и сериалов остался прежним.

## Боковое меню на ТВ и планшетах

В [версии 0.1.41](https://github.com/Scryptor/CityLinkPtzTv/releases/tag/v0.1.41) меню раскрывается поверх каталога. Постеры остаются на месте.

| [На телевизоре](docs/wiki/Пульт.md) | [На планшете](docs/wiki/CityLinkTV.md) |
| --- | --- |
| [![Открыт «Каталог», кнопка ОК откроет «Поиск»](screenshots/menu.jpg)](screenshots/menu.jpg) | [![Боковое меню с подписями на планшете](screenshots/menu-tablet.jpg)](screenshots/menu-tablet.jpg) |
| Нажмите **←** у левого края сетки. Серая строка показывает, что откроется по **ОК**. Чтобы вернуться к постерам, нажмите **→**. | Коснитесь значка, чтобы открыть раздел. Чтобы увидеть подписи, коснитесь логотипа или значка текущего раздела. Касание за пределами меню свернёт его. |

## Выбор версии фильма

С [версии 0.1.40](https://github.com/Scryptor/CityLinkPtzTv/releases/tag/v0.1.40) у всех версий фильма **одно время остановки**. Например, если вы смотрели «Матрицу» в 1080p до **24:43**, версия в 720p откроется на той же секунде.

| Кнопка в карточке | Что произойдёт |
| --- | --- |
| **Смотреть** | Если файлов несколько, выберите качество и озвучку. Единственный файл запустится сразу |
| **Продолжить** | Сразу откроется версия, которую вы смотрели последней |
| **Выбрать версию** | Можно сменить перевод или качество с места остановки. Галочка показывает прежний выбор |

| [Карточка фильма на Android TV](docs/wiki/Карточка.md) | [Смена качества или озвучки](docs/wiki/Карточка.md) |
| --- | --- |
| [![Новая карточка фильма с кнопками и переходом к следующей части](screenshots/film-card.png)](screenshots/film-card.png) | [![Две версии фильма и одно время остановки](screenshots/film-versions.png)](screenshots/film-versions.png) |

На ТВ нажмите **ОК** для выбора или **Назад** для отмены. На [телефоне](docs/wiki/Телефон.md) версию можно сменить и под видео. Если у двух копий разный монтаж, сцены могут не совпасть. [Подробнее о сохранении прогресса](docs/wiki/Моё.md).

## На телефоне

В нижнем меню находятся **Главная**, **Каталог**, **Поиск**, **ТВ** и **Моё**. Камеры и настройки открываются сверху.

Фильмы и сериалы можно смотреть вертикально. Под видео можно сменить версию фильма, выбрать сезон и серию или развернуть описание. Для просмотра на весь экран поверните телефон или нажмите значок у шкалы времени.

Дважды коснитесь края видео для перемотки на 10 секунд. Для просмотра в маленьком окне нажмите значок рядом с замком. При обычном сворачивании фильм встанет на паузу.

| Каталог | Поиск | Карточка фильма | Смена озвучки |
| --- | --- | --- | --- |
| [![Каталог фильмов и кнопка «Фильтры»](screenshots/phone-catalog.png)](screenshots/phone-catalog.png) | [![Результаты поиска по запросу Matrix](screenshots/phone-search.png)](screenshots/phone-search.png) | [![Карточка «Матрицы» с выбором версии и переходом к следующей части](screenshots/phone-detail.png)](screenshots/phone-detail.png) | [![Выбор качества и озвучки на телефоне с общей отметкой 25:15](screenshots/phone-film-versions.png)](screenshots/phone-film-versions.png) |

[Все жесты и управление на телефоне](docs/wiki/Телефон.md) · История и списки сохраняются отдельно на каждом устройстве.

## Сезоны и серии

В [карточке сериала](docs/wiki/Карточка.md) и в плеере рядом с номером серии видно её название, если оно есть у Ситилинка. Серия 0 в обычном сезоне остаётся перед серией 1. Папки с дополнительными материалами идут после основных сезонов и открываются по вашему выбору.

## Списки просмотра

В **Моё → Списки** есть готовая подборка [Marvel из 56 пунктов](https://github.com/Scryptor/CityLinkPtzTv/wiki/Marvel). Можно составить свою очередь, поставить фильм между двумя сезонами и продолжить с главной. На названии сериала нажмите **↓**, выберите серию стрелками **← →** и запустите её кнопкой **ОК**.

| [Изменить порядок пультом](https://github.com/Scryptor/CityLinkPtzTv/wiki/Списки-просмотра) | [Передать список с телефона или ПК](https://github.com/Scryptor/CityLinkPtzTv/wiki/Импорт) |
| --- | --- |
| [![Список Marvel с просмотренными и начатыми сериями](screenshots/list-episodes.png)](screenshots/list-episodes.png) | [![Проверка названий и сезона перед импортом](screenshots/import-match.jpg)](screenshots/import-match.jpg) |

[Пример TXT](docs/example-watchlist.txt) · [Полный список Marvel](docs/Marvel-56.txt) · [Управление через API](https://github.com/Scryptor/CityLinkPtzTv/wiki/API-списков) · [Справочник HTTP](docs/watchlists-api.md)

> **Доступ из домашней сети.** На Android TV и Ugoos X4Q API списков включён по умолчанию. Пока приложение открыто, любое устройство в той же подсети может читать, менять и удалять списки без пароля и подтверждений. Передача по HTTP не зашифрована. В общей сети выберите **Моё → Списки → API списков → Выключить API**.

## Скриншоты

| [Подобрать фильм по жанрам](https://github.com/Scryptor/CityLinkPtzTv/wiki/Поиск-и-каталог) | [Продолжить сериал](https://github.com/Scryptor/CityLinkPtzTv/wiki/Карточка) |
| --- | --- |
| [![Комедии без драм в фильтрах каталога](screenshots/genre-example.jpg)](screenshots/genre-example.jpg) | [![Сезоны, серии и варианты озвучки](screenshots/detail.jpg)](screenshots/detail.jpg) |
| **[Выбрать канал и посмотреть программу](https://github.com/Scryptor/CityLinkPtzTv/wiki/ТВ)** | **[Открыть дворовые камеры](https://github.com/Scryptor/CityLinkPtzTv/wiki/Камеры)** |
| [![Прямой эфир и программа на вечер](screenshots/tv-guide.jpg)](screenshots/tv-guide.jpg) | [![Камеры в демонстрационной сборке с вымышленными дворами](screenshots/cameras.jpg)](screenshots/cameras.jpg) |

На снимке камер показаны вымышленные дворы. [Галерея с инструкциями](https://github.com/Scryptor/CityLinkPtzTv/wiki/Экраны) · [Все скриншоты](screenshots/) · [Начало работы](https://github.com/Scryptor/CityLinkPtzTv/wiki/CityLinkTV)

## Руководство

| Задача | Где прочитать |
| --- | --- |
| Найти кино на вечер | [Поиск и каталог](https://github.com/Scryptor/CityLinkPtzTv/wiki/Поиск-и-каталог) · [Все части фильма](https://github.com/Scryptor/CityLinkPtzTv/wiki/Все-части) · [Отзывы](https://github.com/Scryptor/CityLinkPtzTv/wiki/Отзывы) · [GigaChat](https://github.com/Scryptor/CityLinkPtzTv/wiki/GigaChat) |
| Управлять просмотром | [Карточка фильма и сериала](https://github.com/Scryptor/CityLinkPtzTv/wiki/Карточка) · [Плеер и озвучки](https://github.com/Scryptor/CityLinkPtzTv/wiki/Плеер) · [Заставки и титры](https://github.com/Scryptor/CityLinkPtzTv/wiki/Заставки-и-титры) · [Библиотека и прогресс](https://github.com/Scryptor/CityLinkPtzTv/wiki/Моё) |
| Настроить приложение | [Параметры](https://github.com/Scryptor/CityLinkPtzTv/wiki/Настройки) · [Данные и сеть](https://github.com/Scryptor/CityLinkPtzTv/wiki/Данные-и-сеть) · [Решение проблем](https://github.com/Scryptor/CityLinkPtzTv/wiki/Диагностика) |

[Открыть GitHub Wiki](https://github.com/Scryptor/CityLinkPtzTv/wiki) · [Читать руководство в репозитории](docs/wiki/README.md)

## Сборка из исходников

Для автономного приложения нужны JDK 17, Android SDK 35 и свой ключ подписи. [Подготовка окружения, сборка рядом с официальной версией и тесты](https://github.com/Scryptor/CityLinkPtzTv/wiki/Сборка).

```bash
./gradlew :app:assembleStandaloneRelease
```

Готовый файл — `app/build/outputs/apk/standalone/release/app-standalone-release.apk`.
