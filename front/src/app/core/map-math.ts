// Contas do mapa (as mesmas da tela /mesa e do servidor): casas quadradas ou hexagonos "em pe", encaixe dos tokens,
// distancia em pes e a leitura dos dados de uma rolagem. Sem nada de tela, pra dar pra testar.
import { Scene, Token } from './models';

export const tw = (t: Token) => t.widthCells || t.sizeCells || 1;
export const th = (t: Token) => t.heightCells || t.sizeCells || 1;

/** Hexagono que contem o ponto (largura do hexagono = gridSizePx), igual ao Scene.hexAt do servidor. */
export function hexAt(x: number, y: number, w: number): [number, number] {
  const R = w / Math.sqrt(3), q = (Math.sqrt(3) / 3 * x - y / 3) / R, r = (2 / 3 * y) / R;
  let rx = Math.round(q), rz = Math.round(r);
  const ry = Math.round(-q - r);
  const dx = Math.abs(rx - q), dy = Math.abs(ry - (-q - r)), dz = Math.abs(rz - r);
  if (dx > dy && dx > dz) rx = -ry - rz; else if (dy <= dz) rz = -rx - ry;
  return [rx, rz];
}

export function hexCenter(q: number, r: number, w: number): [number, number] {
  return [w * (q + r / 2), 1.5 * (w / Math.sqrt(3)) * r];
}

/** Casa (coluna, linha) ou hexagono (q, r) do ponto; a chave "c,r" e a mesma das casas reveladas da neblina. */
export function cellAt(s: Scene, x: number, y: number): [number, number] {
  return s.gridType === 'HEX' ? hexAt(x, y, s.gridSizePx) : [Math.floor(x / s.gridSizePx), Math.floor(y / s.gridSizePx)];
}

/** Todas as casas que cobrem o mapa w x h. */
export function eachCell(s: Scene, w: number, h: number, fn: (c: number, r: number) => void): void {
  const g = s.gridSizePx;
  if (s.gridType === 'HEX') {
    const rh = 1.5 * g / Math.sqrt(3);
    for (let r = -1; r <= h / rh + 1; r++) for (let q = Math.floor(-r / 2) - 1; q <= w / g - r / 2 + 1; q++) fn(q, r);
  } else {
    for (let r = 0; r < Math.ceil(h / g); r++) for (let c = 0; c < Math.ceil(w / g); c++) fn(c, r);
  }
}

/** Onde o token solto fica: miudo em meia casa, o resto no canto da casa (ou no centro do hexagono). */
export function snap(s: Scene, t: Token): [number, number] {
  const g = s.gridSizePx, size = g * tw(t), hs = g * th(t);
  const step = tw(t) < 1 || th(t) < 1 ? g / 2 : g;
  if (s.gridType === 'SQUARE') return [Math.round(t.x / step) * step, Math.round(t.y / step) * step];
  if (s.gridType === 'HEX') {
    const c = hexAt(t.x + size / 2, t.y + hs / 2, g), p = hexCenter(c[0], c[1], g);
    return [p[0] - size / 2, p[1] - hs / 2];
  }
  return [t.x, t.y];
}

/** Distancia em pes (quadrado: diagonal conta 1 casa; hexagono: passos; sem grade: em linha reta). */
export function distanceFeet(s: Scene, x1: number, y1: number, x2: number, y2: number): number {
  const g = s.gridSizePx, dx = Math.abs(x2 - x1) / g, dy = Math.abs(y2 - y1) / g;
  if (s.gridType === 'SQUARE') return Math.round(Math.max(dx, dy)) * s.feetPerCell;
  if (s.gridType === 'NONE') return Math.round(Math.hypot(dx, dy) * s.feetPerCell);
  const a = hexAt(x1, y1, g), b = hexAt(x2, y2, g), dq = a[0] - b[0], dr = a[1] - b[1];
  return (Math.abs(dq) + Math.abs(dr) + Math.abs(dq + dr)) / 2 * s.feetPerCell;
}

/** Ponto da regua: centro da casa (a medida de 5e e de casa em casa); sem grade, o ponto exato. */
export function rulerSnap(s: Scene, x: number, y: number): [number, number] {
  const g = s.gridSizePx;
  if (s.gridType === 'SQUARE') return [Math.floor(x / g) * g + g / 2, Math.floor(y / g) * g + g / 2];
  if (s.gridType === 'HEX') { const c = hexAt(x, y, g); return hexCenter(c[0], c[1], g); }
  return [x, y];
}

/** Distancia de cada trecho da regua e o total, em pes. */
export function rulerLegs(s: Scene, points: number[][]): { legs: number[]; total: number } {
  const legs: number[] = [];
  for (let i = 1; i < points.length; i++) legs.push(distanceFeet(s, points[i - 1][0], points[i - 1][1], points[i][0], points[i][1]));
  return { legs, total: legs.reduce((a, b) => a + b, 0) };
}

// ---------------- dados rolando pelo mapa ----------------

export interface Die { sides: number; value: number; kept: boolean; }

/** Dados de uma rolagem do servidor ("4d6kh3[5,4,3 (fora: 1)] +2 = 14"); fora = descartado. */
export function parseDice(text: string): Die[] {
  const out: Die[] = [];
  for (const m of text.matchAll(/\d*d(\d+)(?:k[hl]\d+)?\[([^\]]*)\]/g)) {
    const sides = Number(m[1]);
    const [kept, dropped] = m[2].split('(fora:');
    for (const v of kept.split(',')) if (v.trim()) out.push({ sides, value: Number(v.trim()), kept: true });
    for (const v of (dropped ?? '').replace(')', '').split(',')) if (v.trim()) out.push({ sides, value: Number(v.trim()), kept: false });
  }
  return out.slice(0, 12);
}

export interface Body { x: number; y: number; vx: number; vy: number; settled?: boolean; }

/** Um passo da simulacao (a mesma conta do programa): anda, freia, quica nas beiradas e afasta dado de dado. */
export function diceStep(bodies: Body[], w: number, h: number, s: number, dt: number, t: number): boolean {
  const fr = Math.exp(-2.6 * dt);
  for (const b of bodies) {
    b.x += b.vx * dt; b.y += b.vy * dt; b.vx *= fr; b.vy *= fr;
    if (b.x < 0) { b.x = 0; b.vx = Math.abs(b.vx) * 0.7; }
    if (b.x > w - s) { b.x = w - s; b.vx = -Math.abs(b.vx) * 0.7; }
    if (b.y < 0) { b.y = 0; b.vy = Math.abs(b.vy) * 0.7; }
    if (b.y > h - s) { b.y = h - s; b.vy = -Math.abs(b.vy) * 0.7; }
  }
  for (let i = 0; i < bodies.length; i++) for (let j = i + 1; j < bodies.length; j++) {
    const a = bodies[i], c = bodies[j], min = s * 0.95;
    let dx = c.x - a.x, dy = c.y - a.y, dist = Math.hypot(dx, dy);
    if (dist >= min) continue;
    if (dist < 0.01) { dx = 1; dy = 0; dist = 1; }
    const push = (min - dist) / 2, nx = dx / dist, ny = dy / dist;
    a.x -= nx * push; a.y -= ny * push; c.x += nx * push; c.y += ny * push;
    const va = a.vx * nx + a.vy * ny, vc = c.vx * nx + c.vy * ny;
    a.vx += (vc - va) * nx * 0.9; a.vy += (vc - va) * ny * 0.9; c.vx += (va - vc) * nx * 0.9; c.vy += (va - vc) * ny * 0.9;
  }
  let all = true;
  for (const b of bodies) { if (Math.hypot(b.vx, b.vy) < 30 || t > 2.2) b.settled = true; else all = false; }
  return t > 2.2 || all;
}
