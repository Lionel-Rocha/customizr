package com.vttcaseiro.service;

import com.vttcaseiro.character.CharacterSheet;
import com.vttcaseiro.library.LibraryStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** Nenhuma ficha some nem e gravada por cima de outra. */
class SheetFilesTest {

    private static Set<String> ids(Path dir) throws IOException {
        return new CharacterService(new LibraryStorage(dir)).all().stream().map(CharacterSheet::getId).collect(Collectors.toSet());
    }

    @Test
    void openingAndSavingOnceKeepsASheetWithAccents(@TempDir Path dir) throws Exception {
        CharacterSheet jose = new CharacterService(new LibraryStorage(dir)).create("José (o Bárbaro)");
        for (int i = 0; i < 2; i++) {
            CharacterService later = new CharacterService(new LibraryStorage(dir));
            CharacterSheet opened = later.open(later.list().get(0));
            opened.setHpCurrent(5 + i);
            later.save(opened); // um salvamento so: o arquivo sumia aqui
            assertEquals(Set.of(jose.getId()), ids(dir));
        }
        CharacterService again = new CharacterService(new LibraryStorage(dir));
        CharacterSheet found = again.findById(jose.getId()).orElseThrow();
        assertEquals(6, found.getHpCurrent());
        again.save(found);
        assertEquals(Set.of(jose.getId()), ids(dir));
    }

    @Test
    void aNewSheetNeverReplacesAnotherWithTheSameName(@TempDir Path dir) throws Exception {
        CharacterService s = new CharacterService(new LibraryStorage(dir));
        CharacterSheet first = s.create("Personagem");
        assertThrows(IOException.class, () -> s.create("Personagem"));
        assertThrows(IOException.class, () -> new CharacterService(new LibraryStorage(dir)).create("Personagem"),
                "tambem com o programa aberto de novo");
        assertEquals(Set.of(first.getId()), ids(dir));
        // "Zé" e "Zê" viram o mesmo nome de arquivo
        CharacterSheet ze = s.create("Zé");
        assertThrows(IOException.class, () -> s.create("Zê"));
        assertTrue(ids(dir).contains(ze.getId()));
    }

    @Test
    void sheetsFromTheNetworkWithTheSameNameLiveTogether(@TempDir Path dir) throws Exception {
        CharacterService gm = new CharacterService(new LibraryStorage(dir));
        CharacterSheet mine = gm.create("Personagem");
        CharacterSheet ana = new CharacterSheet("Personagem");
        CharacterSheet beto = new CharacterSheet("Personagem");
        gm.storeFromNetwork(ana);
        gm.storeFromNetwork(beto);
        assertEquals(Set.of(mine.getId(), ana.getId(), beto.getId()), ids(dir));
        ana.setHpCurrent(3);
        gm.save(ana);             // o mestre mexe na ficha dela (dano): continua no mesmo arquivo
        gm.storeFromNetwork(ana); // e a versao nova dela tambem
        assertEquals(3, gm.list().size());
        assertEquals(Set.of(mine.getId(), ana.getId(), beto.getId()), ids(dir));

        CharacterService later = new CharacterService(new LibraryStorage(dir));
        CharacterSheet again = later.findById(ana.getId()).orElseThrow();
        later.save(again);
        assertEquals(3, later.list().size());
        ana.setName("Lyra");
        later.storeFromNetwork(ana); // trocou de nome: o arquivo antigo dela sai, os outros ficam
        assertEquals(Set.of(mine.getId(), ana.getId(), beto.getId()), ids(dir));
        assertTrue(later.list().contains("Lyra"));
        assertEquals(3, later.list().size());
    }

    @Test
    void renamingStillRefusesANameInUse(@TempDir Path dir) throws Exception {
        CharacterService s = new CharacterService(new LibraryStorage(dir));
        s.create("Lyra");
        CharacterSheet elora = s.create("Elora");
        elora.setName("Lyra");
        assertThrows(IOException.class, () -> s.save(elora));
        elora.setName("Éowyn");
        s.save(elora);
        assertEquals(2, s.list().size());
        assertEquals(List.of("Lyra", "Éowyn").stream().sorted().toList(),
                new CharacterService(new LibraryStorage(dir)).all().stream().map(CharacterSheet::getName).sorted().toList());
    }
}
