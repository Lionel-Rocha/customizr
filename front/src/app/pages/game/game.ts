import { Component, computed, ElementRef, inject, OnDestroy, OnInit, signal, viewChild } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import { Api } from '../../core/api';
import { Auth, errorText } from '../../core/auth';
import { Live, LiveEvent } from '../../core/live';
import { Campaign, CharacterSummary, ChatMessage, Initiative, Scene, Party, Inventory, JournalEntry, EntryType, Pin } from '../../core/models';
import { Icon } from '../../shared/icon';
import { ThemePicker } from '../../shared/theme-picker';
import { SheetWindow } from './sheet/sheet';
import { MapBoard, MapTool } from './map/map-board';

interface Section { key: string; label: string; icon: string; }

/**
 * Tela do jogo: a mesma organizacao do programa de PC (barra de navegacao | painel | mapa | chat), com as mesmas
 * classes do kit (design/web/customizr.css).
 */
@Component({
  selector: 'cz-game',
  imports: [FormsModule, Icon, ThemePicker, SheetWindow, MapBoard],
  templateUrl: './game.html',
  styleUrl: './game.css',
})
export class GamePage implements OnInit, OnDestroy {
  protected readonly auth = inject(Auth);
  protected readonly live = inject(Live);
  private readonly api = inject(Api);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);

  protected readonly sections: Section[] = [
    { key: 'mapa', label: 'Mapa', icon: 'map' }, { key: 'fichas', label: 'Fichas', icon: 'sheet' },
    { key: 'grupo', label: 'Grupo', icon: 'party' }, { key: 'combate', label: 'Combate', icon: 'combat' },
    { key: 'diario', label: 'Diário', icon: 'journal' }, { key: 'som', label: 'Som', icon: 'sound' },
  ];
  protected readonly open = signal<string | null>('mapa');
  protected readonly openLabel = computed(() => this.sections.find(s => s.key === this.open())?.label ?? '');

  protected readonly campaign = signal<Campaign | null>(null);
  protected readonly master = computed(() => {
    const c = this.campaign();
    return !!c?.master && c.master.name === this.auth.me()?.name;
  });
  protected readonly scenes = signal<Scene[]>([]);
  protected readonly scene = computed(() => this.scenes().find(s => s.active) ?? null);
  protected readonly initiative = signal<Initiative>({ round: 1, turnIndex: 0, entries: [] });
  /** Token de quem esta na vez (marca dourada no mapa). */
  protected readonly turnTokenId = computed(() => {
    const i = this.initiative();
    return i.entries.length ? i.entries[i.turnIndex]?.tokenId ?? null : null;
  });
  // mapa: ferramenta do mouse (regua pra todos; alfinete e pincel da neblina so pro mestre)
  private readonly board = viewChild<MapBoard>('board');
  protected readonly mapTool = signal<MapTool>('move');
  protected readonly mapTools = computed(() => {
    const all: { key: MapTool; label: string; hint: string }[] = [
      { key: 'move', label: 'Mover', hint: 'Arrastar tokens e o mapa' },
      { key: 'ruler', label: 'Régua', hint: 'Medir em pés; todos da mesa veem' }];
    if (this.master()) all.push({ key: 'pin', label: 'Alfinete', hint: 'Clique no mapa pra marcar um lugar' },
      { key: 'reveal', label: 'Revelar', hint: 'Pintar casas da neblina pra revelar' },
      { key: 'hide', label: 'Cobrir', hint: 'Pintar casas da neblina pra cobrir' });
    return all;
  });
  // alfinetes: cartao de leitura e formulario (mestre)
  protected readonly pinIcons = ['📍', '🍺', '🏰', '⛪', '⚔', '💀', '⚠', '💰', '🗝', '🌲', '🏠', '⭐', '❓'];
  protected readonly pinView = signal<Pin | null>(null);
  protected readonly pinEntry = signal<JournalEntry | null>(null);
  protected readonly pinDraft = signal<(Omit<Pin, 'id' | 'entryId'> & { id?: string; entryId: string }) | null>(null);
  protected readonly messages = signal<ChatMessage[]>([]);
  protected readonly toast = signal('');
  protected readonly characters = signal<CharacterSummary[]>([]);
  protected readonly openSheet = signal<string | null>(null);
  // grupo e diario (carregam quando a aba abre)
  protected readonly party = signal<Party | null>(null);
  protected readonly chest = signal<Inventory | null>(null);
  protected readonly journal = signal<JournalEntry[]>([]);
  protected readonly openEntry = signal<string | null>(null);
  protected newPartyName = '';
  protected addMemberId = '';
  protected entryName = '';
  protected entryText = '';
  protected entryType: EntryType = 'PERSON';
  protected entryVisible = false;
  protected readonly entryTypes: { key: EntryType; label: string }[] = [
    { key: 'PERSON', label: 'Pessoa' }, { key: 'PLACE', label: 'Lugar' }, { key: 'HISTORICAL_FACT', label: 'Fato' }, { key: 'OTHER', label: 'Outro' }];
  /** Personagens da mesa que ainda nao estao no grupo (o mestre poe). */
  protected readonly outsideParty = computed(() => {
    const ids = new Set(this.party()?.characterIds ?? []);
    return this.characters().filter(c => !ids.has(c.characterId));
  });
  protected newCharacter = '';
  protected text = '';
  protected readonly dice = ['d4', 'd6', 'd8', 'd10', 'd12', 'd20', 'd100'];
  private readonly chatList = viewChild<ElementRef<HTMLElement>>('chatList');

  async ngOnInit(): Promise<void> {
    const id = this.route.snapshot.paramMap.get('id')!;
    try {
      if (!this.auth.me()) await this.auth.loadMe();
      const campaign = (await this.api.campaigns()).find(c => c.id === id);
      if (!campaign) { this.router.navigateByUrl('/mesas'); return; }
      this.campaign.set(campaign);
      if (this.destroyed) return;
      await this.refresh(id);
      if (this.destroyed) return;
      // a cada conexao (tambem depois de uma queda) busca de novo: o que aconteceu no meio nao vem pelo canal
      this.live.connect(id, e => this.receive(e), () => this.refresh(id));
    } catch (err) {
      this.say(errorText(err));
    }
  }

  private destroyed = false;
  ngOnDestroy(): void { this.destroyed = true; this.live.disconnect(); }

  // ---------------- estado de agora ----------------
  /** Eventos que chegam durante a busca esperam aqui (senao a resposta, mais velha, apagaria o que eles mudaram). */
  private waiting: LiveEvent[] | null = null;
  private refreshNumber = 0;

  private receive(e: LiveEvent): void {
    if (this.waiting) this.waiting.push(e);
    else this.onEvent(e);
  }

  private async refresh(id: string): Promise<void> {
    const n = ++this.refreshNumber;
    this.waiting ??= [];
    try {
      const [scenes, initiative, messages] = await Promise.all([this.api.scenes(id), this.api.initiative(id), this.api.chat(id)]);
      if (n !== this.refreshNumber || this.destroyed) return;
      this.scenes.set(scenes);
      this.initiative.set(initiative);
      this.messages.set(messages);
    } catch (err) {
      if (n === this.refreshNumber) this.say(errorText(err));
    } finally {
      if (n === this.refreshNumber) {
        const events = this.waiting ?? [];
        this.waiting = null;
        if (!this.destroyed) events.forEach(e => this.onEvent(e));
      }
    }
    if (this.destroyed || n !== this.refreshNumber) return;
    this.scrollChat();
    await this.loadCharacters();
    if (this.open() === 'grupo') await this.loadParty();
    if (this.open() === 'diario') await this.loadJournal();
  }

  // ---------------- navegacao (igual ao PC: clicar de novo fecha o painel) ----------------
  toggle(key: string): void {
    this.open.set(this.open() === key ? null : key);
    if (this.open() === 'grupo') this.loadParty();
    if (this.open() === 'diario') this.loadJournal();
  }

  // ---------------- grupo ----------------
  async loadParty(): Promise<void> {
    await this.run(async () => {
      const list = await this.api.parties(this.campaign()!.id);
      const p = list[0] ?? null;
      this.party.set(p);
      this.chest.set(null);
      if (!p) return;
      // o bau aparece pelo inventario de um membro: um meu, ou (mestre) qualquer um
      const mineIds = new Set(this.characters().filter(c => this.mine(c)).map(c => c.characterId));
      const actor = p.members.find(m => mineIds.has(m.characterId)) ?? (this.master() ? p.members[0] : undefined);
      if (actor) this.chest.set((await this.api.inventories(actor.characterId)).find(i => i.ownerType === 'PARTY') ?? null);
    });
  }
  async createParty(): Promise<void> {
    const name = this.newPartyName.trim() || 'Grupo';
    await this.run(async () => { await this.api.createParty(this.campaign()!.id, name); this.newPartyName = ''; await this.loadParty(); });
  }
  async addMember(): Promise<void> {
    const p = this.party();
    if (!p || !this.addMemberId) return;
    await this.run(async () => { await this.api.addToParty(p.partyId, this.addMemberId); this.addMemberId = ''; await this.loadParty(); });
  }
  async removeMember(characterId: string): Promise<void> {
    const p = this.party();
    if (!p) return;
    await this.run(async () => { await this.api.removeFromParty(p.partyId, characterId); await this.loadParty(); });
  }
  protected coinsText(inv: Inventory): string {
    const order = ['PP', 'GP', 'EP', 'SP', 'CP'];
    const c = inv.coins ?? {};
    const parts = order.filter(k => (c[k] ?? 0) > 0).map(k => c[k] + ' ' + k.toLowerCase());
    return parts.length ? parts.join(', ') : 'nenhuma';
  }

  // ---------------- diario ----------------
  async loadJournal(): Promise<void> {
    await this.run(async () => this.journal.set(await this.api.journal(this.campaign()!.id)));
  }
  async addEntry(): Promise<void> {
    const name = this.entryName.trim();
    if (!name) return;
    await this.run(async () => {
      await this.api.addJournal(this.campaign()!.id, { entryName: name, information: this.entryText.trim(), type: this.entryType, visible: this.entryVisible });
      this.entryName = ''; this.entryText = ''; this.entryVisible = false;
      await this.loadJournal();
    });
  }
  async toggleEntry(e: JournalEntry): Promise<void> {
    await this.run(async () => { await this.api.journalVisibility(e.id, !e.visible); await this.loadJournal(); });
  }
  async deleteEntry(e: JournalEntry): Promise<void> {
    if (!confirm('Apagar "' + e.entryName + '" do diário?')) return;
    await this.run(async () => { await this.api.deleteJournal(e.id); await this.loadJournal(); });
  }
  protected typeLabel(t: EntryType): string { return this.entryTypes.find(x => x.key === t)?.label ?? 'Outro'; }

  // ---------------- eventos ao vivo ----------------
  private onEvent(e: LiveEvent): void {
    const d = e.data;
    switch (e.type) {
      case 'chat': {
        const fresh = !this.messages().some(m => m.id === d.id); // (ja veio na busca)
        if (fresh) this.messages.update(list => [...list, d]);
        if (fresh && d.type === 'ROLL') this.board()?.rollDice(d.content); // dados rolando pelo mapa
        this.scrollChat();
        break;
      }
      case 'fog':
        this.patchScene(d.sceneId, s => ({ ...s, fogEnabled: d.fogEnabled, revealedCells: d.revealedCells })); break;
      case 'ping':
        if (d.sceneId === this.scene()?.id) this.board()?.ping(d.x, d.y, d.name, !!d.focus);
        break;
      case 'ruler': // a minha regua eu ja desenho
        if (d.sceneId === this.scene()?.id && d.userId !== this.auth.me()?.userId) this.board()?.otherRuler(d.userId, d.name, d.points);
        break;
      case 'pins': this.patchScene(d.sceneId, s => ({ ...s, pins: d.pins })); break;
      case 'initiative': this.initiative.set(d); break;
      case 'initiative_ended': this.initiative.set({ round: 1, turnIndex: 0, entries: [] }); break;
      case 'scene': {
        this.scenes.update(list => {
          const next = list.filter(s => s.id !== d.id).map(s => d.active ? { ...s, active: false } : s);
          return [...next, d];
        });
        break;
      }
      case 'scene_deleted': this.scenes.update(list => list.filter(s => s.id !== d.sceneId)); break;
      case 'token_added': case 'token_updated':
        this.patchScene(d.sceneId, s => ({ ...s, tokens: [...s.tokens.filter(t => t.id !== d.id), d] })); break;
      case 'token_moved':
        this.patchScene(d.sceneId, s => ({ ...s, tokens: s.tokens.map(t => t.id === d.tokenId ? { ...t, x: d.x, y: d.y } : t) })); break;
      case 'token_removed':
        this.patchScene(d.sceneId, s => ({ ...s, tokens: s.tokens.filter(t => t.id !== d.tokenId) })); break;
    }
  }

  private patchScene(sceneId: string, change: (s: Scene) => Scene): void {
    this.scenes.update(list => list.map(s => s.id === sceneId ? change(s) : s));
  }

  // ---------------- cenas e neblina (mestre) ----------------
  async activate(s: Scene): Promise<void> {
    try { await this.api.activateScene(s.id); } catch (err) { this.say(errorText(err)); }
  }
  // ---------------- alfinetes ----------------
  async showPin(p: Pin): Promise<void> {
    this.pinView.set(p);
    this.pinEntry.set(null);
    if (p.entryId) {
      try { const e = await this.api.journalEntry(p.entryId); if (this.pinView() === p) this.pinEntry.set(e); }
      catch { /* verbete escondido ou apagado: fica so a nota */ }
    }
  }
  async newPin(at: { x: number; y: number }): Promise<void> {
    await this.loadJournal();
    this.pinDraft.set({ x: at.x, y: at.y, label: '', icon: '📍', note: '', entryId: '', visibleToPlayers: true });
  }
  async editPin(p: Pin): Promise<void> {
    this.pinView.set(null);
    await this.loadJournal();
    this.pinDraft.set({ ...p, icon: p.icon || '📍', note: p.note || '', entryId: p.entryId || '' });
  }
  async savePin(): Promise<void> {
    const d = this.pinDraft(), s = this.scene();
    if (!d || !s || !d.label.trim()) return;
    const body = { x: d.x, y: d.y, label: d.label.trim(), icon: d.icon, note: d.note, entryId: d.entryId || undefined, visibleToPlayers: d.visibleToPlayers };
    await this.run(async () => {
      if (d.id) await this.api.updatePin(d.id, body); else await this.api.addPin(s.id, body);
      this.pinDraft.set(null);
    });
  }
  async deletePin(p: Pin): Promise<void> {
    if (!confirm('Apagar o alfinete "' + p.label + '"?')) return;
    await this.run(async () => { await this.api.deletePin(p.id); this.pinView.set(null); });
  }

  async fog(body: { enabled?: boolean; clear?: boolean; revealAll?: boolean }): Promise<void> {
    const s = this.scene();
    if (s) await this.run(() => this.api.fog(s.id, body));
  }

  // ---------------- fichas ----------------
  protected mine(c: CharacterSummary): boolean { return c.ownerId === this.auth.me()?.userId; }
  async loadCharacters(): Promise<void> {
    try { this.characters.set(await this.api.characters(this.campaign()!.id)); } catch (err) { this.say(errorText(err)); }
  }
  async createCharacter(): Promise<void> {
    const name = this.newCharacter.trim();
    if (!name) return;
    await this.run(async () => {
      await this.api.createCharacter(this.campaign()!.id, name);
      this.newCharacter = '';
      await this.loadCharacters();
    });
  }
  /** Ficha alheia so o mestre abre (o servidor confere de novo). */
  canOpen(c: CharacterSummary): boolean { return this.master() || this.mine(c); }

  // ---------------- combate ----------------
  protected current(i: number): boolean { return this.initiative().entries.length > 0 && i === this.initiative().turnIndex; }
  protected inviteName = '';

  async invitePlayer(): Promise<void> {
    const name = this.inviteName.trim();
    if (!name) return;
    try {
      this.say(String(await this.api.invite(this.campaign()!.id, name)));
      this.inviteName = '';
    } catch (err) {
      this.say(errorText(err));
    }
  }

  async roll(): Promise<void> { await this.run(() => this.api.initiativeRoll(this.campaign()!.id)); }
  async next(): Promise<void> { await this.run(() => this.api.initiativeNext(this.campaign()!.id)); }
  async end(): Promise<void> { await this.run(() => this.api.initiativeEnd(this.campaign()!.id)); }

  // ---------------- chat ----------------
  async send(): Promise<void> {
    const text = this.text.trim();
    if (!text) return;
    this.text = '';
    await this.run(() => this.api.say(this.campaign()!.id, text));
  }
  async rollDie(d: string): Promise<void> { await this.run(() => this.api.say(this.campaign()!.id, '/r 1' + d)); }

  protected who(m: ChatMessage): string {
    const name = m.speakerName || m.authorName;
    return m.type === 'WHISPER' ? name + ' • sussurro para ' + m.recipientName : name;
  }
  protected crit(m: ChatMessage): string { return m.naturalD20 === 20 ? 'crit' : m.naturalD20 === 1 ? 'fumble' : ''; }

  private scrollChat(): void {
    setTimeout(() => { const el = this.chatList()?.nativeElement; if (el) el.scrollTop = el.scrollHeight; });
  }

  private async run(action: () => Promise<unknown>): Promise<void> {
    try { await action(); } catch (err) { this.say(errorText(err)); }
  }

  protected say(text: string): void {
    this.toast.set(text);
    setTimeout(() => { if (this.toast() === text) this.toast.set(''); }, 5000);
  }
}
