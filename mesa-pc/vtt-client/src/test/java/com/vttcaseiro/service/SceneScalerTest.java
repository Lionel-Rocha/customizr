package com.vttcaseiro.service;

import com.vttcaseiro.model.Drawing;
import com.vttcaseiro.model.MapLight;
import com.vttcaseiro.model.MapObject;
import com.vttcaseiro.model.MapPin;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.model.Wall;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** O mapa estica e tudo que esta nele vai junto. */
class SceneScalerTest {

    private static SceneModel scene() {
        SceneModel s = new SceneModel();
        TokenModel t = new TokenModel("Lyra", null);
        t.setX(665);
        t.setY(315); // centro em 700, 350 (casa de 70)
        s.getTokens().add(t);
        Wall door = new Wall(100, 0, 100, 200, true);
        door.setLocked(true);
        s.setWalls(new ArrayList<>(List.of(door)));
        s.getPins().add(new MapPin(200, 100, "Farol", "info"));
        s.getObjects().add(new MapObject("x", 100, 100, 50, 80));
        Drawing d = new Drawing();
        d.setPoints(List.of(10.0, 20.0, 30.0, 40.0));
        s.getDrawings().add(d);
        s.getFog().setArea(0, 0, 1, 1, true); // canto revelado: 140 x 140 px
        return s;
    }

    @Test
    void everythingFollowsTheDrawing() {
        SceneModel s = scene();
        Wall door = s.getWalls().get(0);
        SceneScaler.scale(s, 1400, 700, 2800, 700);
        assertEquals(1400, s.getTokens().get(0).getX() + 35, 1e-6, "o centro do token dobra");
        assertEquals(350, s.getTokens().get(0).getY() + 35, 1e-6);
        Wall after = s.getWalls().get(0);
        assertEquals(200, after.getX1(), 1e-6);
        assertEquals(200, after.getY2(), 1e-6);
        assertEquals(door.getId(), after.getId());
        assertTrue(after.isDoor() && after.isLocked(), "continua a mesma porta trancada");
        assertEquals(400, s.getPins().get(0).getX(), 1e-6);
        assertEquals(100, s.getObjects().get(0).getWidth(), 1e-6);
        assertEquals(80, s.getObjects().get(0).getHeight(), 1e-6);
        assertEquals(List.of(20.0, 20.0, 60.0, 40.0), s.getDrawings().get(0).getPoints());
        assertTrue(s.getFog().isRevealed(3, 1), "a parte revelada do desenho continua revelada");
        assertFalse(s.getFog().isRevealed(4, 0), "e so ela");
        assertFalse(s.getFog().isRevealed(0, 2));
    }

    @Test
    void tokensNeverEndUpOutsideAndBadSizesChangeNothing() {
        SceneModel s = scene();
        s.getTokens().get(0).setX(1330);
        s.getTokens().get(0).setY(630);
        SceneScaler.scale(s, 1400, 700, 700, 350);
        assertTrue(s.getTokens().get(0).getX() + 70 <= 700 && s.getTokens().get(0).getY() + 70 <= 350, "dentro do mapa");
        double x = s.getTokens().get(0).getX();
        for (double bad : new double[]{0, -5, Double.NaN, Double.POSITIVE_INFINITY}) {
            SceneScaler.scale(s, 700, 350, bad, 350);
            SceneScaler.scale(s, bad, 350, 700, 350);
        }
        SceneScaler.scale(s, 700, 350, 700, 350);
        assertEquals(x, s.getTokens().get(0).getX());
        s.setLights(new ArrayList<>(List.of(new MapLight())));
        SceneScaler.scale(s, 700, 350, 1400, 700);
        assertEquals(1, s.getLights().size());
    }
}
