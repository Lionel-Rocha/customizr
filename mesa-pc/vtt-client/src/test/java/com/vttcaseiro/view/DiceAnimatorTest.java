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
    void keepHighestMarksTheOnesLeftOut() {
        List<DiceAnimator.Die> d = DiceAnimator.parse("4d6kh3[5,4,3 (fora: 1)] = 12");
        assertEquals(4, d.size());
        assertEquals(3, d.stream().filter(DiceAnimator.Die::kept).count());
        assertFalse(d.get(3).kept());
        assertEquals(1, d.get(3).value());
    }

    @Test
    void numberContrastsWithTheDie() {
        assertEquals("#1B1411", DiceAnimator.textColorOn(Color.web("#E8E4DA")), "dado branco, numero escuro");
        assertEquals("#FFF3DC", DiceAnimator.textColorOn(Color.web("#7A1F1F")));
    }
}
