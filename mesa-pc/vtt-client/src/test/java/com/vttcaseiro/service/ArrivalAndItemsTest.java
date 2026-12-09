package com.vttcaseiro.service;

import com.vttcaseiro.inventory.InventoryItem;
import com.vttcaseiro.inventory.ItemCategory;
import com.vttcaseiro.model.MapObject;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Grupo chegando na entrada da cena nova, imagens da cena e tipos de item. */
class ArrivalAndItemsTest {

    private static TokenModel pc(String name, String sheet) {
        TokenModel t = new TokenModel(name, null);
        t.setCharacterSheetId(sheet);
        return t;
    }

    @Test
    void grupoApareceNaEntradaSemSobrepor() {
        SceneModel from = new SceneModel();
        TokenModel ana = pc("Ana", "s-ana");
        TokenModel beto = pc("Beto", "s-beto");
        TokenModel ogre = new TokenModel("Ogro", null);
        ogre.setMobSheetId("m1");
        TokenModel spy = pc("Espiã", "s-spy");
        spy.setHiddenFromPlayers(true);
        from.getTokens().addAll(List.of(ana, beto, ogre, spy));

        SceneModel to = new SceneModel();
        assertTrue(PartyArrival.arrivals(from, to).isEmpty(), "sem entrada marcada: ninguem vem");
        double cell = to.getGrid().getCellSize();
        TokenModel bethere = pc("Beto la", "s-beto");
        to.getTokens().add(bethere);
        TokenModel blocker = new TokenModel("Pedra", null);
        blocker.setX(5 * cell);
        blocker.setY(5 * cell);
        to.getTokens().add(blocker);
        to.setEntry(5.5 * cell, 5.5 * cell, 0);

        List<TokenModel> came = PartyArrival.arrivals(from, to);
        assertEquals(1, came.size(), "so a Ana: Beto ja esta la, ogro e escondido nao vem");
        TokenModel a = came.get(0);
        assertEquals("s-ana", a.getCharacterSheetId());
        assertNotEquals(ana.getId(), a.getId(), "token novo, nao o da outra cena");
        assertFalse(a.getX() == blocker.getX() && a.getY() == blocker.getY(), "nao cai em cima de ninguem");
        assertTrue(Math.abs(a.getX() - 5 * cell) <= cell && Math.abs(a.getY() - 5 * cell) <= cell, "do lado da entrada");
        assertEquals(0, ana.getX(), "a cena anterior nao muda");

        // dois chegando: um do lado do outro
        from.getTokens().add(pc("Caio", "s-caio"));
        List<TokenModel> two = PartyArrival.arrivals(from, to);
        assertEquals(2, two.size());
        assertFalse(two.get(0).getX() == two.get(1).getX() && two.get(0).getY() == two.get(1).getY());

        to.clearEntry();
        assertFalse(to.hasEntry());
    }

    @Test
    void imagensDaCenaSemOQueEstaEscondido() {
        SceneModel s = new SceneModel();
        s.setBackgroundImageAssetId("a1.png");
        TokenModel t = new TokenModel("x", null);
        t.setImageAssetId("t1.png");
        TokenModel hid = new TokenModel("y", null);
        hid.setImageAssetId("t2.png");
        hid.setHiddenFromPlayers(true);
        s.getTokens().addAll(List.of(t, hid));
        MapObject o = new MapObject("o1.png", 0, 0, 10, 10);
        s.getObjects().add(o);
        assertEquals(List.of("a1.png", "t1.png", "o1.png"), PartyArrival.imageIds(s));
    }

    @Test
    void tipoDoItemPeloNomeOuEscolhido() {
        assertEquals(ItemCategory.WEAPON, ItemCategory.guess("Longsword"));
        assertEquals(ItemCategory.WEAPON, ItemCategory.guess("Espada Longa"));
        assertEquals(ItemCategory.ARMOR, ItemCategory.guess("Chain Mail"));
        assertEquals(ItemCategory.ARMOR, ItemCategory.guess("Ring Mail"));
        assertEquals(ItemCategory.ARMOR, ItemCategory.guess("Escudo"));
        assertEquals(ItemCategory.CONSUMABLE, ItemCategory.guess("Potion of Healing"));
        assertEquals(ItemCategory.CONSUMABLE, ItemCategory.guess("Poção de Cura"));
        assertEquals(ItemCategory.CONSUMABLE, ItemCategory.guess("Flechas"));
        assertEquals(ItemCategory.MAGIC, ItemCategory.guess("Cloak of Protection"));
        assertEquals(ItemCategory.MAGIC, ItemCategory.guess("Longsword +1"));
        assertEquals(ItemCategory.TOOL, ItemCategory.guess("Thieves' Tools"));
        assertEquals(ItemCategory.TREASURE, ItemCategory.guess("Rubi"));
        assertEquals(ItemCategory.GEAR, ItemCategory.guess("Corda de cânhamo"));
        assertEquals(ItemCategory.GEAR, ItemCategory.guess("Offering bowl"), "\"of\" so como palavra");

        InventoryItem it = new InventoryItem("Corda", 1, 0, 0);
        assertEquals(ItemCategory.GEAR, ItemCategory.of(it));
        it.setCategory("tesouro");
        assertEquals(ItemCategory.TREASURE, ItemCategory.of(it), "o escolhido manda");
        it.setCategory("inventado");
        assertNull(it.getCategory(), "tipo desconhecido volta pro palpite");
    }
}
