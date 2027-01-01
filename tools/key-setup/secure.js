// The page also runs on a private IP over HTTP, where crypto.subtle may be absent.
// Bundle locally. Only public data and compact JWE messages go over the wire.
import { p256 } from '@noble/curves/nist.js';
import { sha256 } from '@noble/hashes/sha2.js';
import { concatBytes, randomBytes, utf8ToBytes } from '@noble/hashes/utils.js';
import { gcm } from '@noble/ciphers/aes.js';

const encode = bytes => btoa(String.fromCharCode(...bytes)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
const decode = data => Uint8Array.from(atob(data.replace(/-/g, '+').replace(/_/g, '/')), c => c.charCodeAt(0));
const uint32 = n => {
  const bytes = new Uint8Array(4);
  new DataView(bytes.buffer).setUint32(0, n);
  return bytes;
};

// RFC 7516 compact serialization, RFC 7518 §4.6.2, direct agreement with empty apu/apv.
function seal(recipient, message) {
  const { secretKey } = p256.keygen();
  const point = p256.getPublicKey(secretKey, false);
  const epk = { kty: 'EC', crv: 'P-256', x: encode(point.slice(1, 33)), y: encode(point.slice(33)) };
  const header = encode(utf8ToBytes(JSON.stringify({ alg: 'ECDH-ES', enc: 'A256GCM', epk })));
  const shared = p256.getSharedSecret(secretKey, decode(recipient), false).slice(1, 33);
  const key = sha256(concatBytes(uint32(1), shared, uint32(7), utf8ToBytes('A256GCM'), uint32(0), uint32(0), uint32(256)));
  const iv = randomBytes(12);
  const encrypted = gcm(key, iv, utf8ToBytes(header)).encrypt(utf8ToBytes(JSON.stringify(message)));
  return [header, '', encode(iv), encode(encrypted.slice(0, -16)), encode(encrypted.slice(-16))].join('.');
}

function closed(message) {
  return Object.assign(new Error(message), { expired: true });
}

async function post(data, keepalive = false, timeout = 10000) {
  let reply;
  const controller = new AbortController();
  const deadline = setTimeout(() => controller.abort(), timeout);
  try {
    const response = await fetch('/submit', {
      method: 'POST', keepalive, signal: controller.signal, credentials: 'omit', mode: 'same-origin', redirect: 'error', cache: 'no-store',
      headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data)
    });
    if (!response.ok) throw new Error();
    reply = await response.json();
  } catch {
    throw closed('Нет связи с телевизором. Проверьте результат на ТВ и при необходимости откройте настройку заново.');
  } finally {
    clearTimeout(deadline);
  }
  if (reply.expired) throw closed(reply.error);
  if (reply.error) throw new Error(reply.error);
  return reply;
}

let client, recipient, sequence = 0;

async function send(fields) {
  let jwe;
  try {
    if (!client) client = encode(randomBytes(24));
    jwe = seal(recipient, { client, ...fields });
  } catch {
    throw closed('Браузер не может зашифровать данные. Выберите «Ввести на ТВ».');
  }
  return post({ jwe }, fields.presence === false, fields.key ? 155000 : 10000);
}

window.keySetup = {
  async join(secret) {
    recipient = (await post({ hello: true })).recipient;
    const reply = await send({ secret });
    if (!reply.model) throw closed('Откройте настройку заново на телевизоре.');
    return reply;
  },
  presence(connected) {
    return send({ presence: connected });
  },
  async save(key) {
    const reply = await send({ key, sequence: ++sequence });
    if (!reply.saved) throw closed('Проверьте результат на телевизоре.');
    client = recipient = undefined;
  }
};
