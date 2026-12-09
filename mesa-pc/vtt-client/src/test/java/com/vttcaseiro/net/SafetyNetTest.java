package com.vttcaseiro.net;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.vttcaseiro.model.SceneModel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** Pausa e limites: chega pra quem precisa e nada diz quem pediu. */
class SafetyNetTest {

    static class Rec extends CampaignNetTest.Rec {
        final List<Boolean> pauses = new CopyOnWriteArrayList<>();
        final List<NetMessage.LimitRequest> limits = new CopyOnWriteArrayList<>();

        @Override public void onTablePause(boolean on) { pauses.add(on); }
        @Override public void onLimit(NetMessage.LimitRequest r) { limits.add(r); }

        boolean last() { return !pauses.isEmpty() && pauses.get(pauses.size() - 1); }
    }

    private static void waitFor(BooleanSupplier c, String what) throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        while (!c.getAsBoolean()) {
            if (System.currentTimeMillis() > end) fail("Timeout: " + what);
            Thread.sleep(20);
        }
    }

    private static WebGatewayTest.WsClient web(WebGateway gateway, String name, boolean gm, boolean spectator) throws Exception {
        WebGatewayTest.WsClient w = new WebGatewayTest.WsClient(gateway.getPort());
        waitFor(() -> w.got.stream().anyMatch(s -> s.contains("\"challenge\"")), "desafio");
        w.send("{\"type\":\"hello\",\"player\":\"" + name + "\",\"playerId\":\"web-" + name + "\",\"isGm\":" + gm
                + ",\"spectator\":" + spectator + ",\"protocolVersion\":3}");
        waitFor(() -> w.got.stream().anyMatch(s -> s.contains("\"scene_sync\"")), name + " entrou");
        return w;
    }

    private static List<JsonObject> got(WebGatewayTest.WsClient w, String type) {
        return w.got.stream().map(s -> JsonParser.parseString(s).getAsJsonObject())
                .filter(o -> type.equals(o.get("type").getAsString())).toList();
    }

    @Test
    void nothingSaysWhoAsked() throws Exception {
        GameServer server = new GameServer(0, new SceneModel());
        server.start();
        WebGateway gateway = new WebGateway(0, server.getPort(), null);
        gateway.start();
        Rec ana = new Rec();
        Rec beto = new Rec();
        GameClient anaC = new GameClient(ana, null, "ana");
        GameClient betoC = new GameClient(beto, null, "beto");
        WebGatewayTest.WsClient gm = null;
        WebGatewayTest.WsClient watcher = null;
        WebGatewayTest.WsClient late = null;
        try {
            anaC.connect("localhost", server.getPort(), "Ana", false);
            waitFor(() -> ana.pauses.size() == 1, "quem entra fica sabendo como esta");
            assertFalse(ana.last());
            NetMessage.LimitRequest r = new NetMessage.LimitRequest();
            r.kind = "VEIL";
            r.text = "aranhas";
            r.key = "chave-de-teste-0001";
            anaC.sendLimit(r);
            waitFor(() -> ana.chats.stream().anyMatch(c -> c.contains("Nenhum mestre")), "avisa que nao tem mestre");

            gm = web(gateway, "Mestra", true, false);
            final WebGatewayTest.WsClient g = gm;
            watcher = web(gateway, "Duda", false, true);
            betoC.connect("localhost", server.getPort(), "Beto", false);
            waitFor(() -> beto.scene != null, "Beto entrou");

            // limite: so o mestre recebe, e a mensagem inteira e so o pedido
            g.got.clear();
            anaC.sendLimit(r);
            waitFor(() -> got(g, "limit").size() == 1, "o mestre recebe");
            JsonObject raw = got(g, "limit").get(0);
            assertEquals(Set.of("type", "limit"), raw.keySet(), raw.toString());
            assertEquals(Set.of("remove", "kind", "text", "key"), raw.getAsJsonObject("limit").keySet());
            watcher.send("{\"type\":\"limit\",\"limit\":{\"kind\":\"LINE\",\"text\":\"x\",\"key\":\"chave-de-teste-0002\"}}");
            // um cliente mexido tenta por o proprio nome: o servidor joga fora
            WebGatewayTest.WsClient changed = web(gateway, "Caio", false, false);
            try {
                g.got.clear();
                changed.send("{\"type\":\"limit\",\"player\":\"Caio\",\"playerId\":\"web-Caio\",\"text\":\"Caio\","
                        + "\"limit\":{\"kind\":\"LINE\",\"text\":\"y\",\"key\":\"chave-de-teste-0003\",\"player\":\"Caio\"}}");
                waitFor(() -> got(g, "limit").size() == 1, "chega limpo");
                assertFalse(got(g, "limit").get(0).toString().contains("Caio"));
            } finally {
                changed.close();
            }
            assertTrue(beto.limits.isEmpty() && ana.limits.isEmpty(), "jogador nunca recebe o pedido nem a chave");

            // pausa: todos veem, sem nome; espectador nao pede; jogador nao volta; o mestre volta
            watcher.send("{\"type\":\"table_pause\",\"locked\":true}");
            g.got.clear();
            anaC.sendTablePause(true);
            waitFor(() -> beto.last() && ana.last(), "todos veem");
            waitFor(() -> got(g, "table_pause").size() == 1, "o mestre tambem");
            assertEquals(Set.of("type", "locked"), got(g, "table_pause").get(0).keySet());
            int before = beto.pauses.size();
            betoC.sendTablePause(true);
            betoC.sendTablePause(false);
            late = web(gateway, "Edu", false, false);
            final WebGatewayTest.WsClient l = late;
            waitFor(() -> got(l, "table_pause").stream().anyMatch(o -> o.get("locked").getAsBoolean()), "quem entra depois ve");
            assertEquals(before, beto.pauses.size(), "pedir de novo ou tentar voltar nao muda nada");
            g.send("{\"type\":\"table_pause\",\"locked\":false}");
            waitFor(() -> !beto.last() && !ana.last(), "o mestre continua");
            waitFor(() -> got(g, "table_pause").size() >= 2, "o mestre ve a volta"); // a tela do mestre pode chegar depois
            assertEquals(2, got(g, "table_pause").size());
        } finally {
            if (gm != null) gm.close();
            if (watcher != null) watcher.close();
            if (late != null) late.close();
            anaC.disconnect();
            betoC.disconnect();
            gateway.stop();
            server.stop();
        }
    }
}
