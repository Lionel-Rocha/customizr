package com.vttcaseiro.app;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

/** Favoritos do compendio: guardar, limite e favoritos primeiro na busca (sem mexer nas preferencias reais). */
class CompendiumFavoritesTest {

    @Test
    void parseAndFormatRoundTrip() {
        Set<String> ids = CompendiumFavorites.parse("spell:fireball\n\n  item:rope \nspell:fireball");
        assertEquals(List.of("spell:fireball", "item:rope"), new ArrayList<>(ids));
        assertEquals("spell:fireball\nitem:rope", CompendiumFavorites.format(ids));
        assertTrue(CompendiumFavorites.parse(null).isEmpty());
    }

    @Test
    void formatKeepsTheNewestWhenOverTheLimit() {
        List<String> many = new ArrayList<>();
        for (int i = 0; i < CompendiumFavorites.MAX + 10; i++) many.add("id" + i);
        Set<String> back = CompendiumFavorites.parse(CompendiumFavorites.format(many));
        assertEquals(CompendiumFavorites.MAX, back.size());
        assertFalse(back.contains("id0"));
        assertTrue(back.contains("id" + (CompendiumFavorites.MAX + 9)));
    }

    @Test
    void favoritesComeFirstKeepingOrder() {
        List<String> found = List.of("a", "b", "c", "d");
        assertEquals(List.of("c", "a", "b", "d"),
                CompendiumFavorites.favoritesFirst(found, Function.identity(), Set.of("c")));
        assertEquals(List.of("b", "d", "a", "c"),
                CompendiumFavorites.favoritesFirst(found, Function.identity(), Set.of("d", "b")));
    }
}
