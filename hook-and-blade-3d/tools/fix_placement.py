"""Проверка расстановки мира: мелкие предметы не должны стоять в домах, стенах, воде
и друг в друге; деревья — врастать кронами в крыши. Сдвигает такие предметы на
ближайшее свободное место (по спирали) и правит data/world.json на месте.
Запуск: python3 tools/fix_placement.py [--dry]"""
import json, math, sys

P = 'data/world.json'
d = json.load(open(P))
dry = '--dry' in sys.argv

BUILD = {'house', 'cottage', 'barracks', 'church', 'crypt', 'wall', 'gate', 'ruin', 'tent', 'stall', 'grave', 'altar', 'pump'}
BUILD_C = {'tower', 'belfry', 'windmill', 'well', 'watchtower', 'crane', 'stone', 'pillar', 'skull'}
MOVE = {'hay', 'barrels', 'crates', 'rack', 'cart', 'anvil', 'lantern', 'fire', 'pole', 'dummy'}

river = d['river']
segs = [(river[i][0], river[i][1], river[i + 1][0], river[i + 1][1]) for i in range(len(river) - 1)]

def seg_d(x, y, s):
    ax, ay, bx, by = s
    dx, dy = bx - ax, by - ay
    t = max(0.0, min(1.0, ((x - ax) * dx + (y - ay) * dy) / (dx * dx + dy * dy or 1)))
    return math.hypot(x - ax - dx * t, y - ay - dy * t)

def in_rect(x, y, r, m=0):
    return r['x'] - m <= x <= r['x'] + r.get('w', 0) + m and r['y'] - m <= y <= r['y'] + r.get('h', r.get('d', 0)) + m

def water(x, y, m=0.0):
    for b in d['bridges']:
        if in_rect(x, y, b): return False
    for i in d['islands']:
        if math.hypot(x - i['x'], y - i['y']) < i['r'] - m: return False
    for l in d['lakes']:
        dx, dy = (x - l['x']) / (l['rx'] + m), (y - l['y']) / (l['ry'] + m)
        if dx * dx + dy * dy < 1: return True
    return any(seg_d(x, y, s) < d['RIVER']['hw'] + m for s in segs)

def foot(s):
    """(cx, cy, hx, hy) — центр и полуразмеры прямоугольника, круг — как квадрат."""
    if s['t'] == 'rect':
        return s['x'] + s['w'] / 2, s['y'] + s['d'] / 2, s['w'] / 2, s['d'] / 2
    r = s.get('r', 8)
    return s['x'], s['y'], r, r

def hit(a, b, m):
    return abs(a[0] - b[0]) < a[2] + b[2] + m and abs(a[1] - b[1]) < a[3] + b[3] + m

sol = d['solids']
build = [foot(s) for s in sol if (s['kind'] in BUILD and s['t'] == 'rect') or s['kind'] in BUILD_C]
houses = [foot(s) for s in sol if s['kind'] in ('house', 'cottage', 'barracks', 'church', 'crypt')]
moves = []

def clear(f, others, wm):
    if any(hit(f, b, 6) for b in build): return False
    if any(hit(f, o, 6) for o in others): return False
    for px in (f[0] - f[2], f[0] + f[2]):
        for py in (f[1] - f[3], f[1] + f[3]):
            if water(px, py, wm): return False
    return True

def relocate(s, others, wm=8.0, tag=''):
    f = foot(s)
    if clear(f, others, wm): return None
    for rad in range(10, 260, 8):
        for k in range(16):
            a = k * math.pi / 8 + rad * 0.05
            g = (f[0] + math.cos(a) * rad, f[1] + math.sin(a) * rad, f[2], f[3])
            if clear(g, others, wm):
                return g[0] - f[0], g[1] - f[1]
    return None

placed = []
for s in sol:
    if s['kind'] not in MOVE: continue
    mv = relocate(s, placed)
    if mv:
        moves.append((s['kind'], round(s['x']), round(s['y']), round(mv[0]), round(mv[1])))
        ox, oy = (s['x'] + s['w'] / 2, s['y'] + s['d'] / 2) if s['t'] == 'rect' else (s['x'], s['y'])
        s['x'] += mv[0]; s['y'] += mv[1]
        # парная запись в things (по виду и ближайшей точке)
        best = min((t for t in d['things'] if t['kind'] == s['kind']), key=lambda t: math.hypot(t['x'] - ox, t['y'] - oy), default=None)
        if best and math.hypot(best['x'] - ox, best['y'] - oy) < 30:
            best['x'] += mv[0]; best['y'] += mv[1]
        for lst in ('lights',):
            for L in d.get(lst, []):
                if isinstance(L, dict) and abs(L.get('x', -1e9) - ox) < 1 and abs(L.get('y', -1e9) - oy) < 1:
                    L['x'] += mv[0]; L['y'] += mv[1]
    placed.append(foot(s))

# бельевые верёвки: шириной w вдоль X, только в things
for t in d['things']:
    if t['kind'] != 'laundry': continue
    w = t.get('w', 120)
    fake = {'t': 'rect', 'x': t['x'] - w / 2, 'y': t['y'] - 4, 'w': w, 'd': 8}
    mv = relocate(fake, placed)
    if mv:
        moves.append(('laundry', round(t['x']), round(t['y']), round(mv[0]), round(mv[1])))
        t['x'] += mv[0]; t['y'] += mv[1]
    placed.append(foot({'t': 'rect', 'x': t['x'] - w / 2, 'y': t['y'] - 4, 'w': w, 'd': 8}))

# деревья у домов: крона (~38 px) не должна заходить на крышу
for s in sol:
    if s['kind'] != 'tree': continue
    f = (s["x"], s["y"], 40, 40)
    if any(hit(f, h, 12) for h in houses):
        for rad in range(8, 200, 6):
            ok = None
            for k in range(16):
                a = k * math.pi / 8
                g = (f[0] + math.cos(a) * rad, f[1] + math.sin(a) * rad, 40, 40)
                if not any(hit(g, b, 12) for b in build) and not water(g[0], g[1], 10):
                    ok = g; break
            if ok:
                mvx, mvy = ok[0] - f[0], ok[1] - f[1]
                moves.append(('tree', round(s['x']), round(s['y']), round(mvx), round(mvy)))
                for t in d['things']:
                    if t['kind'] == 'tree' and abs(t['x'] - s['x']) < 0.5 and abs(t['y'] - s['y']) < 0.5:
                        t['x'] += mvx; t['y'] += mvy
                s['x'] += mvx; s['y'] += mvy
                break

for m in moves: print('MOVE', *m)
print('moved', len(moves))
if not dry:
    open(P, 'w').write(json.dumps(d, separators=(',', ':'), ensure_ascii=False))
