package top.customizr.system.service;

import top.customizr.system.dto.AttackRequest;
import top.customizr.system.dto.AttackRollRequest;
import top.customizr.system.dto.ExtraDamageInfo;
import top.customizr.system.dto.ExtraDamageRoll;
import top.customizr.system.dto.CatalogFeatRequest;
import top.customizr.system.dto.ConditionsRequest;
import top.customizr.system.dto.CustomResourceRequest;
import top.customizr.system.dto.InspirationRequest;
import top.customizr.system.dto.ResourceRequest;
import top.customizr.system.dto.OtherProficienciesRequest;
import top.customizr.system.dto.CharacterStoryRequest;
import top.customizr.system.dto.CharacterStoryResponse;
import top.customizr.system.dto.ChatMessageResponse;
import top.customizr.system.dto.StoryShareRequest;
import top.customizr.system.dto.SuggestedProficienciesResponse;
import top.customizr.system.model.ProficiencySuggestions;
import top.customizr.system.dto.ExperienceRequest;
import top.customizr.system.dto.OriginRequest;
import top.customizr.system.dto.PortraitRequest;
import top.customizr.system.dto.ProficienciesRequest;
import top.customizr.system.dto.RestRequest;
import top.customizr.system.dto.SheetRollRequest;
import top.customizr.system.dto.SpendSpellSlotRequest;
import jakarta.transaction.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import top.customizr.system.dto.CharacterSheetResponse;
import top.customizr.system.dto.RestResponse;
import top.customizr.system.dto.SheetRollResponse;
import top.customizr.system.model.AbilityScore;
import top.customizr.system.model.Character;
import top.customizr.system.model.Condition;
import top.customizr.system.model.DiceRoller;
import top.customizr.system.model.RollMode;
import top.customizr.system.model.RollResult;
import top.customizr.system.model.Sheet;
import top.customizr.system.model.SheetAttack;
import top.customizr.system.model.ExtraDamage;
import top.customizr.system.model.Skill;
import top.customizr.system.model.SpellSlotPool;
import top.customizr.system.repository.BackgroundRepository;
import top.customizr.system.repository.CharacterRepository;
import top.customizr.system.repository.FeatDefinitionRepository;
import top.customizr.system.repository.SpeciesRepository;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

/**
 * A ficha "em jogo": origem, proficiencias, condicoes, testes contra a morte, espacos de magia,
 * descansos, ataques, talentos do catalogo, XP, retrato e rolagens (que podem ir pro chat).
 * Quem mexe: o dono do personagem ou o mestre da campanha (como no CharacterService).
 */
@Service
public class CharacterSheetService {

    private static final Set<Condition> DISADVANTAGE_ON_CHECKS = EnumSet.of(Condition.POISONED, Condition.FRIGHTENED);
    private static final Set<Condition> DISADVANTAGE_ON_ATTACKS = EnumSet.of(
            Condition.POISONED, Condition.FRIGHTENED, Condition.BLINDED, Condition.PRONE, Condition.RESTRAINED);
    private static final Set<Condition> FAIL_STR_DEX_SAVES = EnumSet.of(
            Condition.PARALYZED, Condition.PETRIFIED, Condition.STUNNED, Condition.UNCONSCIOUS);

    private final CharacterRepository characterRepository;
    private final SpeciesRepository speciesRepository;
    private final BackgroundRepository backgroundRepository;
    private final FeatDefinitionRepository featRepository;
    private final ChatService chatService;
    private final top.customizr.system.repository.SpellRepository spellRepository;
    private final LiveTableService liveTable;

    public CharacterSheetService(
            CharacterRepository characterRepository,
            SpeciesRepository speciesRepository,
            BackgroundRepository backgroundRepository,
            FeatDefinitionRepository featRepository,
            ChatService chatService,
            top.customizr.system.repository.SpellRepository spellRepository,
            LiveTableService liveTable
    ) {
        this.liveTable = liveTable;
        this.spellRepository = spellRepository;
        this.characterRepository = characterRepository;
        this.speciesRepository = speciesRepository;
        this.backgroundRepository = backgroundRepository;
        this.featRepository = featRepository;
        this.chatService = chatService;
    }

    @Transactional
    public CharacterSheetResponse chooseOrigin(UUID characterId, OriginRequest request, String username) {
        Character character = manageable(characterId, username);
        requireBody(request);
        character.chooseOrigin(
                request.speciesId() == null ? null : speciesRepository.findById(request.speciesId())
                        .orElseThrow(() -> notFound("espécie")),
                request.backgroundId() == null ? null : backgroundRepository.findById(request.backgroundId())
                        .orElseThrow(() -> notFound("antecedente")));
        return CharacterSheetResponse.from(character);
    }

    @Transactional
    public CharacterSheetResponse updateProficiencies(UUID characterId, ProficienciesRequest request, String username) {
        Character character = manageable(characterId, username);
        requireBody(request);
        valid(() -> { character.getSheet().updateProficiencies(request.skills(), request.expertise(), request.savingThrows()); return null; });
        return CharacterSheetResponse.from(character);
    }

    @Transactional
    public CharacterSheetResponse updateConditions(UUID characterId, ConditionsRequest request, String username) {
        Character character = manageable(characterId, username);
        requireBody(request);
        valid(() -> { character.getSheet().updateConditions(request.conditions(), request.exhaustion()); return null; });
        liveTable.characterChanged(character);
        return CharacterSheetResponse.from(character);
    }

    @Transactional
    public CharacterSheetResponse spendSpellSlot(UUID characterId, SpendSpellSlotRequest request, String username) {
        Character character = manageable(characterId, username);
        requireBody(request);
        valid(() -> { character.getSheet().spendSpellSlot(
                request.pool() == null ? SpellSlotPool.STANDARD : request.pool(), request.level()); return null; });
        return CharacterSheetResponse.from(character);
    }

    @Transactional
    public RestResponse rest(UUID characterId, RestRequest request, String username) {
        Character character = manageable(characterId, username);
        requireBody(request);
        if (request.type() == RestRequest.RestType.LONG) {
            List<String> recovered = character.getSheet().longRest();
            liveTable.characterChanged(character);
            return new RestResponse("LONG", List.of(), 0, recovered, CharacterSheetResponse.from(character));
        }
        Sheet.ShortRestResult result = valid(() -> character.getSheet().shortRest(request.hitDice(),
                sides -> ThreadLocalRandom.current().nextInt(1, sides + 1)));
        liveTable.characterChanged(character);
        return new RestResponse("SHORT", result.rolls(), result.healed(), result.recovered(),
                CharacterSheetResponse.from(character));
    }

    // ------------------------------------------------------------------ historia e anotacoes

    @Transactional
    public CharacterStoryResponse story(UUID characterId, String username) {
        Character character = manageable(characterId, username);
        return storyResponse(character, username);
    }

    /** Dono ou mestre gravam a historia; as notas do mestre, so o mestre. */
    @Transactional
    public CharacterStoryResponse updateStory(UUID characterId, CharacterStoryRequest r, String username) {
        Character character = manageable(characterId, username);
        requireBody(r);
        boolean master = isMaster(character, username);
        if (r.gmNotes() != null && !master) throw new AccessDeniedException("Só o mestre escreve as notas do mestre");
        var story = character.getSheet().getStory();
        valid(() -> {
            story.update(r.alignment(), r.age(), r.height(), r.weight(), r.eyes(), r.hair(), r.skin(), r.appearance(),
                    r.personality(), r.ideals(), r.bonds(), r.flaws(), r.backstory(), r.allies(), r.notes());
            if (r.gmNotes() != null) story.updateGmNotes(r.gmNotes());
            return null;
        });
        return storyResponse(character, username);
    }

    /** Mostra no chat a aparencia (com os detalhes) ou a historia do personagem. */
    @Transactional
    public ChatMessageResponse shareStory(UUID characterId, StoryShareRequest request, String username) {
        Character character = manageable(characterId, username);
        if (request == null || request.part() == null) throw badRequest("Falta informar a parte");
        var s = character.getSheet().getStory();
        String text;
        if (request.part() == StoryShareRequest.Part.APPEARANCE) {
            List<String> details = new ArrayList<>();
            addDetail(details, "Idade", s.getAge());
            addDetail(details, "Altura", s.getHeight());
            addDetail(details, "Peso", s.getWeight());
            addDetail(details, "Olhos", s.getEyes());
            addDetail(details, "Cabelo", s.getHair());
            addDetail(details, "Pele", s.getSkin());
            String joined = String.join(" | ", details);
            text = s.getAppearance() == null ? joined : joined.isEmpty() ? s.getAppearance() : joined + "\n" + s.getAppearance();
        } else {
            text = s.getBackstory() == null ? "" : s.getBackstory();
        }
        if (text.isBlank()) throw badRequest("Ainda não tem nada escrito aí");
        return chatService.postCard(character.getCampaign().getId(), character.getCharacterId(),
                character.getName() + (request.part() == StoryShareRequest.Part.APPEARANCE ? " - aparência" : " - história"),
                text, username);
    }

    private static void addDetail(List<String> out, String label, String value) {
        if (value != null) out.add(label + ": " + value);
    }

    private CharacterStoryResponse storyResponse(Character character, String username) {
        return CharacterStoryResponse.from(character.getCharacterId(), character.getName(), character.getSheet().getStory(),
                isMaster(character, username));
    }

    private static boolean isMaster(Character character, String username) {
        return character.getCampaign().getMaster().getName().equals(username);
    }

    // ------------------------------------------------------------------ idiomas, ferramentas, armas e armaduras

    @Transactional
    public CharacterSheetResponse updateOtherProficiencies(UUID characterId, OtherProficienciesRequest request, String username) {
        Character character = manageable(characterId, username);
        requireBody(request);
        valid(() -> { character.getSheet().updateOtherProficiencies(request.languages(), request.tools(),
                request.weapons(), request.armor()); return null; });
        return CharacterSheetResponse.from(character);
    }

    /** O que a especie, o antecedente e as classes dao, pra preencher com um clique. */
    @Transactional
    public SuggestedProficienciesResponse suggestedProficiencies(UUID characterId, String username) {
        return SuggestedProficienciesResponse.from(ProficiencySuggestions.of(manageable(characterId, username).getSheet()));
    }

    // ------------------------------------------------------------------ recursos e Inspiracao Heroica

    @Transactional
    public CharacterSheetResponse spendResource(UUID characterId, ResourceRequest request, String username) {
        Character character = manageable(characterId, username);
        requireBody(request);
        valid(() -> character.getSheet().spendResource(request.resource(), request.amount() == null ? 1 : request.amount()));
        return CharacterSheetResponse.from(character);
    }

    @Transactional
    public CharacterSheetResponse recoverResource(UUID characterId, ResourceRequest request, String username) {
        Character character = manageable(characterId, username);
        requireBody(request);
        valid(() -> character.getSheet().recoverResource(request.resource(), request.amount()));
        return CharacterSheetResponse.from(character);
    }

    @Transactional
    public CharacterSheetResponse addCustomResource(UUID characterId, CustomResourceRequest request, String username) {
        Character character = manageable(characterId, username);
        requireBody(request);
        valid(() -> character.getSheet().addCustomResource(request.name(), require(request.maxUses(), "usos máximos"),
                request.recharge(), request.notes()));
        return CharacterSheetResponse.from(character);
    }

    @Transactional
    public CharacterSheetResponse updateCustomResource(UUID characterId, UUID resourceId, CustomResourceRequest request,
                                                       String username) {
        Character character = manageable(characterId, username);
        requireBody(request);
        valid(() -> character.getSheet().updateCustomResource(resourceId, request.name(),
                require(request.maxUses(), "usos máximos"), request.recharge(), request.notes()));
        return CharacterSheetResponse.from(character);
    }

    @Transactional
    public CharacterSheetResponse removeCustomResource(UUID characterId, UUID resourceId, String username) {
        Character character = manageable(characterId, username);
        try {
            character.getSheet().removeCustomResource(resourceId);
        } catch (IllegalArgumentException ex) {
            throw notFound("recurso próprio");
        }
        return CharacterSheetResponse.from(character);
    }

    /** O mestre da a Inspiracao Heroica; o dono pode tirar (ou gastar numa rolagem). */
    @Transactional
    public CharacterSheetResponse changeInspiration(UUID characterId, InspirationRequest request, String username) {
        Character character = manageable(characterId, username);
        requireBody(request);
        boolean give = require(request.heroicInspiration(), "heroicInspiration");
        if (give && !character.getCampaign().getMaster().getName().equals(username)) {
            throw new AccessDeniedException("Só o mestre dá Inspiração Heroica");
        }
        character.getSheet().changeHeroicInspiration(give);
        return CharacterSheetResponse.from(character);
    }

    /** Gasta a Inspiracao Heroica antes de rolar de novo e anota no resultado. */
    private void useInspiration(Sheet sheet, Boolean requested, List<String> notes) {
        if (!Boolean.TRUE.equals(requested)) return;
        valid(() -> { sheet.useHeroicInspiration(); return null; });
        notes.add("Inspiração Heroica: rolou de novo");
    }

    @Transactional
    public CharacterSheetResponse addAttack(UUID characterId, AttackRequest request, String username) {
        Character character = manageable(characterId, username);
        requireBody(request);
        valid(() -> character.getSheet().addAttack(request.name(), request.attackBonus(), request.damage(),
                request.damageType(), request.notes(), extraDamage(request.extraDamage())));
        return CharacterSheetResponse.from(character);
    }

    /** Danos extras do pedido: tira os sem dado e grava o tipo como codigo ("frio"/"gelo" -> "cold"). */
    public static List<ExtraDamage> extraDamage(List<ExtraDamageInfo> extras) {
        if (extras == null) return List.of();
        List<ExtraDamage> out = new ArrayList<>();
        for (ExtraDamageInfo e : extras) {
            if (e == null || e.dice() == null || e.dice().isBlank()) continue;
            out.add(new ExtraDamage(e.dice(), TextoPt.damageCode(e.damageType())));
        }
        return out;
    }

    @Transactional
    public CharacterSheetResponse removeAttack(UUID characterId, UUID attackId, String username) {
        Character character = manageable(characterId, username);
        valid(() -> { character.getSheet().removeAttack(attackId); return null; });
        return CharacterSheetResponse.from(character);
    }

    @Transactional
    public CharacterSheetResponse addCatalogFeat(UUID characterId, CatalogFeatRequest request, String username) {
        Character character = manageable(characterId, username);
        requireBody(request);
        var feat = featRepository.findById(request.featId()).orElseThrow(() -> notFound("talento"));
        // pre-requisitos: o jogador precisa cumprir; o mestre pode liberar (regra da casa)
        java.util.List<String> unmet = top.customizr.system.model.FeatPrerequisites.unmet(feat, character);
        if (!unmet.isEmpty() && !character.getCampaign().getMaster().getName().equals(username)) {
            throw badRequest("Pré-requisitos não atendidos pra " + feat.getName() + ": " + String.join(" | ", unmet));
        }
        valid(() -> character.getSheet().addCatalogFeat(feat, request.characterLevel(), request.choices()));
        return CharacterSheetResponse.from(character);
    }

    @Transactional
    public CharacterSheetResponse removeCatalogFeat(UUID characterId, UUID characterFeatId, String username) {
        Character character = manageable(characterId, username);
        valid(() -> { character.getSheet().removeCatalogFeat(characterFeatId); return null; });
        return CharacterSheetResponse.from(character);
    }

    /** Prepara uma magia na classe (so as da lista da classe, regra do CharacterClass.prepareSpell). */
    @Transactional
    public CharacterSheetResponse prepareSpell(UUID characterId, UUID characterClassId, UUID spellId, boolean prepare,
                                               String username) {
        Character character = manageable(characterId, username);
        var cc = character.getSheet().getClasses().stream().filter(c -> c.getId().equals(characterClassId)).findFirst()
                .orElseThrow(() -> notFound("classe do personagem"));
        if (prepare) {
            var spell = spellRepository.findById(spellId).orElseThrow(() -> notFound("magia"));
            valid(() -> { cc.prepareSpell(spell); return null; });
        } else {
            valid(() -> { cc.unprepareSpell(spellId); return null; });
        }
        return CharacterSheetResponse.from(character);
    }

    /** XP so o mestre da (o jogador nao se premia). */
    @Transactional
    public CharacterSheetResponse gainExperience(UUID characterId, ExperienceRequest request, String username) {
        Character character = find(characterId);
        if (!character.getCampaign().getMaster().getName().equals(username)) {
            throw new AccessDeniedException("Só o mestre da campanha dá experiência");
        }
        requireBody(request);
        character.gainExperience(request.amount());
        return CharacterSheetResponse.from(character);
    }

    @Transactional
    public CharacterSheetResponse changePortrait(UUID characterId, PortraitRequest request, String username) {
        Character character = manageable(characterId, username);
        character.changePortrait(request == null ? null : request.portraitUrl());
        return CharacterSheetResponse.from(character);
    }

    // ------------------------------------------------------------------ rolagens

    @Transactional
    public SheetRollResponse roll(UUID characterId, SheetRollRequest request, String username) {
        return rollFor(manageable(characterId, username), request, username);
    }

    /**
     * A rolagem em si, sem checar quem pede: usada quando a mesa rola por alguem (ex.: a salvaguarda de quem
     * esta dentro de uma area de efeito). Quem chama ja conferiu o acesso.
     */
    @Transactional
    public SheetRollResponse rollFor(Character character, SheetRollRequest request, String username) {
        if (request == null || request.kind() == null) throw badRequest("Falta o tipo da rolagem");
        Sheet sheet = character.getSheet();
        List<String> notes = new ArrayList<>();
        RollMode mode = request.mode() == null ? RollMode.NORMAL : request.mode();
        String label;
        int bonus;
        String outcome = null;
        switch (request.kind()) {
            case SKILL -> {
                Skill skill = require(request.skill(), "perícia");
                label = TextoPt.skill(skill);
                bonus = sheet.skillBonus(skill);
                mode = withConditions(mode, sheet, DISADVANTAGE_ON_CHECKS, notes);
            }
            case ABILITY -> {
                AbilityScore ability = require(request.ability(), "atributo");
                label = "Teste de " + name(ability);
                bonus = sheet.abilityModifier(ability);
                mode = withConditions(mode, sheet, DISADVANTAGE_ON_CHECKS, notes);
            }
            case SAVE -> {
                AbilityScore ability = require(request.ability(), "atributo");
                label = "Salvaguarda de " + name(ability);
                bonus = sheet.savingThrowBonus(ability);
                if ((ability == AbilityScore.STRENGTH || ability == AbilityScore.DEXTERITY)
                        && sheet.getConditions().stream().anyMatch(FAIL_STR_DEX_SAVES::contains)) {
                    outcome = "AUTOMATIC_FAILURE";
                    notes.add("Falha automática em salvaguardas de Força e Destreza (" + conditionNames(sheet, FAIL_STR_DEX_SAVES) + ")");
                }
                if (ability == AbilityScore.DEXTERITY && sheet.getConditions().contains(Condition.RESTRAINED)) {
                    mode = combine(mode, RollMode.DISADVANTAGE);
                    notes.add("Desvantagem: restringido");
                }
            }
            case TOOL -> {
                AbilityScore ability = require(request.ability(), "atributo");
                String tool = require(request.tool() == null || request.tool().isBlank() ? null : request.tool().trim(), "ferramenta");
                boolean proficient = sheet.isProficientWithTool(tool);
                label = tool + " (" + name(ability) + ")";
                bonus = sheet.abilityModifier(ability) + (proficient ? sheet.getProficiencyBonus() : 0);
                if (!proficient) notes.add("Sem proficiência com " + tool);
                mode = withConditions(mode, sheet, DISADVANTAGE_ON_CHECKS, notes);
            }
            case INITIATIVE -> {
                label = "Iniciativa";
                bonus = sheet.getInitiative();
            }
            case DEATH_SAVE -> {
                // o resultado ja conta na ficha: rolar de novo contaria duas vezes
                if (Boolean.TRUE.equals(request.heroicInspiration())) {
                    throw badRequest("A Inspiração Heroica não rola de novo um teste contra a morte aqui");
                }
                RollResult d20 = DiceRoller.roll("1d20");
                Sheet.DeathSaveOutcome result = valid(() -> sheet.deathSave(d20.naturalD20()));
                return finish(character, "Teste contra a morte", d20, null, null, result.name(), notes, request.toChat(), username);
            }
            default -> throw badRequest("Tipo de rolagem desconhecido");
        }
        useInspiration(sheet, request.heroicInspiration(), notes);
        int penalty = sheet.getD20Penalty();
        if (penalty > 0) notes.add("Exaustão " + sheet.getExhaustion() + ": -" + penalty);
        RollResult roll = DiceRoller.roll(d20(mode) + signed(bonus - penalty));
        return finish(character, label, roll, null, null, outcome, notes, request.toChat(), username);
    }

    /** Ataque da ficha: d20 + bonus (vantagem/desvantagem pelas condicoes) e o dano; critico dobra os dados. */
    @Transactional
    public SheetRollResponse rollAttack(UUID characterId, UUID attackId, AttackRollRequest request, String username) {
        Character character = manageable(characterId, username);
        Sheet sheet = character.getSheet();
        SheetAttack attack = sheet.getAttacks().stream().filter(a -> a.getId().equals(attackId)).findFirst()
                .orElseThrow(() -> notFound("ataque"));
        List<String> notes = new ArrayList<>();
        RollMode mode = withConditions(request == null || request.mode() == null ? RollMode.NORMAL : request.mode(),
                sheet, DISADVANTAGE_ON_ATTACKS, notes);
        useInspiration(sheet, request == null ? null : request.heroicInspiration(), notes);
        int penalty = sheet.getD20Penalty();
        if (penalty > 0) notes.add("Exaustão " + sheet.getExhaustion() + ": -" + penalty);
        RollResult hit = DiceRoller.roll(d20(mode) + signed(attack.getAttackBonus() - penalty));
        boolean critical = hit.isCriticalHit();
        RollResult damage = hit.isCriticalFail() ? null
                : DiceRoller.roll(critical ? DiceRoller.doubleDice(attack.getDamage()) : attack.getDamage());
        Boolean hits = null;
        if (request != null && request.targetArmorClass() != null) {
            hits = !hit.isCriticalFail() && (critical || hit.total() >= request.targetArmorClass());
        }
        String outcome = critical ? "CRITICAL_HIT" : hit.isCriticalFail() ? "CRITICAL_MISS" : null;
        List<ExtraDamageRoll> extras = new ArrayList<>();
        if (!hit.isCriticalFail()) {
            for (ExtraDamage e : attack.getExtraDamage()) {
                extras.add(new ExtraDamageRoll(e.getDamageType(),
                        DiceRoller.roll(critical ? DiceRoller.doubleDice(e.getDice()) : e.getDice())));
            }
        }
        return finish(character, attack.getName() + (attack.getDamageType() == null ? "" : " (" + TextoPt.damageType(attack.getDamageType()) + ")"),
                hit, damage, hits, outcome, notes, request != null ? request.toChat() : null, username, extras);
    }

    /** " + 2d6[3,4] = 7 frio" pra cada dano extra, pro chat. */
    public static String extrasDetail(List<ExtraDamageRoll> extras) {
        StringBuilder b = new StringBuilder();
        for (ExtraDamageRoll e : extras) {
            b.append(" + ").append(e.roll().detail());
            if (e.damageType() != null) b.append(' ').append(TextoPt.damageType(e.damageType()));
        }
        return b.toString();
    }

    private SheetRollResponse finish(Character character, String label, RollResult roll, RollResult damage, Boolean hit,
                                     String outcome, List<String> notes, Boolean toChat, String username) {
        return finish(character, label, roll, damage, hit, outcome, notes, toChat, username, List.of());
    }

    private SheetRollResponse finish(Character character, String label, RollResult roll, RollResult damage, Boolean hit,
                                     String outcome, List<String> notes, Boolean toChat, String username,
                                     List<ExtraDamageRoll> extras) {
        String fullLabel = character.getName() + " - " + label;
        UUID messageId = null;
        if (Boolean.TRUE.equals(toChat)) {
            String extra = (damage == null ? "" : " | dano: " + damage.detail() + extrasDetail(extras))
                    + TextoPt.hitText(hit)
                    + (outcome == null ? "" : " | " + TextoPt.outcome(outcome))
                    + (notes.isEmpty() ? "" : " (" + String.join("; ", notes) + ")");
            messageId = chatService.postRoll(character.getCampaign().getId(), character.getCharacterId(),
                    fullLabel, roll, extra, username).id();
        }
        return new SheetRollResponse(fullLabel, roll, damage, hit, outcome, notes, messageId, extras);
    }

    private static RollMode withConditions(RollMode mode, Sheet sheet, Set<Condition> causes, List<String> notes) {
        String found = conditionNames(sheet, causes);
        if (found.isEmpty()) return mode;
        notes.add("Desvantagem: " + found);
        return combine(mode, RollMode.DISADVANTAGE);
    }

    /** Vantagem + desvantagem se anulam. */
    private static RollMode combine(RollMode a, RollMode b) {
        if (a == RollMode.NORMAL) return b;
        if (b == RollMode.NORMAL || a == b) return a;
        return RollMode.NORMAL;
    }

    private static String conditionNames(Sheet sheet, Set<Condition> causes) {
        return TextoPt.conditions(sheet.getConditions(), causes);
    }

    private static String d20(RollMode mode) {
        return switch (mode) {
            case ADVANTAGE -> "2d20kh1";
            case DISADVANTAGE -> "2d20kl1";
            default -> "1d20";
        };
    }

    private static String signed(int value) {
        return value == 0 ? "" : value > 0 ? "+" + value : String.valueOf(value);
    }

    private static String name(AbilityScore ability) {
        return TextoPt.ability(ability);
    }

    // ------------------------------------------------------------------ utilitarios

    private <T> T require(T value, String what) {
        if (value == null) throw badRequest(what + " é obrigatório");
        return value;
    }

    private <T> T valid(Supplier<T> action) {
        try {
            return action.get();
        } catch (IllegalArgumentException | IllegalStateException ex) {
            throw badRequest(ex.getMessage());
        }
    }

    private void requireBody(Object request) {
        if (request == null) throw badRequest("Falta o corpo da requisição");
    }

    private Character find(UUID characterId) {
        return characterRepository.findById(characterId).orElseThrow(() -> notFound("personagem"));
    }

    private Character manageable(UUID characterId, String username) {
        Character character = find(characterId);
        if (!character.getOwner().getName().equals(username)
                && !character.getCampaign().getMaster().getName().equals(username)) {
            throw new AccessDeniedException("Você não pode mexer neste personagem");
        }
        return character;
    }

    private ResponseStatusException notFound(String what) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, what + " não encontrado");
    }

    private ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
