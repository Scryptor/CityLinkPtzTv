# Страница ввода ключа

Телевизор отдаёт файлы из `app/src/standalone/assets/key-setup` без загрузки сторонних скриптов. Готовый `secure.js` входит в репозиторий. Для обычной сборки Android достаточно Gradle.

После изменения исходника `tools/key-setup/secure.js` или зависимостей пересоберите файл с Node.js 22.12+ из этой папки.

```sh
npm ci --ignore-scripts
npm run build
cd ../..
./gradlew :app:testStandaloneDebugUnitTest --rerun --tests '*KeySetupSessionTest' --tests '*KeyHttpServerTest'
```

Тест `smoke.mjs` запускает один и тот же скрипт в двух экземплярах и передаёт вымышленные ключи серверу на loopback. Для запуска этих сценариев нужен Node.js в PATH. При обновлении библиотек сверьте лицензии в `LICENSES.txt` с содержимым `node_modules/@noble/*/LICENSE`.

Веб-форма на локальном HTTP-адресе не полагается на наличие `crypto.subtle`. В браузере используются библиотеки Noble, на Android штатные провайдеры JCA. Каждому сеансу соответствует новая пара ключей. Формат запроса — [JWE Compact](https://www.rfc-editor.org/rfc/rfc7516.html#section-3.1) с [ECDH-ES](https://www.rfc-editor.org/rfc/rfc7518.html#section-4.6) и A256GCM. Сервер принимает изменения от одного браузера, определяет модель на ТВ и возвращает результат после проверки и записи. Периодические сообщения подтверждают связь, при наборе текста браузер не посылает никаких событий ввода.

При использовании HTTP возможна подмена страницы в недоверенной сети. Используйте домашнюю сеть или локальный ввод на ТВ. [Рекомендации OWASP](https://cheatsheetseries.owasp.org/cheatsheets/Transport_Layer_Security_Cheat_Sheet.html#use-tls-for-all-pages).
