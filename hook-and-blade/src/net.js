// Игра вдвоём по коду комнаты. Один создаёт комнату и получает 4 буквы,
// второй вводит их. Код передаётся через общий сервер PeerJS, а сама игра идёт
// напрямую между устройствами (WebRTC). В одной Wi-Fi сети — через роутер.
// Создатель комнаты — хозяин: он считает Колоссов и время суток.

const PREFIX = 'hookblade-v3-';
const ABC = 'АБВГДЕЖИКЛМНПРСТУФХЦЧШЭЮЯ';
const LAT = 'ABVGDEJIKLMNPRSTUFHCQWXYZ'; // id в PeerJS — латиница, игрок видит кириллицу

function toId(code) { return PREFIX + [...code.toUpperCase()].map((ch) => { const i = ABC.indexOf(ch); return i >= 0 ? LAT[i] : ch; }).join(''); }

// Внутри чужой страницы (например, ссылка на claude.ai) прямая связь между
// телефонами закрыта: там нет RTCPeerConnection и нельзя достучаться до сервера комнат.
const framed = (() => { try { return window.top !== window; } catch (_) { return true; } })();
function noRtcText() {
  return framed
    ? 'По этой ссылке игра открыта внутри другой страницы, а она запрещает связь между телефонами. Одиночная игра работает, а для игры вдвоём открой игру по прямой ссылке на её сайт (например, GitHub Pages), не через claude.ai.'
    : 'Этот браузер не умеет WebRTC (прямую связь между телефонами). Обнови Chrome или открой игру в Chrome/Firefox, а не во встроенном браузере приложения.';
}
export const rtcOk = () => typeof window.RTCPeerConnection === 'function';

let libPromise = null;
function loadLib() {
  if (window.Peer) return Promise.resolve();
  if (!libPromise) libPromise = new Promise((res, rej) => {
    const s = document.createElement('script');
    s.src = 'vendor/peerjs.min.js'; s.onload = res; s.onerror = () => { libPromise = null; rej(new Error('lib')); };
    document.head.appendChild(s);
  });
  return libPromise;
}

export function createNet({ onMessage, onStatus }) {
  let peer = null, conn = null;
  const net = { role: null, code: '', connected: false };

  function status(s, extra) { onStatus(s, extra); }
  function wire(c) {
    conn = c;
    c.on('open', () => { net.connected = true; status('connected'); });
    c.on('data', (d) => { try { onMessage(typeof d === 'string' ? JSON.parse(d) : d); } catch (_) {} });
    c.on('close', () => { net.connected = false; conn = null; status(net.role === 'host' ? 'waiting' : 'closed'); });
    c.on('error', () => { net.connected = false; status('error', 'Связь оборвалась'); });
  }
  function friendly(e) {
    const t = e && e.type;
    if (t === 'peer-unavailable') return 'Комната не найдена. Проверь буквы и что друг её открыл.';
    if (t === 'network' || t === 'server-error' || t === 'socket-error') return 'Нет связи с сервером комнат. Нужен интернет на обоих телефонах.';
    if (t === 'browser-incompatible') return noRtcText();
    return 'Не получилось подключиться.';
  }

  net.host = async function () {
    net.leave();
    if (!rtcOk()) { status('error', noRtcText()); return; }
    status('loading');
    try { await loadLib(); } catch (_) { status('error', 'Не загрузилась сетевая библиотека.'); return; }
    net.role = 'host';
    const tryCode = (left) => {
      const code = Array.from({ length: 4 }, () => ABC[Math.floor(Math.random() * ABC.length)]).join('');
      peer = new window.Peer(toId(code), { debug: 0 });
      peer.on('open', () => { net.code = code; status('waiting', code); });
      peer.on('connection', (c) => { if (conn) { c.close(); return; } wire(c); });
      peer.on('error', (e) => {
        if (e.type === 'unavailable-id' && left > 0) { peer.destroy(); tryCode(left - 1); }
        else status('error', friendly(e));
      });
      peer.on('disconnected', () => { if (peer && !peer.destroyed) peer.reconnect(); });
    };
    tryCode(3);
  };

  net.join = async function (code) {
    net.leave();
    code = (code || '').trim().toUpperCase();
    if (code.length !== 4) { status('error', 'Код — 4 буквы.'); return; }
    if (!rtcOk()) { status('error', noRtcText()); return; }
    status('loading');
    try { await loadLib(); } catch (_) { status('error', 'Не загрузилась сетевая библиотека.'); return; }
    net.role = 'guest'; net.code = code;
    peer = new window.Peer({ debug: 0 });
    peer.on('open', () => { status('joining', code); wire(peer.connect(toId(code), { serialization: 'json', reliable: true })); });
    peer.on('error', (e) => status('error', friendly(e)));
  };

  net.send = function (msg) { if (conn && net.connected) try { conn.send(msg); } catch (_) {} };
  net.leave = function () {
    try { if (conn) conn.close(); } catch (_) {}
    try { if (peer) peer.destroy(); } catch (_) {}
    conn = null; peer = null; net.connected = false; net.role = null; net.code = '';
  };
  return net;
}
