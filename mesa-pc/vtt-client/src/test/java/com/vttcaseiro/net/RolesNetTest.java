package com.vttcaseiro.net;

import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** O mestre faz alguem co-mestre, jogador ou espectador: vale na hora e nas proximas vezes que a pessoa entrar. */
class RolesNetTest {

    private static void waitFor(BooleanSupplier c, String what) throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        while (!c.getAsBoolean()) {
            if (System.currentTimeMillis() > end) fail("Timeout: " + what);
            Thread.sleep(20);
        }
    }

    static class PosRec extends Priority3NetTest.Rec {
        final java.util.Map<String, Double> x = new java.util.concurrent.ConcurrentHashMap<>();
        @Override public void onTokenMoved(String id, double nx, double ny) { x.put(id, nx); }
    }

    private static boolean sees(Priority3NetTest.Rec r, String name) {
        SceneModel s = r.scene;
        return s != null && s.getTokens().stream().anyMatch(t -> name.equals(t.getName()));
    }

    @Test
    void masterMakesCoMasterThenSpectatorAndItSticks(@TempDir Path dir) throws Exception {
        SceneModel scene = new SceneModel();
        TokenModel goblin = new TokenModel("Goblin", null);
        goblin.setHiddenFromPlayers(true);
        goblin.setX(100);
        goblin.setY(100);
        scene.addToken(goblin);

        GameServer server = new GameServer(0, scene, null, "senha", "mestre");
        server.setPlayerKeysFile(dir.resolve("jogadores.json"));
        server.start();
        PosRec gm = new PosRec();
        Priority3NetTest.Rec ana = new Priority3NetTest.Rec();
        Priority3NetTest.Rec ze = new Priority3NetTest.Rec();
        GameClient gmC = new GameClient(gm, null, "gm");
        GameClient anaC = new GameClient(ana, null, "ana");
        GameClient zeC = new GameClient(ze, null, "ze");
        GameClient again = null;
        try {
            gmC.connect("localhost", server.getPort(), "Mestre", true, "senha", "mestre");
            anaC.connect("localhost", server.getPort(), "Ana", false, "senha", null);
            zeC.connect("localhost", server.getPort(), "Zé", false, "senha", null);
            waitFor(() -> gm.scene != null && ana.scene != null && ze.scene != null, "conectados");
            assertFalse(sees(ana, "Goblin"), "jogadora nao ve o goblin escondido");

            // co-mestre: ve o escondido e mexe em token sem dono
            gmC.sendSetRole("ana", "mestre");
            waitFor(() -> anaC.getSession().gm(), "Ana virou co-mestre");
            waitFor(() -> sees(ana, "Goblin"), "co-mestre ve o goblin");
            anaC.sendMoveToken(goblin.getId(), 300, 300);
            waitFor(() -> Double.valueOf(300).equals(gm.x.get(goblin.getId())), "co-mestre moveu o goblin " + ana.chats);
            assertTrue(gm.chats.stream().anyMatch(c -> c.contains("Ana agora é co-mestre")), gm.chats.toString());

            // co-mestre nao muda o papel de ninguem
            anaC.sendSetRole("ze", "mestre");
            anaC.sendSetRole("gm", "espectador");
            waitFor(() -> ana.chats.stream().filter(c -> c.contains("Só o mestre (com a senha de mestre)")).count() >= 2, "recusas");
            assertFalse(zeC.getSession().gm());
            assertTrue(gmC.getSession().gm());

            // espectador: so assiste
            gmC.sendSetRole("ana", "espectador");
            waitFor(() -> anaC.getSession().spectator() && !anaC.getSession().gm(), "Ana virou espectadora");
            anaC.sendMoveToken(goblin.getId(), 500, 500);
            waitFor(() -> ana.chats.stream().anyMatch(c -> c.contains("assistindo")), "recusa do espectador");
            assertEquals(300, gm.x.get(goblin.getId()), 0.01);

            // volta como espectadora, mesmo pedindo pra ser jogadora
            anaC.disconnect();
            Priority3NetTest.Rec ana2 = new Priority3NetTest.Rec();
            again = new GameClient(ana2, null, "ana");
            again.connect("localhost", server.getPort(), "Ana", false, "senha", null);
            waitFor(() -> ana2.scene != null, "Ana voltou");
            assertTrue(again.getSession().spectator(), "o papel ficou guardado");

            // mestre devolve: jogadora de novo
            gmC.sendSetRole("ana", "jogador");
            GameClient back = again;
            waitFor(() -> !back.getSession().spectator() && !back.getSession().gm(), "jogadora de novo");
        } finally {
            gmC.disconnect();
            anaC.disconnect();
            zeC.disconnect();
            if (again != null) again.disconnect();
            server.stop();
        }

        // outro servidor com a mesma pasta le os papeis gravados
        GameServer reopened = new GameServer(0, new SceneModel(), null, "senha", "mestre");
        reopened.setPlayerKeysFile(dir.resolve("jogadores.json"));
        assertNull(reopened.roleOf("ana"), "voltou a jogadora: nada guardado");
    }

    @Test
    void savedCoMasterComesBackAsCoMaster(@TempDir Path dir) throws Exception {
        GameServer server = new GameServer(0, new SceneModel(), null, "senha", "mestre");
        server.setPlayerKeysFile(dir.resolve("jogadores.json"));
        server.start();
        Priority3NetTest.Rec gm = new Priority3NetTest.Rec();
        GameClient gmC = new GameClient(gm, null, "gm");
        try {
            gmC.connect("localhost", server.getPort(), "Mestre", true, "senha", "mestre");
            waitFor(() -> gm.scene != null, "mestre conectado");
            gmC.sendSetRole("bia", "mestre"); // fora da mesa: fica guardado
            waitFor(() -> gm.chats.stream().anyMatch(c -> c.contains("já entra como co-mestre")), "guardado");
        } finally {
            gmC.disconnect();
            server.stop();
        }
        GameServer reopened = new GameServer(0, new SceneModel(), null, "senha", "mestre");
        reopened.setPlayerKeysFile(dir.resolve("jogadores.json"));
        reopened.start();
        Priority3NetTest.Rec bia = new Priority3NetTest.Rec();
        GameClient biaC = new GameClient(bia, null, "bia");
        try {
            assertEquals("mestre", reopened.roleOf("bia"));
            biaC.connect("localhost", reopened.getPort(), "Bia", false, "senha", null);
            waitFor(() -> bia.scene != null, "Bia entrou");
            assertTrue(biaC.getSession().gm(), "entrou como co-mestre sem a senha de mestre");
        } finally {
            biaC.disconnect();
            reopened.stop();
        }
    }
}
