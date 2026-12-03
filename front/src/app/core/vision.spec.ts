import { AreaTemplate, Scene, Token, Wall } from './models';
import { areaCovers, areaCoversToken, blockingWalls, canSee, canSeeDoor, playerSight, pointInPoly, visibilityPolygon } from './vision';

const wall = (x1: number, y1: number, x2: number, y2: number, type = 'WALL', open = false): Wall =>
  ({ id: x1 + ',' + y1, x1, y1, x2, y2, type, open, locked: false });
const token = (id: string, x: number, y: number, extra: Partial<Token> = {}): Token =>
  ({ id, sceneId: 's', name: id, x, y, hidden: false, widthCells: 1, heightCells: 1, ...extra });
const scene = (extra: Partial<Scene> = {}): Scene =>
  ({ id: 's', name: 'Cena', gridType: 'SQUARE', gridSizePx: 70, feetPerCell: 5, active: true, tokens: [], visionEnabled: true, ...extra });
const area = (extra: Partial<AreaTemplate>): AreaTemplate => ({ id: 'a', shape: 'CIRCLE', x: 0, y: 0, angle: 0, sizeFt: 10, ...extra });
const mine = (t: Token) => t.id === 'eu';

describe('visao com paredes', () => {
  it('a parede tapa o que esta atras dela', () => {
    const poly = visibilityPolygon(100, 100, [wall(200, 0, 200, 400)], 1000, 1000);
    expect(pointInPoly(poly, 150, 100)).toBe(true);
    expect(pointInPoly(poly, 300, 100)).toBe(false);
  });

  it('porta aberta deixa ver; fechada tapa', () => {
    expect(blockingWalls(scene({ walls: [wall(0, 0, 10, 0, 'DOOR', true)] }))).toEqual([]);
    expect(blockingWalls(scene({ walls: [wall(0, 0, 10, 0, 'DOOR', false)] })).length).toBe(1);
  });

  it('jogador ve so do lado da parede em que o token dele esta', () => {
    const s = scene({ tokens: [token('eu', 70, 70)], walls: [wall(280, 0, 280, 700)] });
    const sight = playerSight(s, mine, 700, 700);
    expect(canSee(s, sight, 200, 100)).toBe(true);
    expect(canSee(s, sight, 400, 100)).toBe(false);
  });

  it('visao desligada: ve tudo', () => {
    const s = scene({ visionEnabled: false, tokens: [token('eu', 0, 0)], walls: [wall(280, 0, 280, 700)] });
    expect(playerSight(s, mine, 700, 700)).toBeNull();
    expect(canSee(s, null, 400, 100)).toBe(true);
  });

  it('cena escura: so a visao no escuro ou uma luz mostram', () => {
    const dark = scene({ lighting: 'DARK', tokens: [token('eu', 0, 0, { darkvisionFt: 10 })] });
    const sight = playerSight(dark, mine, 2000, 2000);
    expect(canSee(dark, sight, 100, 35)).toBe(true);   // dentro de 10 pes (+ meia casa)
    expect(canSee(dark, sight, 600, 35)).toBe(false);
    dark.tokens.push(token('tocha', 560, 0, { lightBrightFt: 20, lightDimFt: 20 }));
    expect(canSee(dark, playerSight(dark, mine, 2000, 2000), 600, 35)).toBe(true);
  });

  it('escuridao magica: ninguem ve dentro', () => {
    const s = scene({ tokens: [token('eu', 0, 0)], templates: [area({ x: 400, y: 35, sizeFt: 10, darkness: true })] });
    const sight = playerSight(s, mine, 2000, 2000);
    expect(canSee(s, sight, 400, 35)).toBe(false);
    expect(canSee(s, sight, 200, 35)).toBe(true);
  });

  it('a porta do outro lado da parede nao aparece', () => {
    const door = wall(500, 0, 500, 70, 'DOOR');
    const s = scene({ tokens: [token('eu', 0, 0)], walls: [wall(280, -100, 280, 700), door] });
    expect(canSeeDoor(s, playerSight(s, mine, 2000, 2000), door)).toBe(false);
  });
});

describe('areas de efeito', () => {
  const s = scene();
  it('cone de 15 pes alcanca a frente e nao as costas', () => {
    const cone = area({ shape: 'CONE', sizeFt: 15 }); // 15 pes = 210 px
    expect(areaCovers(s, cone, 150, 0)).toBe(true);
    expect(areaCovers(s, cone, -50, 0)).toBe(false);
    expect(areaCovers(s, cone, 250, 0)).toBe(false);
  });

  it('linha tem largura de 5 pes', () => {
    const line = area({ shape: 'LINE', sizeFt: 30, widthFt: 5 });
    expect(areaCovers(s, line, 300, 30)).toBe(true);
    expect(areaCovers(s, line, 300, 60)).toBe(false);
  });

  it('parede no meio protege o token da area', () => {
    const fireball = area({ x: 35, y: 35, sizeFt: 20 });
    const t = token('alvo', 140, 0);
    expect(areaCoversToken(s, fireball, t)).toBe(true);
    expect(areaCoversToken(scene({ walls: [wall(105, -100, 105, 200)] }), fireball, t)).toBe(false);
  });
});
