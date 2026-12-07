package com.vttcaseiro.importer;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Gerador de cidade proprio: repetivel pela semente, pins dentro da imagem, tamanhos e opcoes respeitados. */
class CityGeneratorTest {
    private static CityGenerator.Result gen(long seed, int size, boolean walls, boolean castle) throws Exception {
        return CityGenerator.generate(new CityGenerator.Options(seed, "", size, walls, castle, true, false));
    }

    @Test
    void sameSeedSameCity() throws Exception {
        var a = gen(42, 1, true, false);
        var b = gen(42, 1, true, false);
        assertEquals(a.title(), b.title());
        assertArrayEquals(a.png(), b.png());
        assertEquals(a.pins().size(), b.pins().size());
        for (int i = 0; i < a.pins().size(); i++) {
            assertEquals(a.pins().get(i).getX(), b.pins().get(i).getX());
            assertEquals(a.pins().get(i).getTitle(), b.pins().get(i).getTitle());
        }
        assertFalse(Arrays.equals(a.png(), gen(43, 1, true, false).png()), "outra semente, outra cidade");
    }

    @Test
    void pinsInsideImageAndPngValid() throws Exception {
        var r = gen(7, 2, true, true);
        BufferedImage img = ImageIO.read(new ByteArrayInputStream(r.png()));
        assertEquals(r.width(), img.getWidth());
        assertEquals(r.height(), img.getHeight());
        assertTrue(r.buildings() > 0);
        assertTrue(r.population() > 0);
        for (var p : r.pins()) {
            assertTrue(p.getX() >= 0 && p.getX() <= r.width() && p.getY() >= 0 && p.getY() <= r.height(), p.getTitle());
        }
        assertTrue(r.pins().stream().anyMatch(p -> p.getTitle().startsWith("Portão")), "com muralha tem portões");
        assertTrue(r.pins().stream().anyMatch(p -> p.getTitle().toLowerCase().contains("castelo")), "castelo marcado");
        assertTrue(r.journalText().contains("7"), "semente no diário");
    }

    @Test
    void villageSmallerThanBigCityAndNoGatesWithoutWalls() throws Exception {
        var village = gen(5, 0, false, false);
        var big = gen(5, 3, true, true);
        assertTrue(village.buildings() < big.buildings());
        assertTrue(village.population() < big.population());
        assertTrue(village.pins().stream().noneMatch(p -> p.getTitle().startsWith("Portão")));
    }
}
