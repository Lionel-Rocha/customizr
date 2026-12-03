import { Body, cellAt, diceStep, distanceFeet, hexAt, hexCenter, parseDice, rulerLegs, rulerSnap, snap } from './map-math';
import { Scene, Token } from './models';

const scene = (gridType: string): Scene => ({ id: 's', name: 'Cena', gridType, gridSizePx: 70, feetPerCell: 5, active: true, tokens: [] });
const token = (x: number, y: number): Token => ({ id: 't', sceneId: 's', name: 'Goblin', x, y, hidden: false, widthCells: 1, heightCells: 1 });

describe('contas do mapa', () => {
  it('o centro de um hexagono cai nele mesmo', () => {
    for (const [q, r] of [[0, 0], [3, 2], [-1, 4], [5, -2]]) {
      const [x, y] = hexCenter(q, r, 70);
      expect(hexAt(x, y, 70)).toEqual([q, r]);
    }
  });

  it('token solto encaixa no canto da casa', () => {
    expect(snap(scene('SQUARE'), token(100, 30))).toEqual([70, 0]);
    expect(cellAt(scene('SQUARE'), 150, 75)).toEqual([2, 1]);
  });

  it('distancia: diagonal conta uma casa no quadrado', () => {
    expect(distanceFeet(scene('SQUARE'), 0, 0, 210, 140)).toBe(15);
    expect(distanceFeet(scene('NONE'), 0, 0, 210, 0)).toBe(15);
  });

  it('regua: pontos no centro da casa, trechos e total em pes', () => {
    const s = scene('SQUARE');
    expect(rulerSnap(s, 10, 100)).toEqual([35, 105]);
    const r = rulerLegs(s, [[35, 35], [245, 35], [245, 175]]);
    expect(r.legs).toEqual([15, 10]);
    expect(r.total).toBe(25);
  });

  it('le os dados da rolagem, inclusive os que ficaram fora', () => {
    const d = parseDice('4d6kh3[5,4,3 (fora: 1)] +2 = 14');
    expect(d.length).toBe(4);
    expect(d.filter(x => x.kept).length).toBe(3);
    expect(d[3]).toEqual({ sides: 6, value: 1, kept: false });
    expect(parseDice('1d20[17] +5 = 22')).toEqual([{ sides: 20, value: 17, kept: true }]);
  });

  it('dados jogados ficam dentro do mapa e param', () => {
    const bodies: Body[] = [0, 1, 2, 3].map(i => ({ x: 50 + i * 20, y: 500, vx: 900, vy: -1200 }));
    let t = 0, done = false;
    while (!done && t < 5) {
      done = diceStep(bodies, 800, 600, 64, 1 / 60, t);
      t += 1 / 60;
      for (const b of bodies) expect(b.x >= 0 && b.x <= 736 && b.y >= 0 && b.y <= 536).toBe(true);
    }
    expect(done && t <= 2.3).toBe(true);
  });
});
