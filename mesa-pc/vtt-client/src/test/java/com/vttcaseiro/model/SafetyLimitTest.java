package com.vttcaseiro.model;

import com.google.gson.Gson;
import com.vttcaseiro.model.SafetyLimit.Kind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SafetyLimitTest {

    private static final String ANA = "chave-da-ana-123456";
    private static final String BETO = "chave-do-beto-12345";

    @Test
    void theListNeverShowsOrderOrAuthor() {
        Campaign c = new Campaign();
        assertTrue(SafetyLimit.add(c.getLimits(), Kind.VEIL, "  tortura \n longa ", ANA));
        assertTrue(SafetyLimit.add(c.getLimits(), Kind.LINE, "cobras", BETO));
        assertTrue(SafetyLimit.add(c.getLimits(), Kind.LINE, "Aranhas", BETO));
        assertFalse(SafetyLimit.add(c.getLimits(), Kind.VEIL, "ARANHAS", ANA), "repetido");
        assertFalse(SafetyLimit.add(c.getLimits(), Kind.LINE, "   ", ANA));
        assertFalse(SafetyLimit.add(c.getLimits(), Kind.LINE, "sem chave", null));
        assertFalse(SafetyLimit.add(c.getLimits(), Kind.LINE, "chave curta", "abc"));
        assertEquals(java.util.List.of("Aranhas", "cobras", "tortura longa"),
                c.getLimits().stream().map(SafetyLimit::getText).toList(), "ordem alfabetica em cada tipo");

        String saved = new Gson().toJson(c);
        assertFalse(saved.contains(ANA) || saved.contains(BETO), "a chave nunca e gravada");
        String pub = new Gson().toJson(c.publicCopy().getLimits());
        assertTrue(pub.contains("cobras"));
        assertFalse(pub.matches("(?s).*[0-9a-f]{64}.*"), "nem o hash vai pros jogadores: " + pub);
        // os dois do Beto tem a mesma chave so neste teste; o programa cria uma pra cada limite
        assertTrue(SafetyLimit.removeMine(c.getLimits(), ANA), "a copia publica nao estraga a do mestre");
        assertFalse(SafetyLimit.removeMine(c.getLimits(), ANA));
        assertEquals(2, c.getLimits().size());
    }

    @Test
    void nobodyRemovesWithoutTheKeyAndTheListHasALimit() {
        Campaign c = new Campaign();
        for (int i = 0; i < 100; i++) SafetyLimit.add(c.getLimits(), null, "assunto " + i, "chave-numero-" + (1000 + i));
        assertEquals(SafetyLimit.MAX, c.getLimits().size());
        assertFalse(SafetyLimit.removeMine(c.getLimits(), ""));
        assertFalse(SafetyLimit.removeMine(c.getLimits(), null));
        assertFalse(SafetyLimit.removeMine(c.getLimits(), "chave-que-nao-existe"));

        Campaign bad = new Gson().fromJson("{\"limits\":[null,{},{\"text\":\"  x  y \",\"kind\":\"??\",\"lock\":null}]}", Campaign.class).sanitize();
        assertEquals(1, bad.getLimits().size());
        assertEquals("x y", bad.getLimits().get(0).getText());
        assertEquals(Kind.LINE, bad.getLimits().get(0).getKind());
        assertTrue(new Gson().fromJson("{}", Campaign.class).getLimits().isEmpty());
    }
}
