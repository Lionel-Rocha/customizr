package com.vttcaseiro.net;

import com.vttcaseiro.model.MapEffect;
import com.vttcaseiro.model.SceneModel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** Efeito de magia vai pra todos (inclusive quem mandou); o estragado nao passa. */
class MapEffectNetTest {

    static class Rec extends GameServerSecurityTest.Recorder {
        final List<MapEffect> fx = new CopyOnWriteArrayList<>();
        @Override public void onMapEffect(MapEffect e) { fx.add(e); }
    }

    private static void waitFor(BooleanSupplier c, String what) throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        while (!c.getAsBoolean()) {
            if (System.currentTimeMillis() > end) fail("Timeout: " + what);
            Thread.sleep(20);
        }
    }

    @Test
    void everyoneSeesTheSpell() throws Exception {
        GameServer server = new GameServer(0, new SceneModel(), null, null, "mestre");
        server.start();
        Rec gm = new Rec();
        Rec ana = new Rec();
        GameClient gmC = new GameClient(gm, null, "gm");
        GameClient anaC = new GameClient(ana, null, "ana");
        try {
            gmC.connect("localhost", server.getPort(), "Mestre", true, null, "mestre");
            anaC.connect("localhost", server.getPort(), "Ana", false);
            waitFor(() -> gm.scene != null && ana.scene != null, "entraram");
            MapEffect bad = MapEffect.burst(0, 0, 10, "fire");
            bad.radius = 1e9; // grande demais
            anaC.sendMapEffect(bad);
            anaC.sendMapEffect(MapEffect.bolt(0, 0, 140, 70, 35, "lightning"));
            waitFor(() -> gm.fx.size() == 1 && ana.fx.size() == 1, "o raio chega pros dois");
            assertEquals("bolt", gm.fx.get(0).kind);
            assertEquals("lightning", ana.fx.get(0).damageType);
        } finally {
            gmC.disconnect();
            anaC.disconnect();
            server.stop();
        }
    }
}
