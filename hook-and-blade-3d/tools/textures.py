#!/usr/bin/env python3
"""Текстуры поверхностей для 3D-версии.

Рисованные (из нейросети) лежат в textures/src/*.png и имеют приоритет;
для остальных рисуется программная текстура в том же «рисованном» стиле.
Все слои склеиваются в вертикальную ленту textures/surfaces.jpg (массив текстур в Godot),
а средние цвета и масштабы пишутся в shaders/surfaces.gdshaderinc.

Запуск: python3 tools/textures.py
"""
import json, math, os, random, sys
import numpy as np
from PIL import Image, ImageDraw, ImageFilter

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
SRC = os.path.join(ROOT, 'textures', 'src')
N = 1024

# слой: (имя, метров на плитку, насколько перекрашивать в цвет вершины 0..1)
LAYERS = [
    ('skin', 5.0, 1.0), ('bark', 1.6, 1.0), ('metal', 1.4, 1.0), ('rock', 4.0, 1.0),
    ('thatch', 2.4, 1.0), ('plaster', 3.0, 1.0), ('leaves', 2.2, 1.0), ('planks', 2.0, 1.0),
    ('roof_tiles', 2.6, 1.0), ('stone_wall', 3.6, 0.45), ('canvas', 1.8, 1.0),
    ('grass', 5.0, 0.8), ('cobble', 3.2, 0.35), ('dirt', 4.0, 0.8), ('field', 7.0, 0.8), ('sand', 4.0, 0.8),
]

rng = np.random.default_rng(7)
random.seed(7)

# ---------- помощники ----------
def pnoise(freq, octaves=4, aniso=(1.0, 1.0), seed=0):
    """Периодический фрактальный шум 0..1 (через спектр, поэтому плитка бесшовная)."""
    r = np.random.default_rng(seed)
    out = np.zeros((N, N))
    amp, tot = 1.0, 0.0
    ky = np.fft.fftfreq(N)[:, None] * N * aniso[1]
    kx = np.fft.fftfreq(N)[None, :] * N * aniso[0]
    k = np.sqrt(kx * kx + ky * ky)
    for o in range(octaves):
        f = freq * 2 ** o
        filt = np.exp(-((k - f) / (f * 0.6 + 0.5)) ** 2)
        w = np.fft.ifft2(np.fft.fft2(r.standard_normal((N, N))) * filt).real
        w = (w - w.mean()) / (w.std() + 1e-9)
        out += w * amp
        tot += amp
        amp *= 0.5
    out /= tot
    return np.clip(out * 0.22 + 0.5, 0, 1)

def lerp(a, b, t):
    return a + (b - a) * t

def hexc(h):
    h = h.lstrip('#')
    return np.array([int(h[i:i + 2], 16) for i in (0, 2, 4)], float)

def ramp(t, cols):
    """Градиент по нескольким цветам, t 0..1 (H×W) -> H×W×3."""
    cols = [hexc(c) if isinstance(c, str) else np.array(c, float) for c in cols]
    t = np.clip(t, 0, 1) * (len(cols) - 1)
    i = np.clip(t.astype(int), 0, len(cols) - 2)
    f = (t - i)[..., None]
    a = np.stack(cols)[i]
    b = np.stack(cols)[i + 1]
    return a + (b - a) * f

def poster(img, levels=7, soft=0.35):
    """Лёгкая постеризация — «мазки» вместо фотошума."""
    l = img.mean(2, keepdims=True) + 1e-3
    lq = np.round(l / 255.0 * levels) / levels * 255.0
    return img * soft + img * (lq / l) * (1 - soft)

class Canvas:
    """Рисование с заворотом краёв (всё бесшовно)."""
    def __init__(self, base):
        self.im = Image.fromarray(np.clip(base, 0, 255).astype(np.uint8), 'RGB')
        self.d = ImageDraw.Draw(self.im)

    def _offs(self, pts, pad):
        xs = [p[0] for p in pts]
        ys = [p[1] for p in pts]
        for ox in (-N, 0, N):
            if max(xs) + ox < -pad or min(xs) + ox > N + pad: continue
            for oy in (-N, 0, N):
                if max(ys) + oy < -pad or min(ys) + oy > N + pad: continue
                yield ox, oy

    def line(self, pts, col, w):
        for ox, oy in self._offs(pts, w):
            self.d.line([(x + ox, y + oy) for x, y in pts], fill=tuple(int(c) for c in col), width=int(w))

    def poly(self, pts, col, outline=None):
        for ox, oy in self._offs(pts, 4):
            self.d.polygon([(x + ox, y + oy) for x, y in pts], fill=tuple(int(c) for c in col),
                           outline=tuple(int(c) for c in outline) if outline is not None else None)

    def ell(self, cx, cy, rx, ry, col, outline=None, ang=0.0, seg=18):
        pts = []
        ca, sa = math.cos(ang), math.sin(ang)
        for i in range(seg):
            t = i / seg * math.tau
            x, y = math.cos(t) * rx, math.sin(t) * ry
            pts.append((cx + x * ca - y * sa, cy + x * sa + y * ca))
        self.poly(pts, col, outline)

    def arr(self):
        return np.asarray(self.im).astype(float)

def blur(a, r):
    im = Image.fromarray(np.clip(a, 0, 255).astype(np.uint8))
    # размытие с заворотом: тайлим 3×3 и вырезаем середину
    big = Image.new('RGB', (N * 3, N * 3))
    for i in range(3):
        for j in range(3):
            big.paste(im, (i * N, j * N))
    big = big.filter(ImageFilter.GaussianBlur(r))
    return np.asarray(big.crop((N, N, 2 * N, 2 * N))).astype(float)

def shade(a, n, k=0.25):
    return a * (1 - k + 2 * k * n[..., None])

# ---------- программные текстуры ----------
def grass():
    big = pnoise(3, 3, seed=1)
    base = ramp(big, ['#5d8a3c', '#6f9a43', '#86ab4f', '#93b55a'])
    base = shade(base, pnoise(24, 3, seed=2), 0.12)
    cv = Canvas(base)
    pal = [hexc(c) for c in ['#4f7c33', '#5f8c3a', '#78a347', '#93bb58', '#a9c96a']]
    for _ in range(26000):
        x, y = random.uniform(0, N), random.uniform(0, N)
        a = random.uniform(0, math.tau)
        l = random.uniform(7, 16)
        c = pal[min(4, int(big[int(y) % N, int(x) % N] * 3 + random.random() * 2.2))]
        cv.line([(x, y), (x + math.cos(a) * l, y + math.sin(a) * l)], c * random.uniform(0.92, 1.08), random.choice([2, 2, 3]))
    for _ in range(90):  # клевер и цветочки
        x, y = random.uniform(0, N), random.uniform(0, N)
        for k in range(3):
            a = k * 2.1 + random.random()
            cv.ell(x + math.cos(a) * 5, y + math.sin(a) * 5, 5, 4, hexc('#7fb24e'), hexc('#4f7c33'), a)
    for _ in range(70):
        x, y = random.uniform(0, N), random.uniform(0, N)
        c = hexc(random.choice(['#f4f1e6', '#f2d65a', '#e9e3f5']))
        for k in range(5):
            a = k * 1.256
            cv.ell(x + math.cos(a) * 3, y + math.sin(a) * 3, 2.6, 2.6, c)
        cv.ell(x, y, 2, 2, hexc('#e8b33a'))
    return cv.arr()

def pebbles(cv, n, rmin, rmax, cols, shadow):
    for _ in range(n):
        x, y = random.uniform(0, N), random.uniform(0, N)
        rx, ry = random.uniform(rmin, rmax), random.uniform(rmin, rmax) * 0.75
        a = random.uniform(0, math.pi)
        c = hexc(random.choice(cols)) * random.uniform(0.9, 1.1)
        cv.ell(x + rx * 0.25, y + ry * 0.35, rx, ry, shadow, None, a)
        cv.ell(x, y, rx, ry, c, c * 0.62, a)
        cv.ell(x - rx * 0.25, y - ry * 0.3, rx * 0.45, ry * 0.4, np.minimum(255, c * 1.18), None, a)

def dirt():
    n = pnoise(4, 4, seed=3)
    base = ramp(n, ['#8a6543', '#9c7550', '#ad8660', '#bb9670'])
    base = shade(base, pnoise(40, 2, seed=4), 0.1)
    # колеи — тёмные полосы вдоль
    rut = np.sin(np.linspace(0, 4 * math.pi, N))[:, None] * np.ones((1, N))
    base *= (1 - 0.06 * (rut > 0.85)[..., None])
    cv = Canvas(poster(base, 8, 0.5))
    pebbles(cv, 700, 2, 7, ['#9f9488', '#8c8176', '#b5a998', '#7d7064'], hexc('#6e5038'))
    return cv.arr()

def sand():
    n = pnoise(3, 3, seed=5)
    base = ramp(n, ['#d9c79c', '#e3d2a8', '#ecdcb4'])
    rip = np.sin((np.arange(N)[:, None] / N * 18 + pnoise(2, 2, seed=6) * 6) * math.tau)
    base *= (0.96 + 0.04 * rip)[..., None]
    base = shade(base, pnoise(90, 2, seed=7), 0.08)
    cv = Canvas(base)
    pebbles(cv, 160, 1.5, 4, ['#bfae8a', '#a99a7c', '#d0c3a5'], hexc('#bda983'))
    return cv.arr()

def field():
    rows = 8
    y = np.arange(N)[:, None] / N
    warp = pnoise(2, 2, seed=8) * 0.08
    s = np.sin((y + warp) * rows * math.tau)
    ridge = np.clip(s * 0.5 + 0.5, 0, 1) ** 0.7
    base = ramp(ridge, ['#5e4330', '#7a573c', '#946d4c', '#a57d59'])
    base = shade(base, pnoise(30, 3, seed=9), 0.14)
    cv = Canvas(poster(base, 8, 0.5))
    for _ in range(1500):  # комья
        x, yy = random.uniform(0, N), random.uniform(0, N)
        c = hexc('#8a6446') * random.uniform(0.85, 1.15)
        cv.ell(x, yy, random.uniform(2, 5), random.uniform(1.5, 3.5), c, c * 0.7, random.uniform(0, 3))
    return cv.arr()

def plaster():
    n = pnoise(2, 4, seed=10)
    base = ramp(n, ['#e4dccb', '#ece5d6', '#f4eee2'])
    base = shade(base, pnoise(60, 2, seed=11), 0.05)
    st = pnoise(3, 3, seed=12)
    base *= (1 - 0.1 * np.clip((st - 0.62) * 6, 0, 1))[..., None]
    cv = Canvas(base)
    for _ in range(14):  # трещины
        x, y = random.uniform(0, N), random.uniform(0, N)
        a = random.uniform(0, math.tau)
        pts = [(x, y)]
        for _ in range(random.randint(5, 12)):
            a += random.uniform(-0.6, 0.6)
            x += math.cos(a) * random.uniform(8, 20)
            y += math.sin(a) * random.uniform(8, 20)
            pts.append((x, y))
        cv.line(pts, hexc('#a89e8c'), 2)
    for _ in range(6):  # отбитая штукатурка — видно кладку
        x, y = random.uniform(0, N), random.uniform(0, N)
        cv.ell(x, y, random.uniform(20, 40), random.uniform(12, 24), hexc('#c9a884'), hexc('#9f8a70'), random.uniform(0, 3))
    return cv.arr()

def planks():
    boards = 6
    w = N // boards
    out = np.zeros((N, N, 3))
    for b in range(boards):
        tone = random.uniform(0.85, 1.12)
        g = pnoise(6, 3, aniso=(1.0, 0.04), seed=20 + b)[:, :w]
        col = ramp(g, ['#6e4a2e', '#85593a', '#9c6c47', '#a8794f']) * tone
        out[:, b * w:(b + 1) * w] = col
    cv = Canvas(poster(out, 9, 0.6))
    for b in range(boards + 1):
        cv.line([(b * w, -10), (b * w, N + 10)], hexc('#3a2618'), 5)
        cv.line([(b * w + 3, -10), (b * w + 3, N + 10)], hexc('#b48a62'), 1)
    for b in range(boards):
        for yy in (N * 0.08, N * 0.58):
            for dx in (0.3, 0.7):
                cv.ell(b * w + w * dx, yy, 3.5, 3.5, hexc('#3f3a38'), hexc('#2a2524'))
        for _ in range(random.randint(0, 2)):
            x, y = b * w + random.uniform(w * 0.25, w * 0.75), random.uniform(0, N)
            cv.ell(x, y, 7, 11, hexc('#5a3a22'), hexc('#3a2618'))
    return cv.arr()

def bark():
    g = pnoise(10, 4, aniso=(1.0, 0.12), seed=30)
    ridges = 1 - np.abs(g - 0.5) * 2
    base = ramp(ridges ** 1.4, ['#3a2a1f', '#56402e', '#6e5440', '#84694f'])
    base = shade(base, pnoise(40, 2, seed=31), 0.1)
    return poster(base, 8, 0.45)

def thatch():
    rows = 6
    h = N / rows
    cv = Canvas(np.full((N, N, 3), hexc('#8d6a34')))
    pal = [hexc(c) for c in ['#b88d45', '#c99d52', '#d8b066', '#e3c27a', '#a97d3c']]
    for r in range(rows + 1):
        y0 = r * h - h * 0.25
        for _ in range(2600):
            x = random.uniform(0, N)
            l = random.uniform(h * 0.6, h * 1.25)
            a = math.pi / 2 + random.uniform(-0.18, 0.18)
            yy = y0 + random.uniform(-h * 0.1, h * 0.25)
            cv.line([(x, yy), (x + math.cos(a) * l, yy + math.sin(a) * l)], random.choice(pal) * random.uniform(0.9, 1.08), random.choice([2, 2, 3]))
        cv.line([(-10, y0 + h * 1.02), (N + 10, y0 + h * 1.02)], hexc('#6e5028'), 5)
    a = cv.arr()
    # тень под каждым рядом
    y = (np.arange(N) % h) / h
    a *= (0.8 + 0.2 * np.clip(y * 3, 0, 1))[:, None, None]
    return a

def roof_tiles():
    rows, cols = 8, 8
    h, w = N / rows, N / cols
    cv = Canvas(np.full((N, N, 3), hexc('#6a2e22')))
    for r in range(rows + 1):
        off = (w / 2) if r % 2 else 0
        for c in range(-1, cols + 1):
            x0 = c * w + off
            y0 = r * h - h * 0.15
            tone = hexc('#b9533c') * random.uniform(0.85, 1.12)
            pts = [(x0 + 2, y0)]
            for i in range(13):
                t = math.pi - i / 12 * math.pi
                pts.append((x0 + w / 2 + math.cos(t) * (w / 2 - 2), y0 + h + math.sin(t) * h * 0.35))
            pts.append((x0 + w - 2, y0))
            cv.poly(pts, tone * 0.55)
            pts2 = [(x + (x0 + w / 2 - x) * 0.08, y - 3) for x, y in pts]
            cv.poly(pts2, tone, tone * 0.5)
            cv.line([(x0 + w * 0.3, y0 + h * 0.15), (x0 + w * 0.3, y0 + h * 0.85)], np.minimum(255, tone * 1.22), 4)
    a = cv.arr()
    y = (np.arange(N) % h) / h
    a *= (0.78 + 0.25 * np.clip(y * 2.2, 0, 1))[:, None, None]
    return a

def rock():
    n = pnoise(3, 5, seed=40)
    base = ramp(n, ['#6f6b66', '#86817a', '#9d978e', '#b3ada3'])
    base = poster(base, 6, 0.35)
    cr = pnoise(5, 3, seed=41)
    crack = np.clip(1 - np.abs(cr - 0.5) * 90, 0, 1)
    base *= (1 - 0.3 * crack)[..., None]
    li = pnoise(6, 3, seed=42)
    m = np.clip((li - 0.68) * 8, 0, 1)[..., None]
    base = base * (1 - m) + ramp(pnoise(30, 2, seed=43), ['#7e8a48', '#9aa458', '#b7b46a']) * m
    return base

def leaves():
    cv = Canvas(np.full((N, N, 3), hexc('#2f4f2a')))
    pal = [hexc(c) for c in ['#3a6331', '#467a3a', '#558a43', '#679b4d', '#7aad5a', '#8dbd67']]
    for layer in range(6):
        for _ in range(1500):
            x, y = random.uniform(0, N), random.uniform(0, N)
            a = random.uniform(0, math.tau)
            l = random.uniform(10, 18)
            c = pal[min(5, layer + random.randint(-1, 1))] * random.uniform(0.92, 1.06)
            cx, cy = x + math.cos(a) * l * 0.5, y + math.sin(a) * l * 0.5
            cv.ell(cx, cy, l * 0.55, l * 0.25, c, c * 0.7, a)
            cv.line([(x, y), (x + math.cos(a) * l, y + math.sin(a) * l)], c * 0.78, 1)
    return cv.arr()

def metal():
    n = pnoise(4, 4, seed=50)
    base = ramp(n, ['#45474e', '#54575f', '#62656e'])
    base = shade(base, pnoise(80, 2, aniso=(1, 0.1), seed=51), 0.06)
    ru = pnoise(5, 3, seed=52)
    m = np.clip((ru - 0.6) * 6, 0, 1)[..., None]
    base = base * (1 - m) + ramp(pnoise(30, 2, seed=53), ['#6e3f25', '#8b5230', '#a6683c']) * m
    cv = Canvas(base)
    for i in range(3):
        p = i * N / 2
        cv.line([(p, -10), (p, N + 10)], hexc('#2a2b30'), 6)
        cv.line([(-10, p), (N + 10, p)], hexc('#2a2b30'), 6)
        cv.line([(p + 5, -10), (p + 5, N + 10)], hexc('#8a8e98'), 2)
        cv.line([(-10, p + 5), (N + 10, p + 5)], hexc('#8a8e98'), 2)
    for i in range(2):
        for j in range(2):
            for k in range(8):
                t = (k + 0.5) / 8
                for x, y in [(i * N / 2 + 22, j * N / 2 + t * N / 2), (i * N / 2 + t * N / 2, j * N / 2 + 22)]:
                    cv.ell(x, y, 7, 7, hexc('#6c6f78'), hexc('#2a2b30'))
                    cv.ell(x - 2, y - 2, 3, 3, hexc('#a3a7b0'))
    return cv.arr()

def canvas():
    x = np.arange(N)
    weave = (np.sin(x[None, :] * math.tau / 6) * np.sin(x[:, None] * math.tau / 6))
    base = ramp(pnoise(3, 3, seed=60), ['#d7ccb2', '#e2d8c0', '#ece3cd'])
    base *= (0.95 + 0.05 * weave)[..., None]
    st = pnoise(3, 3, seed=61)
    base *= (1 - 0.12 * np.clip((st - 0.6) * 5, 0, 1))[..., None]
    cv = Canvas(base)
    for p in (N * 0.25, N * 0.75):
        cv.line([(p, -10), (p, N + 10)], hexc('#b9ad92'), 4)
        for yy in range(0, N, 16):
            cv.line([(p - 7, yy), (p - 7, yy + 8)], hexc('#8f846c'), 2)
            cv.line([(p + 7, yy + 8), (p + 7, yy + 16)], hexc('#8f846c'), 2)
    return cv.arr()

def skin():
    n = pnoise(2, 4, seed=70)
    base = ramp(n, ['#bdb3b0', '#cdc4c0', '#dad2cd'])
    fib = pnoise(14, 3, aniso=(1.0, 0.1), seed=71)
    base *= (0.9 + 0.16 * fib)[..., None]
    cv = Canvas(base)
    for _ in range(26):  # жилы
        x, y = random.uniform(0, N), random.uniform(0, N)
        a = random.uniform(1.2, 1.9)
        pts = [(x, y)]
        for _ in range(random.randint(8, 18)):
            a += random.uniform(-0.35, 0.35)
            x += math.cos(a) * 14
            y += math.sin(a) * 14
            pts.append((x, y))
        cv.line(pts, hexc('#9e95a6'), random.choice([2, 3]))
    return blur(cv.arr(), 1.2)

GEN = {'grass': grass, 'dirt': dirt, 'sand': sand, 'field': field, 'plaster': plaster, 'planks': planks,
       'bark': bark, 'thatch': thatch, 'roof_tiles': roof_tiles, 'rock': rock, 'leaves': leaves,
       'metal': metal, 'canvas': canvas, 'skin': skin}

# ---------- рисованные (нейросеть): обрезка и сшивка краёв ----------
def crossfade(a, band):
    """Делает плитку бесшовной: края плавно перетекают друг в друга."""
    h, w, _ = a.shape
    t = np.linspace(0, 1, band)[None, :, None]
    left = a[:, :band] * t + a[:, w - band:] * (1 - t)
    a = np.concatenate([left, a[:, band:w - band]], axis=1)
    t = np.linspace(0, 1, band)[:, None, None]
    top = a[:band] * t + a[h - band:] * (1 - t)
    return np.concatenate([top, a[band:h - band]], axis=0)

def mortar_rows(a):
    l = a.mean(2).mean(1)
    return [i for i in range(2, len(l) - 2) if l[i] == l[i - 2:i + 3].min() and l[i] < l.mean() - 12]

ROWED = ('stone_wall', 'thatch', 'roof_tiles')

def seam(a, axis):
    """Насколько стык краёв заметнее обычной разницы соседних пикселей."""
    inner = np.abs(np.diff(a, axis=axis)).mean()
    edge = np.abs(a.take(0, axis=axis) - a.take(-1, axis=axis)).mean()
    return edge / max(inner, 0.5)

def soft_seams(a):
    """Почти бесшовную картинку сглаживает узкой полосой, явный шов — широкой."""
    h, w, _ = a.shape
    for axis in (1, 0):
        r = seam(a, axis)
        if r < 1.3: continue
        n = a.shape[axis]
        band = 24 if r < 3.0 else max(16, n // 14)
        t = np.linspace(0, 1, band)
        t = t[None, :, None] if axis == 1 else t[:, None, None]
        if axis == 1:
            a = np.concatenate([a[:, :band] * t + a[:, n - band:] * (1 - t), a[:, band:n - band]], axis=1)
        else:
            a = np.concatenate([a[:band] * t + a[n - band:] * (1 - t), a[band:n - band]], axis=0)
    return a

def load_painted(name):
    p = os.path.join(SRC, name + '.png')
    if not os.path.exists(p):
        p = os.path.join(SRC, name + '.jpg')
        if not os.path.exists(p): return None
    a = np.asarray(Image.open(p).convert('RGB')).astype(float)
    if name in ROWED:
        rows = mortar_rows(a)
        if len(rows) >= 5:
            # целое число рядов (у кладки — чётное, чтобы перевязка швов совпала сверху и снизу)
            k = len(rows) - 1
            if name == 'stone_wall': k = k // 2 * 2
            a = a[rows[0]:rows[k]]
            a = np.concatenate([a, a], axis=0) if a.shape[0] < a.shape[1] * 0.5 else a
    a = soft_seams(a)
    return np.asarray(Image.fromarray(np.clip(a, 0, 255).astype(np.uint8)).resize((N, N), Image.LANCZOS)).astype(float)

def main():
    os.makedirs(SRC, exist_ok=True)
    tiles, refs = [], []
    for name, scale, tint in LAYERS:
        a = load_painted(name)
        how = 'рисованная'
        if a is None:
            a = GEN[name]()
            how = 'программная'
        a = np.clip(a, 0, 255)
        tiles.append(a.astype(np.uint8))
        refs.append(a.reshape(-1, 3).mean(0) / 255.0)
        print(f'{name:12s} {how}')
    strip = np.concatenate(tiles, axis=0)
    Image.fromarray(strip).save(os.path.join(ROOT, 'textures', 'surfaces.jpg'), quality=90)
    prev = Image.fromarray(np.concatenate([np.concatenate([np.asarray(Image.fromarray(t).resize((256, 256))) for t in tiles[i:i + 4]], axis=1) for i in range(0, len(tiles), 4)], axis=0))
    prev.save(os.path.join(HERE, 'textures_preview.png'))
    with open(os.path.join(ROOT, 'shaders', 'surfaces.gdshaderinc'), 'w') as f:
        f.write('// создано tools/textures.py — не править руками\n')
        f.write('const int SURF_N = %d;\n' % len(LAYERS))
        f.write('const vec3 SURF_REF[%d] = vec3[](%s);\n' % (len(LAYERS), ', '.join('vec3(%.4f, %.4f, %.4f)' % tuple(r) for r in refs)))
        f.write('const float SURF_SCALE[%d] = float[](%s);\n' % (len(LAYERS), ', '.join('%.3f' % (1.0 / s) for _, s, _ in LAYERS)))
        f.write('const float SURF_TINT[%d] = float[](%s);\n' % (len(LAYERS), ', '.join('%.2f' % t for _, _, t in LAYERS)))
    print('слоёв:', len(LAYERS))

if __name__ == '__main__':
    main()
