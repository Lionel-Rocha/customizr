package com.vttcaseiro.view;

import javafx.scene.paint.Color;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Dados 3D: o formato de cada dado e a leitura das rolagens com dados que ficaram fora. */
class DiceAnimatorTest {

    @Test
    void eachDieHasItsShape() {
        assertEquals(4, DiceAnimator.faceCount(4));
        assertEquals(6, DiceAnimator.faceCount(6));
        assertEquals(8, DiceAnimator.faceCount(8));
        assertEquals(10, DiceAnimator.faceCount(10));
        assertEquals(12, DiceAnimator.faceCount(12));
        assertEquals(20, DiceAnimator.faceCount(20));
        assertEquals(10, DiceAnimator.faceCount(100), "d100 usa o formato do d10");
    }

    @Test
    void absurdNumbersFromTheChatAreIgnoredNotACrash() {
        assertTrue(DiceAnimator.parse("1d99999999999 [5]").isEmpty());
        List<DiceAnimator.Die> d = DiceAnimator.parse("2d20 [99999999999, 7]");
        assertEquals(1, d.size());
        assertEquals(7, d.get(0).value());
    }

    @Test
    void keepHighestMarksTheOnesLeftOut() {
        List<DiceAnimator.Die> d = DiceAnimator.parse("4d6kh3[5,4,3 (fora: 1)] = 12");
        assertEquals(4, d.size());
        assertEquals(3, d.stream().filter(DiceAnimator.Die::kept).count());
        assertFalse(d.get(3).kept());
        assertEquals(1, d.get(3).value());
    }

    @Test
    void diceThrownOnTheMapStayInsideAndStop() {
        List<DiceAnimator.Body> bodies = new java.util.ArrayList<>();
        for (int i = 0; i < 4; i++) {
            DiceAnimator.Body b = new DiceAnimator.Body();
            b.x = 50 + i * 20;
            b.y = 500;
            b.vx = 900;
            b.vy = -1200;
            bodies.add(b);
        }
        double t = 0;
        boolean done = false;
        while (!done && t < 5) {
            done = DiceAnimator.step(bodies, 800, 600, 80, 1 / 60.0, t);
            t += 1 / 60.0;
            for (DiceAnimator.Body b : bodies) {
                assertTrue(b.x >= 0 && b.x <= 720 && b.y >= 0 && b.y <= 520, "nao sai do mapa");
            }
        }
        assertTrue(done && t <= 2.3, "param em ate ~2 s: " + t);
        for (int i = 0; i < bodies.size(); i++) {
            for (int j = i + 1; j < bodies.size(); j++) {
                double d = Math.hypot(bodies.get(i).x - bodies.get(j).x, bodies.get(i).y - bodies.get(j).y);
                assertTrue(d > 40, "nao ficam um em cima do outro: " + d);
            }
        }
    }

    @Test
    void numberContrastsWithTheDie() {
        assertEquals("#1B1411", DiceAnimator.textColorOn(Color.web("#E8E4DA")), "dado branco, numero escuro");
        assertEquals("#FFF3DC", DiceAnimator.textColorOn(Color.web("#7A1F1F")));
    }
}
