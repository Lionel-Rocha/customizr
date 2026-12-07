package com.vttcaseiro.net;

import com.vttcaseiro.model.SceneModel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** Lista de cenas do mestre (as que nao estao escondidas) pros jogadores: sempre visivel, mesmo fechadas. */
class SceneListNetTest {

    static class ListRecorder extends GameServerSecurityTest.Recorder {
        final List<List<String>> lists = new CopyOnWriteArrayList<>();

        @Override public void onSceneList(List<String> names) { lists.add(names); }
    }

    private static void waitFor(BooleanSupplier c, String what) throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        while (!c.getAsBoolean()) {
            if (System.currentTimeMillis() > end) fail("Timeout: " + what);
            Thread.sleep(20);
        }
    }

    @Test
    void playersGetTheMastersSceneList() throws Exception {
        GameServer server = new GameServer(0, new SceneModel());
        server.start();
        ListRecorder gm = new ListRecorder();
        ListRecorder ana = new ListRecorder();
        GameClient gmC = new GameClient(gm, null, "gm");
        GameClient anaC = new GameClient(ana, null, "ana");
        GameClient betoC = null;
        try {
            gmC.connect("localhost", server.getPort(), "Mestre", true);
            anaC.connect("localhost", server.getPort(), "Ana", false);
            waitFor(() -> gm.scene != null && ana.scene != null, "entraram");

            gmC.sendSceneList(List.of("Taverna", "Floresta"));
            waitFor(() -> !ana.lists.isEmpty(), "lista chegou na Ana");
            assertEquals(List.of("Taverna", "Floresta"), ana.lists.get(0));

            anaC.sendSceneList(List.of("Cena falsa")); // jogador nao manda lista
            Thread.sleep(200);
            assertEquals(1, ana.lists.size());

            // quem entra depois ja recebe a lista
            ListRecorder beto = new ListRecorder();
            betoC = new GameClient(beto, null, "beto");
            betoC.connect("localhost", server.getPort(), "Beto", false);
            waitFor(() -> !beto.lists.isEmpty(), "Beto recebeu a lista");
            assertEquals(List.of("Taverna", "Floresta"), beto.lists.get(0));
            assertTrue(gm.lists.isEmpty(), "o mestre nao recebe a propria lista");
        } finally {
            gmC.disconnect();
            anaC.disconnect();
            if (betoC != null) betoC.disconnect();
            server.stop();
        }
    }
}
