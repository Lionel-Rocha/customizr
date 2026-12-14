package com.vttcaseiro.content;

import com.vttcaseiro.character.CharacterSheet;
import com.vttcaseiro.service.CompendiumToSheet;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** De que livro veio cada subclasse. */
class BooksTest {
    @Test
    void nomeDoLivro() {
        assertEquals("Xanathar's Guide to Everything (XGE)", Books.label("XGE"));
        assertEquals("Dragonlance: Shadow of the Dragon Queen (DSotDQ)", Books.label("DSotDQ"));
        assertEquals("Meu Livro", Books.label("Meu Livro"));
        assertEquals("", Books.label((String) null));
    }

    @Test
    void aFichaGuardaOLivroDaSubclasse() {
        DndClass c = com.vttcaseiro.net.NetCodec.fromJson("{\"className\":\"Warlock\"}", DndClass.class);
        Subclass s = new Subclass();
        s.setName("Hexblade");
        s.setSourceCode("XGE");
        CharacterSheet sheet = new CharacterSheet("Teste");
        CompendiumToSheet.applyClass(sheet, c, s, java.util.List.of());
        assertEquals("Hexblade — Xanathar's Guide to Everything (XGE)", sheet.subclassWithBook());
        sheet.setSubclass("Hexblade"); // mesmo nome: continua
        assertEquals("XGE", sheet.getSubclassSource());
        sheet.setSubclass("Fiend");
        assertEquals("Fiend", sheet.subclassWithBook());
    }
}
