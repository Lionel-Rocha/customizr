package com.vttcaseiro.net;

import com.vttcaseiro.model.Fog;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** Andares pela rede: cada jogador so recebe os tokens do andar dele, e so o mestre troca o andar. */
class FloorNetTest {

    /** Guarda os tokens que este cliente conhece agora. */
    static class Rec extends CampaignNetTest.Rec {
        final Map<String, TokenModel> tokens = new ConcurrentHashMap<>();
        volatile Fog fog;

        @Override public void onSceneSync(SceneModel s) {
            for (TokenModel t : s.getTokens()) tokens.put(t.getName(), t);
            super.onSceneSync(s);
        }
        @Override public void onTokenAdded(TokenModel t) { tokens.put(t.getName(), t); }
        @Override public void onTokenUpdated(TokenModel t) { tokens.put(t.getName(), t); }
        @Override public void onTokenRemoved(String id) { tokens.values().removeIf(t -> t.getId().equals(id)); }
        @Override public void onFogSync(Fog f) { fog = f; }
    }

    private static void waitFor(BooleanSupplier c, String what) throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        while (!c.getAsBoolean()) {
            if (System.currentTimeMillis() > end) fail("Timeout: " + what);
            Thread.sleep(20);
        }
    }

    private static TokenModel token(SceneModel s, String name, String owner, int floor) {
        TokenModel t = new TokenModel(name, null);
        t.setOwnerId(owner);
        t.setFloor(floor);
        s.addToken(t);
        return t;
    }

    @Test
    void playersOnlyReceiveTheirFloor() throws Exception {
        SceneModel scene = new SceneModel();
        int up = scene.addFloor("Cima", true).id;
        TokenModel lyra = token(scene, "Lyra", "ana", 0);
        token(scene, "Bento", "beto", up);
        token(scene, "Goblin", null, 0);
        token(scene, "Dragao", null, up);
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
            assertEquals(4, gm.tokens.size());
            assertEquals(Set.of("Lyra", "Goblin"), ana.tokens.keySet());
            assertEquals(Set.of("Bento", "Dragao"), beto.tokens.keySet());

            // ela nao sobe sozinha
            TokenModel mine = ana.tokens.get("Lyra");
            mine.setFloor(up);
            mine.setCurrentHp(9);
            anaC.sendUpdateToken(mine);
            waitFor(() -> Integer.valueOf(9).equals(gm.tokens.get("Lyra").getCurrentHp()), "o PV chega");
            assertEquals(0, gm.tokens.get("Lyra").getFloor());
            assertFalse(ana.tokens.containsKey("Dragao"));
            TokenModel fresh = new TokenModel("Novo", null);
            fresh.setFloor(up);
            anaC.sendAddToken(fresh);
            waitFor(() -> gm.tokens.containsKey("Novo"), "ela pode por um token");
            assertEquals(0, gm.tokens.get("Novo").getFloor(), "mas so no andar dela");
            gmC.sendRemoveToken(fresh.getId());
            waitFor(() -> !gm.tokens.containsKey("Novo"), "o mestre tirou");

            // o mestre leva: ela troca o que recebe, e o outro andar ve chegar
            TokenModel moved = gm.tokens.get("Lyra");
            moved.setFloor(up);
            gmC.sendUpdateToken(moved);
            waitFor(() -> ana.tokens.keySet().equals(Set.of("Lyra", "Bento", "Dragao")), "agora ela ve o andar de cima: " + ana.tokens.keySet());
            waitFor(() -> ana.tokens.get("Lyra").getFloor() == up, "e sabe que mudou de andar");
            waitFor(() -> beto.tokens.containsKey("Lyra"), "Beto ve ela chegar");
            assertFalse(beto.tokens.containsKey("Goblin"));

            // a neblina de um andar nao troca a do outro
            Fog fog = new Fog();
            fog.setFloor(up);
            fog.setEnabled(true);
            fog.setArea(0, 0, 2, 2, true);
            gmC.sendFog(fog);
            waitFor(() -> ana.fog != null, "a neblina chega");
            assertEquals(up, ana.fog.getFloor());
            Rec late = new Rec();
            GameClient lateC = new GameClient(late, null, "late");
            try {
                lateC.connect("localhost", server.getPort(), "Edu", false);
                waitFor(() -> late.scene != null, "Edu entrou");
                assertEquals(9, late.scene.fogAt(up).revealedCount());
                assertFalse(late.scene.getFog().isEnabled());
                assertEquals(Set.of("Lyra", "Bento", "Dragao"), late.tokens.keySet(), "sem token: vai com o grupo");
            } finally {
                lateC.disconnect();
            }
        } finally {
            gmC.disconnect();
            anaC.disconnect();
            betoC.disconnect();
            server.stop();
        }
    }
}
