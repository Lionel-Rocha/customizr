package com.vttcaseiro.library;

import com.vttcaseiro.model.GridSettings;
import com.vttcaseiro.service.ChatCommands;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Atalhos de imagem do chat (::nome::), grade das cenas novas e o /ausente. */
class ImageShortcutsAndGridDefaultsTest {

    private static final String IMG = "0123456789abcdef".repeat(4) + ".png";
    private static final String IMG2 = "fedcba9876543210".repeat(4) + ".gif";

    @Test
    void namesAreNormalized() {
        assertEquals("dragao-vermelho", ImageShortcuts.normalize("  Dragão Vermelho "));
        assertEquals("ok", ImageShortcuts.normalize("::ok::"));
        assertNull(ImageShortcuts.normalize("!!!"));
        assertEquals(30, ImageShortcuts.normalize("a".repeat(50)).length());
    }

    @Test
    void storeKeepsOnePerNameSorted(@TempDir Path dir) throws Exception {
        ImageShortcuts s = new ImageShortcuts(dir);
        assertTrue(s.list().isEmpty());
        assertEquals("risada", s.put("Risada", IMG));
        s.put("aplauso", IMG);
        s.put("risada", IMG2); // troca a imagem
        List<ImageShortcuts.Shortcut> all = new ImageShortcuts(dir).list();
        assertEquals(List.of("aplauso", "risada"), all.stream().map(ImageShortcuts.Shortcut::name).toList());
        assertEquals(IMG2, s.find("RISADA").orElseThrow().assetId());
        assertThrows(IllegalArgumentException.class, () -> s.put("x", "../../segredo.txt"));
        assertThrows(IllegalArgumentException.class, () -> s.put("???", IMG));
        s.remove("aplauso");
        assertEquals(1, s.list().size());
        Files.writeString(dir.resolve(ImageShortcuts.FILE), "{nao e json");
        assertTrue(s.list().isEmpty(), "arquivo estragado nao derruba o chat");
    }

    @Test
    void firstKnownShortcutLeavesTheRestAsCaption() {
        List<ImageShortcuts.Shortcut> all = List.of(new ImageShortcuts.Shortcut("risada", IMG), new ImageShortcuts.Shortcut("ok", IMG2));
        var m = ImageShortcuts.match("olha isso ::risada:: kkk", all).orElseThrow();
        assertEquals(IMG, m.shortcut().assetId());
        assertEquals("olha isso kkk", m.rest());
        assertEquals(IMG2, ImageShortcuts.match("::nada:: ::OK::", all).orElseThrow().shortcut().assetId(), "pula o que nao existe");
        assertEquals("", ImageShortcuts.match("::ok::", all).orElseThrow().rest());
        assertTrue(ImageShortcuts.match("sem atalho :: aqui", all).isEmpty());
        assertTrue(ImageShortcuts.match("::risada::", List.of()).isEmpty());
    }

    @Test
    void gridDefaultsSaveApplyAndClear(@TempDir Path dir) throws Exception {
        GridDefaults d = new GridDefaults(dir);
        GridSettings fresh = new GridSettings();
        assertFalse(d.applyTo(fresh), "sem grade guardada: fica a do programa");
        assertEquals(70, fresh.getCellSize());

        GridSettings mine = new GridSettings();
        mine.setType(GridSettings.HEX);
        mine.setCellSize(100);
        mine.setFeetPerCell(10);
        mine.setVisible(false);
        mine.setMapSizeCells(40, 30); // o tamanho do mapa e de cada cena: nao vai junto
        d.save(mine);

        GridSettings next = new GridSettings();
        assertTrue(new GridDefaults(dir).applyTo(next));
        assertTrue(next.isHex());
        assertEquals(100, next.getCellSize());
        assertEquals(10, next.getFeetPerCell());
        assertFalse(next.isVisible());
        assertFalse(next.hasCustomMapSize());
        assertEquals("Hexagonal, casa de 100 px, 10 pés por casa, grade escondida", GridDefaults.describe(next));

        d.clear();
        assertTrue(d.load().isEmpty());
        Files.writeString(dir.resolve(GridDefaults.FILE), "{\"cellSize\": -5, \"feetPerCell\": 5}");
        assertTrue(d.load().isEmpty(), "valor sem sentido e ignorado");
    }

    @Test
    void awayCommands() {
        ChatCommands.Command c = ChatCommands.parse("/ausente volto em 10 min");
        assertEquals(ChatCommands.Type.AWAY, c.type());
        assertEquals("on", c.target());
        assertEquals("volto em 10 min", c.text());
        assertEquals("", ChatCommands.parse("/AFK").text());
        assertEquals("off", ChatCommands.parse("/voltei").target());
        assertEquals(ChatCommands.Type.ERROR, ChatCommands.parse("/ausentes").type());
    }
}
