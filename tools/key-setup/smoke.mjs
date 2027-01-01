// Drive the actual browser bundle and Kotlin HTTP server on loopback. No provider calls.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { runInThisContext } from 'node:vm';

const [origin, pin, qr, mode] = process.argv.slice(2);
const request = globalThis.fetch;
const post = async body => (await request(origin + '/submit', {
  method: 'POST', headers: { Origin: origin, 'Content-Type': 'application/json' }, body
})).json();
let last;
globalThis.window = {};
globalThis.fetch = (path, init) => {
  assert.equal(path, '/submit');
  last = init.body;
  assert.ok(!last.includes('example-key') && !last.includes(qr));
  return request(origin + path, { ...init, headers: { ...init.headers, Origin: origin } });
};
const bundle = '../../app/src/standalone/assets/key-setup/secure.js';
const script = readFileSync(new URL(bundle, import.meta.url), 'utf8');
runInThisContext(script);
const browser = window.keySetup;
const wrong = pin === '000000' ? '111111' : '000000';
if (mode === 'blocked') {
  for (let i = 0; i < 4; i++) await assert.rejects(browser.join(wrong), /не совпал/);
  await assert.rejects(browser.join(wrong), err => err.expired && /неверных/.test(err.message));
} else {
  const login = mode === 'phone' ? qr : pin;
  const info = await browser.join(login);
  assert.equal(info.cloud, mode === 'phone');
  assert.ok(info.model.includes(info.cloud ? 'Cloud.ru' : 'Сбер'));
  runInThisContext(script);
  assert.notEqual(browser, window.keySetup);
  await assert.rejects(window.keySetup.join(pin), err => err.expired);
  await assert.rejects(window.keySetup.save('example-key'), err => err.expired);
  await browser.presence(true);
  await browser.presence(false);
  await browser.presence(true);
  await assert.rejects(browser.save('  '), /Укажите ключ/);
  await assert.rejects(browser.save('a'.repeat(1025)), /Укажите ключ/);
  await assert.rejects(browser.save('bad-example-key'), /отклонён/);
  assert.match((await post(last)).error, /уже обработан/);
  await browser.save(' correct-example-key ');
}
