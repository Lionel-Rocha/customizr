package com.vttcaseiro.app;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Mesas fixadas no topo da tela de escolher mesa. */
class FavoriteMesasTest {
    private final Path base = Path.of("mesas-teste-favoritas");

    @AfterEach
    void clean() {
        AppSettings.setString(FavoriteMesas.PREF, "");
    }

    @Test
    void fixadasVemPrimeiroERenomearLevaJunto() {
        AppSettings.setString(FavoriteMesas.PREF, "");
        List<String> names = List.of("Ana", "Beto", "Caverna", "Dragao");
        assertEquals(names, FavoriteMesas.order(base, names));
        assertTrue(FavoriteMesas.toggle(base, "Caverna"));
        assertTrue(FavoriteMesas.toggle(base, "Dragao"));
        assertEquals(List.of("Caverna", "Dragao", "Ana", "Beto"), FavoriteMesas.order(base, names));
        assertTrue(FavoriteMesas.isFavorite(base, "Caverna"));
        assertFalse(FavoriteMesas.isFavorite(Path.of("outra-pasta"), "Caverna"), "vale so pra pasta das mesas dela");

        FavoriteMesas.renamed(base, "Caverna", "Cripta");
        assertFalse(FavoriteMesas.isFavorite(base, "Caverna"));
        assertTrue(FavoriteMesas.isFavorite(base, "Cripta"));

        FavoriteMesas.removed(base, "Dragao");
        assertFalse(FavoriteMesas.isFavorite(base, "Dragao"));
        assertFalse(FavoriteMesas.toggle(base, "Cripta"), "de novo solta");
        assertEquals(names, FavoriteMesas.order(base, names));
    }
}
