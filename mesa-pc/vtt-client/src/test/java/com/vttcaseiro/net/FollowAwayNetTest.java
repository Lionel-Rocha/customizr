package com.vttcaseiro.net;

import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** Pela rede: quem segue anda junto (decidido na mesa do mestre) e o /ausente aparece pra todos. */
class FollowAwayNetTest {

    static class Rec extends GameServerSecurityTest.Recorder {
        final Map<String, double[]> pos = new ConcurrentHashMap<>();
        volatile List<NetMessage.PlayerInfo> players = List.of();
        final Map<String, TokenModel> updated = new ConcurrentHashMap<>();

        @Override public void onSceneSync(SceneModel s) {
            for (TokenModel t : s.getTokens()) pos.put(t.getId(), new double[]{t.getX(), t.getY()});
            super.onSceneSync(s);
        }
        @Override public void onTokenMoved(String id, double x, double y) { pos.put(id, new double[]{x, y}); }
        @Override public void onPlayers(List<NetMessage.PlayerInfo> p) { players = List.copyOf(p); }
        @Override public void onTokenUpdated(TokenModel t) { updated.put(t.getId(), t); }
        final List<String> images = new java.util.concurrent.CopyOnWriteArrayList<>();
        @Override public void onChatImage(String p, String asset, String caption, String to) { images.add(asset + "|" + caption); }
    }

    private static void waitFor(BooleanSupplier c, String what) throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        while (!c.getAsBoolean()) {
            if (System.currentTimeMillis() > end) fail("Timeout: " + what);
            Thread.sleep(20);
        }
    }

    private static TokenModel token(SceneModel s, String name, String owner, double x) {
        TokenModel t = new TokenModel(name, null);
        t.setOwnerId(owner);
        t.setX(x);
        t.setY(0);
        s.addToken(t);
        return t;
    }

    private static boolean at(Rec r, TokenModel t, double x, double y) {
        double[] p = r.pos.get(t.getId());
        return p != null && p[0] == x && p[1] == y;
    }

    @Test
    void followersMoveAndAwayShows() throws Exception {
        SceneModel scene = new SceneModel();
        TokenModel lyra = token(scene, "Lyra", "ana", 0);
        TokenModel owl = token(scene, "Coruja", "ana", 70);
        TokenModel horse = token(scene, "Cavalo", null, 140); // do mestre, mas segue ela
        TokenModel spy = token(scene, "Espião", null, 300);
        spy.setHiddenFromPlayers(true);
        owl.setFollowingId(lyra.getId());
        horse.setFollowingId(lyra.getId());
        GameServer server = new GameServer(0, scene, null, null, "mestre");
        String smile = "ab".repeat(32) + ".png";
        server.setImageShortcuts(() -> List.of(new com.vttcaseiro.library.ImageShortcuts.Shortcut("risada", smile)));
        server.start();
        Rec gm = new Rec();
        Rec ana = new Rec();
        GameClient gmC = new GameClient(gm, null, "gm");
        GameClient anaC = new GameClient(ana, null, "ana");
        try {
            gmC.connect("localhost", server.getPort(), "Mestre", true, null, "mestre");
            anaC.connect("localhost", server.getPort(), "Ana", false);
            waitFor(() -> gm.scene != null && ana.scene != null, "entraram");

            anaC.sendMoveToken(lyra.getId(), 70, 70);
            waitFor(() -> at(gm, owl, 140, 70) && at(gm, horse, 210, 70), "os dois andam junto, pro mestre");
            waitFor(() -> at(ana, horse, 210, 70), "e pra ela (mesmo o cavalo sendo do mestre)");
            assertTrue(at(ana, owl, 140, 70));

            // ela nao consegue seguir quem esta escondido (mostraria pra onde ele vai)
            TokenModel mine = ana.scene.getTokens().stream().filter(t -> t.getId().equals(owl.getId())).findFirst().orElseThrow();
            mine.setFollowingId(spy.getId());
            mine.setCurrentHp(3);
            anaC.sendUpdateToken(mine);
            waitFor(() -> gm.updated.containsKey(owl.getId()) && Integer.valueOf(3).equals(gm.updated.get(owl.getId()).getCurrentHp()),
                    "o PV chega");
            assertEquals(lyra.getId(), gm.updated.get(owl.getId()).getFollowingId(), "continua seguindo a Lyra");

            // ausente: todos veem, com o recado; falar no chat tira
            anaC.sendAway(true, "volto em 5 min");
            waitFor(() -> gm.players.stream().anyMatch(p -> "Ana".equals(p.name) && p.away), "o mestre ve ela ausente");
            assertEquals("volto em 5 min", gm.players.stream().filter(p -> "Ana".equals(p.name)).findFirst().orElseThrow().awayNote);
            waitFor(() -> gm.chats.stream().anyMatch(c -> c.contains("Ana está ausente: volto em 5 min")), "aviso no chat");
            anaC.sendChat("Ana", "cheguei");
            waitFor(() -> gm.players.stream().anyMatch(p -> "Ana".equals(p.name) && !p.away), "falou: voltou");
            waitFor(() -> gm.chats.stream().anyMatch(c -> c.contains("Ana voltou.")), "aviso de volta");

            // atalho de imagem do mestre: vale pra quem nao tem o seu (navegador tambem)
            anaC.sendChat("Ana", "boa ::risada::");
            waitFor(() -> gm.images.contains(smile + "|boa"), "virou a imagem do atalho: " + gm.images);
        } finally {
            gmC.disconnect();
            anaC.disconnect();
            server.stop();
        }
    }
}
