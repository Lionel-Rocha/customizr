package com.vttcaseiro.net;

import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** Token "de todos": o mestre passa, qualquer jogador move e mexe, mas so o mestre tira do mapa. */
class EveryoneTokenNetTest {

    static class Rec extends GameServerSecurityTest.Recorder {
        final Map<String, double[]> pos = new ConcurrentHashMap<>();
        final Map<String, TokenModel> updated = new ConcurrentHashMap<>();
        final Map<String, Boolean> removed = new ConcurrentHashMap<>();

        @Override public void onSceneSync(SceneModel s) {
            for (TokenModel t : s.getTokens()) pos.put(t.getId(), new double[]{t.getX(), t.getY()});
            super.onSceneSync(s);
        }
        @Override public void onTokenMoved(String id, double x, double y) { pos.put(id, new double[]{x, y}); }
        @Override public void onTokenUpdated(TokenModel t) { updated.put(t.getId(), t); }
        @Override public void onTokenRemoved(String id) { removed.put(id, true); }
    }

    private static void waitFor(BooleanSupplier c, String what) throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        while (!c.getAsBoolean()) {
            if (System.currentTimeMillis() > end) fail("Timeout: " + what);
            Thread.sleep(20);
        }
    }

    @Test
    void anyPlayerMovesButOnlyTheGmRemoves() throws Exception {
        SceneModel scene = new SceneModel();
        TokenModel cart = new TokenModel("Carroça", null);
        scene.addToken(cart);
        GameServer server = new GameServer(0, scene, null, null, "mestre");
        server.start();
        Rec gm = new Rec();
        Rec ana = new Rec();
        Rec beto = new Rec();
        GameClient gmC = new GameClient(gm, null, "gm");
        GameClient anaC = new GameClient(ana, null, "ana");
        GameClient betoC = new GameClient(beto, null, "beto");
        try {
            gmC.connect("localhost", server.getPort(), "Mestre", true, null, "mestre");
            anaC.connect("localhost", server.getPort(), "Ana", false);
            betoC.connect("localhost", server.getPort(), "Beto", false);
            waitFor(() -> gm.scene != null && ana.scene != null && beto.scene != null, "entraram");

            anaC.sendMoveToken(cart.getId(), 70, 0);
            waitFor(() -> ana.chats.stream().anyMatch(c -> c.contains("não controla")), "do mestre: ela nao move");

            TokenModel mine = gm.scene.getTokens().get(0);
            mine.setOwnerId(TokenModel.EVERYONE);
            gmC.sendUpdateToken(mine);
            waitFor(() -> ana.updated.containsKey(cart.getId()) && ana.updated.get(cart.getId()).isForEveryone(), "agora e de todos");

            anaC.sendMoveToken(cart.getId(), 140, 0);
            waitFor(() -> gm.pos.get(cart.getId())[0] == 140, "Ana move");
            betoC.sendMoveToken(cart.getId(), 210, 70);
            waitFor(() -> gm.pos.get(cart.getId())[0] == 210 && ana.pos.get(cart.getId())[1] == 70, "Beto move e Ana ve");

            // mexer, ela mexe; mas nao vira dona so dela nem tira do mapa
            TokenModel hers = ana.updated.get(cart.getId());
            hers.setCurrentHp(4);
            hers.setOwnerId("ana");
            anaC.sendUpdateToken(hers);
            waitFor(() -> gm.updated.containsKey(cart.getId()) && Integer.valueOf(4).equals(gm.updated.get(cart.getId()).getCurrentHp()), "PV muda");
            assertTrue(gm.updated.get(cart.getId()).isForEveryone(), "continua de todos");
            long before = ana.chats.size();
            anaC.sendRemoveToken(cart.getId());
            waitFor(() -> ana.chats.size() > before, "recusado");
            assertFalse(gm.removed.containsKey(cart.getId()));
            gmC.sendRemoveToken(cart.getId());
            waitFor(() -> ana.removed.containsKey(cart.getId()), "o mestre tira");
        } finally {
            gmC.disconnect();
            anaC.disconnect();
            betoC.disconnect();
            server.stop();
        }
    }
}
