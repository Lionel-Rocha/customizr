package com.vttcaseiro.dice;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class CalcTest {

    @Test
    void mathWithDice() throws Exception {
        assertEquals(14, Calc.eval("(4+3)*2").total());
        assertEquals(7, Calc.eval("2 + 3 x 2 - 1").total());
        assertEquals(2, Calc.eval("5/2").total(), "divide arredondando pra baixo");
        Calc.Result r = Calc.eval("(2d6+3)*2", new Random(1));
        assertTrue(r.total() >= 10 && r.total() <= 30);
        assertTrue(r.detail().startsWith("(2d6["), r.detail());
        assertTrue(Calc.eval("d20", new Random(2)).total() <= 20);
    }

    @Test
    void badInputIsAFriendlyError() {
        for (String bad : new String[]{"", "2+", "(1+2", "5/0", "3d", "1000d6", "1d1", "abc", "99999999999*9"}) {
            assertThrows(DiceException.class, () -> Calc.eval(bad), bad);
        }
    }
}
