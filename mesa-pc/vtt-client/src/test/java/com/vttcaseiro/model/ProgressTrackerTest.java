package com.vttcaseiro.model;

import com.google.gson.Gson;
import com.vttcaseiro.model.ProgressTracker.Kind;
import com.vttcaseiro.model.ProgressTracker.State;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ProgressTrackerTest {

    @Test
    void clockStopsAtBothEnds() {
        ProgressTracker t = new ProgressTracker(Kind.CLOCK, "Ritual");
        assertFalse(t.advance(-1));
        assertTrue(t.advance(5));
        assertEquals(State.RUNNING, t.state());
        assertTrue(t.advance(Integer.MAX_VALUE));
        assertEquals(6, t.getFilled());
        assertEquals(State.DONE, t.state());
        assertFalse(t.advance(1), "ja esta cheio");
        assertFalse(t.addResult("Ana", true, ""), "relogio nao tem tentativas");
        t.setParts(4);
        assertEquals(4, t.getFilled(), "diminuiu as partes");
        t.setParts(99);
        assertEquals(12, t.getParts());
        t.reset();
        assertEquals("0 de 12", t.progressText());
    }

    @Test
    void challengeEndsAtTheFirstLimitAndCanBeUndone() {
        ProgressTracker t = new ProgressTracker(Kind.CHALLENGE, "Fuga");
        t.setGoal(2);
        t.setFailLimit(2);
        assertFalse(t.advance(1), "desafio nao avanca como relogio");
        assertFalse(t.undoResult());
        assertTrue(t.addResult(" Ana ", true, "escalou o muro"));
        assertEquals("Ana", t.getResults().get(0).who);
        assertTrue(t.addResult("Beto", false, null));
        assertTrue(t.addResult("Ana", true, ""));
        assertEquals(State.WON, t.state());
        assertFalse(t.addResult("Beto", false, ""), "acabou");
        assertTrue(t.undoResult());
        assertEquals(State.RUNNING, t.state());
        assertTrue(t.addResult("Beto", false, ""));
        assertEquals(State.LOST, t.state());
        assertEquals("1 de 2 sucessos, 2 de 2 falhas", t.progressText());
    }

    @Test
    void playersNeverReceiveWhatIsHidden() {
        Campaign c = new Campaign();
        ProgressTracker hidden = new ProgressTracker(Kind.CLOCK, "SEGREDO-NOME");
        ProgressTracker shown = new ProgressTracker(Kind.CHALLENGE, "Negociação");
        shown.visible = true;
        shown.setDc(17);
        shown.setGmNotes("SEGREDO-NOTA");
        c.getProgress().add(hidden);
        c.getProgress().add(shown);

        Campaign pub = c.publicCopy();
        String json = new Gson().toJson(pub);
        assertFalse(json.contains("SEGREDO"), json);
        assertEquals(1, pub.getProgress().size());
        assertEquals(0, pub.getProgress().get(0).getDc(), "a CD comeca escondida");
        shown.dcVisible = true;
        assertEquals(17, c.publicCopy().getProgress().get(0).getDc());
        assertEquals("SEGREDO-NOTA", shown.getGmNotes(), "a do mestre continua inteira");
        assertEquals(2, c.getProgress().size());
    }

    @Test
    void oldAndBrokenFilesAreRepaired() {
        Campaign old = new Gson().fromJson("{\"progress\":null}", Campaign.class);
        old.sanitize();
        assertTrue(old.getProgress().isEmpty());
        assertTrue(new Gson().fromJson("{}", Campaign.class).getProgress().isEmpty());

        Campaign bad = new Gson().fromJson("{\"progress\":[null,{\"id\":null,\"kind\":\"XX\",\"name\":null,\"parts\":0,"
                + "\"filled\":999,\"goal\":-1,\"failLimit\":5000,\"dc\":99,\"results\":[null,{\"who\":null,\"note\":null}]}]}", Campaign.class);
        bad.sanitize();
        assertEquals(1, bad.getProgress().size());
        ProgressTracker t = bad.getProgress().get(0);
        assertNotNull(t.id);
        assertEquals(Kind.CLOCK, t.getKind());
        assertEquals("", t.getName());
        assertEquals(2, t.getParts());
        assertEquals(2, t.getFilled());
        assertEquals(1, t.getGoal());
        assertEquals(20, t.getFailLimit());
        assertEquals(40, t.getDc());
        assertEquals(1, t.getResults().size());
        assertEquals("", t.getResults().get(0).who);
    }
}
