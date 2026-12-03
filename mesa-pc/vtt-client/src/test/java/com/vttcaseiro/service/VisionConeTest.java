package com.vttcaseiro.service;

import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.vision.Visibility;
import com.vttcaseiro.vision.VisionCheck;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Visao em cone: abertura em graus pra onde o token olha; as cegas continua em volta. */
class VisionConeTest {

    private static TokenModel at(String name, double x, double y) {
        TokenModel t = new TokenModel(name, null);
        t.setX(x);
        t.setY(y);
        return t;
    }

    @Test
    void coneMath() {
        // olhando pra direita (0), abertura 90: de -45 a 45
        assertTrue(Visibility.inCone(0, 0, 0, 90, 100, 0, 10));
        assertTrue(Visibility.inCone(0, 0, 0, 90, 100, 99, 10), "44,7 graus: dentro");
        assertFalse(Visibility.inCone(0, 0, 0, 90, 100, 101, 10), "45,3 graus: fora");
        assertFalse(Visibility.inCone(0, 0, 0, 90, -100, 0, 10), "atras");
        assertTrue(Visibility.inCone(0, 0, 0, 90, -5, 0, 10), "encostado: ve");
        assertTrue(Visibility.inCone(0, 0, 350, 40, 100, 10, 10), "atravessa o 0 grau");
        assertTrue(Visibility.inCone(0, 0, 90, 360, -100, -100, 0), "360 ve tudo");
        // 90 = baixo (y cresce pra baixo)
        assertTrue(Visibility.inCone(0, 0, 90, 60, 0, 100, 0));
        assertFalse(Visibility.inCone(0, 0, 90, 60, 0, -100, 0));
    }

    @Test
    void tokenKeepsTheAngleWithinLimits() {
        TokenModel t = at("Guarda", 0, 0);
        assertEquals(360, t.getVisionAngle());
        assertFalse(t.hasVisionCone());
        t.setVisionAngle(5);
        assertEquals(10, t.getVisionAngle());
        t.setVisionAngle(999);
        assertEquals(360, t.getVisionAngle());
        t.setVisionAngle(120);
        assertEquals(270, t.coneFacing(), 1e-9, "sem direcao: olha pro norte");
        TokenModel copy = at("x", 0, 0);
        copy.copyStateFrom(t);
        assertEquals(120, copy.getVisionAngle(), "viaja pela rede");
    }

    @Test
    void serverSeesOnlyWhatIsInFrontButBlindsightAround() {
        SceneModel scene = new SceneModel();
        scene.getGrid().setCellSize(70);
        scene.getGrid().setFeetPerCell(5);
        scene.setVisionEnabled(true);
        TokenModel guard = at("Guarda", 700, 700); // centro 735,735
        guard.setVisionAngle(90);
        guard.setFacingDegrees(0.0); // olhando pra direita
        TokenModel front = at("Na frente", 1050, 700);
        TokenModel behind = at("Atras", 350, 700);
        TokenModel side = at("Do lado", 700, 1050);
        TokenModel close = at("Colado", 630, 700);
        for (TokenModel t : List.of(guard, front, behind, side, close)) scene.addToken(t);

        VisionCheck eyes = VisionCheck.of(scene, List.of(guard));
        assertTrue(eyes.canSee(front));
        assertFalse(eyes.canSee(behind), "atras nao ve");
        assertFalse(eyes.canSee(side), "do lado (90 graus) nao ve");
        assertTrue(eyes.canSee(close), "encostado ve");
        assertTrue(eyes.canSee(1100, 735, 0));
        assertFalse(eyes.canSee(300, 735, 0));

        guard.setBlindsightFeet(30); // 420 px em volta
        eyes = VisionCheck.of(scene, List.of(guard));
        assertTrue(eyes.canSee(behind), "as cegas ve atras, dentro do alcance");
        assertFalse(eyes.canSee(100, 735, 0), "alem das cegas, atras: nao");

        guard.setVisionAngle(360);
        guard.setBlindsightFeet(0);
        assertTrue(VisionCheck.of(scene, List.of(guard)).canSee(behind), "360 ve em volta");
    }
}
