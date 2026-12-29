# CityLinkTV Local для телефона · план реализации

> **For agentic workers:** superpowers:executing-plans. Отмечать выполненные пункты после проверок.

**Цель** — дать телефону полноценное сенсорное управление при сохранении версии для ТВ в том же APK.

**Архитектура** — единый выбор режима в MainActivity, отдельный PhoneApp с собственной навигацией. Телевизор сохраняет CityLinkApp со старым набором экранов. Общими остаются маршруты, модели экранов, правила просмотра, база, загрузка и видео. Вспомогательные окна, которые можно использовать в обоих режимах, получают мобильные варианты через LocalPhone с начальным значением false.

**Стек** — Kotlin 2.1, Compose Foundation, Navigation Compose, Media3, SQLite. Новые зависимости не нужны.

**Требования** — [сценарии и границы](../specs/2026-12-29-android-phone.md).

## Global Constraints

- База 75f5954. Версии, схему базы, подпись для релиза, настройки по умолчанию для ТВ и код сторонних сервисов сохранить.
- Все пути Kotlin относительно `app/src/main/java/tv/citylink/app/`. Модульные тесты в `app/src/test/java/tv/citylink/app/`, инструментальные в `app/src/androidTest/java/tv/citylink/app/`.
- Проверять отдельный debug-пакет. ADB всегда с указанием серийного номера проверенного устройства. ТВ только на эмуляторе. На Pixel дождаться окончания ручного осмотра пользователем.
- Сохранять работу в локальной ветке feature/phone-ui. Без развёртывания и публикации.

## Review Focus

1. Малое разрешение ТВ, внешняя мышь или прошивка X4Q без Leanback сохраняют режим телевизора.
2. На ширине 360 dp кнопки доступны при открытой клавиатуре и длинных названиях.
3. После возврата из сериала сохраняются выбранная серия, фильтр и прокрутка каталога.
4. Сворачивание при загрузке и отсчёте автоперехода не запускает звук в фоне.
5. Недоступный канал или камера, пустая библиотека и отказ сети оставляют выход и повтор действия.

---

### Task 1: Выбор устройства и навигация

Файлы — `MainActivity.kt`, `ui/phone/{PhoneLayout,PhoneApp,PhoneControls}.kt`, тест `ui/phone/PhoneLayoutTest.kt`.

Интерфейсы — `usePhoneUi(standalone: Boolean, television: Boolean, x4q: Boolean, touch: Boolean, smallestWidthDp: Int): Boolean`, `PhoneApp(container: AppContainer, screens: AppScreens)`, `LocalPhone`. Использовать существующие маршруты и фабрики плеера.

- [x] Проверить матрицу запуска до реализации. Только `usePhoneUi(true, false, false, true, 393)` из вариантов Pixel, TV, X4Q, server, 600 dp и без тача даёт true.
- [x] Добавить выбор в MainActivity. Сохранить стартовый режим при повороте. У телефона портретные разделы и полноэкранное видео. Прежний CityLinkApp не редактировать.
- [x] Проверить `./gradlew :app:testStandaloneDebugUnitTest --tests '*PhoneLayoutTest' :app:assembleStandaloneDebug :app:compileServerDebugKotlin`. Ожидаются успешные задачи, пять пунктов и доступ к двум дополнительным экранам на телефоне, прежнее меню на ТВ. Сохранить этап в git.

### Task 2: Главная, каталог, поиск и библиотека

Файлы — `ui/phone/Phone{Browse,Home,Catalog,Search,Library}.kt`, `ui/phone/PhoneApp.kt`, тесты `ui/phone/PhoneBrowseTest.kt` и `ui/phone/PhoneBrowseUiTest.kt`.

Интерфейсы — `PhoneHome(nav: NavHostController)`, `PhoneCatalog(nav: NavHostController)`, `PhoneSearch(nav: NavHostController)`, `PhoneLibrary(nav: NavHostController)`. Использовать состояние и методы существующих ViewModel и переход openDetail.

- [x] Закрепить две колонки при 360 dp и три при 480 dp, действие на карточке и появление фильтров в тестах.
- [x] Добавить компактные ряды с догрузкой, адаптивную сетку, явные фильтры, поиск и историю, статусы и списки. Вход и возврат сохраняют прокрутку. Проверить пустое состояние и повтор запроса.
- [x] Проверить `./gradlew :app:testStandaloneDebugUnitTest --tests '*PhoneBrowseTest' --tests '*CatalogViewModelTest' --tests '*RecentSearchesTest' :app:assembleStandaloneDebugAndroidTest` и PhoneBrowseUiTest на телефоне. Ожидаются зелёные тесты, при открытой клавиатуре видны выдача или подсказка. Сохранить этап в git.

### Task 3: Карточка, серии и дополнительные действия

Файлы — `ui/detail/{DetailScreen,PhoneDetail,ReviewsDialog,AiReviewsDialog}.kt`, `ui/films/{FilmActions,FilmPanel,NextFilmDialog}.kt` по необходимости, тест `ui/detail/PhoneDetailUiTest.kt`.

Интерфейсы — общий detailViewModel, существующие DetailUiState, Player и Detail. Выбор мобильной компоновки после загрузки данных, до телевизионной разметки.

- [x] На тестовом сериале проверить вызов действия выбранной серии и доступность кнопок в ширине 360 dp.
- [x] Сверстать вертикальную карточку с «Смотреть», статусом и оценкой, сезонами и сериями, обработать несколько файлов фильма, переходы из списков, отзывы и редактор заставок.
- [x] Проверить `./gradlew :app:testStandaloneDebugUnitTest --tests '*DetailViewModelTest' :app:assembleStandaloneDebugAndroidTest`, PhoneDetailUiTest, возврат в прокрученный каталог и выбор серии на устройстве. Сохранить этап в git.

### Task 4: Плеер телефона

Файлы — `ui/player/{PlayerScreen,PhonePlayer,PlayerControls,PlayerPanels,PlayerViewModel}.kt`, `app/src/standalone/AndroidManifest.xml`, тесты `ui/player/PhonePlayerTest.kt`.

Интерфейсы — PlayerUiState, PlayerViewModel, ExoEngine. Использовать имеющуюся перемотку, сохранить пульт. Вход в PiP только явной командой пользователя на телефоне.

- [x] Закрепить границы двойного касания ±10 секунд и сворачивание при загрузке и автопереходе. Убедиться, что автозапуск после ухода в фон невозможен.
- [x] Приспособить панель, жесты перемотки, громкости и яркости к касаниям. Добавить блокировку и ручной PiP. Скрывать кнопки в маленьком окне, после выхода восстанавливать управление.
- [x] Проверить `./gradlew :app:testStandaloneDebugUnitTest --tests '*PhonePlayerTest' --tests '*PlayerViewModelTest' --tests '*PlayerExtrasTest' :app:assembleStandaloneDebug`. Проверить полноэкранный переход, перемотку, паузу, фон и возврат из PiP. Сохранить этап в git.

### Task 5: Эфир, камеры, списки, настройки

Файлы — `ui/phone/PhoneApp.kt`, `ui/tv/PhoneTv.kt`, `ui/cameras/CameraScreen.kt`, мобильные варианты в `ui/lists/`, `ui/settings/`, `update/ReleaseUi.kt`. Тест `ui/phone/PhoneExtrasUiTest.kt`.

Интерфейсы — TvViewModel, cameraGridViewModel и WatchListPane. Оставить прежние фабрики плееров и правила локального API.

- [x] Проверить доступ к каналам, камерам, спискам и настройкам на узком экране без D-pad.
- [x] Заменить три колонки эфира на список с категориями и программой. Не создавать превью на телефоне. Адаптировать экраны камер, управление списком и диалоги, включая импорт, настройки ИИ и обновление.
- [x] Проверить `./gradlew :app:testStandaloneDebugUnitTest --tests '*CameraGridViewModelTest' --tests '*SettingsViewModelTest' --tests '*TvGuideTest' :app:assembleStandaloneDebugAndroidTest`, PhoneExtrasUiTest, обработку отказа сети. Сохранить этап в git.

### Task 6: Сравнение с исходной версией и проверка на Pixel 5

Файлы — `docs/superpowers/plans/2026-12-29-android-phone.md`, `docs/wiki/Телефон.md`. Вход — итоговый APK и вариант 75f5954. Результат — журнал проверок и руководство для пользователя.

- [x] На одном и том же образе Android TV сравнить 75f5954 и рабочую сборку. Проверить старт, пульт, открытие карточки и Back, ключевые инструментальные тесты.
- [x] На эмуляторе телефона проверить узкий экран, клавиатуру, поворот и маленькое окно. На Pixel 5 проверить найденное видео, реальные касания, фон и возврат, не меняя данные основной установки.
- [x] Проверить `git diff --check 75f5954` и итоговые `./gradlew :app:testStandaloneDebugUnitTest :app:assembleStandaloneDebug :app:compileServerDebugKotlin`. Сохранить результаты, ограничения и команды. Сохранить этап в git.

## Готовность

Базовая сборка прошла 90 тестов семи моделей экранов. В конце сравнить результаты на обоих типах устройства, указать неподтверждённые сценарии, приложить проверенную сборку для телефона. Новая версия на GitHub в этот план не входит.

## Результаты проверки 29 декабря

- Сопоставлены исходники, ресурсы и манифесты всех вариантов клиента. Базовая версия — 75f5954, CityLinkTV Local 0.1.37. Схема, версия, форматы данных и ключи релиза сохранены.
- Для отдельной сборки β использован временный ключ отладки. На Pixel 5 с Android 14 основная установка осталась в пакете `tv.citylink.app.local`, тестовая — в `tv.citylink.app.local.native`. Жесты и нажатия отправлены через ADB по USB.
- На Pixel открыт каталог, в поиске введено Matrix, выбрана «Матрица» 1999 года. Проверены горизонтальное видео, пауза, двойное касание и свайп. После Home состояние медиасессии сменилось на PAUSED, в карточке отобразилось «Продолжить (1:38)». Вход в PiP подтверждён по состоянию pinned. Возврат через ярлык показал тот же плеер.
- На эмуляторе телефона дополнительно проверены выбор серии, прокрутка и возврат к каталогу, уменьшение окна, блокировка, яркость и громкость, смена канала во время эфира, телепрограмма, камеры, импорт и списки. На ширине 360 dp с увеличением текста на 25% исправлены перекрытие фильтров при загрузке и переход к камерам по Enter. Выключение и возврат сети проверялись только на эмуляторе. Поиск сохраняет запрос и предлагает повторить его.
- Вариант с разными ресурсами `supportsPictureInPicture` отклонён Android Lint. Для телефона выделена внутренняя PhoneActivity. Отдельный ярлык не создаётся. Android TV и планшет продолжают запускать прежнюю MainActivity. Содержимое её узла в манифесте APK сверено через `aapt dump xmltree` с базовой версией.
- Android TV API 34, один образ и одна база данных. Установлены по очереди базовый и новый debug APK, после загрузки постеров сопоставлены PNG через `cmp`. Совпали все шесть состояний — главная, карточка, возврат, боковое меню, фокус на «Настройки», страница настроек. Реальная приставка не использовалась.
- `./gradlew :app:testStandaloneDebugUnitTest :app:testServerDebugUnitTest :app:assembleStandaloneDebug :app:assembleStandaloneDebugAndroidTest :app:compileServerDebugKotlin` — 434 прошедших теста standalone и 287 server. Два сетевых теста полной кинотеки отключены по умолчанию через CITYLINK_LIVE_TESTS. Инструментальные тесты запускались через `adb -s "$EMULATOR" shell am instrument -w -e class "$CLASSES" tv.citylink.app.local.native.test/androidx.test.runner.AndroidJUnitRunner` — 10 мобильных и 47 для ТВ.
- `./gradlew :app:assembleStandaloneRelease -Pcitylink.appIdSuffix=.phonecheck` — тестовый пакет с R8, подписанный временным ключом. На эмуляторе успешно проверены первый запуск, поиск данных через каталог, переход в плеер и обратно с сохранением позиции. Публикации и установки этой сборки на физические устройства не было.
- `git diff --check 75f5954` и локальный экспорт Wiki прошли без ошибок. Платные запросы, распознавание реальной речи и установка обновления поверх официального приложения не проверялись.
