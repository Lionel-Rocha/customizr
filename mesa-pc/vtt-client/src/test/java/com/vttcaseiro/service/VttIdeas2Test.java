package com.vttcaseiro.service;

import com.vttcaseiro.inventory.Currency;
import com.vttcaseiro.inventory.Money;
import com.vttcaseiro.library.PrefabStore;
import com.vttcaseiro.model.Fog;
import com.vttcaseiro.model.MapEffect;
import com.vttcaseiro.model.MapLight;
import com.vttcaseiro.model.MapObject;
import com.vttcaseiro.model.Prefab;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.model.Wall;
import com.vttcaseiro.net.NetCodec;
import com.vttcaseiro.view.DiceAnimation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Conjuntos prontos, divisao do tesouro, luz que tremula, efeitos de magia, dados animados e explorado guardado. */
class VttIdeas2Test {

    private static final String IMG = "0123456789abcdef".repeat(4) + ".png";

    @Test
    void prefabCapturesWhatIsInsideAndStampsWithNewIds(@TempDir Path dir) throws Exception {
        SceneModel s = new SceneModel();
        MapObject tent = new MapObject(IMG, 100, 100, 70, 70);
        MapObject far = new MapObject(IMG, 900, 900, 70, 70);
        s.getObjects().addAll(List.of(tent, far));
        Wall door = new Wall(80, 80, 240, 80, true);
        door.setLocked(true);
        Wall half = new Wall(200, 200, 800, 200, false); // uma ponta fora
        s.getWalls().addAll(List.of(door, half));
        MapLight fire = new MapLight("Fogueira", 150, 200, 20, 20);
        fire.setFlicker(true);
        s.getLights().add(fire);

        Prefab p = Prefab.capture(s, 0, 300, 300, -240, -240); // arrastado de baixo pra cima: vale igual
        assertEquals(1, p.getObjects().size());
        assertEquals(1, p.getWalls().size());
        assertEquals(1, p.getLights().size());
        assertEquals(40, p.getObjects().get(0).getX(), "posicao a partir do canto da area");
        assertEquals(240, p.getWidth());

        PrefabStore store = new PrefabStore(dir);
        assertEquals("Acampamento", store.save("Acampamento", p));
        assertEquals(List.of("Acampamento"), store.names());
        Prefab back = store.load("Acampamento").orElseThrow();
        Prefab placed = back.placedAt(700, 70, 2);
        Wall w = placed.getWalls().get(0);
        assertNotEquals(door.getId(), w.getId(), "id novo");
        assertEquals(720, w.getX1());
        assertTrue(w.isDoor() && w.isLocked() && !w.isOpen());
        assertEquals(2, w.getFloor());
        assertTrue(placed.getLights().get(0).isFlicker());
        assertEquals(740, placed.getObjects().get(0).getX());

        assertThrows(IllegalArgumentException.class, () -> store.save("vazio", new Prefab()));
        assertThrows(IllegalArgumentException.class, () -> store.save("  ", p));
        assertEquals("fora", store.save("../../fora", p), "barras e pontos do comeco saem: nao escapa da pasta");
        assertTrue(Files.exists(dir.resolve("conjuntos").resolve("fora.json")));
        assertFalse(Files.exists(dir.resolve("fora.json")));
        store.delete("Acampamento");
        assertTrue(store.load("Acampamento").isEmpty());
    }

    @Test
    void treasureRestCanGoToSomeone() {
        Money chest = new Money();
        chest.add(Currency.GOLD, 10);
        chest.add(Currency.SILVER, 1);
        Money a = new Money(), b = new Money(), c = new Money();
        String r = CoinSplit.split(chest, List.of(a, b, c), a, "Lyra");
        assertEquals(4, a.get(Currency.GOLD), "3 + a sobra de 1");
        assertEquals(3, b.get(Currency.GOLD));
        assertEquals(1, a.get(Currency.SILVER), "a prata que nao divide tambem vai pra ela");
        assertEquals(0, chest.get(Currency.GOLD));
        assertTrue(r.contains("foi pra Lyra"), r);
        // so sobra (menos de uma moeda pra cada) ainda vale se tem pra quem mandar
        Money small = new Money();
        small.add(Currency.COPPER, 2);
        Money x = new Money();
        assertFalse(CoinSplit.split(small, List.of(new Money(), new Money(), new Money()), x, "Bento").isEmpty());
        assertEquals(2, x.get(Currency.COPPER));
    }

    @Test
    void flickerTravelsWithTheTokenAndLight() {
        TokenModel t = new TokenModel("Lyra", null);
        t.setLightFeet(20);
        t.setLightFlicker(true);
        TokenModel copy = new TokenModel("x", null);
        copy.copyStateFrom(t);
        assertTrue(copy.isLightFlicker());
        MapLight l = new MapLight("Vela", 0, 0, 5, 5);
        l.setFlicker(true);
        assertTrue(NetCodec.deepCopy(l, MapLight.class).isFlicker());
    }

    @Test
    void spellEffectsAreChecked() {
        MapEffect fire = MapEffect.burst(10, 10, 140, "fire");
        assertTrue(fire.valid());
        assertEquals("#FF7A1A", MapEffect.colorOf("Fire"));
        assertEquals("#5CE07A", MapEffect.colorOf("healing"));
        assertEquals("#E8A23E", MapEffect.colorOf(null));
        MapEffect bad = MapEffect.bolt(0, 0, Double.NaN, 1, 10, "cold");
        assertFalse(bad.valid());
        MapEffect huge = MapEffect.glow(0, 0, 1e9, null);
        assertFalse(huge.valid());
        MapEffect odd = MapEffect.burst(0, 0, 10, null);
        odd.kind = "apagar-tudo";
        assertFalse(odd.valid());
    }

    @Test
    void diceShowTheNaturalD20() {
        assertEquals(17, DiceAnimation.faceOf(17, 24));
        assertEquals(9, DiceAnimation.faceOf(null, 9));
        assertEquals("#F2C14E", DiceAnimation.colorOf(20));
        assertEquals("#E2483F", DiceAnimation.colorOf(1));
        assertEquals("#F5EBDD", DiceAnimation.colorOf(null));
    }

    @Test
    void fogCellsCanBeRead() {
        Fog f = new Fog();
        f.setArea(1, 1, 2, 1, true);
        assertEquals(java.util.Set.of("1,1", "2,1"), f.revealedCells());
        assertThrows(UnsupportedOperationException.class, () -> f.revealedCells().clear());
    }
}
