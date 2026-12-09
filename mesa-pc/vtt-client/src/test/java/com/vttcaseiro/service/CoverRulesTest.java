package com.vttcaseiro.service;

import com.vttcaseiro.model.MapObject;
import com.vttcaseiro.net.NetCodec;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CoverRulesTest {

    @Test
    void pointUnderObjectCountsRotation() {
        MapObject roof = new MapObject(null, 100, 100, 200, 50);
        assertTrue(CoverRules.contains(roof, 150, 120));
        assertFalse(CoverRules.contains(roof, 150, 200));
        roof.setRotation(90); // em pe: agora vai de y=25 a y=225 no centro x=200
        assertTrue(CoverRules.contains(roof, 200, 200));
        assertFalse(CoverRules.contains(roof, 120, 125));
    }

    @Test
    void roofHidesOnlyForWhoIsInsideAndCanopyFades() {
        assertEquals(1, CoverRules.opacity(MapObject.COVER_ROOF, false, true, false), "outro jogador dentro: continua coberto");
        assertEquals(0, CoverRules.opacity(MapObject.COVER_ROOF, false, true, true), "meu token dentro: some");
        assertEquals(0.5, CoverRules.opacity(MapObject.COVER_ROOF, true, false, false), "mestre ve meio transparente");
        assertTrue(CoverRules.opacity(MapObject.COVER_ROOF, true, true, false) < 0.5);
        assertEquals(0.3, CoverRules.opacity(MapObject.COVER_CANOPY, false, true, false));
        assertEquals(1, CoverRules.opacity(MapObject.COVER_CANOPY, false, false, false));
        assertEquals(1, CoverRules.opacity(null, true, true, true));
    }

    @Test
    void coverSurvivesCopyAndBadValuesAreDropped() {
        MapObject o = new MapObject(null, 0, 0, 70, 70);
        o.setCover(MapObject.COVER_ROOF);
        assertEquals(MapObject.COVER_ROOF, o.duplicate(10, 10).getCover());
        assertEquals(MapObject.COVER_ROOF, NetCodec.deepCopy(o, MapObject.class).getCover());
        o.setCover("qualquer coisa");
        assertNull(o.getCover());
    }
}
