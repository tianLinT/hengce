import CryptoJS from 'crypto-js';
import CryptoSM from 'sm-crypto';

const KEY = '1024lab__1024lab';

function toHex(value) {
  let result = '';
  for (let index = 0; index < value.length; index += 1) {
    result += value.charCodeAt(index).toString(16).padStart(2, '0');
  }
  return result;
}

function normalize(value) {
  return typeof value === 'object' ? JSON.stringify(value) : String(value ?? '');
}

export function encryptData(value) {
  if (!value) return null;
  const encrypted = CryptoSM.sm4.encrypt(normalize(value), toHex(KEY));
  return CryptoJS.enc.Base64.stringify(CryptoJS.enc.Utf8.parse(encrypted));
}

export function decryptData(value) {
  if (!value) return null;
  const encrypted = CryptoJS.enc.Utf8.stringify(CryptoJS.enc.Base64.parse(value));
  return CryptoSM.sm4.decrypt(encrypted, toHex(KEY));
}
