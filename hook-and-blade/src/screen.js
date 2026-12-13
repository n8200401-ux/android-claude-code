// Программный поворот в горизонталь. Если браузер не умеет поворачивать экран сам
// (iPhone, встроенные браузеры мессенджеров, просмотр внутри приложений) или телефон
// не поворачивает страницу, вся игра разворачивается на 90° внутри #root.
// Координаты пальца переводятся обратно, так что джойстик и кнопки работают как обычно.

export const view = { rot: false };
const root = () => document.getElementById('root');

// размер игры: в повороте ширина и высота меняются местами
export function viewSize() { return view.rot ? [innerHeight, innerWidth] : [innerWidth, innerHeight]; }

// точка экрана → точка в повёрнутой игре
export function toLocal(x, y) { return view.rot ? [y, innerWidth - x] : [x, y]; }

// левый верхний угол элемента в координатах игры
export function localRect(el) {
  const r = el.getBoundingClientRect();
  return view.rot ? { left: r.top, top: innerWidth - r.right } : { left: r.left, top: r.top };
}

function apply() {
  const el = root(), ds = document.documentElement.style;
  if (!el) return;
  if (view.rot) {
    el.style.width = innerHeight + 'px'; el.style.height = innerWidth + 'px';
    el.style.transform = `translateX(${innerWidth}px) rotate(90deg)`;
    ds.setProperty('--vw', innerHeight + 'px'); ds.setProperty('--vh', innerWidth + 'px');
  } else {
    el.style.width = el.style.height = el.style.transform = '';
    ds.removeProperty('--vw'); ds.removeProperty('--vh');
  }
  document.body.classList.toggle('rot', view.rot);
}

export function setRot(on) {
  if (view.rot === !!on) return;
  view.rot = !!on;
  apply();
  dispatchEvent(new Event('resize'));
}

// телефон сам повернулся горизонтально — программный поворот больше не нужен
addEventListener('resize', () => {
  if (view.rot && innerWidth > innerHeight) { view.rot = false; apply(); dispatchEvent(new Event('resize')); return; }
  if (view.rot) apply();
});

const isPortrait = () => innerHeight > innerWidth;
const wait = (ms) => new Promise((r) => setTimeout(r, ms));

// «Во весь экран»: полный экран → попытка повернуть экран → если всё ещё вертикально, поворачиваем сами
let fsByUs = false;
export async function goLandscape() {
  const d = document, el = d.documentElement, so = screen.orientation;
  const req = el.requestFullscreen || el.webkitRequestFullscreen;
  if (req && !(d.fullscreenElement || d.webkitFullscreenElement)) {
    try { const r = req.call(el, { navigationUI: 'hide' }); if (r && r.then) await r; fsByUs = true; } catch (_) {}
  }
  if (isPortrait() && so && so.lock) { try { await so.lock('landscape'); } catch (_) {} }
  if (isPortrait()) await wait(350);   // браузеру нужно время, чтобы повернуть
  if (isPortrait()) setRot(true);
}
export function leaveLandscape() {
  const d = document, so = screen.orientation;
  setRot(false);
  try { if (so && so.unlock) so.unlock(); } catch (_) {}
  if (d.fullscreenElement || d.webkitFullscreenElement) (d.exitFullscreen || d.webkitExitFullscreen).call(d);
  fsByUs = false;
}
export const isFull = () => view.rot || !!(document.fullscreenElement || document.webkitFullscreenElement);

// вышли из полного экрана жестом «назад» — возвращаем обычный вид
for (const ev of ['fullscreenchange', 'webkitfullscreenchange']) document.addEventListener(ev, () => {
  if (fsByUs && !(document.fullscreenElement || document.webkitFullscreenElement)) { fsByUs = false; setRot(false); }
});
