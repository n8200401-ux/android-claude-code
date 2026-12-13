// Ввод: плавающий джойстик слева, кнопки справа, клавиатура для компьютера.
// Координаты пальца считаются в системе игры (учитывая программный поворот, см. screen.js).
// Кнопки одноразовые: нажатие запоминается, пока игра его не заберёт через take().

import { toLocal, localRect } from './screen.js';

export function createInput({ zone, stick, knob, buttons, onFirst }) {
  const move = { x: 0, y: 0 };
  const queued = new Set();
  const keys = new Set();
  let stickId = null, ox = 0, oy = 0, touchMove = { x: 0, y: 0 };
  const maxR = () => stick.offsetWidth * 0.42;

  function first() { if (onFirst) onFirst(); }

  // ---------- джойстик ----------
  zone.addEventListener('pointerdown', (e) => {
    first();
    if (stickId !== null) return;
    stickId = e.pointerId;
    try { zone.setPointerCapture(e.pointerId); } catch (_) {}
    const r = localRect(zone);
    [ox, oy] = toLocal(e.clientX, e.clientY);
    stick.style.left = `${ox - r.left}px`; stick.style.top = `${oy - r.top}px`;
    stick.classList.add('on');
    knob.style.transform = 'translate(-50%,-50%)';
    e.preventDefault();
  });
  zone.addEventListener('pointermove', (e) => {
    if (e.pointerId !== stickId) return;
    const [ex, ey] = toLocal(e.clientX, e.clientY);
    let dx = ex - ox, dy = ey - oy;
    const m = maxR(), d = Math.hypot(dx, dy);
    // если палец ушёл далеко, джойстик едет за ним
    if (d > m * 1.6) {
      const k = (d - m * 1.6) / d; ox += dx * k; oy += dy * k;
      const r = localRect(zone);
      stick.style.left = `${ox - r.left}px`; stick.style.top = `${oy - r.top}px`;
      dx = ex - ox; dy = ey - oy;
    }
    const dd = Math.hypot(dx, dy), cl = Math.min(dd, m);
    const ux = dd ? dx / dd : 0, uy = dd ? dy / dd : 0;
    knob.style.transform = `translate(calc(-50% + ${ux * cl}px), calc(-50% + ${uy * cl}px))`;
    const v = dd < m * 0.12 ? 0 : Math.min(1, dd / m);
    touchMove = { x: ux * v, y: uy * v };
  });
  const endStick = (e) => {
    if (e.pointerId !== stickId) return;
    stickId = null; touchMove = { x: 0, y: 0 };
    stick.classList.remove('on');
  };
  zone.addEventListener('pointerup', endStick);
  zone.addEventListener('pointercancel', endStick);

  // ---------- кнопки ----------
  for (const [name, el] of Object.entries(buttons)) {
    el.addEventListener('pointerdown', (e) => {
      first();
      queued.add(name);
      el.classList.add('down');
      if (navigator.vibrate) try { navigator.vibrate(8); } catch (_) {}
      e.preventDefault(); e.stopPropagation();
    });
    const up = () => el.classList.remove('down');
    el.addEventListener('pointerup', up); el.addEventListener('pointercancel', up); el.addEventListener('pointerleave', up);
    el.addEventListener('contextmenu', (e) => e.preventDefault());
  }

  // ---------- клавиатура ----------
  const KEYMAP = { KeyJ: 'attack', KeyK: 'hook', Space: 'steam', KeyL: 'steam', KeyE: 'action', Enter: 'action', KeyF: 'climb', KeyR: 'reload', KeyQ: 'swap' };
  window.addEventListener('keydown', (e) => {
    if (e.target && e.target.tagName === 'INPUT') return;
    first();
    keys.add(e.code);
    if (KEYMAP[e.code] && !e.repeat) { queued.add(KEYMAP[e.code]); const b = buttons[KEYMAP[e.code]]; if (b) { b.classList.add('down'); setTimeout(() => b.classList.remove('down'), 120); } }
    if (e.code === 'Space' || e.code.startsWith('Arrow')) e.preventDefault();
  });
  window.addEventListener('keyup', (e) => keys.delete(e.code));
  window.addEventListener('blur', () => { keys.clear(); stickId = null; touchMove = { x: 0, y: 0 }; stick.classList.remove('on'); });

  return {
    move,
    update() {
      let kx = (keys.has('KeyD') || keys.has('ArrowRight') ? 1 : 0) - (keys.has('KeyA') || keys.has('ArrowLeft') ? 1 : 0);
      let ky = (keys.has('KeyS') || keys.has('ArrowDown') ? 1 : 0) - (keys.has('KeyW') || keys.has('ArrowUp') ? 1 : 0);
      if (kx || ky) {
        const d = Math.hypot(kx, ky), walk = keys.has('ShiftLeft') || keys.has('ShiftRight');
        move.x = (kx / d) * (walk ? 0.6 : 1); move.y = (ky / d) * (walk ? 0.6 : 1);
      } else { move.x = touchMove.x; move.y = touchMove.y; }
    },
    take(name) { if (queued.has(name)) { queued.delete(name); return true; } return false; },
    clear() { queued.clear(); },
    keys,
  };
}
