package com.vttcaseiro.view;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Magias e condicoes clicaveis no chat. */
class ChatLinksTest {
    private static List<ChatLinks.Piece> links(List<ChatLinks.Piece> all) {
        return all.stream().filter(ChatLinks.Piece::isLink).toList();
    }

    @Test
    void findsWholeNamesIgnoringCaseAndPrefersTheLongest() {
        List<String> opened = new ArrayList<>();
        ChatLinks l = new ChatLinks(() -> List.of("Fireball", "Invisibility", "Greater Invisibility", "Poisoned", "Envenenado", "Aid"),
                opened::add);
        List<ChatLinks.Piece> p = l.split("Lyra lança fireball e depois Greater Invisibility; o orc fica Envenenado.");
        assertEquals(List.of("Fireball", "Greater Invisibility", "Envenenado"), links(p).stream().map(ChatLinks.Piece::name).toList());
        assertEquals("fireball", links(p).get(0).text(), "o texto fica como foi escrito");
        assertEquals("Lyra lança fireball e depois Greater Invisibility; o orc fica Envenenado.",
                String.join("", p.stream().map(ChatLinks.Piece::text).toList()), "nada some do texto");
        assertTrue(links(l.split("Fireballs e unpoisoned")).isEmpty(), "so a palavra inteira");
        assertFalse(l.hasLink("Aid no aliado"), "nomes curtos ficam de fora");
        l.open("Fireball");
        assertEquals(List.of("Fireball"), opened);
    }

    @Test
    void noNamesMeansPlainText() {
        ChatLinks l = new ChatLinks(List::of, null);
        assertEquals(List.of(new ChatLinks.Piece("oi Fireball", null)), l.split("oi Fireball"));
        assertTrue(l.split("").isEmpty());
    }
}
