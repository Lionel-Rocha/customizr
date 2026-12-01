package com.vttcaseiro.net;

import com.vttcaseiro.model.GmRequest;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** O servidor so deixa passar pro mestre o pedido de reacao do token do proprio jogador (programa e navegador). */
class ReactionNetTest {

    private static void waitFor(BooleanSupplier c, String what) throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        while (!c.getAsBoolean()) {
            if (System.currentTimeMillis() > end) fail("Timeout esperando: " + what);
            Thread.sleep(20);
        }
    }

    @Test
    void onlyTheOwnerCanAsk() throws Exception {
        SceneModel scene = new SceneModel();
        TokenModel lyra = new TokenModel("Lyra", null);
        lyra.setOwnerId("ana");
        TokenModel web = new TokenModel("Web", null);
        web.setOwnerId("web-beto");
        TokenModel hidden = new TokenModel("Oculto", null);
        hidden.setOwnerId("ana");
        hidden.setHiddenFromPlayers(true);
        for (TokenModel t : List.of(lyra, web, hidden)) scene.addToken(t);
        scene.getEncounter().setActive(true);
        scene.getEncounter().setRound(1);
        scene.getEncounter().setCurrentTokenId(lyra.getId());
        GameServer server = new GameServer(0, scene, null, null, "mestre");
        server.start();
        WebGateway gateway = new WebGateway(0, server.getPort(), null);
        gateway.start();
        GmRequestNetTest.Rec gm = new GmRequestNetTest.Rec();
        GmRequestNetTest.Rec ana = new GmRequestNetTest.Rec();
        GameClient gmC = new GameClient(gm, null, "gm");
        GameClient anaC = new GameClient(ana, null, "ana");
        WebGatewayTest.WsClient beto = null;
        try {
            gmC.connect("localhost", server.getPort(), "Mestre", true, null, "mestre");
            anaC.connect("localhost", server.getPort(), "Ana", false);
            waitFor(() -> gm.scene != null && ana.scene != null, "todos entraram");

            anaC.sendGmRequest(GmRequest.reaction(lyra.getId(), true));
            waitFor(() -> gm.requests.contains("Ana:reaction:1:null"), "a reacao dela chega no mestre");
            anaC.sendGmRequest(GmRequest.reaction(web.getId(), true));
            anaC.sendGmRequest(GmRequest.reaction(hidden.getId(), true));
            anaC.sendGmRequest(GmRequest.reaction("nao-existe", true));
            waitFor(() -> ana.chats.stream().filter(c -> c.contains("reação dos seus tokens")).count() == 3, "tres recusas");
            assertEquals(1, gm.requests.size(), gm.requests.toString());

            beto = new WebGatewayTest.WsClient(gateway.getPort());
            final WebGatewayTest.WsClient b = beto;
            waitFor(() -> b.got.stream().anyMatch(s -> s.contains("\"challenge\"")), "desafio");
            b.send("{\"type\":\"hello\",\"player\":\"Beto\",\"playerId\":\"web-beto\",\"isGm\":false,\"protocolVersion\":3}");
            waitFor(() -> b.got.stream().anyMatch(s -> s.contains("\"scene_sync\"")), "Beto entrou");
            b.send("{\"type\":\"web_reaction\",\"tokenId\":\"" + lyra.getId() + "\",\"used\":true}");
            b.send("{\"type\":\"gm_request\",\"gmRequest\":{\"kind\":\"reaction\",\"tokenIds\":[\"" + lyra.getId() + "\"],\"amount\":1}}");
            b.send("{\"type\":\"web_reaction\",\"tokenId\":\"" + web.getId() + "\",\"used\":true}");
            waitFor(() -> gm.requests.stream().anyMatch(r -> r.startsWith("Beto:reaction:1")), "a reacao dele chega no mestre");
            assertEquals(2, gm.requests.size(), "nem fucando nos dados ele muda a dos outros: " + gm.requests);
        } finally {
            if (beto != null) beto.close();
            gmC.disconnect();
            anaC.disconnect();
            gateway.stop();
            server.stop();
        }
    }
}
