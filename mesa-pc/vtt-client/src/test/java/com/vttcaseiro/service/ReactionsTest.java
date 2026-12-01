package com.vttcaseiro.service;

import com.vttcaseiro.library.LibraryStorage;
import com.vttcaseiro.model.Encounter;
import com.vttcaseiro.model.GmRequest;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Reacao no combate: usada, devolvida no turno certo, e so por quem controla o token. */
class ReactionsTest {

    private final SceneModel scene = new SceneModel();
    private final TableAndEncounterTest.FakePort port = new TableAndEncounterTest.FakePort();
    private TokenModel lyra;
    private TokenModel goblin1;
    private TokenModel goblin2;
    private TableService table;

    @BeforeEach
    void setUp(@TempDir Path dir) throws Exception {
        lyra = token("Lyra", 20, null);
        lyra.setOwnerId("ana");
        goblin1 = token("Goblin 1", 10, "goblin");
        goblin2 = token("Goblin 2", 10, "goblin");
        table = new TableService(new SceneService(scene), new CharacterService(new LibraryStorage(dir)), port);
        port.gm = true;
    }

    private TokenModel token(String name, int initiative, String mob) {
        TokenModel t = new TokenModel(name, null);
        t.setInitiative(initiative);
        t.setMobSheetId(mob);
        scene.addToken(t);
        return t;
    }

    private boolean used(TokenModel t) {
        return scene.getEncounter().isReactionUsed(t.getId());
    }

    @Test
    void comesBackOnlyAtTheStartOfItsOwnTurn() {
        table.startEncounter(); // vez da Lyra
        table.setReactionUsed(lyra, true);
        table.setReactionUsed(goblin1, true);
        assertTrue(used(lyra));
        assertTrue(port.announced.contains("Lyra usou a reação."));

        table.nextTurn(); // Goblin 1
        assertFalse(used(goblin1));
        assertTrue(used(lyra), "ainda nao e a vez dela");
        table.nextTurn(); // Goblin 2
        table.nextTurn(); // Lyra de novo
        assertFalse(used(lyra));
    }

    @Test
    void groupedMonstersHaveOneReactionEachAndGetThemBackTogether() {
        table.startEncounter();
        scene.getEncounter().setGroupMonsters(true);
        table.setReactionUsed(goblin2, true);
        assertFalse(used(goblin1), "cada monstro tem a sua");

        table.nextTurn(); // turno do grupo
        assertFalse(used(goblin2), "a vez e do grupo inteiro");
    }

    @Test
    void newCombatOrTheEndClearsThem() {
        table.startEncounter();
        table.setReactionUsed(lyra, true);
        table.endEncounter();
        assertFalse(used(lyra));
        table.setReactionUsed(lyra, true);
        assertFalse(used(lyra), "fora do combate nao conta");
        assertFalse(port.errors.isEmpty());
        table.startEncounter();
        table.setReactionUsed(lyra, true);
        table.startEncounter();
        assertFalse(used(lyra));
    }

    @Test
    void playerAsksTheMasterAndOnlyForTheirOwnToken() {
        table.startEncounter();
        port.connected = true;
        port.gm = false;
        port.me = "ana";

        table.setReactionUsed(goblin1, true);
        assertTrue(port.gmRequests.isEmpty());
        assertFalse(port.errors.isEmpty());
        table.setReactionUsed(lyra, true);
        assertEquals(1, port.gmRequests.size());
        assertFalse(used(lyra), "quem muda o combate e o mestre");
        GmRequest request = port.gmRequests.get(0);

        port.gm = true; // agora no programa do mestre
        int sent = port.encountersSent;
        table.handleGmRequest(request, "Ana");
        assertTrue(used(lyra));
        table.handleGmRequest(request, "Ana");
        assertEquals(sent + 1, port.encountersSent, "pedido repetido nao avisa de novo");
        assertEquals(1, port.announced.stream().filter("Lyra usou a reação."::equals).count());
    }

    @Test
    void hiddenTokenIsNotAnnouncedToThePlayers() {
        table.startEncounter();
        goblin1.setHiddenFromPlayers(true);
        table.setReactionUsed(goblin1, true);
        assertTrue(used(goblin1));
        assertTrue(port.announced.stream().noneMatch(s -> s.contains("Goblin 1 usou")));
        assertTrue(port.announcedGm.contains("Goblin 1 usou a reação."));
    }

    @Test
    void combatSavedByAnOlderVersionStillWorks() {
        Encounter old = new com.google.gson.Gson().fromJson("{\"active\":true,\"round\":2,\"reactionsUsed\":null}", Encounter.class);
        assertFalse(old.isReactionUsed("x"));
        assertTrue(old.setReactionUsed("x", true));
        assertTrue(old.isReactionUsed("x"));
    }
}
