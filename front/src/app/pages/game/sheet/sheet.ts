import { Component, computed, inject, input, OnInit, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Api } from '../../../core/api';
import { errorText } from '../../../core/auth';
import { CharacterSheet, Inventory, RestResult, RollMode, SheetResource, SheetSlot } from '../../../core/models';
import { ABILITIES, CONDITIONS_PT, DAMAGE_PT, modifier, RECHARGE_PT, signed, SKILLS_PT } from '../../../core/rules-pt';

/**
 * Ficha de personagem no site, com a mesma organizacao do programa de PC: cabecalho, aba Principal (atributos com
 * salvaguardas e pericias clicaveis, PV, CA, iniciativa, dados de vida, morte, ataques), Tracos e magias, Personagem.
 * Toda rolagem vai pro chat da mesa (o servidor rola: ninguem forja o resultado). Condicoes, exaustao, gastar espaco
 * de magia e usos de recurso, descansos e a mochila usam as mesmas rotas do servidor que o programa de PC.
 */
@Component({
  selector: 'cz-sheet',
  imports: [FormsModule],
  templateUrl: './sheet.html',
  styleUrl: './sheet.css',
})
export class SheetWindow implements OnInit {
  readonly characterId = input.required<string>();
  readonly closed = output<void>();
  private readonly api = inject(Api);

  protected readonly sheet = signal<CharacterSheet | null>(null);
  protected readonly error = signal('');
  protected readonly tab = signal<'principal' | 'tracos' | 'mochila' | 'personagem'>('principal');
  protected readonly mode = signal<RollMode>('NORMAL');
  protected readonly abilities = ABILITIES;
  protected readonly signed = signed;
  protected readonly modifier = modifier;
  protected readonly conditionList = CONDITIONS_PT;
  protected readonly exhaustionLevels = [0, 1, 2, 3, 4, 5, 6];
  protected hpAmount: number | null = null;
  protected hitDiceToSpend = 1;
  protected readonly lastRest = signal<RestResult | null>(null);
  protected readonly bag = signal<Inventory | null>(null);
  protected readonly bagLoaded = signal(false);

  protected readonly classLine = computed(() => {
    const s = this.sheet();
    if (!s) return '';
    const cls = s.classes.map(c => c.className + ' ' + c.level + (c.subclass?.name ? ' (' + c.subclass.name + (c.subclass.sourceCode ? ', ' + c.subclass.sourceCode : '') + ')' : '')).join(' / ');
    return cls || 'Sem classe';
  });

  /** Nome inteiro do livro de cada subclasse, pra quando passar o mouse na sigla. */
  protected readonly bookTitle = computed(() => (this.sheet()?.classes ?? [])
    .filter(c => c.subclass?.name && (c.subclass.sourceName || c.subclass.sourceCode))
    .map(c => c.subclass!.name + ': ' + (c.subclass!.sourceName || c.subclass!.sourceCode)).join('\n'));

  async ngOnInit(): Promise<void> { await this.reload(); }

  async reload(): Promise<void> {
    try { this.sheet.set(await this.api.sheet(this.characterId())); } catch (err) { this.error.set(errorText(err)); }
  }

  // ---------------- leitura ----------------
  protected score(attr: string): number { return (this.sheet()?.attributes as any)?.[attr] ?? 10; }
  protected save(ability: string) { return this.sheet()?.details.savingThrows.find(s => s.ability === ability); }
  protected skills(ability: string) { return (this.sheet()?.details.skills ?? []).filter(s => s.ability === ability); }
  protected skillName(key: string, label: string): string { return SKILLS_PT[key] ?? label; }
  protected damageType(t?: string): string { return t ? (DAMAGE_PT[t.toLowerCase()] ?? t) : ''; }
  protected recharge(r?: string): string { return r ? (RECHARGE_PT[r] ?? r.toLowerCase()) : ''; }
  protected mark(proficient: boolean, expertise = false): string { return expertise ? '◉' : proficient ? '●' : '○'; }
  protected dots(n: number, total = 3): boolean[] { return Array.from({ length: total }, (_, i) => i < n); }

  protected hasCondition(key: string): boolean { return this.sheet()?.details.conditions.includes(key) ?? false; }
  protected coins(inv: Inventory): [string, number][] {
    return Object.entries(inv.coins ?? {}).filter(([, n]) => n > 0).map(([k, n]) => [k.toUpperCase(), n]);
  }

  // ---------------- rolagens (vao pro chat) ----------------
  async roll(kind: string, extra: { ability?: string; skill?: string } = {}): Promise<void> {
    await this.run(() => this.api.sheetRoll(this.characterId(), { kind, mode: this.mode(), ...extra }), true);
  }
  async attack(attackId: string): Promise<void> {
    await this.run(() => this.api.attack(this.characterId(), attackId, this.mode()), false);
  }

  // ---------------- PV ----------------
  async hp(type: 'DAMAGE' | 'HEALING' | 'TEMPORARY'): Promise<void> {
    const n = Math.floor(Number(this.hpAmount));
    if (!n || n <= 0) return;
    await this.run(async () => { this.sheet.set(await this.api.hitPoints(this.characterId(), type, n)); this.hpAmount = null; }, false);
  }

  async setCombat(field: 'hpMax' | 'armorClass' | 'speedFt', value: string): Promise<void> {
    const n = Math.floor(Number(value));
    if (!Number.isFinite(n) || n < 0) return;
    await this.run(async () => this.sheet.set(await this.api.combat(this.characterId(), { [field]: n })), false);
  }

  async setScore(attr: string, value: string): Promise<void> {
    const s = this.sheet();
    const n = Math.floor(Number(value));
    if (!s?.attributes || !Number.isFinite(n) || n < 1 || n > 30) return;
    await this.run(async () => this.sheet.set(await this.api.attributes(this.characterId(), { ...s.attributes!, [attr]: n })), false);
  }

  async toggleInspiration(): Promise<void> {
    const s = this.sheet();
    if (!s) return;
    await this.run(async () => this.sheet.set(await this.api.inspiration(this.characterId(), !s.details.heroicInspiration)), false);
  }

  // ---------------- condicoes e exaustao ----------------
  async toggleCondition(key: string): Promise<void> {
    const s = this.sheet();
    if (!s) return;
    const now = s.details.conditions;
    const next = now.includes(key) ? now.filter(c => c !== key) : [...now, key];
    await this.run(async () => this.sheet.set(await this.api.conditions(this.characterId(), next)), false);
  }

  async setExhaustion(value: string): Promise<void> {
    const s = this.sheet();
    const n = Math.floor(Number(value));
    if (!s || !Number.isFinite(n) || n < 0 || n > 6) return;
    if (n === 6 && !confirm('Exaustão 6 mata o personagem. Continuar?')) { this.sheet.set({ ...s }); return; }
    await this.run(async () => this.sheet.set(await this.api.conditions(this.characterId(), s.details.conditions, n)), false);
  }

  // ---------------- magia e recursos ----------------
  async spendSlot(sl: SheetSlot): Promise<void> {
    if (sl.total - sl.spent <= 0) return;
    await this.run(async () => this.sheet.set(await this.api.spendSlot(this.characterId(), sl.pool, sl.level)), false);
  }

  async useResource(r: SheetResource, delta: 1 | -1): Promise<void> {
    if (delta > 0 && r.remaining <= 0) return;
    if (delta < 0 && r.spent <= 0) return;
    await this.run(async () => this.sheet.set(delta > 0
      ? await this.api.spendResource(this.characterId(), r.id, 1)
      : await this.api.recoverResource(this.characterId(), r.id, 1)), false);
  }

  // ---------------- descansos ----------------
  async rest(type: 'SHORT' | 'LONG'): Promise<void> {
    const s = this.sheet();
    if (!s) return;
    const dice = type === 'SHORT' ? Math.max(0, Math.min(Math.floor(Number(this.hitDiceToSpend) || 0), s.details.hitDiceRemaining)) : 0;
    if (type === 'LONG' && !confirm('Fazer um descanso longo? Vida, espaços de magia e recursos voltam.')) return;
    await this.run(async () => {
      const r = await this.api.rest(this.characterId(), type, dice);
      this.sheet.set(r.sheet);
      this.lastRest.set(r);
      const what = type === 'LONG' ? 'fez um descanso longo' : 'fez um descanso curto'
        + (r.hitDiceRolls.length ? ' (dados de vida: ' + r.hitDiceRolls.join(', ') + '; curou ' + r.healed + ')' : '');
      await this.api.say(s.campaignId, '/me ' + what).catch(() => undefined);
    }, false);
  }

  // ---------------- mochila ----------------
  async openBag(): Promise<void> {
    this.tab.set('mochila');
    await this.run(async () => {
      const all = await this.api.inventories(this.characterId());
      this.bag.set(all.find(i => i.ownerType === 'CHARACTER') ?? null);
      this.bagLoaded.set(true);
    }, false);
  }

  private async run(action: () => Promise<unknown>, reloadAfter: boolean): Promise<void> {
    this.error.set('');
    try {
      await action();
      if (reloadAfter) await this.reload();
    } catch (err) {
      this.error.set(errorText(err));
    }
  }
}
