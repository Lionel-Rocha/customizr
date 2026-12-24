// Formatos que o servidor (Spring Boot) devolve. Mesmos nomes dos records Java em top.customizr.system.dto.

export interface Me { userId: string; name: string; }

export interface Campaign { id: string; name: string; code: string; master?: { userId: string; name: string }; createdAt?: string; }

export interface Token {
  id: string; sceneId: string; name: string; x: number; y: number; imageUrl?: string; hidden: boolean;
  widthCells: number; heightCells: number; sizeCells?: number; hpCurrent?: number; hpMax?: number; conditions?: string[];
  characterId?: string; ownerId?: string; layer?: 'BATTLE' | 'SCENERY' | 'OVERHEAD' | 'GM' | string; speedFt?: number;
  members?: { characterId: string; name: string; ownerId: string }[];
  npcId?: string; monsterId?: string; rotation?: number; armorClass?: number; elevationFt?: number;
  /** Visao (pes; null = sem limite), visao no escuro, luz que carrega (plena e penumbra). */
  visionFt?: number | null; darkvisionFt?: number; lightBrightFt?: number; lightDimFt?: number;
}

/** Parede ou porta (porta aberta nao tapa; trancada so o mestre abre). */
export interface Wall { id: string; x1: number; y1: number; x2: number; y2: number; type: 'WALL' | 'DOOR' | string; open: boolean; locked: boolean; }

/** Area de efeito marcada no mapa (magia). darkness = escuridao magica (ninguem ve dentro). */
export interface AreaTemplate {
  id: string; shape: 'CIRCLE' | 'SQUARE' | 'CONE' | 'LINE' | string; x: number; y: number; angle: number;
  sizeFt: number; widthFt?: number; label?: string; color?: string; ownerId?: string; darkness?: boolean;
}

export interface TemplateResolve {
  label: string; dc: number; ability: string; damageRoll?: { total: number } | null;
  targets: { tokenId: string; name: string; saveTotal?: number; saved: boolean; automaticFailure: boolean; damageApplied?: number }[];
}

export interface Scene {
  id: string; name: string; mapUrl?: string; gridType: 'SQUARE' | 'HEX' | string; gridSizePx: number; feetPerCell: number;
  widthPx?: number; heightPx?: number; active: boolean; tokens: Token[];
  fogEnabled?: boolean; revealedCells?: string[]; pins?: Pin[];
  visionEnabled?: boolean; walls?: Wall[]; templates?: AreaTemplate[]; lighting?: 'BRIGHT' | 'DIM' | 'DARK' | string;
}

/** Alfinete no mapa: nome, icone, nota e (opcional) um verbete do diario. Jogador so recebe os visiveis. */
export interface Pin {
  id: string; x: number; y: number; label: string; icon?: string; note?: string; entryId?: string; visibleToPlayers: boolean;
}

export interface InitiativeEntry { id: string; name: string; initiative: number; bonus: number; tokenId?: string; }
export interface Initiative { round: number; turnIndex: number; currentEntryId?: string; entries: InitiativeEntry[]; }

// ---------------- Ficha (CharacterSheetResponse do servidor) ----------------
export type Ability = 'STRENGTH' | 'DEXTERITY' | 'CONSTITUTION' | 'INTELLIGENCE' | 'WISDOM' | 'CHARISMA';
/** Resultado do descanso (dados de vida rolados, cura e o que voltou). */
export interface RestResult { type: 'SHORT' | 'LONG'; hitDiceRolls: string[]; healed: number; recovered: string[]; sheet: CharacterSheet; }

export type RollMode = 'NORMAL' | 'ADVANTAGE' | 'DISADVANTAGE';

export interface CharacterSummary { characterId: string; name: string; status: string; campaignId: string; ownerId: string; }

export interface SheetSkill { skill: string; label: string; ability: Ability; bonus: number; proficient: boolean; expertise: boolean; }
export interface SheetSave { ability: Ability; bonus: number; proficient: boolean; }
export interface SheetExtraDamage { dice: string; damageType?: string; }
export interface SheetAttack { id: string; name: string; attackBonus: number; damage: string; damageType?: string; notes?: string; extraDamage?: SheetExtraDamage[]; }
export interface SheetResource { id: string; name: string; className?: string; max: number; spent: number; remaining: number; recharge?: string; unit?: string; }
export interface SheetSlot { pool: string; className?: string; level: number; total: number; spent: number; }
export interface SheetFeat { id: string; name: string; characterLevel: number; choices?: string; }

export interface CharacterSheet {
  characterId: string; name: string; status: string; campaignId: string; ownerId: string;
  classes: { characterClassId: string; className: string; level: number; subclass?: { name?: string; sourceCode?: string | null; sourceName?: string | null } | null }[];
  attributes: Record<'strength' | 'dexterity' | 'constitution' | 'intelligence' | 'wisdom' | 'charisma', number> | null;
  combat: {
    hpMax?: number; hpCurrent?: number; hpTemp?: number; armorClass?: number; speedFt?: number; totalLevel: number;
    proficiencyBonus: number; initiative: number; passivePerception: number; suggestedHpMax?: number;
  };
  details: {
    portraitUrl?: string; species?: { name: string } | null; background?: { name: string } | null;
    experiencePoints: number; levelByExperience: number; experienceToNextLevel?: number;
    skills: SheetSkill[]; savingThrows: SheetSave[]; conditions: string[]; exhaustion: number;
    deathSaveSuccesses: number; deathSaveFailures: number; currentSpeedFt?: number;
    spellSlots: SheetSlot[]; hitDiceRemaining: number; hitDiceTotal: number; attacks: SheetAttack[];
    feats: SheetFeat[]; resources: SheetResource[]; heroicInspiration: boolean;
    carryingCapacityLb?: number; languages: string[]; toolProficiencies: string[]; weaponProficiencies: string[];
    armorProficiencies: string[]; passiveInsight: number; passiveInvestigation: number;
  };
}

export type ChatType = 'MESSAGE' | 'EMOTE' | 'ROLL' | 'WHISPER' | 'CARD' | 'SYSTEM' | string;
export interface ChatMessage {
  id: string; type: ChatType; authorName: string; speakerName?: string; content: string; recipientName?: string;
  rollTotal?: number; naturalD20?: number; createdAt?: string;
}

/** Convite pendente pra entrar numa campanha. */
export interface Invite {
  campaignId: string;
  campaignName: string;
  masterName: string | null;
  role: 'MASTER' | 'PLAYER' | 'SPECTATOR';
}

/** Grupo da campanha (membros com o dono de cada personagem). */
export interface PartyMember { characterId: string; name: string; ownerName: string; }
export interface Party { partyId: string; name: string; campaignId: string; characterIds: string[]; maxSize?: number; members: PartyMember[]; }

/** Inventario (do personagem, do grupo ou de um PdM). */
export interface InventoryEntry { itemId: string; name: string; quantity: number; priceGp?: number; rarity?: string; }
export interface Inventory {
  inventoryId: string; ownerType: 'CHARACTER' | 'PARTY' | 'NPC'; ownerId: string; ownerName: string;
  moneyGp?: number; coins?: Record<string, number>; entries: InventoryEntry[];
}

/** Pagina do diario (enciclopedia da campanha). */
export type EntryType = 'PERSON' | 'PLACE' | 'HISTORICAL_FACT' | 'OTHER';
export interface JournalEntry { id: string; entryName: string; information: string; type: EntryType; visible: boolean; }
