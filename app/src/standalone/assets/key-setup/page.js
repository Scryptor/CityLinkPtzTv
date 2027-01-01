(() => {
  'use strict';

  const byId = id => document.getElementById(id);
  const code = byId('code');
  const key = byId('key');
  const join = byId('join');
  const save = byId('save');
  const reveal = byId('reveal');
  let busy = false;
  let finished = false;
  let heartbeat;
  let pending = false;
  let failures = 0;

  // No field values or typing events are sent until the user chooses Save.
  async function ping() {
    if (!heartbeat || busy || finished || pending) return;
    pending = true;
    try {
      await window.keySetup.presence(true);
      failures = 0;
    } catch {
      if (++failures >= 3 && !busy && !finished)
        finish('Нет связи с телевизором', 'Откройте новую ссылку на телевизоре и повторите настройку.');
    } finally { pending = false; }
  }

  function show(section) {
    for (const id of ['status', 'pair', 'entry']) byId(id).hidden = id !== section;
  }

  function status(title, detail, success = false) {
    byId('check').toggleAttribute('hidden', !success);
    byId('status-title').textContent = title;
    byId('status-detail').textContent = detail;
    show('status');
  }

  function showKey(visible) {
    key.type = visible ? 'text' : 'password';
    reveal.setAttribute('aria-pressed', String(visible));
    reveal.setAttribute('aria-label', visible ? 'Скрыть ключ' : 'Показать ключ');
  }

  function finish(title, detail, success = false) {
    clearInterval(heartbeat);
    finished = true;
    key.value = code.value = '';
    showKey(false);
    status(title, detail, success);
  }

  function error(input, message) {
    byId(input === key ? 'key-error' : 'pair-error').textContent = message;
    input.setAttribute('aria-invalid', String(!!message));
    if (message) {
      input.focus();
      input.select();
    }
  }

  async function connect(secret) {
    if (busy || finished) return;
    busy = true;
    code.value = '';
    status('Подключаемся…', 'Оставьте окно настройки открытым на телевизоре.');
    try {
      const { model, cloud } = await window.keySetup.join(secret);
      if (finished) return;
      byId('model').textContent = model;
      byId('key-label').textContent = cloud ? 'Key Secret' : 'Authorization key';
      byId('key-hint').textContent = cloud
        ? 'Вставьте Key Secret из Foundation Models без слова Bearer. Проверка отправит «OK» выбранной модели и израсходует токены.'
        : 'Ключ для физлиц из личного кабинета GigaChat API.';
      heartbeat = setInterval(ping, 5000);
      show('entry');
      key.focus();
    } catch (e) {
      if (finished) return;
      if (e.expired) return finish('Сеанс завершён', e.message);
      show('pair');
      error(code, e.message || 'Сверьте код с телевизором и повторите попытку.');
    } finally {
      busy = false;
    }
  }

  function enterCode() {
    const digits = code.value.replace(/\s/g, '');
    if (!/^[0-9]{6}$/.test(digits)) return error(code, 'Введите все шесть цифр с телевизора.');
    connect(digits);
  }

  async function submitKey() {
    if (busy || finished) return;
    const value = key.value.trim();
    if (!value) return error(key, 'Вставьте ключ.');
    if (value.length > 1024) return error(key, 'Длина ключа не должна превышать 1024 символа.');
    error(key, '');
    showKey(false);
    busy = key.disabled = reveal.disabled = save.disabled = true;
    save.textContent = 'Проверяем ключ…';
    byId('notice').textContent = 'Не закрывайте эту страницу и окно на телевизоре до окончания проверки.';
    try {
      await window.keySetup.save(value);
      if (!finished) finish('Ключ сохранён', 'CityLinkTV готов к работе. Эту вкладку можно закрыть.', true);
    } catch (e) {
      if (finished) return;
      if (e.expired) return finish('Сеанс завершён', e.message);
      busy = key.disabled = reveal.disabled = save.disabled = false;
      save.textContent = 'Проверить и сохранить';
      byId('notice').textContent = 'Оставьте окно на телевизоре открытым до окончания настройки.';
      error(key, e.message || 'Не удалось проверить ключ. Повторите попытку.');
    }
  }

  join.addEventListener('click', enterCode);
  save.addEventListener('click', submitKey);
  reveal.addEventListener('click', () => showKey(key.type === 'password'));
  for (const input of [code, key]) {
    input.addEventListener('input', () => error(input, ''));
    input.addEventListener('keydown', event => {
      if (event.key !== 'Enter' || event.isComposing || event.repeat) return;
      event.preventDefault();
      if (input === code) enterCode();
      else submitKey();
    });
  }
  document.addEventListener('visibilitychange', () => {
    if (document.hidden) showKey(false);
    else ping();
  });
  window.addEventListener('pagehide', () => {
    if (heartbeat && !busy && !finished) window.keySetup.presence(false).catch(() => {});
    if (!finished) finish('Сеанс завершён', 'Откройте настройку ключа на телевизоре заново.');
  });

  function start() {
    const secret = location.hash.slice(1);
    if (secret) history.replaceState(null, '', location.pathname);
    if (!window.keySetup) {
      finish('Не удалось открыть страницу', 'Обновите код на телевизоре или выберите «Ввести на ТВ».');
    } else if (secret) {
      connect(secret);
    } else {
      show('pair');
      code.focus();
    }
  }
  start();
})();
