import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { Auth } from './auth';
import { Campaign, CharacterSheet, CharacterSummary, ChatMessage, Initiative, Inventory, Invite, JournalEntry, Party, Pin, RestResult, RollMode, Scene, Token, TemplateResolve, Wall } from './models';

/** Chamadas ao servidor usadas pelo site (mesmas rotas que a tela /mesa usa). */
@Injectable({ providedIn: 'root' })
export class Api {
  private readonly http = inject(HttpClient);
  private readonly auth = inject(Auth);
  private readonly images = new Map<string, string>();

  campaigns() { return firstValueFrom(this.http.get<Campaign[]>('/campaign/')); }
  createCampaign(name: string) { return firstValueFrom(this.http.post<string>('/campaign/create', { name })); }
  /** Convites que eu ainda nao aceitei. */
  invites() { return firstValueFrom(this.http.get<Invite[]>('/campaign/invites')); }
  acceptInvite(campaignId: string) {
    return firstValueFrom(this.http.post('/campaign/accept-invite', { campaignId }, { responseType: 'text' }));
  }
  declineInvite(campaignId: string) { return firstValueFrom(this.http.post('/campaign/decline-invite', { campaignId })); }
  /** Mestre convida pelo nome de usuario (devolve o texto do servidor: enviado, ja esta na mesa...). */
  invite(campaignId: string, username: string) {
    return firstValueFrom(this.http.post('/campaign/invite', { campaignId, username, role: 'PLAYER' }, { responseType: 'text' }));
  }
  scenes(campaignId: string) { return firstValueFrom(this.http.get<Scene[]>('/live/campaign/' + campaignId + '/scenes')); }
  activateScene(sceneId: string) { return firstValueFrom(this.http.post('/live/scenes/' + sceneId + '/activate', {})); }
  /** Mover um token (o servidor confere se e seu ou se voce e o mestre). */
  moveToken(tokenId: string, x: number, y: number) { return firstValueFrom(this.http.patch('/live/tokens/' + tokenId + '/move', { x, y })); }
  /** Neblina (so o mestre): liga/desliga, revela ou cobre casas, revela ou cobre tudo. */
  fog(sceneId: string, body: { enabled?: boolean; reveal?: number[][]; hide?: number[][]; clear?: boolean; revealAll?: boolean }) {
    return firstValueFrom(this.http.put('/live/scenes/' + sceneId + '/fog', body));
  }
  /** Regua pra mesa ver (nada fica gravado; lista vazia apaga). */
  ruler(sceneId: string, points: number[][]) {
    return firstValueFrom(this.http.post('/live/scenes/' + sceneId + '/ruler', { points }));
  }
  /** Alfinetes (so o mestre cria, muda e apaga). */
  addPin(sceneId: string, pin: Omit<Pin, 'id'>) { return firstValueFrom(this.http.post('/live/scenes/' + sceneId + '/pins', pin)); }
  updatePin(pinId: string, pin: Partial<Pin>) { return firstValueFrom(this.http.put('/live/pins/' + pinId, pin)); }
  deletePin(pinId: string) { return firstValueFrom(this.http.delete('/live/pins/' + pinId)); }
  journalEntry(entryId: string) { return firstValueFrom(this.http.get<JournalEntry>('/encyclopedia/' + entryId)); }
  /** Ping no mapa pra todos; focus (so o mestre) leva a tela de todo mundo ate la. */
  ping(sceneId: string, x: number, y: number, focus = false) {
    return firstValueFrom(this.http.post('/live/scenes/' + sceneId + '/ping', { x, y, focus }));
  }
  initiative(campaignId: string) { return firstValueFrom(this.http.get<Initiative>('/live/campaign/' + campaignId + '/initiative')); }
  initiativeRoll(campaignId: string) { return firstValueFrom(this.http.post('/live/campaign/' + campaignId + '/initiative/roll', {})); }
  initiativeNext(campaignId: string) { return firstValueFrom(this.http.post('/live/campaign/' + campaignId + '/initiative/next', {})); }
  initiativeEnd(campaignId: string) { return firstValueFrom(this.http.delete('/live/campaign/' + campaignId + '/initiative')); }
  chat(campaignId: string) { return firstValueFrom(this.http.get<ChatMessage[]>('/chat/campaign/' + campaignId + '?limit=100')); }
  say(campaignId: string, text: string) { return firstValueFrom(this.http.post('/chat/campaign/' + campaignId, { text })); }

  // ---------------- grupo ----------------
  parties(campaignId: string) { return firstValueFrom(this.http.get<Party[]>('/party/campaign/' + campaignId)); }
  createParty(campaignId: string, name: string) { return firstValueFrom(this.http.post<Party>('/party/campaign/' + campaignId, { name })); }
  addToParty(partyId: string, characterId: string) {
    return firstValueFrom(this.http.put<Party>('/party/' + partyId + '/characters/' + characterId, {}));
  }
  removeFromParty(partyId: string, characterId: string) {
    return firstValueFrom(this.http.delete<Party>('/party/' + partyId + '/characters/' + characterId));
  }
  /** Inventarios de um personagem (o dele e o do grupo, se ele estiver num). */
  inventories(characterId: string) { return firstValueFrom(this.http.get<Inventory[]>('/inventory/character/' + characterId)); }

  // ---------------- diario ----------------
  journal(campaignId: string) { return firstValueFrom(this.http.get<JournalEntry[]>('/encyclopedia/campaign/' + campaignId)); }
  addJournal(campaignId: string, e: { entryName: string; information: string; type: string; visible: boolean }) {
    return firstValueFrom(this.http.post<JournalEntry>('/encyclopedia/campaign/' + campaignId, e));
  }
  journalVisibility(entryId: string, visible: boolean) {
    return firstValueFrom(this.http.patch<JournalEntry>('/encyclopedia/' + entryId + '/visibility', { visible }));
  }
  deleteJournal(entryId: string) { return firstValueFrom(this.http.delete('/encyclopedia/' + entryId)); }

  // ---------------- fichas ----------------
  characters(campaignId: string) { return firstValueFrom(this.http.get<CharacterSummary[]>('/character/' + campaignId + '/characters')); }
  createCharacter(campaignId: string, name: string) {
    return firstValueFrom(this.http.post('/character/create', { campaignId, name }, { responseType: 'text' }));
  }
  sheet(id: string) { return firstValueFrom(this.http.get<CharacterSheet>('/character/' + id + '/sheet')); }
  /** Teste da ficha (atributo, salvaguarda, pericia, iniciativa, contra a morte); o resultado vai pro chat. */
  sheetRoll(id: string, body: { kind: string; ability?: string; skill?: string; mode: RollMode }) {
    return firstValueFrom(this.http.post('/character/' + id + '/roll', { ...body, toChat: true }));
  }
  attack(id: string, attackId: string, mode: RollMode) {
    return firstValueFrom(this.http.post('/character/' + id + '/attacks/' + attackId + '/roll', { mode, toChat: true }));
  }
  hitPoints(id: string, type: 'DAMAGE' | 'HEALING' | 'TEMPORARY', amount: number) {
    return firstValueFrom(this.http.post<CharacterSheet>('/character/' + id + '/hp', { type, amount }));
  }
  combat(id: string, body: { hpMax?: number; armorClass?: number; speedFt?: number }) {
    return firstValueFrom(this.http.put<CharacterSheet>('/character/' + id + '/combat', body));
  }
  attributes(id: string, a: NonNullable<CharacterSheet['attributes']>) {
    return firstValueFrom(this.http.put<CharacterSheet>('/character/' + id + '/attributes', a));
  }
  /** Condicoes da ficha (lista inteira) e exaustao (0 a 6; null = nao muda). */
  conditions(id: string, conditions: string[], exhaustion: number | null = null) {
    return firstValueFrom(this.http.put<CharacterSheet>('/character/' + id + '/conditions', { conditions, exhaustion }));
  }
  spendSlot(id: string, pool: string, level: number) {
    return firstValueFrom(this.http.post<CharacterSheet>('/character/' + id + '/spell-slots/spend', { pool, level }));
  }
  rest(id: string, type: 'SHORT' | 'LONG', hitDice = 0) {
    return firstValueFrom(this.http.post<RestResult>('/character/' + id + '/rest', { type, hitDice }));
  }
  spendResource(id: string, resource: string, amount = 1) {
    return firstValueFrom(this.http.post<CharacterSheet>('/character/' + id + '/resources/spend', { resource, amount }));
  }
  recoverResource(id: string, resource: string, amount: number | null = 1) {
    return firstValueFrom(this.http.post<CharacterSheet>('/character/' + id + '/resources/recover', { resource, amount }));
  }
  inspiration(id: string, value: boolean) {
    return firstValueFrom(this.http.put<CharacterSheet>('/character/' + id + '/inspiration', { heroicInspiration: value }));
  }

  // ---------------- paredes, portas, visao e luz (so o mestre muda; portas destrancadas o jogador abre) ----------------
  addWalls(sceneId: string, walls: Omit<Wall, 'id' | 'open' | 'locked'>[]) {
    return firstValueFrom(this.http.post('/live/scenes/' + sceneId + '/walls', { walls }));
  }
  patchWall(wallId: string, body: { open?: boolean; locked?: boolean }) { return firstValueFrom(this.http.patch('/live/walls/' + wallId, body)); }
  deleteWall(sceneId: string, wallId: string) { return firstValueFrom(this.http.delete('/live/scenes/' + sceneId + '/walls/' + wallId)); }
  clearWalls(sceneId: string) { return firstValueFrom(this.http.delete('/live/scenes/' + sceneId + '/walls')); }
  sceneVision(sceneId: string, enabled: boolean) { return firstValueFrom(this.http.put('/live/scenes/' + sceneId + '/vision', { enabled })); }
  sceneLighting(sceneId: string, lighting: string) { return firstValueFrom(this.http.put('/live/scenes/' + sceneId + '/lighting', { lighting })); }
  tokenVision(tokenId: string, visionFt: number | null) { return firstValueFrom(this.http.put('/live/tokens/' + tokenId + '/vision', { visionFt })); }
  tokenLight(tokenId: string, body: { brightFt: number; dimFt: number; darkvisionFt: number }) {
    return firstValueFrom(this.http.put('/live/tokens/' + tokenId + '/light', body));
  }
  tokenPlacement(tokenId: string, body: { layer?: string; elevationFt?: number; widthCells?: number; heightCells?: number }) {
    return firstValueFrom(this.http.put('/live/tokens/' + tokenId + '/placement', body));
  }

  // ---------------- areas de efeito ----------------
  addTemplate(sceneId: string, body: { shape: string; x: number; y: number; angle: number; sizeFt: number; widthFt?: number; label?: string; darkness?: boolean }) {
    return firstValueFrom(this.http.post('/live/scenes/' + sceneId + '/templates', body));
  }
  deleteTemplate(id: string) { return firstValueFrom(this.http.delete('/live/templates/' + id)); }
  clearTemplates(sceneId: string) { return firstValueFrom(this.http.delete('/live/scenes/' + sceneId + '/templates')); }
  resolveTemplate(id: string, body: { ability: string; dc: number; damage?: string; damageType?: string; halfOnSuccess: boolean; applyDamage: boolean }) {
    return firstValueFrom(this.http.post<TemplateResolve>('/live/templates/' + id + '/resolve', body));
  }

  // ---------------- cenas e tokens (mestre) ----------------
  createScene(campaignId: string, body: { name: string; mapUrl?: string | null; widthPx?: number | null; heightPx?: number | null; gridType: string; gridSizePx: number; feetPerCell: number }) {
    return firstValueFrom(this.http.post<Scene>('/live/campaign/' + campaignId + '/scenes', body));
  }
  updateScene(sceneId: string, body: Partial<{ name: string; mapUrl: string; gridType: string; gridSizePx: number; feetPerCell: number; widthPx: number; heightPx: number }>) {
    return firstValueFrom(this.http.put<Scene>('/live/scenes/' + sceneId, body));
  }
  deleteScene(sceneId: string) { return firstValueFrom(this.http.delete('/live/scenes/' + sceneId)); }
  createToken(sceneId: string, body: { name?: string | null; x: number; y: number; hidden?: boolean; characterId?: string | null; monsterId?: string | null; imageUrl?: string | null }) {
    return firstValueFrom(this.http.post<Token>('/live/scenes/' + sceneId + '/tokens', body));
  }
  updateToken(tokenId: string, body: Partial<{ name: string; hidden: boolean; hpCurrent: number; hpMax: number; rotation: number; imageUrl: string; sizeCells: number }>) {
    return firstValueFrom(this.http.put<Token>('/live/tokens/' + tokenId, body));
  }
  tokenConditions(tokenId: string, conditions: string[]) {
    return firstValueFrom(this.http.put<Token>('/live/tokens/' + tokenId + '/conditions', { conditions }));
  }
  deleteToken(tokenId: string) { return firstValueFrom(this.http.delete('/live/tokens/' + tokenId)); }
  monsters(campaignId: string, name: string) {
    return firstValueFrom(this.http.get<{ id: string; name: string; challengeRating?: string; custom?: boolean }[]>(
      '/monster?campaignId=' + campaignId + '&name=' + encodeURIComponent(name)));
  }
  /** Sobe uma imagem da campanha (mapa, token) e devolve o endereco /image/... */
  async uploadImage(campaignId: string, file: File): Promise<string> {
    const fd = new FormData(); fd.append('campaignId', campaignId); fd.append('file', file);
    return (await firstValueFrom(this.http.post<{ url: string }>('/image', fd))).url;
  }

  /** Imagem do servidor (/image/...) precisa do token: baixa e devolve um endereco local (blob:). */
  async imageUrl(url: string | undefined): Promise<string | null> {
    if (!url) return null;
    if (!url.startsWith('/image/')) return url;
    const cached = this.images.get(url);
    if (cached) return cached;
    const res = await fetch(url, { headers: { Authorization: 'Bearer ' + this.auth.token() } });
    if (!res.ok) return null;
    const local = URL.createObjectURL(await res.blob());
    this.images.set(url, local);
    return local;
  }
}
