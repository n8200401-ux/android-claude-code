// Векторный «художник»: заливка + обводка одной толщины на экране, как в аниме.

export function hexA(c, a) {
  if (c.startsWith('rgba')) return c.replace(/[\d.]+\)$/, a + ')');
  const n = parseInt(c.slice(1), 16);
  return `rgba(${(n >> 16) & 255},${(n >> 8) & 255},${n & 255},${a})`;
}

export function createPainter(ctx, outline) {
  const P = {
    ctx,
    lw: 1.5, // толщина обводки в единицах мира; main.js подстраивает её под масштаб

    finish(fill, o) {
      if (fill) { ctx.fillStyle = fill; ctx.fill(); }
      if (o) { ctx.strokeStyle = outline; ctx.lineWidth = P.lw; ctx.lineJoin = 'round'; ctx.stroke(); }
    },
    rect(x, y, w, h, fill, o) { ctx.beginPath(); ctx.rect(x, y, w, h); P.finish(fill, o); },
    rrect(x, y, w, h, r, fill, o) { ctx.beginPath(); ctx.roundRect(x, y, w, h, r); P.finish(fill, o); },
    ellipse(cx, cy, rx, ry, fill, o) { ctx.beginPath(); ctx.ellipse(cx, cy, Math.max(0.1, rx), Math.max(0.1, ry), 0, 0, Math.PI * 2); P.finish(fill, o); },
    disc(cx, cy, r, fill, o) { P.ellipse(cx, cy, r, r, fill, o); },
    poly(pts, fill, o) {
      ctx.beginPath();
      pts.forEach((p, i) => (i ? ctx.lineTo(p[0], p[1]) : ctx.moveTo(p[0], p[1])));
      ctx.closePath();
      P.finish(fill, o);
    },
    line(x1, y1, x2, y2, color, w = 1) {
      ctx.beginPath(); ctx.moveTo(x1, y1); ctx.lineTo(x2, y2);
      ctx.strokeStyle = color; ctx.lineWidth = w; ctx.lineCap = 'round'; ctx.stroke();
    },
    glow(cx, cy, r, color, a) {
      const g = ctx.createRadialGradient(cx, cy, 0, cx, cy, r);
      g.addColorStop(0, hexA(color, a));
      g.addColorStop(1, hexA(color, 0));
      ctx.fillStyle = g;
      ctx.fillRect(cx - r, cy - r, r * 2, r * 2);
    },
  };
  return P;
}
