package com.vttcaseiro.service;

import com.vttcaseiro.compendium.CompendiumEntry;
import com.vttcaseiro.compendium.CompendiumEntryType;
import com.vttcaseiro.compendium.CompendiumFilter;
import com.vttcaseiro.inventory.Currency;
import com.vttcaseiro.inventory.Money;
import com.vttcaseiro.library.HpHistory;
import com.vttcaseiro.library.LibraryStorage;
import com.vttcaseiro.library.SceneMusic;
import com.vttcaseiro.library.SceneNotes;
import com.vttcaseiro.model.Encounter;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Voltar a vez, historico de PV, notas e som da cena, troca de moedas e filtros do compendio. */
class Round7Test {
    @TempDir
    Path dir;

    private static TokenModel token(SceneModel scene, String name, int init) {
        TokenModel t = new TokenModel(name, null);
        t.setInitiative(init);
        scene.addToken(t);
        return t;
    }

    @Test
    void previousTurnGoesBackAndGivesTheRoundBack() {
        SceneModel scene = new SceneModel();
        TokenModel a = token(scene, "A", 20);
        TokenModel b = token(scene, "B", 10);
        EncounterService.start(scene);
        assertNull(EncounterService.previous(scene), "rodada 1, primeiro da ordem: nao tem pra onde voltar");
        EncounterService.next(scene);
        assertEquals(b.getId(), scene.getEncounter().getCurrentTokenId());
        assertEquals(a.getId(), EncounterService.previous(scene).getId());
        EncounterService.next(scene);
        Encounter.TimedEffect fx = EncounterService.addTimedEffect(scene, a, "Bless", 3);
        EncounterService.next(scene); // rodada 2, Bless vai a 2
        assertEquals(2, scene.getEncounter().getRound());
        assertEquals(2, fx.getRemainingRounds());
        assertEquals(b.getId(), EncounterService.previous(scene).getId());
        assertEquals(1, scene.getEncounter().getRound());
        assertEquals(3, fx.getRemainingRounds());
    }

    @Test
    void goingBackAndForthDoesNotRollTheDeathSaveTwice() throws Exception {
        SceneModel scene = new SceneModel();
        TableAndEncounterTest.FakePort port = new TableAndEncounterTest.FakePort();
        CharacterService chars = new CharacterService(new LibraryStorage(dir));
        TableService table = new TableService(new SceneService(scene), chars, port);
        com.vttcaseiro.character.CharacterSheet kael = chars.create("Kael");
        kael.setHpMax(10);
        kael.setHpCurrent(0);
        token(scene, "Orc", 20);
        TokenModel k = token(scene, "Kael", 5);
        k.setCharacterSheetId(kael.getId());
        table.startEncounter();
        table.nextTurn();
        table.previousTurn();
        table.nextTurn();
        long saves = port.announced.stream().filter(a -> a.startsWith("Teste contra a morte na vez")).count();
        assertEquals(1, saves, port.announced.toString());
        assertEquals(1, kael.getDeathSaveSuccesses() + kael.getDeathSaveFailures() + (kael.getHpCurrent() > 0 ? 1 : 0));
    }

    @Test
    void hpChangesReachTheListenerAndTheHistory() throws Exception {
        SceneModel scene = new SceneModel();
        TableAndEncounterTest.FakePort port = new TableAndEncounterTest.FakePort();
        TableService table = new TableService(new SceneService(scene), new CharacterService(new LibraryStorage(dir)), port);
        TokenModel orc = new TokenModel("Orc", null);
        orc.setMaxHp(15);
        orc.setCurrentHp(15);
        scene.addToken(orc);
        HpHistory history = new HpHistory(dir);
        List<Integer> changes = new ArrayList<>();
        table.setHpListener((t, change, after, max, round) -> {
            changes.add(change);
            history.add(t.getId(), change, after, max, round);
        });
        table.damage(orc, 6);
        table.heal(orc, 2);
        assertEquals(List.of(-6, 2), changes);
        List<HpHistory.Entry> back = new HpHistory(dir).of(orc.getId());
        assertEquals(2, back.size());
        assertEquals(Integer.valueOf(9), back.get(0).after());
        assertEquals(Integer.valueOf(11), back.get(1).after());
        history.clear(orc.getId());
        assertTrue(new HpHistory(dir).of(orc.getId()).isEmpty());
    }

    @Test
    void sceneNotesAndMusicFollowTheSceneName() {
        SceneNotes notes = new SceneNotes(dir);
        notes.set("Taverna", "O taverneiro e um espiao.");
        notes.rename("Taverna", "Taverna do Javali");
        assertEquals("O taverneiro e um espiao.", new SceneNotes(dir).get("Taverna do Javali"));
        assertEquals("", new SceneNotes(dir).get("Taverna"));
        SceneMusic music = new SceneMusic(dir);
        music.set("Caverna", new SceneMusic.Pick("tambores", "goteiras"));
        music.rename("Caverna", "Covil");
        SceneMusic.Pick pick = new SceneMusic(dir).get("Covil");
        assertEquals("tambores", pick.music());
        assertEquals("goteiras", pick.ambient());
        assertTrue(new SceneMusic(dir).get("Caverna").isEmpty());
    }

    @Test
    void coinsExchangeOnlyInWholeCoins() {
        Money m = new Money();
        m.add(Currency.COPPER, 250);
        assertEquals(2, m.exchange(Currency.COPPER, 250, Currency.GOLD));
        assertEquals(50, m.get(Currency.COPPER));
        assertEquals(2, m.get(Currency.GOLD));
        assertEquals(0, m.exchange(Currency.COPPER, 50, Currency.GOLD), "nao fecha uma PO");
        assertEquals(0, m.exchange(Currency.GOLD, 5, Currency.GOLD));
        assertEquals(0, m.exchange(Currency.GOLD, 99, Currency.SILVER), "nao tem 99 PO");
        assertEquals(20, m.exchange(Currency.GOLD, 2, Currency.SILVER));
        assertEquals(0, m.get(Currency.GOLD));
        m.add(Currency.ELECTRUM, 3);
        assertEquals(4, m.consolidateToGold()); // 20 PP + 3 PE + 50 PC = 400 PC
        assertEquals(4, m.get(Currency.GOLD));
        assertEquals(0, m.get(Currency.SILVER) + m.get(Currency.COPPER) + m.get(Currency.ELECTRUM));
    }

    @Test
    void compendiumFiltersBySpellLevelSchoolAndClass() {
        CompendiumEntry fireball = spell("Fireball", 3, "Evocation");
        CompendiumEntry shield = spell("Shield", 1, "Abjuration");
        CompendiumEntry sword = new CompendiumEntry(CompendiumEntryType.ITEM, "Longsword");
        List<CompendiumEntry> all = List.of(fireball, shield, sword);
        assertEquals(all, CompendiumFilter.NONE.apply(all, (c, s) -> false));
        assertEquals(List.of(sword), new CompendiumFilter(CompendiumEntryType.ITEM, null, null, null).apply(all, (c, s) -> false));
        assertEquals(List.of(fireball), new CompendiumFilter(null, 3, null, null).apply(all, (c, s) -> false));
        assertEquals(List.of(shield), new CompendiumFilter(null, null, "abjuration", null).apply(all, (c, s) -> false));
        assertEquals(List.of(fireball, shield),
                new CompendiumFilter(null, null, null, "Wizard").apply(all, CharacterBuilder::classHasSpell));
        assertEquals(List.of(), new CompendiumFilter(null, null, null, "Cleric").apply(List.of(fireball), CharacterBuilder::classHasSpell));
        assertTrue(CharacterBuilder.spellcastingClasses().contains("Wizard"));
        assertFalse(CharacterBuilder.spellcastingClasses().contains("Fighter"));
    }

    private static CompendiumEntry spell(String name, int level, String school) {
        CompendiumEntry e = new CompendiumEntry(CompendiumEntryType.SPELL, name);
        e.setSpellLevel(level);
        e.setSpellSchool(school);
        return e;
    }
}
