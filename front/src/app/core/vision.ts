// Visao dinamica, paredes e areas de efeito (as mesmas contas da tela /mesa e do servidor). Sem nada de tela.
import { AreaTemplate, Scene, Token, Wall } from './models';
import { th, tw } from './map-math';

export type Pt = [number, number];

/** Pes -> pixels na cena. */
export function feetPx(s: Scene, ft: number): number {
  return ft / (s.feetPerCell || 5) * s.gridSizePx;
}

/** Paredes que tapam a visao e o movimento agora (parede, ou porta fechada). */
export function blockingWalls(s: Scene): Wall[] {
  return (s.walls || []).filter(w => w.type === 'WALL' || !w.open);
}

/** Poligono do que se ve de (ox, oy): raios ate as pontas das paredes (e um pouco pra cada lado). */
export function visibilityPolygon(ox: number, oy: number, walls: Wall[], w: number, h: number): Pt[] {
  const m = 4000, segs = walls.map(x => [x.x1, x.y1, x.x2, x.y2]);
  segs.push([-m, -m, w + m, -m], [w + m, -m, w + m, h + m], [w + m, h + m, -m, h + m], [-m, h + m, -m, -m]);
  const angles: number[] = [];
  for (const s of segs) for (const [px, py] of [[s[0], s[1]], [s[2], s[3]]]) {
    const a = Math.atan2(py - oy, px - ox); angles.push(a - 0.0001, a, a + 0.0001);
  }
  const pts: [number, number, number][] = [];
  for (const a of angles) {
    const dx = Math.cos(a), dy = Math.sin(a);
    let best = Infinity;
    for (const s of segs) {
      const sdx = s[2] - s[0], sdy = s[3] - s[1], den = dx * sdy - dy * sdx;
      if (Math.abs(den) < 1e-12) continue;
      const t = ((s[0] - ox) * sdy - (s[1] - oy) * sdx) / den, u = ((s[0] - ox) * dy - (s[1] - oy) * dx) / den;
      if (t > 0 && u >= 0 && u <= 1 && t < best) best = t;
    }
    if (best < Infinity) pts.push([a, ox + dx * best, oy + dy * best]);
  }
  pts.sort((p, q) => p[0] - q[0]);
  return pts.map(p => [p[1], p[2]]);
}

export function pointInPoly(poly: Pt[], x: number, y: number): boolean {
  let inside = false;
  for (let i = 0, j = poly.length - 1; i < poly.length; j = i++) {
    const [xi, yi] = poly[i], [xj, yj] = poly[j];
    if ((yi > y) !== (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) inside = !inside;
  }
  return inside;
}

export function distToSegment(px: number, py: number, w: Wall): number {
  const dx = w.x2 - w.x1, dy = w.y2 - w.y1, len = dx * dx + dy * dy;
  const t = len ? Math.max(0, Math.min(1, ((px - w.x1) * dx + (py - w.y1) * dy) / len)) : 0;
  return Math.hypot(px - (w.x1 + t * dx), py - (w.y1 + t * dy));
}

/** Os dois segmentos se cruzam (encostar na ponta nao conta)? Mesma conta do Wall.crosses do servidor. */
export function segmentsCross(ax: number, ay: number, bx: number, by: number, w: Wall): boolean {
  const c = (ox: number, oy: number, px: number, py: number, qx: number, qy: number) => (px - ox) * (qy - oy) - (py - oy) * (qx - ox);
  const d1 = c(w.x1, w.y1, w.x2, w.y2, ax, ay), d2 = c(w.x1, w.y1, w.x2, w.y2, bx, by);
  const d3 = c(ax, ay, bx, by, w.x1, w.y1), d4 = c(ax, ay, bx, by, w.x2, w.y2);
  return ((d1 > 0 && d2 < 0) || (d1 < 0 && d2 > 0)) && ((d3 > 0 && d4 < 0) || (d3 < 0 && d4 > 0));
}

/** Ponta de parede: canto da casa na grade quadrada; sem grade ou hexagono, o ponto. */
export function snapPoint(s: Scene, x: number, y: number): Pt {
  const g = s.gridSizePx;
  if (s.gridType === 'SQUARE') return [Math.round(x / g) * g, Math.round(y / g) * g];
  return [Math.round(x), Math.round(y)];
}

// ---------------- areas de efeito ----------------

/** Mesma conta do servidor (AreaTemplate.covers). */
export function areaCovers(s: Scene, a: AreaTemplate, px: number, py: number): boolean {
  const size = feetPx(s, a.sizeFt), dx = px - a.x, dy = py - a.y;
  switch (a.shape) {
    case 'CIRCLE': return Math.hypot(dx, dy) <= size + 0.5;
    case 'SQUARE': return Math.abs(dx) <= size / 2 + 0.5 && Math.abs(dy) <= size / 2 + 0.5;
    case 'CONE': {
      const d = Math.hypot(dx, dy);
      if (d < 0.5) return true;
      if (d > size + 0.5) return false;
      let diff = Math.abs(Math.atan2(dy, dx) - a.angle * Math.PI / 180);
      diff = Math.min(diff, 2 * Math.PI - diff);
      return diff <= Math.atan(0.5) + 1e-9;
    }
    case 'LINE': {
      const rad = a.angle * Math.PI / 180, along = dx * Math.cos(rad) + dy * Math.sin(rad), across = -dx * Math.sin(rad) + dy * Math.cos(rad);
      return along >= -0.5 && along <= size + 0.5 && Math.abs(across) <= feetPx(s, a.widthFt || 5) / 2 + 0.5;
    }
  }
  return false;
}

/** Dentro da area e com linha livre ate a origem (parede ou porta fechada no meio = a area nao chega). */
export function areaCoversToken(s: Scene, a: AreaTemplate, t: Token): boolean {
  const g = s.gridSizePx, walls = blockingWalls(s);
  const cols = Math.max(1, Math.round(tw(t))), rows = Math.max(1, Math.round(th(t))), cw = tw(t) * g / cols, ch = th(t) * g / rows;
  for (let i = 0; i < cols; i++) for (let j = 0; j < rows; j++) {
    const px = t.x + (i + 0.5) * cw, py = t.y + (j + 0.5) * ch;
    if (areaCovers(s, a, px, py) && !walls.some(w => segmentsCross(a.x, a.y, px, py, w))) return true;
  }
  return false;
}

/** Contorno da area num contexto de canvas. */
export function areaPathOn(c: CanvasRenderingContext2D, s: Scene, a: AreaTemplate): void {
  const size = feetPx(s, a.sizeFt), rad = a.angle * Math.PI / 180;
  c.beginPath();
  if (a.shape === 'CIRCLE') c.arc(a.x, a.y, size, 0, Math.PI * 2);
  else if (a.shape === 'SQUARE') c.rect(a.x - size / 2, a.y - size / 2, size, size);
  else if (a.shape === 'CONE') {
    const hh = Math.atan(0.5), rr = size / Math.cos(hh);
    c.moveTo(a.x, a.y);
    c.lineTo(a.x + rr * Math.cos(rad - hh), a.y + rr * Math.sin(rad - hh));
    c.lineTo(a.x + rr * Math.cos(rad + hh), a.y + rr * Math.sin(rad + hh));
    c.closePath();
  } else {
    const ww = feetPx(s, a.widthFt || 5) / 2, nx = -Math.sin(rad) * ww, ny = Math.cos(rad) * ww;
    const ex = a.x + Math.cos(rad) * size, ey = a.y + Math.sin(rad) * size;
    c.moveTo(a.x + nx, a.y + ny); c.lineTo(ex + nx, ey + ny); c.lineTo(ex - nx, ey - ny); c.lineTo(a.x - nx, a.y - ny);
    c.closePath();
  }
}

// ---------------- o que o jogador enxerga ----------------

export interface SightSource { x: number; y: number; r: number; dv: number; poly: Pt[]; }
export interface SightLight { x: number; y: number; bright: number; dim: number; poly: Pt[]; }
export interface Sight { sources: SightSource[]; lights: SightLight[]; dark: boolean; dim: boolean; darkness: AreaTemplate[]; }

/** Luzes da cena escura: tokens com luz (tocha, lanterna; objeto de cenario com luz serve de tocha na parede). */
export function sceneLights(s: Scene, walls: Wall[], w: number, h: number): SightLight[] {
  if ((s.lighting || 'BRIGHT') !== 'DARK') return [];
  const g = s.gridSizePx;
  return s.tokens.filter(t => t.lightBrightFt || t.lightDimFt).map(t => {
    const x = t.x + g * tw(t) / 2, y = t.y + g * th(t) / 2, half = g * Math.max(tw(t), th(t)) / 2;
    const bright = t.lightBrightFt ? feetPx(s, t.lightBrightFt) + half : 0;
    return { x, y, bright, dim: bright + feetPx(s, t.lightDimFt || 0) + (bright ? 0 : half), poly: visibilityPolygon(x, y, walls, w, h) };
  });
}

/**
 * Jogador com visao dinamica: de onde ele ve (os tokens dele), ate onde, e a luz da cena. Cena escura: so ve o que
 * uma luz alcanca ou o que esta na visao no escuro. Escuridao magica: nada. null = ve tudo (mestre ou visao desligada).
 */
export function playerSight(s: Scene, mine: (t: Token) => boolean, w: number, h: number): Sight | null {
  if (!s.visionEnabled) return null;
  const g = s.gridSizePx, walls = blockingWalls(s);
  const sources = s.tokens.filter(mine).map(t => {
    const x = t.x + g * tw(t) / 2, y = t.y + g * th(t) / 2, half = g * Math.max(tw(t), th(t)) / 2;
    const r = t.visionFt == null ? Infinity : feetPx(s, t.visionFt) + half;
    return { x, y, r, dv: t.darkvisionFt ? feetPx(s, t.darkvisionFt) + half : 0, poly: visibilityPolygon(x, y, walls, w, h) };
  });
  const lighting = s.lighting || 'BRIGHT';
  return { sources, lights: sceneLights(s, walls, w, h), dark: lighting === 'DARK', dim: lighting === 'DIM',
    darkness: (s.templates || []).filter(a => a.darkness) };
}

function litAt(sight: Sight, x: number, y: number, slack = 0): boolean {
  return sight.lights.some(l => Math.hypot(x - l.x, y - l.y) <= l.dim + slack && pointInPoly(l.poly, x, y));
}

function visibleFrom(s: Scene, sight: Sight, src: SightSource, x: number, y: number, slack = 0): boolean {
  if (sight.darkness.some(a => areaCovers(s, a, x, y))) return false;
  return !sight.dark || Math.hypot(x - src.x, y - src.y) <= src.dv + slack || litAt(sight, x, y, slack);
}

/** O jogador ve este ponto? (null = sem visao dinamica: ve.) */
export function canSee(s: Scene, sight: Sight | null, x: number, y: number): boolean {
  if (!sight) return true;
  return sight.sources.some(src => Math.hypot(x - src.x, y - src.y) <= src.r && pointInPoly(src.poly, x, y) && visibleFrom(s, sight, src, x, y));
}

/** Porta: ve se enxerga um ponto um pouco antes dela, do lado de quem olha. */
export function canSeeDoor(s: Scene, sight: Sight | null, w: Wall): boolean {
  if (!sight) return true;
  const mx = (w.x1 + w.x2) / 2, my = (w.y1 + w.y2) / 2;
  return sight.sources.some(src => {
    const d = Math.hypot(mx - src.x, my - src.y) || 1, px = mx + (src.x - mx) / d * 3, py = my + (src.y - my) / d * 3;
    return d <= src.r + 3 && pointInPoly(src.poly, px, py) && visibleFrom(s, sight, src, px, py, 3);
  });
}

function tracePoly(c: CanvasRenderingContext2D, poly: Pt[]): void {
  c.beginPath();
  poly.forEach(([x, y], i) => i ? c.lineTo(x, y) : c.moveTo(x, y));
  c.closePath();
}

/**
 * Pinta no contexto o que os tokens do jogador enxergam. clear = true: tudo com alfa 1 (memoria do que ja viu);
 * clear = false: luz forte limpa tudo, luz fraca e visao no escuro deixam um veu (penumbra).
 */
export function paintVisible(c: CanvasRenderingContext2D, sight: Sight, w: number, h: number, clear: boolean): void {
  const fill = (alpha: number, x?: number, y?: number, radius?: number) => {
    c.globalAlpha = clear ? 1 : alpha;
    if (radius === undefined || radius === Infinity) c.fillRect(-w * 2, -h * 2, w * 5, h * 5);
    else { c.beginPath(); c.arc(x!, y!, radius, 0, Math.PI * 2); c.fill(); }
  };
  for (const src of sight.sources) {
    c.save(); tracePoly(c, src.poly); c.clip();
    if (src.r !== Infinity) { c.beginPath(); c.arc(src.x, src.y, src.r, 0, Math.PI * 2); c.clip(); }
    if (!sight.dark) fill(sight.dim ? 0.8 : 1);
    else {
      for (const l of sight.lights) {
        c.save(); tracePoly(c, l.poly); c.clip();
        fill(0.6, l.x, l.y, l.dim);
        if (l.bright) fill(1, l.x, l.y, l.bright);
        c.restore();
      }
      if (src.dv) fill(0.5, src.x, src.y, src.dv);
    }
    c.restore();
  }
  c.globalAlpha = 1;
}

/** Recorte de luz pro veu do mestre (cena escura): mesma forma das luzes. */
export function paintLights(c: CanvasRenderingContext2D, lights: SightLight[]): void {
  for (const l of lights) {
    c.save(); tracePoly(c, l.poly); c.clip();
    c.globalAlpha = 0.6; c.beginPath(); c.arc(l.x, l.y, l.dim, 0, Math.PI * 2); c.fill();
    if (l.bright) { c.globalAlpha = 1; c.beginPath(); c.arc(l.x, l.y, l.bright, 0, Math.PI * 2); c.fill(); }
    c.restore();
  }
  c.globalAlpha = 1;
}
