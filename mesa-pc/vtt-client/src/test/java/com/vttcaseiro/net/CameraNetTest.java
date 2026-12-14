package com.vttcaseiro.net;

import com.vttcaseiro.model.SceneModel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** "Olhem aqui" puxa a tela uma vez; fora isso, ajustar o mapa de um nunca mexe no dos outros. */
class CameraNetTest {

    static class CamRecorder extends GameServerSecurityTest.Recorder {
        final List<String> pulls = new CopyOnWriteArrayList<>();
        final List<String> pings = new CopyOnWriteArrayList<>();

        @Override public void onMapPull(String p, double x, double y) { pulls.add(p + "@" + (int) x + "," + (int) y); }
        @Override public void onMapPing(String p, double x, double y) { pings.add(p); }
    }

    private static void waitFor(BooleanSupplier c, String what) throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        while (!c.getAsBoolean()) {
            if (System.currentTimeMillis() > end) fail("Timeout: " + what);
            Thread.sleep(20);
        }
    }

    @Test
    void soOMestrePuxaATela() throws Exception {
        GameServer server = new GameServer(0, new SceneModel());
        server.start();
        CamRecorder gm = new CamRecorder();
        CamRecorder ana = new CamRecorder();
        CamRecorder beto = new CamRecorder();
        GameClient gmC = new GameClient(gm, null, "gm");
        GameClient anaC = new GameClient(ana, null, "ana");
        GameClient betoC = new GameClient(beto, null, "beto");
        try {
            gmC.connect("localhost", server.getPort(), "Mestre", true);
            anaC.connect("localhost", server.getPort(), "Ana", false);
            betoC.connect("localhost", server.getPort(), "Beto", false);
            waitFor(() -> gm.scene != null && ana.scene != null && beto.scene != null, "entraram");

            gmC.sendMapPull(300, 400);
            waitFor(() -> !ana.pulls.isEmpty() && !beto.pulls.isEmpty(), "todos puxados");
            assertEquals("Mestre@300,400", ana.pulls.get(0));

            anaC.sendMapPull(10, 10); // jogador nao puxa ninguem: vira ping comum
            waitFor(() -> !beto.pings.isEmpty(), "ping da Ana");
            assertEquals(1, beto.pulls.size(), "Beto não foi puxado pela Ana");
        } finally {
            gmC.disconnect();
            anaC.disconnect();
            betoC.disconnect();
            server.stop();
        }
    }

    /** Uma versao antiga do mestre ainda manda a trava: o servidor nao repassa nem guarda pra quem entra depois. */
    @Test
    void travaDeCameraDeVersaoAntigaNaoPassa() throws Exception {
        GameServer server = new GameServer(0, new SceneModel(), null, null, "mestre");
        server.start();
        WebGateway gateway = new WebGateway(0, server.getPort(), null);
        gateway.start();
        try (WebGatewayTest.WsClient gm = new WebGatewayTest.WsClient(gateway.getPort());
             WebGatewayTest.WsClient ana = new WebGatewayTest.WsClient(gateway.getPort())) {
            waitFor(() -> gm.got.stream().anyMatch(s -> s.contains("\"challenge\"")), "desafio");
            String challenge = com.google.gson.JsonParser.parseString(gm.got.stream().filter(s -> s.contains("\"challenge\""))
                    .findFirst().orElseThrow()).getAsJsonObject().get("challenge").getAsString();
            gm.send("{\"type\":\"hello\",\"player\":\"Mestre\",\"playerId\":\"gm\",\"isGm\":true,\"protocolVersion\":3,\"masterProof\":\""
                    + PasswordProof.prove("mestre", challenge) + "\"}");
            ana.send("{\"type\":\"hello\",\"player\":\"Ana\",\"playerId\":\"ana\",\"isGm\":false,\"protocolVersion\":3}");
            waitFor(() -> gm.got.stream().anyMatch(s -> s.contains("\"scene_sync\""))
                    && ana.got.stream().anyMatch(s -> s.contains("\"scene_sync\"")), "entraram");
            gm.send("{\"type\":\"camera_lock\",\"locked\":true,\"x\":500,\"y\":600,\"zoom\":1.5}");
            gm.send("{\"type\":\"map_ping\",\"pull\":true,\"x\":1,\"y\":2}"); // depois da trava: se este chegou, ela teria chegado
            waitFor(() -> ana.got.stream().anyMatch(s -> s.contains("\"map_ping\"")), "puxada");
            try (WebGatewayTest.WsClient carla = new WebGatewayTest.WsClient(gateway.getPort())) {
                carla.send("{\"type\":\"hello\",\"player\":\"Carla\",\"playerId\":\"carla\",\"isGm\":false,\"protocolVersion\":3}");
                waitFor(() -> carla.got.stream().anyMatch(s -> s.contains("\"presence\"")), "Carla entrou");
                Thread.sleep(150);
                for (WebGatewayTest.WsClient c : List.of(ana, carla)) {
                    assertTrue(c.got.stream().filter(s -> s.contains("\"camera_lock\"")).noneMatch(s -> s.contains("600")), "ninguem travado");
                }
            }
        } finally {
            gateway.stop();
            server.stop();
        }
    }
}
