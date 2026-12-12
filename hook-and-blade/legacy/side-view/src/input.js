// Ввод.
// Телефон: касание левой половины экрана — левый трос, правой — правый.
//          Держишь палец — трос держит и подтягивает, отпустил — отцепился.
// Компьютер: ЛКМ / ПКМ (или Q / E) — тросы в точку курсора, Пробел — пар, R — заново.

export function bindInput(canvas, h) {
  const fingers = new Map(); // pointerId -> сторона

  canvas.addEventListener('pointerdown', (e) => {
    if (e.pointerType === 'mouse') return;
    e.preventDefault();
    h.any();
    const side = e.clientX < window.innerWidth / 2 ? 'L' : 'R';
    // Новый палец на той же стороне перехватывает трос
    for (const [id, s] of fingers) if (s === side) fingers.delete(id);
    fingers.set(e.pointerId, side);
    h.hookDown(side, e.clientX, e.clientY);
  }, { passive: false });

  const up = (e) => {
    if (e.pointerType === 'mouse') return;
    const side = fingers.get(e.pointerId);
    if (!side) return;
    fingers.delete(e.pointerId);
    h.hookUp(side);
  };
  canvas.addEventListener('pointerup', up);
  canvas.addEventListener('pointercancel', up);

  let mx = window.innerWidth / 2, my = window.innerHeight / 2;
  canvas.addEventListener('mousemove', (e) => { mx = e.clientX; my = e.clientY; });
  canvas.addEventListener('mousedown', (e) => {
    h.any();
    if (e.button === 0) h.hookDown('L', e.clientX, e.clientY);
    else if (e.button === 2) h.hookDown('R', e.clientX, e.clientY);
  });
  window.addEventListener('mouseup', (e) => {
    if (e.button === 0) h.hookUp('L');
    else if (e.button === 2) h.hookUp('R');
  });
  canvas.addEventListener('contextmenu', (e) => e.preventDefault());

  window.addEventListener('keydown', (e) => {
    if (e.repeat) return;
    h.any();
    if (e.code === 'Space' || e.code === 'ShiftLeft') { e.preventDefault(); h.boost(); }
    else if (e.code === 'KeyQ') h.hookDown('L', mx, my);
    else if (e.code === 'KeyE') h.hookDown('R', mx, my);
    else if (e.code === 'KeyR') h.reset();
  });
  window.addEventListener('keyup', (e) => {
    if (e.code === 'KeyQ') h.hookUp('L');
    else if (e.code === 'KeyE') h.hookUp('R');
  });

  // Потеря фокуса: отпускаем всё, чтобы трос не «залип»
  window.addEventListener('blur', () => { fingers.clear(); h.hookUp('L'); h.hookUp('R'); });
}
