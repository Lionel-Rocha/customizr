package com.vttcaseiro.library;

import com.vttcaseiro.character.CharacterSheet;
import com.vttcaseiro.character.CharacterTrait;
import com.vttcaseiro.service.CharacterService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/** Versoes antigas das fichas: guardar, voltar, recuperar a apagada e nunca atrapalhar o salvamento. */
class SheetHistoryTest {

    private static final long DAY = 24 * 60 * 60_000L;

    @Test
    void savingOftenKeepsOnlyOneVersionEveryFewMinutes(@TempDir Path dir) throws Exception {
        LibraryStorage storage = new LibraryStorage(dir);
        AtomicLong now = new AtomicLong(1_800_000_000_000L);
        SheetHistory history = new SheetHistory(dir, storage.getCharactersDir(), now::get);
        CharacterSheet sheet = new CharacterSheet("Lyra");
        for (int hp = 1; hp <= 10; hp++) {
            sheet.setHpCurrent(hp);
            history.beforeSave(sheet, "Lyra");
            storage.saveCharacter(sheet, "Lyra");
            now.addAndGet(1000);
        }
        assertEquals(1, history.versions(sheet.getId()).size(), "dez salvamentos seguidos: so a primeira versao");
        assertEquals(1, history.load(history.versions(sheet.getId()).get(0)).getHpCurrent());

        now.addAndGet(SheetHistory.GAP_MS);
        sheet.setHpCurrent(99);
        history.beforeSave(sheet, "Lyra");
        assertEquals(2, history.versions(sheet.getId()).size());
        assertEquals(10, history.load(history.versions(sheet.getId()).get(0)).getHpCurrent(), "a mais nova vem primeiro");
    }

    @Test
    void losingALotAtOnceIsAlwaysKept(@TempDir Path dir) throws Exception {
        LibraryStorage storage = new LibraryStorage(dir);
        SheetHistory history = new SheetHistory(dir, storage.getCharactersDir(), () -> 1_800_000_000_000L);
        CharacterSheet sheet = new CharacterSheet("Lyra");
        storage.saveCharacter(sheet, "Lyra");
        for (int i = 0; i < 40; i++) sheet.addTrait(new CharacterTrait("Trait " + i, "Texto longo da caracteristica ".repeat(6), "class"));
        history.beforeSave(sheet, "Lyra");
        storage.saveCharacter(sheet, "Lyra");
        sheet.getTraits().clear(); // logo depois, alguem apaga tudo
        history.beforeSave(sheet, "Lyra");

        assertEquals(40, history.load(history.versions(sheet.getId()).get(0)).getTraits().size());
    }

    @Test
    void oldVersionsAreThinnedOut(@TempDir Path dir) throws Exception {
        LibraryStorage storage = new LibraryStorage(dir);
        AtomicLong now = new AtomicLong(1_800_000_000_000L);
        SheetHistory history = new SheetHistory(dir, storage.getCharactersDir(), now::get);
        CharacterSheet sheet = new CharacterSheet("Lyra");
        for (int day = 0; day < 60; day++) {
            for (int i = 0; i < 4; i++) {
                sheet.setExperiencePoints(day * 10 + i);
                storage.saveCharacter(sheet, "Lyra");
                history.keepNow(sheet.getId(), "Lyra");
                now.addAndGet(SheetHistory.GAP_MS);
            }
            now.addAndGet(DAY - 4 * SheetHistory.GAP_MS);
        }
        List<SheetHistory.Version> left = history.versions(sheet.getId());
        assertTrue(left.size() >= SheetHistory.KEEP && left.size() <= SheetHistory.KEEP + SheetHistory.KEEP_DAYS, left.size() + "");
        assertEquals(593, history.load(left.get(0)).getExperiencePoints());
    }

    @Test
    void restoreKeepsTheNameOwnerAndVisibilityAndCanBeUndone(@TempDir Path dir) throws Exception {
        CharacterService service = new CharacterService(new LibraryStorage(dir));
        CharacterSheet sheet = service.create("Lyra");
        sheet.setLevel(5);
        sheet.addTrait(new CharacterTrait("Rage", "Fúria", "class"));
        service.save(sheet); // guarda a vazia

        CharacterService later = new CharacterService(new LibraryStorage(dir));
        CharacterSheet opened = later.open("Lyra");
        opened.setLevel(1);
        opened.getTraits().clear();
        opened.setName("Lyra Nova");
        opened.setOwnerPlayerId("ana");
        opened.setHiddenFromPlayers(true);
        later.save(opened); // abriu o programa de novo: guarda a de nivel 5
        SheetHistory.Version level5 = later.versions(opened).get(0);
        assertEquals(5, later.loadVersion(level5).getLevel());
        List<String> changes = SheetHistory.changes(opened, later.loadVersion(level5));
        assertTrue(changes.contains("Nível: 1 → 5"), changes.toString());
        assertTrue(changes.contains("Características que voltam: Rage"), changes.toString());

        CharacterSheet restored = later.restore(opened, level5);
        assertEquals(5, restored.getLevel());
        assertEquals("Lyra Nova", restored.getName());
        assertEquals("ana", restored.getOwnerPlayerId());
        assertTrue(restored.isHiddenFromPlayers());
        assertSame(restored, later.findOpen(restored.getId()).orElseThrow(), "a mesa passa a usar a restaurada");
        assertEquals(1, later.list().size());

        CharacterSheet undone = later.restore(restored, later.versions(restored).stream()
                .filter(v -> levelOf(later, v) == 1 && v != later.versions(restored).get(later.versions(restored).size() - 1))
                .findFirst().orElseThrow());
        assertEquals(1, undone.getLevel(), "da pra desfazer");
        assertTrue(later.versions(undone).stream().anyMatch(v -> levelOf(later, v) == 5), "a de nivel 5 continua guardada");
    }

    private static int levelOf(CharacterService service, SheetHistory.Version version) {
        try {
            return service.loadVersion(version).getLevel();
        } catch (IOException ex) {
            return -1;
        }
    }

    @Test
    void deletedSheetComesBackWithTheSameIdEvenIfTheNameIsTaken(@TempDir Path dir) throws Exception {
        CharacterService service = new CharacterService(new LibraryStorage(dir));
        CharacterSheet lyra = service.create("Lyra");
        lyra.setHpCurrent(7);
        service.save(lyra);
        service.delete("Lyra");
        CharacterSheet other = service.create("Lyra");

        SheetHistory.Deleted deleted = service.deleted().get(0);
        assertEquals("Lyra", deleted.name());
        assertEquals(7, deleted.sheet().getHpCurrent(), "como estava quando foi apagada");
        CharacterSheet back = service.recover(deleted);

        assertEquals(lyra.getId(), back.getId(), "os tokens dela continuam ligados");
        assertEquals(Set.of("Lyra", "Lyra 2"), Set.copyOf(service.list()));
        assertEquals(other.getId(), service.open("Lyra").getId(), "a nova nao foi trocada");
        assertTrue(service.deleted().isEmpty());
        assertThrows(IOException.class, () -> service.recover(deleted), "duas vezes nao");
    }

    @Test
    void hiddenSheetLeavesNoOldVersions(@TempDir Path dir) throws Exception {
        CharacterService player = new CharacterService(new LibraryStorage(dir));
        CharacterSheet npc = new CharacterSheet("Segredo");
        player.storeFromNetwork(npc);
        npc.setBackstory("o vilão");
        player.storeFromNetwork(npc);
        assertEquals(1, player.versions(npc).size());

        player.removeById(npc.getId()); // o mestre escondeu

        assertTrue(player.versions(npc).isEmpty());
        assertTrue(player.deleted().isEmpty());
        assertFalse(Files.exists(dir.resolve(SheetHistory.DIR).resolve(npc.getId())));
    }

    @Test
    void brokenVersionOrBlockedFolderNeverStopsTheSheet(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve(SheetHistory.DIR), "no lugar da pasta");
        CharacterService service = new CharacterService(new LibraryStorage(dir));
        CharacterSheet sheet = service.create("Lyra");
        sheet.setHpCurrent(3);
        service.save(sheet);
        assertEquals(3, new CharacterService(new LibraryStorage(dir)).open("Lyra").getHpCurrent());

        Files.delete(dir.resolve(SheetHistory.DIR));
        Path folder = Files.createDirectories(dir.resolve(SheetHistory.DIR).resolve(sheet.getId()));
        Files.writeString(folder.resolve("1800000000000.json"), "{ quebrado");
        assertThrows(IOException.class, () -> service.loadVersion(service.versions(sheet).get(0)));
        sheet.setHpCurrent(4);
        service.save(sheet);
        assertEquals(4, new CharacterService(new LibraryStorage(dir)).open("Lyra").getHpCurrent());
    }

    @Test
    void strangeIdsFromTheNetworkCannotLeaveTheFolder(@TempDir Path dir) throws Exception {
        SheetHistory history = new SheetHistory(dir, dir.resolve("fichas"), System::currentTimeMillis);
        Path outside = Files.writeString(Files.createDirectories(dir.resolve("fichas")).resolve("1800000000000.json"), "{}");
        history.forget("../fichas");
        assertTrue(history.versions("../fichas").isEmpty());
        assertTrue(Files.exists(outside));
        assertFalse(AutoBackup.included(SheetHistory.DIR + "/x/1.json"), "fora do backup automatico");
    }
}
