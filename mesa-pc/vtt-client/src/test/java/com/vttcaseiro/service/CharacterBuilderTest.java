package com.vttcaseiro.service;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.vttcaseiro.character.Ability;
import com.vttcaseiro.character.Attack;
import com.vttcaseiro.character.CharacterSheet;
import com.vttcaseiro.character.Skill;
import com.vttcaseiro.compendium.Compendium;
import com.vttcaseiro.compendium.CompendiumEntry;
import com.vttcaseiro.compendium.CompendiumEntryType;
import com.vttcaseiro.content.DndClass;
import com.vttcaseiro.inventory.Currency;
import com.vttcaseiro.library.LibraryStorage;
import com.vttcaseiro.service.CharacterBuilder.ScoreMethod;
import com.vttcaseiro.service.CharacterBuilder.Step;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** Criador de personagem com o conteudo do SRD que vem na versao publica. */
class CharacterBuilderTest {

    private static Compendium compendium;
    private static List<DndClass> classes;

    private static String resource(String path) {
        try (InputStream in = CharacterBuilderTest.class.getResourceAsStream(path)) {
            return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (java.io.IOException ex) {
            throw new java.io.UncheckedIOException(ex);
        }
    }

    @BeforeAll
    static void load(@TempDir Path dir) throws Exception {
        List<CompendiumEntry> entries = new Gson().fromJson(resource("/srd/compendio.json"),
                new TypeToken<List<CompendiumEntry>>() { }.getType());
        compendium = new Compendium(entries);
        ClassImportService service = new ClassImportService(new LibraryStorage(dir));
        service.importOfficial(name -> resource("/srd/classes/" + name));
        classes = service.getClasses();
        assertEquals(12, classes.size());
    }

    private static DndClass dndClass(String name) {
        return classes.stream().filter(c -> c.getClassName().equals(name)).findFirst().orElseThrow();
    }

    private static CompendiumEntry entry(CompendiumEntryType type, String name) {
        return compendium.findByTypeAndName(type, name).orElseThrow(() -> new AssertionError(name));
    }

    /** Escolhas prontas (as primeiras opcoes), pra cada teste mudar so o que interessa. */
    private static CharacterBuilder ready(String className, int level, String background, String species) {
        CharacterBuilder b = new CharacterBuilder(compendium);
        b.setName("Teste");
        b.setLevel(level);
        b.setDndClass(dndClass(className));
        if (!b.subclassOptions().isEmpty()) b.setSubclass(b.subclassOptions().get(0));
        b.setBackground(entry(CompendiumEntryType.BACKGROUND, background));
        b.setSpecies(entry(CompendiumEntryType.SPECIES, species));
        b.setBonus(b.bonusOptions().get(0), 2);
        b.setBonus(b.bonusOptions().get(1), 1);
        for (Skill s : b.skillOptions()) if (b.getClassSkills().size() < b.skillCount()) b.setSkill(s, true);
        b.setClassKit(b.classKits().get(0));
        b.setBackgroundKit(b.backgroundKits().get(0));
        return b;
    }

    private static void scores(CharacterBuilder b, int... values) {
        int i = 0;
        for (Ability a : Ability.values()) b.setBase(a, values[i++]);
    }

    private static Attack attack(CharacterSheet sheet, String name) {
        return sheet.getAttacks().stream().filter(a -> a.getName().equals(name)).findFirst().orElseThrow();
    }

    @Test
    void everyClassWorksAtEveryLevel() {
        for (DndClass c : classes) {
            for (int level = 1; level <= 20; level++) {
                CharacterBuilder b = ready(c.getClassName(), level, "Soldier", "Orc");
                for (CompendiumEntry spell : b.spellOptions(false)) b.setSpell(spell, true);
                String where = c.getClassName() + " " + level;
                assertEquals(List.of(), b.problems(Step.REVIEW), where);
                CharacterSheet s = b.build();
                assertEquals(level, s.getLevel());
                assertEquals(level >= 3, s.getSubclass() != null && !s.getSubclass().isBlank(), where + ": subclasse no nivel 3");
                assertTrue(s.getHpMax() >= level, where);
                assertEquals(s.getHpMax(), s.getHpCurrent());
                assertTrue(s.totalArmorClass() >= 10 && s.totalArmorClass() <= 20, where + " CA " + s.totalArmorClass());
                assertFalse(s.getAttacks().isEmpty(), where);
                assertEquals(b.casts(), s.getSpellSlots().hasAnySlots(), where);
                if (b.casts()) {
                    var limits = b.spellLimits();
                    assertEquals(limits.cantrips(), b.chosen(true), where);
                    assertEquals(limits.prepared(), b.chosen(false), where);
                    assertTrue(s.getSpellSlots().getMax(limits.maxLevel()) > 0, where);
                    assertTrue(b.getSpells().stream().allMatch(x -> x.getSpellLevel() <= limits.maxLevel()), where);
                }
                assertFalse(b.summary(s).isEmpty());
            }
        }
    }

    @Test
    void fighterGetsArmorAttacksSkillsAndMoney() {
        CharacterBuilder b = ready("Fighter", 1, "Soldier", "Dwarf");
        scores(b, 15, 13, 14, 8, 12, 10); // FOR 15+2, DES 13+1
        CharacterSheet s = b.build();

        assertEquals(17, s.getStrength());
        assertEquals(14, s.getDexterity());
        assertEquals(10 + 2 + 1, s.getHpMax(), "d10 + CON, e +1 por nivel do Dwarven Toughness");
        assertEquals(16, s.totalArmorClass(), "Chain Mail nao soma DES");
        assertEquals("+5", attack(s, "Greatsword").getAttackBonusOrDc());
        assertEquals("2d6+3 cortante", attack(s, "Greatsword").getDamageAndType());
        assertEquals("+4", attack(s, "Shortbow").getAttackBonusOrDc(), "arco usa DES");
        assertTrue(s.isSkillProficient(Skill.ATHLETICS) && s.isSkillProficient(Skill.INTIMIDATION), "do antecedente");
        assertEquals(4, java.util.Arrays.stream(Skill.values()).filter(s::isSkillProficient).count());
        assertTrue(s.isSavingThrowProficient(Ability.STRENGTH));
        assertEquals(4 + 14, s.getInventory().getMoney().get(Currency.GOLD), "dos dois equipamentos");
        assertTrue(s.getInventory().findByName("Javelin").orElseThrow().getQuantity() == 8, "\"8 Javelins\"");
        assertTrue(s.getInventory().findByName("Chain Mail").orElseThrow().getUnitWeightLb() > 50);
        assertFalse(s.getInventory().getItems().stream().anyMatch(i -> i.getName().contains("same as above")));
        assertTrue(b.pending().stream().anyMatch(p -> p.contains("Gaming Set")), b.pending().toString());
        assertTrue(s.traitsInCategory("feat").stream().anyMatch(t -> t.getName().equals("Savage Attacker")));
        assertFalse(s.getSpellSlots().hasAnySlots());
        assertTrue(s.getTraits().stream().anyMatch(t -> t.getName().equals(CharacterBuilder.PENDING_NOTE)
                && t.getDescription().contains("Gaming Set")), "a lista fica salva na ficha");
    }

    @Test
    void shieldAndUnarmoredDefenseFollowTheClassRules() {
        CharacterBuilder cleric = ready("Cleric", 1, "Acolyte", "Orc");
        scores(cleric, 10, 14, 12, 8, 15, 13);
        assertEquals(13 + 2 + 2, cleric.build().totalArmorClass(), "Chain Shirt + DES (max 2) + escudo");
        cleric.setClassKit(cleric.classKits().get(1));
        CharacterSheet poor = cleric.build();
        assertEquals(12, poor.totalArmorClass(), "so ouro: sem armadura");
        assertEquals(110 + 8, poor.getInventory().getMoney().get(Currency.GOLD));

        CharacterBuilder barbarian = ready("Barbarian", 1, "Soldier", "Orc");
        scores(barbarian, 15, 13, 14, 8, 12, 10);
        assertEquals(10 + 2 + 2, barbarian.build().totalArmorClass(), "DES + CON");

        CharacterBuilder monk = ready("Monk", 1, "Criminal", "Orc");
        scores(monk, 10, 15, 13, 8, 14, 12);
        CharacterSheet m = monk.build();
        assertEquals(10 + 3 + 2, m.totalArmorClass(), "DES + SAB");
        assertEquals("+5", attack(m, "Spear").getAttackBonusOrDc(), "Martial Arts: DES na arma simples");
        assertTrue(monk.pending().stream().anyMatch(p -> p.contains("Artisan's Tools or Musical Instrument")));
    }

    @Test
    void rogueIsProficientWithFinesseWeapons() {
        CharacterBuilder b = ready("Rogue", 1, "Criminal", "Halfling");
        scores(b, 8, 15, 13, 14, 12, 10);
        CharacterSheet s = b.build();
        assertEquals("+5", attack(s, "Shortsword").getAttackBonusOrDc());
        assertEquals("1d6+3 perfurante", attack(s, "Shortsword").getDamageAndType());
        assertEquals(1, s.getAttacks().stream().filter(a -> a.getName().equals("Dagger")).count(), "Dagger nos dois equipamentos: um ataque so");
        assertEquals(4, s.getInventory().findByName("Dagger").orElseThrow().getQuantity());
        assertEquals("Pequeno", s.getSize());
        assertEquals(List.of("Pequeno"), b.sizeOptions());
    }

    @Test
    void higherLevelsUseTheAverageHitPoints() {
        CharacterBuilder b = ready("Wizard", 5, "Sage", "Orc");
        scores(b, 8, 13, 14, 15, 12, 10); // CON 14+2 = 16
        CharacterSheet s = b.build();
        assertEquals(16, s.getConstitution());
        assertEquals((6 + 3) + 4 * (4 + 3), s.getHpMax());
        assertEquals(4, s.getSpellSlots().getMax(1));
        assertEquals(3, s.getSpellSlots().getMax(2));
        assertEquals(2, s.getSpellSlots().getMax(3));
        assertEquals(0, s.getSpellSlots().getMax(4));
        assertTrue(b.pending().stream().anyMatch(p -> p.contains("1 talento(s)")), b.pending().toString());
        assertTrue(b.pending().stream().anyMatch(p -> p.contains("grimório")));
        assertTrue(b.pending().contains("Escolha mais 4 truque(s)."));

        CharacterBuilder frail = ready("Wizard", 20, "Criminal", "Orc");
        frail.setMethod(ScoreMethod.MANUAL);
        scores(frail, 10, 10, 3, 10, 10, 10);
        frail.setBonus(Ability.DEXTERITY, 2);
        frail.setBonus(Ability.CONSTITUTION, 0);
        frail.setBonus(Ability.INTELLIGENCE, 1);
        assertEquals((6 - 4) + 19, frail.build().getHpMax(), "cada nivel da pelo menos 1 PV");
    }

    @Test
    void slotsFollowTheClassTable() {
        assertArrayEquals(new int[]{2, 0, 0, 0, 0, 0, 0, 0, 0}, CharacterBuilder.slots("half", 1));
        assertArrayEquals(new int[]{4, 2, 0, 0, 0, 0, 0, 0, 0}, CharacterBuilder.slots("half", 5));
        assertArrayEquals(new int[]{4, 3, 3, 3, 2, 0, 0, 0, 0}, CharacterBuilder.slots("half", 20));
        assertArrayEquals(new int[]{4, 3, 3, 3, 3, 2, 2, 1, 1}, CharacterBuilder.slots("full", 20));
        assertArrayEquals(new int[]{1, 0, 0, 0, 0, 0, 0, 0, 0}, CharacterBuilder.slots("pact", 1));
        assertArrayEquals(new int[]{0, 0, 2, 0, 0, 0, 0, 0, 0}, CharacterBuilder.slots("pact", 5));
        assertArrayEquals(new int[]{0, 0, 0, 0, 4, 0, 0, 0, 0}, CharacterBuilder.slots("pact", 20));
    }

    @Test
    void spellsAreLimitedByClassLevelAndQuantity() {
        CharacterBuilder b = ready("Wizard", 1, "Sage", "Orc");
        Set<String> names = b.spellOptions(false).stream().map(CompendiumEntry::getName).collect(Collectors.toSet());
        assertTrue(names.contains("Magic Missile"));
        assertFalse(names.contains("Cure Wounds"), "nao e de Wizard");
        assertFalse(names.contains("Fireball"), "nivel 3");
        assertTrue(b.spellOptions(true).stream().anyMatch(s -> s.getName().equals("Cure Wounds")), "ver todas");

        CompendiumEntry fireball = entry(CompendiumEntryType.SPELL, "Fireball");
        assertFalse(b.setSpell(fireball, true));
        assertTrue(b.setSpell(entry(CompendiumEntryType.SPELL, "Cure Wounds"), true));
        assertTrue(b.pending().contains("Confira se a sua classe pode ter: Cure Wounds."), b.pending().toString());
        int taken = 1;
        for (CompendiumEntry s : b.spellOptions(false)) if (s.getSpellLevel() == 1 && b.setSpell(s, true)) taken++;
        assertEquals(4, taken, "4 preparadas no nivel 1");

        b.setLevel(5);
        assertTrue(b.setSpell(fireball, true));
        b.setLevel(4);
        assertFalse(b.hasSpell(fireball), "baixou de nivel: a magia alta demais sai");
        b.setDndClass(dndClass("Fighter"));
        assertTrue(b.getSpells().isEmpty() && b.spellOptions(true).isEmpty());
        assertFalse(b.setSpell(fireball, true), "Fighter nao conjura");
        assertTrue(ready("Paladin", 1, "Soldier", "Orc").spellOptions(false).stream().noneMatch(s -> s.getSpellLevel() == 0),
                "Paladin nao tem truques");
    }

    @Test
    void spellWithAWizardsNameInFrontIsStillOnTheList() {
        CompendiumEntry named = new Gson().fromJson("{\"id\":\"x\",\"type\":\"SPELL\",\"name\":\"Alguem's Acid Arrow\","
                + "\"source\":\"LIVRO\",\"spellLevel\":2}", CompendiumEntry.class);
        CharacterBuilder b = new CharacterBuilder(new Compendium(new ArrayList<>(List.of(named))));
        b.setLevel(3);
        b.setDndClass(dndClass("Wizard"));
        assertEquals(List.of(named), b.spellOptions(false));
    }

    @Test
    void speciesNeverAddsTheSpellsOfEveryLineage() {
        CharacterBuilder b = ready("Fighter", 1, "Soldier", "Elf");
        CharacterSheet s = b.build();
        assertTrue(s.getSpells().isEmpty(), "a pessoa tem uma linhagem so");
        assertEquals("Elf", s.getSpecies());
        assertTrue(b.pending().stream().anyMatch(p -> p.startsWith("Faça as escolhas da espécie")));
    }

    @Test
    void abilityRulesAreChecked() {
        CharacterBuilder b = ready("Fighter", 1, "Soldier", "Orc"); // Soldier: FOR, DES, CON
        assertEquals(List.of(), b.problems(Step.ABILITIES));
        b.setBase(Ability.STRENGTH, 14);
        assertFalse(b.problems(Step.ABILITIES).isEmpty(), "14 duas vezes");

        b.setMethod(ScoreMethod.POINT_BUY);
        assertTrue(b.problems(Step.ABILITIES).get(0).contains("27"));
        scores(b, 15, 15, 15, 8, 8, 8);
        assertEquals(27, b.pointsSpent());
        assertEquals(List.of(), b.problems(Step.ABILITIES));
        b.setBase(Ability.CHARISMA, 9);
        assertTrue(b.problems(Step.ABILITIES).get(0).contains("Passou 1"));
        b.setBase(Ability.CHARISMA, 16);
        assertEquals(-1, b.pointsSpent());

        b.setMethod(ScoreMethod.MANUAL);
        assertEquals(List.of(), b.problems(Step.ABILITIES));
        b.setBase(Ability.WISDOM, 19);
        assertFalse(b.problems(Step.ABILITIES).isEmpty());
        b.setBase(Ability.WISDOM, 10);
        b.setBonus(Ability.STRENGTH, 0);
        assertFalse(b.problems(Step.ABILITIES).isEmpty(), "falta bonus");
        b.setBonus(Ability.CHARISMA, 2);
        assertTrue(b.problems(Step.ABILITIES).stream().anyMatch(p -> p.contains("CAR")), "Soldier nao da CAR");
        b.setBonus(Ability.CHARISMA, 0);
        for (Ability a : b.bonusOptions()) b.setBonus(a, 1);
        assertEquals(List.of(), b.problems(Step.ABILITIES), "+1 em tres tambem vale");
    }

    @Test
    void skillsFromTheBackgroundAreNotWasted() {
        CharacterBuilder b = new CharacterBuilder(compendium);
        b.setDndClass(dndClass("Fighter"));
        assertTrue(b.setSkill(Skill.ATHLETICS, true));
        assertTrue(b.setSkill(Skill.HISTORY, true));
        assertFalse(b.setSkill(Skill.INSIGHT, true), "Fighter escolhe 2");
        assertFalse(b.setSkill(Skill.ARCANA, true), "nao e da lista");

        b.setBackground(entry(CompendiumEntryType.BACKGROUND, "Soldier")); // ja da Athletics
        assertEquals(Set.of(Skill.HISTORY), b.getClassSkills());
        assertFalse(b.skillOptions().contains(Skill.ATHLETICS));
        assertTrue(b.problems(Step.SKILLS).get(0).contains("Falta escolher 1"));
        assertEquals(List.of(Skill.SLEIGHT_OF_HAND, Skill.STEALTH), background("Criminal").skills(), "\"X and Y\"");
    }

    private static CharacterBuilder.BackgroundInfo background(String name) {
        CharacterBuilder b = new CharacterBuilder(compendium);
        b.setBackground(entry(CompendiumEntryType.BACKGROUND, name));
        return b.backgroundInfo();
    }

    @Test
    void equipmentTextIsReadInParts() {
        List<CharacterBuilder.Kit> kits = new ArrayList<>();
        for (DndClass c : classes) {
            CharacterBuilder b = new CharacterBuilder(compendium);
            b.setDndClass(c);
            assertEquals(c.getClassName().equals("Fighter") ? 3 : 2, b.classKits().size(), c.getClassName());
            kits.addAll(b.classKits());
        }
        for (CharacterBuilder.Kit kit : kits) {
            List<CharacterBuilder.KitPart> parts = CharacterBuilder.parts(kit);
            assertEquals(1, parts.stream().filter(p -> p.gold() > 0).count(), kit.text());
            assertTrue(parts.stream().noneMatch(p -> p.item() != null && p.item().contains("GP")), kit.text());
        }
        var parts = CharacterBuilder.parts(new CharacterBuilder.Kit("A", "2 Daggers, Book (one, two), Robe, and 5 GP"));
        assertEquals(List.of("Daggers", "Book (one, two)", "Robe"), parts.stream().filter(p -> p.gold() == 0).map(p -> p.item()).toList());
        assertEquals(2, parts.get(0).quantity());
    }

    /** O conteudo completo dos livros so existe no computador de quem monta o programa; no GitHub este teste pula. */
    @Test
    void worksWithTheWholeContentToo(@TempDir Path dir) throws Exception {
        String json = resource("/seed/compendio.json");
        org.junit.jupiter.api.Assumptions.assumeTrue(json != null && resource("/seed/classes/index.json") != null, "sem o conteudo local");
        Compendium all = new Compendium(new Gson().fromJson(json, new TypeToken<List<CompendiumEntry>>() { }.getType()));
        ClassImportService service = new ClassImportService(new LibraryStorage(dir));
        service.importOfficial(name -> resource("/seed/classes/" + name));
        List<CompendiumEntry> backgrounds = all.byType(CompendiumEntryType.BACKGROUND);
        List<CompendiumEntry> species = all.byType(CompendiumEntryType.SPECIES);
        assertTrue(backgrounds.size() >= 16 && species.size() >= 10 && service.getClasses().size() > 20);
        int n = 0;
        for (DndClass c : service.getClasses()) {
            for (int level : new int[]{1, 3, 20}) {
                CharacterBuilder b = new CharacterBuilder(all);
                b.setName("Teste");
                b.setLevel(level);
                b.setDndClass(c);
                if (!b.subclassOptions().isEmpty()) b.setSubclass(b.subclassOptions().get(n % b.subclassOptions().size()));
                b.setBackground(backgrounds.get(n % backgrounds.size()));
                b.setSpecies(species.get(n % species.size()));
                n++;
                String where = c + " " + level + " " + b.getBackground().getName();
                assertEquals(3, b.backgroundInfo().abilities().size(), where);
                assertEquals(2, b.backgroundInfo().skills().size(), where);
                assertEquals(2, b.backgroundKits().size(), where);
                b.setBonus(b.bonusOptions().get(0), 2);
                b.setBonus(b.bonusOptions().get(1), 1);
                for (Skill s : b.skillOptions()) if (b.getClassSkills().size() < b.skillCount()) b.setSkill(s, true);
                if (!b.classKits().isEmpty()) b.setClassKit(b.classKits().get(0));
                b.setBackgroundKit(b.backgroundKits().get(0));
                if (b.spellLimits() != null) {
                    for (CompendiumEntry s : b.spellOptions(false)) b.setSpell(s, true);
                    assertEquals(b.spellLimits().prepared(), b.chosen(false), where + ": a lista da classe tem magias que bastam");
                    assertEquals(b.spellLimits().cantrips(), b.chosen(true), where);
                }
                assertEquals(List.of(), b.problems(Step.REVIEW), where);
                CharacterSheet s = b.build();
                assertTrue(s.getHpMax() > 0 && s.totalArmorClass() >= 10, where);
                assertEquals("XPHB".equals(c.getSourceCode()), !b.classKits().isEmpty(), where + ": regra de 2024 so pra classe de 2024");
            }
        }
    }

    @Test
    void nothingIsBuiltWhileSomethingIsMissing() {
        CharacterBuilder b = new CharacterBuilder(compendium);
        assertThrows(IllegalStateException.class, b::build);
        assertFalse(b.problems(Step.BASICS).isEmpty());
        assertFalse(b.problems(Step.ORIGIN).isEmpty());
        b.setName("x".repeat(61));
        assertTrue(b.problems(Step.BASICS).stream().anyMatch(p -> p.contains("60")));

        CharacterBuilder level3 = ready("Wizard", 3, "Sage", "Orc");
        level3.setSubclass(null);
        assertTrue(level3.problems(Step.BASICS).contains("Escolha a subclasse."));
        level3.setLevel(2);
        assertEquals(List.of(), level3.problems(Step.BASICS), "ainda nao tem subclasse");
    }

    @Test
    void classFromAnotherBookAsksThePersonToCheck() {
        DndClass other = new DndClass("Wizard", "PHB", 1, 6, 2);
        other.setSpellcastingAbility("int");
        CharacterBuilder b = ready("Wizard", 1, "Sage", "Orc");
        b.setDndClass(other);
        assertNull(b.spellLimits());
        assertTrue(b.classKits().isEmpty());
        assertTrue(b.casts());
        assertTrue(b.setSpell(entry(CompendiumEntryType.SPELL, "Wish"), true), "sem limite conhecido");
        assertEquals(List.of(), b.problems(Step.REVIEW));
        CharacterSheet s = b.build();
        assertFalse(s.getSpellSlots().hasAnySlots(), "nao inventa espacos");
        assertTrue(b.pending().stream().anyMatch(p -> p.contains("espaços de magia")));
        assertTrue(b.pending().stream().anyMatch(p -> p.contains("equipamento inicial")));
    }
}
