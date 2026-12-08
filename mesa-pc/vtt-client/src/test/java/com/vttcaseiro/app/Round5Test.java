package com.vttcaseiro.app;

import com.vttcaseiro.library.PrivateMarks;
import com.vttcaseiro.library.SceneFolders;
import com.vttcaseiro.model.GmReminder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Seta pra cima no chat, lembretes do mestre, pastas de fichas/monstros e marcas particulares no mapa. */
class Round5Test {

    @Test
    void chatHistoryGoesBackAndReturnsToTheDraft() {
        InputHistory h = new InputHistory();
        assertNull(h.up("x"), "sem nada mandado");
        h.add("/r 1d20+5");
        h.add("oi");
        h.add("oi"); // repetido seguido entra uma vez
        h.add("  ");
        assertEquals(List.of("/r 1d20+5", "oi"), h.lines());
        assertEquals("oi", h.up("rascunho"));
        assertEquals("/r 1d20+5", h.up("oi"));
        assertNull(h.up("/r 1d20+5"), "chegou na mais velha");
        assertEquals("oi", h.down());
        assertEquals("rascunho", h.down(), "depois da mais nova volta o rascunho");
        assertNull(h.down());
        h.reset();
        assertEquals("oi", h.up(""));
        for (int i = 0; i < InputHistory.MAX + 10; i++) h.add("m" + i);
        assertEquals(InputHistory.MAX, h.lines().size());
        assertEquals("m" + (InputHistory.MAX + 9), h.up(""));
    }

    @Test
    void remindersFireOnTheirRoundOrTime() {
        long now = 1_000_000L;
        GmReminder round3 = GmReminder.atRound("reforços", 3);
        GmReminder in10 = GmReminder.inMinutes("pausa", 10, now);
        List<GmReminder> all = List.of(round3, in10);
        assertTrue(GmReminder.due(all, false, 5, now).isEmpty(), "sem combate, rodada nao conta; tempo ainda nao");
        assertTrue(GmReminder.due(all, true, 2, now).isEmpty());
        assertEquals(List.of(round3), GmReminder.due(all, true, 3, now));
        assertEquals(List.of(round3), GmReminder.due(all, true, 7, now), "passou da rodada (ex.: criou depois): avisa");
        assertEquals(List.of(in10), GmReminder.due(all, false, 0, now + 10 * 60_000L));
        round3.setDone(true);
        assertTrue(GmReminder.due(all, true, 3, now).isEmpty(), "ja avisou");
        assertEquals(1, GmReminder.atRound("x", -4).getRound());
        assertEquals(GmReminder.MAX_TEXT, GmReminder.atRound("a".repeat(500), 1).getText().length());
        assertTrue(GmReminder.due(null, true, 1, now).isEmpty());
    }

    @Test
    void foldersFilterTheListAndFollowRenames(@TempDir Path mesa) throws Exception {
        SceneFolders f = SceneFolders.load(mesa, "pastas-fichas.json");
        String act2 = f.addFolder("", "Ato 2");
        f.moveScene("Goblin", act2);
        f.moveScene("Orc", act2);
        f.save(mesa, "pastas-fichas.json");
        assertFalse(Files.exists(mesa.resolve(SceneFolders.FILE)), "nao mistura com as pastas das cenas");
        SceneFolders back = SceneFolders.load(mesa, "pastas-fichas.json");
        List<String> items = List.of("Goblin", "Orc", "Lobo");
        assertEquals(items, ListFolders.filter(items, back, ListFolders.ALL));
        assertEquals(List.of("Goblin", "Orc"), ListFolders.filter(items, back, "Ato 2"));
        assertEquals(List.of("Lobo"), ListFolders.filter(items, back, ListFolders.NONE));
        back.renameScene("Orc", "Orc chefe");
        back.forget("Goblin");
        assertEquals(List.of("Orc chefe"), ListFolders.filter(List.of("Goblin", "Orc chefe"), back, "Ato 2"));
        back.removeFolder(act2);
        assertEquals(List.of("Goblin", "Orc chefe"), ListFolders.filter(List.of("Goblin", "Orc chefe"), back, ListFolders.NONE));
    }

    @Test
    void privateMarksArePerMapAndSurviveRestart(@TempDir Path home) {
        Path file = home.resolve("sub").resolve("minhas-marcas.json");
        PrivateMarks marks = new PrivateMarks(file);
        PrivateMarks.Mark chest = new PrivateMarks.Mark(10, 20, "  baú que não abrimos ");
        marks.put("mesa:A|Cripta", chest);
        marks.put("mesa:A|Cidade", new PrivateMarks.Mark(1, 1, "x".repeat(PrivateMarks.MAX_TEXT + 5)));
        PrivateMarks again = new PrivateMarks(file);
        List<PrivateMarks.Mark> crypt = again.get("mesa:A|Cripta");
        assertEquals(1, crypt.size());
        assertEquals("baú que não abrimos", crypt.get(0).getText());
        assertEquals(PrivateMarks.MAX_TEXT, again.get("mesa:A|Cidade").get(0).getText().length());
        assertTrue(again.get("online:host:1|Cripta").isEmpty(), "outra mesa, outras marcas");
        PrivateMarks.Mark moved = crypt.get(0);
        moved.setPosition(50, 60);
        again.put("mesa:A|Cripta", moved);
        assertEquals(1, again.get("mesa:A|Cripta").size(), "trocou, nao duplicou");
        assertEquals(50, new PrivateMarks(file).get("mesa:A|Cripta").get(0).getX());
        // a cena mudou de nome: as marcas vao junto
        again.renameMap("mesa:A|Cripta", "mesa:A|Cripta velha");
        assertTrue(again.get("mesa:A|Cripta").isEmpty());
        assertEquals(1, new PrivateMarks(file).get("mesa:A|Cripta velha").size());
        again.renameMap("mesa:A|Cripta velha", "mesa:A|Cripta");
        again.remove("mesa:A|Cripta", moved.getId());
        assertTrue(new PrivateMarks(file).get("mesa:A|Cripta").isEmpty());
    }

    @Test
    void brokenMarksFileIsJustEmpty(@TempDir Path home) throws Exception {
        Path file = home.resolve("minhas-marcas.json");
        Files.writeString(file, "[nao e um mapa");
        assertTrue(new PrivateMarks(file).get("x").isEmpty());
    }
}
