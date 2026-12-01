package com.vttcaseiro.service;

import com.vttcaseiro.library.BrokenFiles;
import com.vttcaseiro.library.JsonListStore;
import com.vttcaseiro.library.LibraryStorage;
import com.vttcaseiro.mob.MobSheet;
import com.vttcaseiro.model.Campaign;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Revisao de 30/11: nada que ja esta gravado some porque outra coisa tem o mesmo nome (ou porque o arquivo estragou). */
class NoOverwriteTest {

    private static MobSheet mob(String name, int ac) {
        MobSheet m = new MobSheet(name);
        m.setArmorClass(ac);
        return m;
    }

    @Test
    void monstersWithTheSameFileNameLiveTogether(@TempDir Path dir) throws Exception {
        LibraryStorage lib = new LibraryStorage(dir);
        MobService mobs = new MobService(lib);
        MobSheet a = mob("Goblin", 15), b = mob("Goblin", 9), c = mob("Pá", 1), d = mob("Pé", 2);
        for (MobSheet m : List.of(a, b, c, d)) mobs.save(m);
        assertEquals(List.of("Goblin", "Goblin 2", "P_", "P_ 2"), mobs.list());
        for (MobSheet m : List.of(a, b, c, d)) {
            MobSheet read = new MobService(lib).findById(m.getId()).orElseThrow();
            assertEquals(m.getArmorClass(), read.getArmorClass());
            assertEquals(m.getName(), read.getName());
        }

        // gravar de novo (ate num programa recem-aberto, como o que chega da rede) usa o arquivo de cada um
        b.setArmorClass(10);
        new MobService(lib).save(b);
        assertEquals(List.of("Goblin", "Goblin 2", "P_", "P_ 2"), mobs.list());
        assertEquals(15, new MobService(lib).findById(a.getId()).orElseThrow().getArmorClass());
        assertEquals(10, new MobService(lib).findById(b.getId()).orElseThrow().getArmorClass());

        // trocar o nome pra um que ja existe nao apaga nenhum dos dois
        b.setName("Pá");
        mobs.save(b);
        assertEquals(List.of("Goblin", "P_", "P_ 2", "P_ 3"), mobs.list());
        assertThrows(IllegalArgumentException.class, () -> mobs.rename("Goblin", "pé"));
        assertEquals("Pá", mobs.removeById(b.getId()));
        assertEquals(List.of("Goblin", "P_", "P_ 2"), mobs.list());
        mobs.delete("P_");
        assertTrue(mobs.findById(c.getId()).isEmpty());
        assertTrue(mobs.findById(d.getId()).isPresent());
    }

    @Test
    void anUnreadableMonsterFileIsNotReplaced(@TempDir Path dir) throws Exception {
        LibraryStorage lib = new LibraryStorage(dir);
        Files.writeString(lib.getMobsDir().resolve("Dragon.json"), "{cortado");
        MobService mobs = new MobService(lib);
        mobs.save(mob("Dragon", 18));
        assertEquals("{cortado", Files.readString(lib.getMobsDir().resolve("Dragon.json")));
        assertEquals(List.of("Dragon", "Dragon 2"), mobs.list());
    }

    @Test
    void changingOnlyTheCaseOfANameKeepsTheFile(@TempDir Path dir) throws Exception {
        LibraryStorage lib = new LibraryStorage(dir);
        MobService mobs = new MobService(lib);
        MobSheet m = mob("goblin", 15);
        mobs.save(m);
        mobs.rename("goblin", "Goblin");
        assertEquals(1, mobs.list().size());
        assertEquals("Goblin", new MobService(lib).findById(m.getId()).orElseThrow().getName());

        MesaService mesa = new MesaService(lib);
        SceneModel s = new SceneModel();
        s.addToken(new TokenModel("Lyra", null));
        mesa.createMap(s, "taverna");
        String now = mesa.renameMap("taverna", "Taverna");
        assertEquals(List.of(now), mesa.listMaps());
        assertEquals(1, mesa.loadMap(now).getTokens().size());
        assertEquals("Taverna", mesa.loadMap(now).getName());
    }

    @Test
    void aNewSceneNeverReplacesAnother(@TempDir Path dir) throws Exception {
        MesaService mesa = new MesaService(new LibraryStorage(dir));
        SceneModel s = new SceneModel();
        s.addToken(new TokenModel("Lyra", null));
        assertEquals("Pra_a", mesa.createMap(s, "Praça"));
        for (String same : List.of("Praça", "praça", "Pra_a", " Praça ")) {
            assertThrows(IOException.class, () -> mesa.createMap(new SceneModel(), same), same);
        }
        assertThrows(IllegalArgumentException.class, () -> mesa.duplicateMap("Pra_a", "PRAÇA"));
        assertEquals(1, mesa.loadMap("Pra_a").getTokens().size());
        assertEquals("Cena sem nome", mesa.freeMapName("Cena sem nome"));
        mesa.createMap(new SceneModel(), "Cena sem nome");
        assertEquals("Cena sem nome 2", mesa.freeMapName("Cena sem nome"));
    }

    private static List<Path> copies(Path dir) throws IOException {
        try (var files = Files.list(dir)) {
            return files.filter(p -> p.getFileName().toString().contains(".danificado-")).sorted().toList();
        }
    }

    @Test
    void aBrokenFileIsCopiedBeforeBeingReplaced(@TempDir Path dir) throws Exception {
        new Campaign().save(dir);
        Path file;
        try (var files = Files.list(dir)) {
            file = files.findFirst().orElseThrow();
        }
        Files.writeString(file, "{\"parte que ainda da pra recuperar");
        BrokenFiles.takeNotices();
        Campaign empty = Campaign.load(dir);
        Campaign.load(dir);
        assertEquals(List.of(file.getFileName().toString()), BrokenFiles.takeNotices(), "avisa uma vez");
        assertEquals(List.of(), copies(dir), "so ler nao mexe em nada");
        empty.save(dir);
        empty.save(dir);
        assertEquals(1, copies(dir).size(), "uma copia so");
        assertTrue(Files.readString(copies(dir).get(0)).contains("recuperar"));

        Path list = dir.resolve("lista.json");
        Files.writeString(list, "[quebrada");
        JsonListStore<String> store = new JsonListStore<>(dir, "lista.json",
                new com.google.gson.reflect.TypeToken<List<String>>() { }.getType());
        assertEquals(List.of(), store.load());
        store.save(List.of("nova"));
        assertEquals(List.of("nova"), store.load());
        assertTrue(copies(dir).stream().anyMatch(p -> p.getFileName().toString().startsWith("lista.json")));
    }

    @Test
    void theTableStillOpensWithABrokenPartyOrCompendium(@TempDir Path dir) throws Exception {
        LibraryStorage lib = new LibraryStorage(dir);
        Files.writeString(dir.resolve("party.json"), "{quebrado");
        Files.writeString(dir.resolve("compendio.json"), "[quebrado");
        PartyService party = new PartyService(lib);
        new CompendiumService(lib);
        party.save();
        assertEquals(1, copies(dir).size());
        assertEquals("{quebrado", Files.readString(copies(dir).get(0)));
    }
}
