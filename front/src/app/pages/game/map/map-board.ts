import { AfterViewInit, Component, effect, ElementRef, inject, input, OnDestroy, output, viewChild, ViewEncapsulation } from '@angular/core';
import { Api } from '../../../core/api';
import { errorText } from '../../../core/auth';
import { Body, cellAt, diceStep, Die, distanceFeet, eachCell, hexCenter, parseDice, rulerLegs, rulerSnap, snap, th, tw } from '../../../core/map-math';
import { AreaTemplate, Pin, Scene, Token, Wall } from '../../../core/models';
import { areaCoversToken, areaPathOn, blockingWalls, canSee, canSeeDoor, distToSegment, paintLights, paintVisible, playerSight,
  sceneLights, Sight, snapPoint, areaCovers } from '../../../core/vision';

export type MapTool = 'move' | 'ruler' | 'pin' | 'reveal' | 'hide' | 'wall' | 'door' | 'erase' | 'area';

/** Como a proxima area de efeito sai (forma, tamanho em pes, nome; escuridao magica so o mestre). */
export interface AreaOptions { shape: string; sizeFt: number; label: string; darkness: boolean; }
type AreaDraft = Omit<AreaTemplate, 'id'>;

/** Regua de outra pessoa da mesa (some sozinha depois de uns segundos sem novidade). */
interface OtherRuler { name: string; points: number[][]; color: string; at: number; }
interface PinDrag { pin: Pin; offX: number; offY: number; fromX: number; fromY: number; moved: boolean; }

interface Drag { token: Token; offX: number; offY: number; fromX: number; fromY: number; moved: boolean; }
interface Ping { x: number; y: number; name: string; at: number; }
interface RollingDie extends Body { die: Die; node: HTMLElement; num: HTMLElement; shape: HTMLElement; rot: number; }

/**
 * Mapa da mesa no site: a mesma conta da tela /mesa (zoom na roda, arrastar o vazio move o mapa, grade quadrada ou
 * hexagonal, neblina, token encaixando na casa, distancia em pes enquanto arrasta, marca da vez, ping com Alt+clique e
 * os dados rolando por cima). Quem pode mover o que o servidor confere de novo.
 */
@Component({
  selector: 'cz-map-board',
  template: `
    <canvas #cv (pointerdown)="down($event)" (wheel)="wheel($event)" (dblclick)="dbl()"></canvas>
    <div class="dice-table" #dice></div>
    <button class="chip center-btn" (click)="fit()" title="Mostrar o mapa inteiro (ou clique duas vezes no mapa)">Centralizar</button>
  `,
  encapsulation: ViewEncapsulation.None, // os dados sao criados na hora (fora do template)
  styles: `
    cz-map-board { position: absolute; inset: 0; display: block; overflow: hidden; touch-action: none; }
    cz-map-board canvas { width: 100%; height: 100%; display: block; cursor: grab; }
    cz-map-board .center-btn { position: absolute; right: 10px; bottom: 10px; }
    cz-map-board .dice-table { position: absolute; inset: 0; pointer-events: none; overflow: hidden; }
    cz-map-board .rolling-die { position: absolute; left: 0; top: 0; width: 60px; height: 60px; display: grid; place-items: center; }
    cz-map-board .rolling-die .shape { position: absolute; inset: 4px; background: #3A2F1A; border: 2.5px solid #FFCF7F; }
    cz-map-board .rolling-die.d4 .shape { clip-path: polygon(50% 0, 100% 100%, 0 100%); }
    cz-map-board .rolling-die.d6 .shape { border-radius: 8px; }
    cz-map-board .rolling-die.d8 .shape { clip-path: polygon(50% 0, 100% 50%, 50% 100%, 0 50%); }
    cz-map-board .rolling-die.d10 .shape, cz-map-board .rolling-die.d12 .shape { clip-path: polygon(50% 0, 100% 38%, 82% 100%, 18% 100%, 0 38%); }
    cz-map-board .rolling-die.d20 .shape { clip-path: polygon(25% 2%, 75% 2%, 100% 50%, 75% 98%, 25% 98%, 0 50%); }
    cz-map-board .rolling-die.d100 .shape { border-radius: 50%; }
    cz-map-board .rolling-die.nat20 .shape { background: #1F5135; border-color: #3FBE6E; }
    cz-map-board .rolling-die.nat1 .shape { background: #5A1F1C; border-color: #D9544C; }
    cz-map-board .rolling-die.drop { opacity: .6; }
    cz-map-board .rolling-die.drop .shape { background: #45342A; border-color: #7D6A58; }
    cz-map-board .rolling-die b { position: relative; font-size: 20px; color: #FFE2A8; }
    cz-map-board .rolling-die small { position: absolute; bottom: 3px; font-size: 9px; color: #BFA88E; }
    cz-map-board .rolling-die.pop { animation: cz-die-pop .44s ease-in-out 2; }
    @keyframes cz-die-pop { 50% { transform: scale(1.3); } }
  `,
})
export class MapBoard implements AfterViewInit, OnDestroy {
  private readonly api = inject(Api);
  readonly scene = input.required<Scene>();
  readonly master = input(false);
  readonly meId = input<string | undefined>(undefined);
  readonly turnTokenId = input<string | null>(null);
  readonly tool = input<MapTool>('move');
  readonly problem = output<string>();
  /** Clique num alfinete (abre a nota); mestre clicou com a ferramenta Alfinete (novo alfinete ali). */
  readonly pinOpen = output<Pin>();
  readonly pinNew = output<{ x: number; y: number }>();
  /** Clique num token (null = clicou no vazio) e numa area de efeito. */
  readonly tokenSelect = output<Token | null>();
  readonly templateSelect = output<AreaTemplate | null>();
  readonly area = input<AreaOptions>({ shape: 'CIRCLE', sizeFt: 20, label: '', darkness: false });
  readonly selectedTokenId = input<string | null>(null);
  readonly selectedTemplateId = input<string | null>(null);

  private readonly cv = viewChild.required<ElementRef<HTMLCanvasElement>>('cv');
  private readonly diceBox = viewChild.required<ElementRef<HTMLElement>>('dice');
  private ctx!: CanvasRenderingContext2D;
  private view = { z: 1, tx: 0, ty: 0 };
  private fittedScene = '';
  private readonly images = new Map<string, HTMLImageElement | 'loading'>();
  private drag: Drag | null = null;
  private pan: { x: number; y: number; tx: number; ty: number } | null = null;
  private paint: Map<string, number[]> | null = null;
  private lastPaint: [number, number] | null = null;
  private pings: Ping[] = [];
  private ruler: { points: number[][]; cursor: number[] | null; done: boolean } | null = null;
  private rulerTimer: ReturnType<typeof setTimeout> | null = null;
  private readonly others = new Map<string, OtherRuler>();
  private pinDrag: PinDrag | null = null;
  private wallDraw: { x1: number; y1: number; x2: number; y2: number } | null = null;
  private areaDraw: AreaDraft | null = null;
  private panMoved = false;
  /** O que os tokens do jogador ja viram (em 1/4 do tamanho, pra gastar pouca memoria) e a camada do escuro. */
  private explored: { sceneId: string; canvas: HTMLCanvasElement } | null = null;
  private overlay: HTMLCanvasElement | null = null;
  /** A visao so e recalculada quando algo que muda ela muda (token meu andou, porta abriu, luz mudou). */
  private sightCache: { key: string; sight: Sight | null } | null = null;
  private readonly onKey = (e: KeyboardEvent) => { if (e.key === 'Escape' && this.ruler) this.finishRuler(); };
  private raf = 0;
  // token deslizando: ultima casa vista de cada um e o deslize em andamento
  private readonly lastAt = new Map<string, { x: number; y: number }>();
  private readonly slides = new Map<string, { fx: number; fy: number; tx: number; ty: number; t0: number; ms: number }>();
  private slideRaf = 0;
  private resize = new ResizeObserver(() => this.draw());

  constructor() {
    effect(() => {
      const s = this.scene();
      this.master(); this.turnTokenId(); this.meId(); this.selectedTokenId(); this.selectedTemplateId();
      if (!this.ctx) return;
      if (s.id !== this.fittedScene) this.fit();
      else this.draw();
    });
    effect(() => { if (this.tool() !== 'ruler' && this.ruler) this.finishRuler(); }); // trocou de ferramenta: a regua termina
  }

  ngAfterViewInit(): void {
    this.ctx = this.cv().nativeElement.getContext('2d')!;
    this.resize.observe(this.cv().nativeElement);
    window.addEventListener('keydown', this.onKey);
    this.fit();
  }

  ngOnDestroy(): void {
    this.resize.disconnect();
    window.removeEventListener('keydown', this.onKey);
    if (this.rulerTimer) clearTimeout(this.rulerTimer);
    cancelAnimationFrame(this.raf);
    cancelAnimationFrame(this.slideRaf);
    cancelAnimationFrame(this.diceRaf);
    clearTimeout(this.diceFade);
    this.endPointer();
  }

  // ---------------- tamanho e imagens ----------------
  private mapSize(): { w: number; h: number } {
    const s = this.scene(), img = s.mapUrl ? this.images.get(s.mapUrl) : undefined;
    const natural = img && img !== 'loading' ? img : null;
    return { w: s.widthPx || natural?.naturalWidth || 2100, h: s.heightPx || natural?.naturalHeight || 1500 };
  }

  private image(url: string | undefined): HTMLImageElement | null {
    if (!url) return null;
    const got = this.images.get(url);
    if (got) return got === 'loading' ? null : got;
    this.images.set(url, 'loading');
    this.api.imageUrl(url).then(src => {
      if (!src) { this.images.delete(url); return; }
      const img = new Image();
      img.onload = () => {
        this.images.set(url, img);
        const s = this.scene();
        if (url === s.mapUrl && !s.widthPx) this.fit(); else this.draw(); // sem tamanho na cena: vale o da imagem
      };
      img.onerror = () => this.images.delete(url);
      img.src = src;
    }).catch(() => this.images.delete(url));
    return null;
  }

  /** Mostra o mapa inteiro, no meio da tela. */
  fit(): void {
    const el = this.cv().nativeElement, r = el.getBoundingClientRect();
    if (!r.width) { requestAnimationFrame(() => this.fit()); return; }
    const { w, h } = this.mapSize();
    this.view.z = Math.min(r.width / w, r.height / h) * 0.95;
    this.view.tx = (r.width - w * this.view.z) / 2;
    this.view.ty = (r.height - h * this.view.z) / 2;
    this.fittedScene = this.scene().id;
    this.draw();
  }

  // ---------------- desenho ----------------
  private mine(t: Token): boolean {
    const me = this.meId();
    return !!me && (t.ownerId === me || !!t.members?.some(m => m.ownerId === me));
  }

  draw(): void {
    if (!this.ctx) return;
    const el = this.cv().nativeElement, ctx = this.ctx, dpr = window.devicePixelRatio || 1, r = el.getBoundingClientRect();
    if (el.width !== Math.round(r.width * dpr) || el.height !== Math.round(r.height * dpr)) {
      el.width = Math.round(r.width * dpr); el.height = Math.round(r.height * dpr);
    }
    ctx.setTransform(1, 0, 0, 1, 0, 0);
    ctx.fillStyle = '#1B1411'; ctx.fillRect(0, 0, el.width, el.height);
    const s = this.scene(), v = this.view, g = s.gridSizePx;
    ctx.setTransform(v.z * dpr, 0, 0, v.z * dpr, v.tx * dpr, v.ty * dpr);
    const { w, h } = this.mapSize(), img = this.image(s.mapUrl);
    if (img) ctx.drawImage(img, 0, 0, w, h); else { ctx.fillStyle = '#2A201A'; ctx.fillRect(0, 0, w, h); }
    if (s.gridType !== 'NONE') {
      ctx.save(); ctx.beginPath(); ctx.rect(0, 0, w, h); ctx.clip();
      ctx.beginPath(); eachCell(s, w, h, (c, rr) => this.cellShape(c, rr));
      ctx.strokeStyle = 'rgba(246,233,211,.18)'; ctx.lineWidth = 1 / v.z; ctx.stroke();
      ctx.restore();
    }
    // mestre ve tudo por cima da neblina; jogador ve os proprios por cima e os outros so nas casas reveladas
    const above = (t: Token) => this.master() || this.mine(t) || !s.fogEnabled;
    const sight = this.sight(s, w, h); // null = sem visao dinamica pra quem esta olhando
    const seen = (t: Token) => !sight || this.mine(t) || canSee(s, sight, t.x + g * tw(t) / 2, t.y + g * th(t) / 2);
    const order: Record<string, number> = { SCENERY: 0, BATTLE: 1, OVERHEAD: 2, GM: 3 };
    const tokens = [...s.tokens].filter(seen).sort((a, b) => (order[a.layer || 'BATTLE'] ?? 1) - (order[b.layer || 'BATTLE'] ?? 1));
    for (const a of s.templates ?? []) this.drawArea(a, false);
    for (const t of tokens) if (!above(t)) this.drawToken(this.placed(t), g);
    if (s.fogEnabled) {
      const revealed = new Set(s.revealedCells || []);
      ctx.beginPath(); ctx.rect(-g * 2, -g * 2, w + g * 4, h + g * 4);
      eachCell(s, w, h, (c, rr) => { if (revealed.has(c + ',' + rr)) this.cellShape(c, rr); });
      ctx.fillStyle = this.master() ? 'rgba(10,8,7,.55)' : '#0A0807'; ctx.fill('evenodd');
    }
    if (sight) this.drawDarkness(s, sight, w, h);
    else if (this.master()) this.drawMasterLight(s, w, h);
    for (const t of tokens) if (above(t)) this.drawToken(this.placed(t), g);
    this.drawWalls(s, sight);
    this.drawPins(s);
    if (this.areaDraw) this.drawArea(this.areaDraw, true);
    if (this.wallDraw) {
      const d = this.wallDraw;
      ctx.beginPath(); ctx.moveTo(d.x1, d.y1); ctx.lineTo(d.x2, d.y2);
      ctx.strokeStyle = this.tool() === 'door' ? '#6FBF73' : '#E8A33D'; ctx.lineWidth = 5 / v.z;
      ctx.setLineDash([10 / v.z, 6 / v.z]); ctx.stroke(); ctx.setLineDash([]);
    }
    if (this.drag?.moved) this.drawDragLine(s, g);
    const now = Date.now();
    for (const [id, o] of this.others) {
      if (now - o.at > 8000) { this.others.delete(id); continue; }
      this.drawRuler(o.points, o.color, o.name);
    }
    if (this.ruler) this.drawRuler([...this.ruler.points, ...(this.ruler.cursor ? [this.ruler.cursor] : [])], '#FFCF7F', null);
    this.drawPings();
  }

  private cellShape(c: number, r: number): void {
    const s = this.scene(), g = s.gridSizePx, ctx = this.ctx;
    if (s.gridType !== 'HEX') { ctx.rect(c * g, r * g, g, g); return; }
    const [cx, cy] = hexCenter(c, r, g), R = g / Math.sqrt(3);
    ctx.moveTo(cx, cy - R);
    for (let i = 1; i < 6; i++) { const a = Math.PI / 3 * i - Math.PI / 2; ctx.lineTo(cx + R * Math.cos(a), cy + R * Math.sin(a)); }
    ctx.closePath();
  }

  /**
   * Onde desenhar o token: andou (pela rede ou pelo mestre), desliza de onde estava na tela ate a casa nova. So o
   * desenho anda; clique, visao e regua ja usam o lugar novo. Pulo grande (outra ponta do mapa) nao desliza.
   */
  private placed(t: Token): Token {
    const now = performance.now(), last = this.lastAt.get(t.id), g = this.scene().gridSizePx;
    if (this.drag?.token.id === t.id) { this.slides.delete(t.id); this.lastAt.set(t.id, { x: t.x, y: t.y }); return t; }
    if (last && (last.x !== t.x || last.y !== t.y)) {
      const [fx, fy] = this.slideAt(t.id, now) ?? [last.x, last.y], dist = Math.hypot(t.x - fx, t.y - fy);
      if (dist >= 1 && dist <= g * 30) this.slides.set(t.id, { fx, fy, tx: t.x, ty: t.y, t0: now, ms: Math.min(450, 120 + dist / g * 45) });
      else this.slides.delete(t.id);
    }
    this.lastAt.set(t.id, { x: t.x, y: t.y });
    const at = this.slideAt(t.id, now);
    if (!at) return t;
    if (!this.slideRaf) this.slideRaf = requestAnimationFrame(() => { this.slideRaf = 0; this.draw(); });
    return { ...t, x: at[0], y: at[1] };
  }

  /** Ponto do deslize agora (null = parado). */
  private slideAt(id: string, now: number): [number, number] | null {
    const sl = this.slides.get(id);
    if (!sl) return null;
    const k = Math.min(1, (now - sl.t0) / sl.ms);
    if (k >= 1) { this.slides.delete(id); return null; }
    const e = k < 0.5 ? 2 * k * k : 1 - Math.pow(-2 * k + 2, 2) / 2; // sai e chega devagar
    return [sl.fx + (sl.tx - sl.fx) * e, sl.fy + (sl.ty - sl.fy) * e];
  }

  private drawToken(t: Token, g: number): void {
    const ctx = this.ctx, z = this.view.z, size = g * Math.min(tw(t), th(t));
    const cx = t.x + g * tw(t) / 2, cy = t.y + g * th(t) / 2, rad = size / 2 * 0.9;
    const prop = t.layer === 'SCENERY' || t.layer === 'OVERHEAD';
    ctx.save();
    ctx.globalAlpha = t.hidden || t.layer === 'GM' ? 0.45 : 1;
    const img = this.image(t.imageUrl);
    if (prop) { // cenario: a imagem inteira, sem moldura
      if (img) ctx.drawImage(img, t.x, t.y, g * tw(t), g * th(t));
      ctx.restore();
      return;
    }
    ctx.beginPath(); ctx.arc(cx, cy, rad, 0, Math.PI * 2);
    ctx.fillStyle = this.mine(t) ? '#2F5E33' : t.characterId || t.members?.length ? '#3B4F6B' : '#6B2F2A'; ctx.fill();
    if (img) { ctx.save(); ctx.clip(); ctx.drawImage(img, cx - rad, cy - rad, rad * 2, rad * 2); ctx.restore(); }
    else {
      ctx.fillStyle = '#F6E9D3'; ctx.font = '700 ' + rad * 0.9 + 'px Georgia'; ctx.textAlign = 'center'; ctx.textBaseline = 'middle';
      ctx.fillText((t.name || '?')[0].toUpperCase(), cx, cy + 1);
    }
    const dragging = this.drag?.token.id === t.id || this.selectedTokenId() === t.id;
    ctx.lineWidth = (dragging ? 4 : 2) / z; ctx.strokeStyle = dragging ? '#FFCF7F' : this.mine(t) ? '#6FBF73' : '#E8A33D'; ctx.stroke();
    if (t.id === this.turnTokenId()) { // marca da vez: anel dourado tracejado
      ctx.beginPath(); ctx.arc(cx, cy, rad + 6 / z, 0, Math.PI * 2);
      ctx.setLineDash([8 / z, 5 / z]); ctx.lineWidth = 3 / z; ctx.strokeStyle = '#FFCF7F'; ctx.stroke(); ctx.setLineDash([]);
    }
    if (t.hpMax) {
      const ratio = Math.max(0, Math.min(1, (t.hpCurrent ?? 0) / t.hpMax)), bw = g * tw(t) * 0.8, bh = Math.max(4, size * 0.08);
      const by = t.y + g * th(t) - bh - 1;
      ctx.fillStyle = 'rgba(0,0,0,.7)'; ctx.fillRect(cx - bw / 2, by, bw, bh);
      ctx.fillStyle = ratio > 0.5 ? '#6FBF73' : ratio > 0.25 ? '#E8C23D' : '#E07A5F'; ctx.fillRect(cx - bw / 2, by, bw * ratio, bh);
      if (t.hpCurrent === 0) {
        ctx.strokeStyle = '#E07A5F'; ctx.lineWidth = 4 / z; ctx.beginPath();
        ctx.moveTo(cx - rad * 0.6, cy - rad * 0.6); ctx.lineTo(cx + rad * 0.6, cy + rad * 0.6);
        ctx.moveTo(cx + rad * 0.6, cy - rad * 0.6); ctx.lineTo(cx - rad * 0.6, cy + rad * 0.6); ctx.stroke();
      }
    }
    if (t.conditions?.length) { // quantas condicoes (o nome aparece ao passar o mouse na lista do combate)
      const br = Math.max(7, size * 0.13), bx = t.x + g * tw(t) - br, by = t.y + br;
      ctx.beginPath(); ctx.arc(bx, by, br, 0, Math.PI * 2); ctx.fillStyle = '#000'; ctx.fill();
      ctx.fillStyle = '#FFCF7F'; ctx.font = '700 ' + br * 1.1 + 'px Segoe UI'; ctx.textAlign = 'center'; ctx.textBaseline = 'middle';
      ctx.fillText(String(t.conditions.length), bx, by + 1);
    }
    ctx.textAlign = 'center'; ctx.textBaseline = 'top'; ctx.font = 12 / z + 'px Segoe UI';
    const label = t.name + (t.hpMax != null ? '  ' + (t.hpCurrent ?? 0) + '/' + t.hpMax : '') + (t.layer === 'GM' ? ' (mestre)' : '');
    const lw = ctx.measureText(label).width + 8 / z, bottom = t.y + g * th(t);
    ctx.fillStyle = 'rgba(27,20,17,.8)'; ctx.fillRect(cx - lw / 2, bottom + 2 / z, lw, 16 / z);
    ctx.fillStyle = '#F6E9D3'; ctx.fillText(label, cx, bottom + 4 / z);
    ctx.restore();
  }

  /** Enquanto arrasta: verde ate o deslocamento, amarelo ate o dobro (disparada), vermelho alem. */
  private drawDragLine(s: Scene, g: number): void {
    const d = this.drag!, t = d.token, ctx = this.ctx, z = this.view.z, hx = g * tw(t) / 2, hy = g * th(t) / 2;
    const dist = distanceFeet(s, d.fromX, d.fromY, t.x, t.y), speed = t.speedFt;
    const color = !speed || dist <= speed ? '#6FBF73' : dist <= speed * 2 ? '#E8C23D' : '#E07A5F';
    ctx.beginPath(); ctx.moveTo(d.fromX + hx, d.fromY + hy); ctx.lineTo(t.x + hx, t.y + hy);
    ctx.setLineDash([8 / z, 6 / z]); ctx.strokeStyle = color; ctx.lineWidth = 3 / z; ctx.stroke(); ctx.setLineDash([]);
    ctx.font = '600 ' + 14 / z + 'px Segoe UI'; ctx.fillStyle = color; ctx.textAlign = 'left'; ctx.textBaseline = 'alphabetic';
    ctx.fillText(dist + (speed ? ' / ' + speed : '') + ' pés' + (speed && dist > speed && dist <= speed * 2 ? ' (disparada)' : ''),
      t.x + hx * 2 + 6 / z, t.y);
  }

  private drawPings(): void {
    const now = Date.now(), ctx = this.ctx, z = this.view.z;
    this.pings = this.pings.filter(p => now - p.at < 2500);
    for (const p of this.pings) {
      const k = (now - p.at) / 2500;
      for (const off of [0, 0.3]) {
        const kk = (k + off) % 1;
        ctx.beginPath(); ctx.arc(p.x, p.y, (10 + kk * 60) / z, 0, Math.PI * 2);
        ctx.strokeStyle = 'rgba(255,207,127,' + (1 - kk) + ')'; ctx.lineWidth = 3 / z; ctx.stroke();
      }
      ctx.fillStyle = '#FFCF7F'; ctx.font = '600 ' + 13 / z + 'px Segoe UI'; ctx.textAlign = 'center'; ctx.textBaseline = 'bottom';
      ctx.fillText(p.name, p.x, p.y - 14 / z);
    }
    if (this.pings.length && !this.raf) this.raf = requestAnimationFrame(() => { this.raf = 0; this.draw(); });
  }

  /** Ping que chegou do servidor (de qualquer um); focus leva a tela ate la. */
  ping(x: number, y: number, name: string, focus: boolean): void {
    this.pings.push({ x, y, name, at: Date.now() });
    if (focus) {
      const r = this.cv().nativeElement.getBoundingClientRect();
      this.view.tx = r.width / 2 - x * this.view.z; this.view.ty = r.height / 2 - y * this.view.z;
    }
    this.draw();
  }

  // ---------------- mouse ----------------
  private toWorld(e: MouseEvent): [number, number] {
    const r = this.cv().nativeElement.getBoundingClientRect();
    return [(e.clientX - r.left - this.view.tx) / this.view.z, (e.clientY - r.top - this.view.ty) / this.view.z];
  }

  private tokenAt(x: number, y: number): Token | null {
    const s = this.scene(), g = s.gridSizePx;
    for (let i = s.tokens.length - 1; i >= 0; i--) {
      const t = s.tokens[i];
      if (!this.master() && (t.layer || 'BATTLE') !== 'BATTLE') continue; // jogador mexe so na camada de batalha
      if (x >= t.x && y >= t.y && x <= t.x + g * tw(t) && y <= t.y + g * th(t)) return t;
    }
    return null;
  }

  private readonly onMove = (e: PointerEvent) => this.move(e);
  private readonly onUp = () => this.up();

  down(e: PointerEvent): void {
    const [x, y] = this.toWorld(e), s = this.scene();
    window.addEventListener('pointermove', this.onMove);
    window.addEventListener('pointerup', this.onUp);
    if (e.altKey) { // ping pra todos (mestre com Shift: leva a tela de todo mundo)
      this.api.ping(s.id, x, y, e.shiftKey && this.master()).catch(err => this.problem.emit(errorText(err)));
      return;
    }
    if (this.tool() === 'ruler') { this.rulerClick(x, y); return; }
    if (this.master() && this.tool() === 'pin') { this.pinNew.emit({ x, y }); return; }
    if (this.master() && (this.tool() === 'reveal' || this.tool() === 'hide')) {
      this.paint = new Map(); this.lastPaint = null; this.paintAt(x, y); return;
    }
    if (this.master() && (this.tool() === 'wall' || this.tool() === 'door')) {
      const [sx, sy] = snapPoint(s, x, y);
      this.wallDraw = { x1: sx, y1: sy, x2: sx, y2: sy };
      return;
    }
    if (this.master() && this.tool() === 'erase') {
      const wall = this.wallAt(x, y);
      if (wall) this.api.deleteWall(s.id, wall.id).catch(err => this.problem.emit(errorText(err)));
      return;
    }
    if (this.tool() === 'area') {
      const [sx, sy] = snapPoint(s, x, y), o = this.area();
      this.areaDraw = { x: sx, y: sy, angle: 0, shape: o.shape, sizeFt: Math.max(5, o.sizeFt || 20), widthFt: 5, label: o.label };
      this.draw();
      return;
    }
    const door = this.doorAt(x, y);
    if (door) { this.toggleDoor(door, e.shiftKey); return; }
    const pin = this.pinAt(x, y);
    if (pin) { this.pinDrag = { pin, offX: x - pin.x, offY: y - pin.y, fromX: pin.x, fromY: pin.y, moved: false }; return; }
    const t = this.tokenAt(x, y);
    if (t) this.tokenSelect.emit(t);
    if (t && (this.master() || this.mine(t))) {
      this.drag = { token: t, offX: x - t.x, offY: y - t.y, fromX: t.x, fromY: t.y, moved: false };
      return;
    }
    if (!t) {
      const area = this.templateAt(x, y);
      if (area) { this.templateSelect.emit(area); return; }
    }
    this.panMoved = !!t; // clicou num token alheio: fica escolhido (soltar nao limpa)
    this.pan = { x: e.clientX, y: e.clientY, tx: this.view.tx, ty: this.view.ty };
  }

  private move(e: PointerEvent): void {
    if (this.areaDraw) {
      const [x, y] = this.toWorld(e);
      this.areaDraw.angle = Math.atan2(y - this.areaDraw.y, x - this.areaDraw.x) * 180 / Math.PI;
      this.draw();
      return;
    }
    if (this.wallDraw) {
      const [x, y] = this.toWorld(e), [sx, sy] = snapPoint(this.scene(), x, y);
      this.wallDraw.x2 = sx; this.wallDraw.y2 = sy;
      this.draw();
      return;
    }
    if (this.ruler && !this.ruler.done) {
      const [x, y] = this.toWorld(e);
      this.ruler.cursor = rulerSnap(this.scene(), x, y);
      this.shareRuler(false);
      this.draw();
    }
    if (this.pinDrag) { // so o mestre arrasta alfinete
      const [x, y] = this.toWorld(e), d = this.pinDrag;
      if (this.master() && (d.moved || Math.hypot(x - d.offX - d.fromX, y - d.offY - d.fromY) > 4)) {
        d.moved = true; d.pin.x = x - d.offX; d.pin.y = y - d.offY; this.draw();
      }
      return;
    }
    if (this.paint) {
      // mouse rapido pula casas: pinta o caminho todo desde o ultimo ponto
      const [x, y] = this.toWorld(e), [lx, ly] = this.lastPaint ?? [x, y], step = this.scene().gridSizePx / 3;
      const n = Math.max(1, Math.ceil(Math.hypot(x - lx, y - ly) / step));
      for (let i = 1; i <= n; i++) this.paintAt(lx + (x - lx) * i / n, ly + (y - ly) * i / n);
      return;
    }
    if (this.drag) {
      const [x, y] = this.toWorld(e), d = this.drag;
      d.token.x = x - d.offX; d.token.y = y - d.offY; d.moved = true;
      this.draw();
      return;
    }
    if (this.pan) {
      if (Math.hypot(e.clientX - this.pan.x, e.clientY - this.pan.y) > 4) this.panMoved = true;
      this.view.tx = this.pan.tx + e.clientX - this.pan.x; this.view.ty = this.pan.ty + e.clientY - this.pan.y;
      this.draw();
    }
  }

  private async up(): Promise<void> {
    this.endPointer();
    const s = this.scene();
    if (this.areaDraw) {
      const d = this.areaDraw;
      this.areaDraw = null;
      this.draw();
      try {
        const created = await this.api.addTemplate(s.id, { ...d, label: d.label || undefined, darkness: this.master() && this.area().darkness }) as AreaTemplate;
        if (created?.id) this.templateSelect.emit(created);
      } catch (err) { this.problem.emit(errorText(err)); }
      return;
    }
    if (this.wallDraw) {
      const d = this.wallDraw;
      this.wallDraw = null;
      this.draw();
      if (Math.hypot(d.x2 - d.x1, d.y2 - d.y1) < 4) return;
      try { await this.api.addWalls(s.id, [{ ...d, type: this.tool() === 'door' ? 'DOOR' : 'WALL' }]); }
      catch (err) { this.problem.emit(errorText(err)); }
      return;
    }
    if (this.pinDrag) {
      const d = this.pinDrag;
      this.pinDrag = null;
      if (!d.moved) { this.pinOpen.emit(d.pin); return; }
      try { await this.api.updatePin(d.pin.id, { x: d.pin.x, y: d.pin.y }); }
      catch (err) { d.pin.x = d.fromX; d.pin.y = d.fromY; this.draw(); this.problem.emit(errorText(err)); }
      return;
    }
    if (this.paint) {
      const cells = [...this.paint.values()], reveal = this.tool() === 'reveal';
      this.paint = null;
      try { await this.api.fog(s.id, reveal ? { enabled: true, reveal: cells } : { hide: cells }); }
      catch (err) { this.problem.emit(errorText(err)); }
      return;
    }
    if (this.drag) {
      const d = this.drag;
      this.drag = null;
      if (!d.moved) { this.draw(); return; }
      const [x, y] = snap(s, d.token);
      d.token.x = x; d.token.y = y;
      this.draw();
      try { await this.api.moveToken(d.token.id, x, y); }
      catch (err) { d.token.x = d.fromX; d.token.y = d.fromY; this.draw(); this.problem.emit(errorText(err)); }
      return;
    }
    if (this.pan && !this.panMoved) { this.tokenSelect.emit(null); this.templateSelect.emit(null); }
    this.pan = null;
  }

  private endPointer(): void {
    window.removeEventListener('pointermove', this.onMove);
    window.removeEventListener('pointerup', this.onUp);
  }

  /** Pincel da neblina (mestre): pinta na hora e manda as casas quando solta. */
  private paintAt(x: number, y: number): void {
    const s = this.scene(), c = cellAt(s, x, y), k = c.join(',');
    this.lastPaint = [x, y];
    if (!this.paint || this.paint.has(k)) return;
    this.paint.set(k, c);
    const set = new Set(s.revealedCells || []);
    if (this.tool() === 'reveal') { set.add(k); s.fogEnabled = true; } else set.delete(k);
    s.revealedCells = [...set];
    this.draw();
  }

  wheel(e: WheelEvent): void {
    e.preventDefault();
    const r = this.cv().nativeElement.getBoundingClientRect(), mx = e.clientX - r.left, my = e.clientY - r.top;
    const z = Math.min(4, Math.max(0.15, this.view.z * (e.deltaY < 0 ? 1.15 : 1 / 1.15)));
    this.view.tx = mx - (mx - this.view.tx) * z / this.view.z;
    this.view.ty = my - (my - this.view.ty) * z / this.view.z;
    this.view.z = z;
    this.draw();
  }

  // ---------------- regua ----------------
  /** Clique duplo: termina a regua; com outra ferramenta, mostra o mapa inteiro. */
  dbl(): void { if (this.tool() === 'ruler') this.finishRuler(); else this.fit(); }

  private rulerClick(x: number, y: number): void {
    const p = rulerSnap(this.scene(), x, y);
    if (!this.ruler || this.ruler.done) this.ruler = { points: [p], cursor: null, done: false };
    else {
      const last = this.ruler.points[this.ruler.points.length - 1];
      if (last[0] === p[0] && last[1] === p[1]) return; // segundo clique do clique duplo
      if (this.ruler.points.length >= 49) return; // o servidor aceita ate 50 pontos
      this.ruler.points.push(p);
    }
    this.shareRuler(true);
    this.draw();
  }

  /** Termina a medida: fica uns segundos na tela e some (pra todos). */
  private finishRuler(): void {
    if (!this.ruler) return;
    const mine = this.ruler;
    mine.done = true; mine.cursor = null;
    this.shareRuler(true);
    this.draw();
    setTimeout(() => { if (this.ruler === mine) { this.ruler = null; this.shareRuler(true); this.draw(); } }, 3000);
  }

  /** Manda a regua pra mesa (no maximo umas 8 vezes por segundo). */
  private shareRuler(now: boolean): void {
    const send = () => {
      this.rulerTimer = null;
      const r = this.ruler, pts = r ? [...r.points, ...(r.cursor ? [r.cursor] : [])] : [];
      this.api.ruler(this.scene().id, pts).catch(() => { /* regua e so de ver: sem rede, tudo bem */ });
    };
    if (now) { if (this.rulerTimer) clearTimeout(this.rulerTimer); send(); }
    else if (!this.rulerTimer) this.rulerTimer = setTimeout(send, 120);
  }

  /** Regua de outra pessoa (evento ao vivo); lista vazia = ela terminou. */
  otherRuler(userId: string, name: string, points: number[][]): void {
    if (points?.length) {
      const colors = ['#8FB3FF', '#6FBF73', '#C792EA', '#E07A5F', '#4FD1C5'];
      let h = 0;
      for (const ch of userId) h = (h * 31 + ch.charCodeAt(0)) >>> 0;
      this.others.set(userId, { name, points, color: colors[h % colors.length], at: Date.now() });
      setTimeout(() => this.draw(), 8100); // some sozinha se a pessoa sumir
    } else this.others.delete(userId);
    this.draw();
  }

  private drawRuler(points: number[][], color: string, who: string | null): void {
    if (!points.length) return;
    const ctx = this.ctx, z = this.view.z, { legs, total } = rulerLegs(this.scene(), points);
    ctx.save();
    ctx.strokeStyle = color; ctx.fillStyle = color; ctx.lineWidth = 3 / z;
    ctx.beginPath();
    points.forEach(([x, y], i) => i ? ctx.lineTo(x, y) : ctx.moveTo(x, y));
    ctx.stroke();
    points.forEach(([x, y], i) => {
      ctx.beginPath(); ctx.arc(x, y, 5 / z, 0, Math.PI * 2); ctx.fill();
      if (i > 0 && points.length > 2) {
        this.label((points[i - 1][0] + x) / 2, (points[i - 1][1] + y) / 2, legs[i - 1] + ' pés', color, 11);
      }
    });
    const [lx, ly] = points[points.length - 1];
    if (points.length > 1) this.label(lx + 14 / z, ly - 16 / z, total + ' pés' + (who ? ' · ' + who : ''), color, 14);
    ctx.restore();
  }

  private label(x: number, y: number, text: string, color: string, size: number): void {
    const ctx = this.ctx, z = this.view.z;
    ctx.font = '700 ' + size / z + 'px Segoe UI';
    const w = ctx.measureText(text).width + 10 / z, h = (size + 8) / z;
    ctx.fillStyle = 'rgba(20,16,13,.85)'; ctx.fillRect(x - w / 2, y - h / 2, w, h);
    ctx.fillStyle = color; ctx.textAlign = 'center'; ctx.textBaseline = 'middle'; ctx.fillText(text, x, y + 1 / z);
  }

  // ---------------- paredes, portas e visao ----------------
  private sight(s: Scene, w: number, h: number): Sight | null {
    if (this.master() || !s.visionEnabled) return null;
    const g = s.gridSizePx, mine = s.tokens.filter(t => this.mine(t));
    const key = [s.id, w, h, s.lighting, JSON.stringify(s.walls ?? []), JSON.stringify(s.templates?.filter(a => a.darkness) ?? []),
      mine.map(t => [t.x, t.y, tw(t), th(t), t.visionFt, t.darkvisionFt].join()).join(';'),
      s.lighting === 'DARK' ? s.tokens.filter(t => t.lightBrightFt || t.lightDimFt).map(t => [t.x, t.y, t.lightBrightFt, t.lightDimFt].join()).join(';') : '',
      g, s.feetPerCell].join('|');
    if (this.sightCache?.key !== key) this.sightCache = { key, sight: playerSight(s, t => this.mine(t), w, h) };
    return this.sightCache.sight;
  }

  private wallAt(x: number, y: number): Wall | null {
    let best: Wall | null = null, bestD = 10 / this.view.z;
    for (const w of this.scene().walls ?? []) { const d = distToSegment(x, y, w); if (d < bestD) { best = w; bestD = d; } }
    return best;
  }

  private doorAt(x: number, y: number): Wall | null {
    const s = this.scene(), { w, h } = this.mapSize(), sight = this.sight(s, w, h);
    for (const wall of s.walls ?? []) {
      if (wall.type !== 'DOOR') continue;
      const mx = (wall.x1 + wall.x2) / 2, my = (wall.y1 + wall.y2) / 2;
      if (Math.hypot(x - mx, y - my) > Math.max(14, s.gridSizePx * 0.25)) continue;
      if (!canSeeDoor(s, sight, wall)) continue;
      return wall;
    }
    return null;
  }

  /** Clique abre e fecha; Shift+clique (mestre) tranca e destranca. */
  private toggleDoor(w: Wall, lock: boolean): void {
    if (!this.master() && w.locked) { this.problem.emit('A porta está trancada.'); return; }
    this.api.patchWall(w.id, lock && this.master() ? { locked: !w.locked } : { open: !w.open })
      .catch(err => this.problem.emit(errorText(err)));
  }

  private drawWalls(s: Scene, sight: Sight | null): void {
    const ctx = this.ctx, z = this.view.z;
    for (const w of s.walls ?? []) {
      const door = w.type === 'DOOR';
      if (!this.master() && !door) continue; // jogador nao ve o traco das paredes, so o efeito delas
      if (!this.master() && !canSeeDoor(s, sight, w)) continue;
      if (this.master()) {
        ctx.beginPath(); ctx.moveTo(w.x1, w.y1); ctx.lineTo(w.x2, w.y2);
        ctx.strokeStyle = door ? (w.open ? 'rgba(111,191,115,.6)' : '#B5651D') : '#E8A33D';
        ctx.lineWidth = (door ? 5 : 4) / z;
        if (door && w.open) ctx.setLineDash([6 / z, 6 / z]);
        ctx.stroke(); ctx.setLineDash([]);
      }
      if (door) { // marcador da porta no meio: clique abre/fecha
        const mx = (w.x1 + w.x2) / 2, my = (w.y1 + w.y2) / 2, r = Math.max(9, s.gridSizePx * 0.16);
        ctx.fillStyle = w.open ? '#2F5E33' : '#5A3A1A'; ctx.strokeStyle = w.locked ? '#E07A5F' : '#FFCF7F'; ctx.lineWidth = 2 / z;
        ctx.fillRect(mx - r, my - r, r * 2, r * 2); ctx.strokeRect(mx - r, my - r, r * 2, r * 2);
        ctx.fillStyle = '#F6E9D3'; ctx.font = '700 ' + r * 1.2 + 'px Segoe UI'; ctx.textAlign = 'center'; ctx.textBaseline = 'middle';
        ctx.fillText(w.locked ? '🔒' : w.open ? '⇋' : '▮', mx, my + 1);
      }
    }
  }

  private overlayCanvas(): CanvasRenderingContext2D {
    const cv = this.cv().nativeElement;
    this.overlay ??= document.createElement('canvas');
    const o = this.overlay;
    if (o.width !== cv.width || o.height !== cv.height) { o.width = cv.width; o.height = cv.height; }
    const oc = o.getContext('2d')!;
    oc.setTransform(1, 0, 0, 1, 0, 0); oc.globalCompositeOperation = 'source-over'; oc.globalAlpha = 1;
    oc.clearRect(0, 0, o.width, o.height);
    oc.setTransform(this.ctx.getTransform());
    return oc;
  }

  private stampOverlay(): void {
    const ctx = this.ctx;
    ctx.save(); ctx.setTransform(1, 0, 0, 1, 0, 0); ctx.drawImage(this.overlay!, 0, 0); ctx.restore();
  }

  /** Escuro por cima do mapa: o que ve agora fica claro; o que ja viu fica esmaecido; o resto, preto. */
  private drawDarkness(s: Scene, sight: Sight, w: number, h: number): void {
    const k = 0.25;
    if (this.explored?.sceneId !== s.id) {
      const c = document.createElement('canvas');
      c.width = Math.max(1, Math.ceil(w * k)); c.height = Math.max(1, Math.ceil(h * k));
      this.explored = { sceneId: s.id, canvas: c };
    }
    const ex = this.explored.canvas.getContext('2d')!;
    ex.setTransform(k, 0, 0, k, 0, 0); ex.fillStyle = '#fff'; ex.globalCompositeOperation = 'source-over';
    paintVisible(ex, sight, w, h, true);
    const oc = this.overlayCanvas();
    oc.fillStyle = '#0A0807'; oc.fillRect(-w * 2, -h * 2, w * 5, h * 5);
    oc.globalCompositeOperation = 'destination-out';
    oc.globalAlpha = 0.45; oc.drawImage(this.explored.canvas, 0, 0, w, h); oc.globalAlpha = 1;
    paintVisible(oc, sight, w, h, false);
    oc.globalCompositeOperation = 'source-over'; oc.fillStyle = '#0A0807'; // escuridao magica volta a ser preta
    for (const a of sight.darkness) { areaPathOn(oc, s, a); oc.fill(); }
    this.stampOverlay();
  }

  /** Mestre numa cena escura ou em penumbra: um veu leve com as luzes recortadas, pra ver onde ha luz. */
  private drawMasterLight(s: Scene, w: number, h: number): void {
    const lighting = s.lighting || 'BRIGHT';
    if (lighting === 'BRIGHT') return;
    const oc = this.overlayCanvas();
    oc.fillStyle = lighting === 'DARK' ? 'rgba(10,8,7,.5)' : 'rgba(10,8,7,.2)';
    oc.fillRect(0, 0, w, h);
    if (lighting === 'DARK') {
      oc.globalCompositeOperation = 'destination-out';
      paintLights(oc, sceneLights(s, blockingWalls(s), w, h));
      oc.globalCompositeOperation = 'source-over';
    }
    this.stampOverlay();
  }

  // ---------------- areas de efeito ----------------
  private drawArea(a: AreaDraft | AreaTemplate, draft: boolean): void {
    const ctx = this.ctx, z = this.view.z, s = this.scene(), g = s.gridSizePx;
    const selected = 'id' in a && a.id === this.selectedTemplateId();
    areaPathOn(ctx, s, a as AreaTemplate);
    ctx.fillStyle = a.darkness ? 'rgba(0,0,0,.6)' : a.color ? a.color + '33' : 'rgba(232,93,61,.18)'; ctx.fill();
    ctx.strokeStyle = draft || selected ? '#FFCF7F' : 'rgba(232,93,61,.8)'; ctx.lineWidth = (selected ? 3 : 2) / z;
    if (draft) ctx.setLineDash([8 / z, 5 / z]);
    ctx.stroke(); ctx.setLineDash([]);
    if (!a.darkness) for (const t of s.tokens) { // quem esta dentro ganha um anel
      if ((t.layer || 'BATTLE') !== 'BATTLE' || !areaCoversToken(s, a as AreaTemplate, t)) continue;
      ctx.beginPath(); ctx.arc(t.x + g * tw(t) / 2, t.y + g * th(t) / 2, g * Math.max(tw(t), th(t)) / 2, 0, Math.PI * 2);
      ctx.strokeStyle = '#FFCF7F'; ctx.lineWidth = 3 / z; ctx.setLineDash([4 / z, 3 / z]); ctx.stroke(); ctx.setLineDash([]);
    }
    if (a.label || draft) {
      ctx.fillStyle = '#FFCF7F'; ctx.font = '600 ' + 13 / z + 'px Segoe UI'; ctx.textAlign = 'left'; ctx.textBaseline = 'bottom';
      ctx.fillText((a.label || '') + ' ' + a.sizeFt + ' pés', a.x + 6 / z, a.y - 6 / z);
    }
  }

  private templateAt(x: number, y: number): AreaTemplate | null {
    const s = this.scene(), list = s.templates ?? [];
    for (let i = list.length - 1; i >= 0; i--) if (areaCovers(s, list[i], x, y)) return list[i];
    return null;
  }

  // ---------------- alfinetes ----------------
  /** Gota com o icone e o nome embaixo; o escondido aparece apagado (so o mestre recebe). */
  private drawPins(s: Scene): void {
    const ctx = this.ctx, z = this.view.z, r = 13 / z;
    for (const p of s.pins ?? []) {
      ctx.save();
      ctx.globalAlpha = p.visibleToPlayers ? 1 : 0.5;
      const cy = p.y - r * 1.3;
      ctx.beginPath(); ctx.moveTo(p.x, p.y); ctx.lineTo(p.x - r * 0.7, cy + r * 0.5);
      ctx.arc(p.x, cy, r, Math.PI * 0.8, Math.PI * 0.2); ctx.closePath();
      ctx.fillStyle = '#26324A'; ctx.fill(); ctx.strokeStyle = '#FFCF7F'; ctx.lineWidth = 2 / z; ctx.stroke();
      ctx.font = r * 1.1 + 'px Segoe UI'; ctx.textAlign = 'center'; ctx.textBaseline = 'middle'; ctx.fillStyle = '#fff';
      ctx.fillText(p.icon || '📍', p.x, cy + 1 / z);
      ctx.restore();
      this.label(p.x, p.y + 10 / z, p.label + (p.visibleToPlayers ? '' : ' (só você)'), '#FFCF7F', 11);
    }
  }

  private pinAt(x: number, y: number): Pin | null {
    const r = 16 / this.view.z, list = this.scene().pins ?? [];
    for (let i = list.length - 1; i >= 0; i--) {
      const p = list[i];
      if (Math.hypot(x - p.x, y - (p.y - r)) <= r) return p;
    }
    return null;
  }

  // ---------------- dados rolando pelo mapa ----------------
  private diceRaf = 0;
  private diceFade: ReturnType<typeof setTimeout> | undefined;

  /** Dados de uma rolagem do chat: jogados pela borda de baixo, atravessam o mapa, batem e param no numero. */
  rollDice(text: string): void {
    const dice = parseDice(text), box = this.diceBox().nativeElement;
    if (!dice.length || box.clientWidth < 64 * 3) return;
    cancelAnimationFrame(this.diceRaf); clearTimeout(this.diceFade);
    box.replaceChildren(); box.style.transition = ''; box.style.opacity = '1';
    const s = 60, w = box.clientWidth, h = box.clientHeight, side = Math.random() < 0.5 ? 1 : -1;
    const bodies: RollingDie[] = dice.map((die, i) => {
      const node = document.createElement('div'), shape = document.createElement('div'), num = document.createElement('b');
      const kind = [4, 6, 8, 10, 12, 20, 100].includes(die.sides) ? 'd' + die.sides : 'd6';
      node.className = 'rolling-die ' + kind + (!die.kept ? ' drop' : die.sides === 20 && die.value === 20 ? ' nat20' : die.sides === 20 && die.value === 1 ? ' nat1' : '');
      shape.className = 'shape'; num.textContent = '?';
      const small = document.createElement('small'); small.textContent = 'd' + die.sides;
      node.append(shape, num, small);
      box.append(node);
      return { die, node, num, shape, rot: Math.random() * 360,
        x: side > 0 ? w * 0.08 + i * s * 0.35 : w * 0.92 - s - i * s * 0.35, y: h - s - 4 - (i % 3) * s * 0.3,
        vx: side * w * (0.55 + Math.random() * 0.45) * (0.9 + Math.random() * 0.3), vy: -h * (0.9 + Math.random() * 0.5) };
    });
    let start = 0, prev = 0, mixed = 0;
    const frame = (now: number) => {
      if (!start) start = prev = now;
      const dt = Math.min(0.05, (now - prev) / 1000), t = (now - start) / 1000;
      prev = now;
      const done = diceStep(bodies, w, h, s, dt, t), mix = now - mixed > 90;
      if (mix) mixed = now;
      for (const b of bodies) {
        b.rot += Math.hypot(b.vx, b.vy) * dt * 0.8;
        b.node.style.left = b.x + 'px'; b.node.style.top = b.y + 'px'; b.shape.style.transform = 'rotate(' + b.rot + 'deg)';
        if (mix && !done) b.num.textContent = String(1 + Math.floor(Math.random() * b.die.sides));
      }
      if (!done) { this.diceRaf = requestAnimationFrame(frame); return; }
      for (const b of bodies) {
        b.num.textContent = String(b.die.value);
        if (b.die.kept && b.die.sides === 20 && (b.die.value === 20 || b.die.value === 1)) b.node.classList.add('pop');
      }
      this.diceFade = setTimeout(() => {
        box.style.transition = 'opacity .6s'; box.style.opacity = '0';
        this.diceFade = setTimeout(() => box.replaceChildren(), 700); // some de vez
      }, 2200);
    };
    this.diceRaf = requestAnimationFrame(frame);
  }
}
