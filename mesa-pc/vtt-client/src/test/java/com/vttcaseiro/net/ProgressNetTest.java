package com.vttcaseiro.net;

import com.vttcaseiro.model.Campaign;
import com.vttcaseiro.model.ProgressTracker;
import com.vttcaseiro.model.SceneModel;
import org.junit.jupiter.api.Test;

import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** Relogios e desafios pela rede: o jogador e o navegador so recebem o que o mestre liberou. */
class ProgressNetTest {

    private static void waitFor(BooleanSupplier c, String what) throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        while (!c.getAsBoolean()) {
            if (System.currentTimeMillis() > end) fail("Timeout: " + what);
            Thread.sleep(20);
        }
    }

    @Test
    void hiddenProgressNeverLeavesTheServer() throws Exception {
        GameServer server = new GameServer(0, new SceneModel(), null, null, "mestre");
        server.start();
        WebGateway gateway = new WebGateway(0, server.getPort(), null);
        gateway.start();
        Campaign campaign = new Campaign();
        ProgressTracker hidden = new ProgressTracker(ProgressTracker.Kind.CLOCK, "SEGREDO-RELOGIO");
        ProgressTracker shown = new ProgressTracker(ProgressTracker.Kind.CHALLENGE, "Fuga");
        shown.visible = true;
        shown.setDc(17);
        shown.setGmNotes("SEGREDO-NOTA");
        shown.addResult("Ana", true, "escalou");
        campaign.getProgress().add(hidden);
        campaign.getProgress().add(shown);
        CampaignNetTest.Rec gm = new CampaignNetTest.Rec();
        CampaignNetTest.Rec ana = new CampaignNetTest.Rec();
        GameClient gmC = new GameClient(gm, null, "gm");
        GameClient anaC = new GameClient(ana, null, "ana");
        WebGatewayTest.WsClient web = null;
        try {
            gmC.connect("localhost", server.getPort(), "Mestre", true, null, "mestre");
            waitFor(() -> gm.scene != null, "mestre entrou");
            anaC.connect("localhost", server.getPort(), "Ana", false);
            waitFor(() -> ana.scene != null, "Ana entrou");
            gmC.sendCampaign(campaign);
            waitFor(() -> !ana.campaigns.isEmpty(), "Ana recebeu");
            Campaign got = ana.campaigns.get(ana.campaigns.size() - 1);
            assertEquals(1, got.getProgress().size());
            ProgressTracker t = got.getProgress().get(0);
            assertEquals("Fuga", t.getName());
            assertEquals(1, t.successes());
            assertEquals(0, t.getDc());
            assertEquals("", t.getGmNotes());

            web = new WebGatewayTest.WsClient(gateway.getPort());
            final WebGatewayTest.WsClient w = web;
            waitFor(() -> w.got.stream().anyMatch(s -> s.contains("\"challenge\"")), "desafio");
            w.send("{\"type\":\"hello\",\"player\":\"Caio\",\"playerId\":\"web-caio\",\"isGm\":false,\"protocolVersion\":3}");
            waitFor(() -> w.got.stream().anyMatch(s -> s.contains("campaign_sync") && s.contains("Fuga")), "o navegador recebe");
            assertTrue(w.got.stream().noneMatch(s -> s.contains("SEGREDO")), "nem o nome nem a nota escondidos");

            // um jogador nao muda nada, mesmo mandando a campanha direto
            got.getProgress().get(0).addResult("Ana", true, "TRAPACA");
            anaC.sendCampaign(got);
            int before = ana.campaigns.size();
            campaign.getProgress().get(0).visible = true;
            gmC.sendCampaign(campaign);
            waitFor(() -> ana.campaigns.size() > before, "a proxima versao do mestre");
            assertEquals(2, ana.campaigns.get(ana.campaigns.size() - 1).getProgress().size(), "agora o relogio foi liberado");
            assertTrue(gm.campaigns.stream().flatMap(c -> c.getProgress().stream()).allMatch(p -> p.successes() < 2));
            assertTrue(ana.campaigns.stream().filter(c -> c != got).flatMap(c -> c.getProgress().stream()).allMatch(p -> p.successes() < 2));
        } finally {
            if (web != null) web.close();
            gmC.disconnect();
            anaC.disconnect();
            gateway.stop();
            server.stop();
        }
    }
}
