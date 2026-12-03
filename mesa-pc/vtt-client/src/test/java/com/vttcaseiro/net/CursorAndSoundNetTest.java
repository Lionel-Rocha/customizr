package com.vttcaseiro.net;

import com.vttcaseiro.model.MapSound;
import com.vttcaseiro.model.SceneModel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** Mouse dos outros ao vivo e sons presos no mapa pela rede. */
class CursorAndSoundNetTest {

    static class Rec extends GameServerSecurityTest.Recorder {
        final List<String> cursors = new CopyOnWriteArrayList<>();
        final List<List<MapSound>> sounds = new CopyOnWriteArrayList<>();

        @Override public void onMapCursor(String p, Double x, Double y) {
            cursors.add(p + "@" + (x == null ? "fora" : (int) (double) x + "," + (int) (double) y));
        }
        @Override public void onMapSounds(List<MapSound> s) { if (s != null) sounds.add(s); }
    }

    private static void waitFor(BooleanSupplier c, String what) throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        while (!c.getAsBoolean()) {
            if (System.currentTimeMillis() > end) fail("Timeout: " + what);
            Thread.sleep(20);
        }
    }

    @Test
    void cursorsGoToTheOthersWithTheRealNameAndNotTooFast() throws Exception {
        GameServer server = new GameServer(0, new SceneModel());
        server.start();
        Rec gm = new Rec();
        Rec ana = new Rec();
        GameClient gmC = new GameClient(gm, null, "gm");
        GameClient anaC = new GameClient(ana, null, "ana");
        try {
            gmC.connect("localhost", server.getPort(), "Mestre", true);
            anaC.connect("localhost", server.getPort(), "Ana", false);
            waitFor(() -> gm.scene != null && ana.scene != null, "entraram");

            anaC.sendMapCursor(120.0, 80.0);
            waitFor(() -> !gm.cursors.isEmpty(), "mestre ve o mouse da Ana");
            assertEquals("Ana@120,80", gm.cursors.get(0), "o nome e o da sessao");
            assertTrue(ana.cursors.isEmpty(), "ninguem recebe o proprio mouse");

            for (int i = 0; i < 30; i++) anaC.sendMapCursor(200.0 + i, 50.0); // rajada
            anaC.sendMapCursor(null, null); // saiu do mapa: sempre passa
            waitFor(() -> gm.cursors.get(gm.cursors.size() - 1).equals("Ana@fora"), "saiu do mapa");
            assertTrue(gm.cursors.size() < 10, "rajada cortada pelo servidor: " + gm.cursors.size());
        } finally {
            gmC.disconnect();
            anaC.disconnect();
            server.stop();
        }
    }

    @Test
    void mapSoundsTravelWithTheWallsAndOnlyTheMasterChangesThem() throws Exception {
        GameServer server = new GameServer(0, new SceneModel());
        server.start();
        Rec gm = new Rec();
        Rec ana = new Rec();
        GameClient gmC = new GameClient(gm, null, "gm");
        GameClient anaC = new GameClient(ana, null, "ana");
        try {
            gmC.connect("localhost", server.getPort(), "Mestre", true);
            anaC.connect("localhost", server.getPort(), "Ana", false);
            waitFor(() -> gm.scene != null && ana.scene != null, "entraram");

            SceneModel s = new SceneModel();
            MapSound fire = new MapSound("Fogueira", 300, 200, 40);
            fire.setSound("abc123.ogg", "fogo");
            s.getSounds().add(fire);
            gmC.sendWalls(s);
            waitFor(() -> ana.sounds.stream().anyMatch(l -> l.size() == 1), "Ana recebe o som");
            MapSound got = ana.sounds.stream().filter(l -> l.size() == 1).findFirst().orElseThrow().get(0);
            assertEquals("Fogueira", got.getName());
            assertEquals(40, got.getRadiusFeet());
            assertEquals("abc123.ogg", got.getSoundId());

            int before = gm.sounds.size();
            anaC.sendWalls(new SceneModel()); // jogador tentando apagar os sons
            Thread.sleep(300);
            assertEquals(before, gm.sounds.size(), "o mestre nao recebeu nada da Ana");
            assertTrue(ana.chats.stream().anyMatch(c -> c.contains("Só o mestre")), "Ana foi avisada");
        } finally {
            gmC.disconnect();
            anaC.disconnect();
            server.stop();
        }
    }
}
