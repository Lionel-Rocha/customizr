package com.vttcaseiro.service;

import com.vttcaseiro.character.CharacterSheet;
import com.vttcaseiro.character.CharacterTrait;
import com.vttcaseiro.library.LibraryStorage;
import com.vttcaseiro.library.SoundBoard;
import com.vttcaseiro.mob.MobRecharge;
import com.vttcaseiro.mob.MobSheet;
import com.vttcaseiro.model.Condition;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Regras das condicoes, testes contra a morte na vez, Recharge, PV rolado, queda e mesa de efeitos. */
class Round6Test {
    @TempDir
    Path dir;

    private TableService table(SceneModel scene, TableAndEncounterTest.FakePort port, CharacterService chars) {
        return new TableService(new SceneService(scene), chars, port);
    }

    @Test
    void everyConditionExplainsItself() {
        for (Condition c : Condition.values()) {
            assertFalse(c.rules().isBlank(), c.name());
            assertTrue(c.tooltip().startsWith(c.englishName() + " (" + c.label() + ")"), c.name());
        }
        assertEquals("Poisoned", Condition.POISONED.englishName());
        assertTrue(Condition.POISONED.rules().contains("Desvantagem"));
    }

    @Test
    void stableCharacterStopsRollingUntilHurtOrHealed() {
        CharacterSheet s = new CharacterSheet();
        s.setHpMax(10);
        s.setHpCurrent(0);
        assertTrue(s.needsDeathSave());
        s.applyDeathSave(12);
        s.applyDeathSave(15);
        assertEquals(CharacterSheet.DeathSaveOutcome.STABLE, s.applyDeathSave(10));
        assertTrue(s.isStable());
        assertFalse(s.needsDeathSave());
        s.takeDamage(2);
        assertFalse(s.isStable(), "dano tira a estabilidade");
        assertTrue(s.needsDeathSave());
        s.heal(3);
        assertFalse(s.needsDeathSave());
    }

    @Test
    void downedCharacterRollsDeathSaveWhenTheTurnComes() throws Exception {
        SceneModel scene = new SceneModel();
        TableAndEncounterTest.FakePort port = new TableAndEncounterTest.FakePort();
        CharacterService chars = new CharacterService(new LibraryStorage(dir));
        TableService table = table(scene, port, chars);
        CharacterSheet kael = chars.create("Kael");
        kael.setHpMax(10);
        kael.setHpCurrent(0);
        TokenModel t = new TokenModel("Kael", null);
        t.setCharacterSheetId(kael.getId());
        scene.addToken(t);
        table.deathSaveAtTurnStart(t);
        assertTrue(port.announced.stream().anyMatch(a -> a.startsWith("Teste contra a morte na vez")), port.announced.toString());
        assertTrue(kael.getDeathSaveSuccesses() + kael.getDeathSaveFailures() > 0 || kael.getHpCurrent() > 0);
        port.announced.clear();
        kael.setHpCurrent(5);
        table.deathSaveAtTurnStart(t);
        assertTrue(port.announced.isEmpty(), "de pe nao rola");
    }

    @Test
    void rechargeIsReadFromTheActionName() {
        assertEquals(5, MobRecharge.threshold("Fire Breath {@recharge 5}"));
        assertEquals(6, MobRecharge.threshold("Web {@recharge}"));
        assertEquals(5, MobRecharge.threshold("Fire Breath (Recharge 5–6)"));
        assertEquals(4, MobRecharge.threshold("Sopro (Recarrega com 4-6)"));
        assertEquals(0, MobRecharge.threshold("Bite"));
        assertEquals("Fire Breath", MobRecharge.cleanName("Fire Breath {@recharge 5}"));
        assertEquals("Fire Breath (Recharge 5-6)", new MobRecharge.Ability("Fire Breath", 5).label());
    }

    @Test
    void spentRechargeComesBackOnTheMonsterTurn() throws Exception {
        SceneModel scene = new SceneModel();
        TableAndEncounterTest.FakePort port = new TableAndEncounterTest.FakePort();
        TableService table = table(scene, port, new CharacterService(new LibraryStorage(dir)));
        MobSheet dragon = new MobSheet();
        dragon.getActions().add(new CharacterTrait("Fire Breath {@recharge 5}", "", "attack"));
        dragon.getActions().add(new CharacterTrait("Bite", "", "attack"));
        table.setMobLookup(id -> dragon.getId().equals(id) ? dragon : null);
        TokenModel t = new TokenModel("Dragão", null);
        t.setMobSheetId(dragon.getId());
        scene.addToken(t);
        assertEquals(1, MobRecharge.of(dragon).size());
        boolean back = false;
        for (int i = 0; i < 60 && !back; i++) {
            table.setRechargeUsed(t, "Fire Breath", true);
            assertTrue(scene.getEncounter().isRechargeUsed(t.getId(), "Fire Breath"));
            table.rechargeAtTurnStart(t);
            back = !scene.getEncounter().isRechargeUsed(t.getId(), "Fire Breath");
        }
        assertTrue(back);
        assertTrue(port.announcedGm.stream().anyMatch(a -> a.contains("Fire Breath (Recharge 5-6) voltou")), port.announcedGm.toString());
        assertTrue(port.announced.stream().noneMatch(a -> a.contains("Fire Breath")), "jogadores nao veem");
    }

    @Test
    void rolledHitPointsStayInsideTheFormula() {
        MobSheet goblin = new MobSheet();
        goblin.setHitPointsAverage(9);
        goblin.setHitPointsFormula("2d6+2");
        Set<Integer> seen = new HashSet<>();
        Random r = new Random(7);
        for (int i = 0; i < 200; i++) {
            int hp = TokenLink.rollHitPoints(goblin, r);
            assertTrue(hp >= 4 && hp <= 14, "hp " + hp);
            seen.add(hp);
        }
        assertTrue(seen.size() > 3);
        goblin.setHitPointsFormula("muito");
        assertEquals(9, TokenLink.rollHitPoints(goblin, r));
        goblin.setHitPointsFormula("1d4-5");
        assertEquals(1, TokenLink.rollHitPoints(goblin, r), "nunca menos de 1");
    }

    @Test
    void fallingHurtsAndLeavesProne() throws Exception {
        assertEquals(0, TableService.fallDice(5));
        assertEquals(1, TableService.fallDice(10));
        assertEquals(3, TableService.fallDice(35));
        assertEquals(20, TableService.fallDice(500));
        SceneModel scene = new SceneModel();
        TableAndEncounterTest.FakePort port = new TableAndEncounterTest.FakePort();
        TableService table = table(scene, port, new CharacterService(new LibraryStorage(dir)));
        TokenModel orc = new TokenModel("Orc", null);
        orc.setMaxHp(100);
        orc.setCurrentHp(100);
        scene.addToken(orc);
        table.fall(orc, 60);
        assertTrue(orc.getCurrentHp() <= 94 && orc.getCurrentHp() >= 64, "6d6: " + orc.getCurrentHp());
        assertTrue(orc.getConditions().contains(Condition.PRONE.name()));
        assertTrue(port.announced.stream().anyMatch(a -> a.contains("cai 60 pés")), port.announced.toString());
    }

    @Test
    void soundBoardKeepsNineSlots() throws Exception {
        assertEquals(Arrays.asList(new String[9]), SoundBoard.load(dir));
        List<String> slots = SoundBoard.load(dir);
        slots.set(0, "porta");
        slots.set(8, "trovao");
        SoundBoard.save(dir, slots);
        List<String> back = SoundBoard.load(dir);
        assertEquals(9, back.size());
        assertEquals("porta", back.get(0));
        assertEquals("trovao", back.get(8));
        assertNull(back.get(4));
        assertEquals(0, SoundBoard.slotForKey(KeyCode.DIGIT1));
        assertEquals(8, SoundBoard.slotForKey(KeyCode.NUMPAD9));
        assertEquals(-1, SoundBoard.slotForKey(KeyCode.DIGIT0));
    }
}
