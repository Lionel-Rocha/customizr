package com.vttcaseiro.net;

import com.vttcaseiro.model.Campaign;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.SessionPlan;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** Resposta da proxima sessao pela rede: o servidor diz quem respondeu, e todos recebem o resultado. */
class SessionAnswerNetTest {

    static class Rec extends CampaignNetTest.Rec {
        final List<NetMessage.SessionAnswer> answers = new CopyOnWriteArrayList<>();

        @Override public void onSessionAnswer(NetMessage.SessionAnswer a) { answers.add(a); }
    }

    private static void waitFor(BooleanSupplier c, String what) throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        while (!c.getAsBoolean()) {
            if (System.currentTimeMillis() > end) fail("Timeout: " + what);
            Thread.sleep(20);
        }
    }

    private static NetMessage.SessionAnswer answer(SessionPlan plan, String value) {
        NetMessage.SessionAnswer a = new NetMessage.SessionAnswer();
        a.planId = plan.getId();
        a.optionId = plan.getOptions().get(0).id;
        a.answer = value;
        a.playerId = "beto"; // tentando responder por outra pessoa
        a.player = "Beto";
        return a;
    }

    @Test
    void theServerSaysWhoAnsweredAndEveryoneSeesIt() throws Exception {
        GameServer server = new GameServer(0, new SceneModel(), null, null, "mestre");
        server.start();
        WebGateway gateway = new WebGateway(0, server.getPort(), null);
        gateway.start();
        Campaign campaign = new Campaign();
        SessionPlan plan = campaign.getNextSession();
        plan.addOption(1_800_000_000_000L);
        Rec gm = new Rec();
        Rec ana = new Rec();
        GameClient gmC = new GameClient(gm, null, "gm");
        GameClient anaC = new GameClient(ana, null, "ana");
        WebGatewayTest.WsClient web = null;
        WebGatewayTest.WsClient watcher = null;
        try {
            anaC.connect("localhost", server.getPort(), "Ana", false);
            waitFor(() -> ana.scene != null, "Ana entrou");
            anaC.sendSessionAnswer(answer(plan, SessionPlan.YES));
            waitFor(() -> ana.chats.stream().anyMatch(c -> c.contains("Nenhum mestre")), "avisa que nao tem mestre");

            gmC.connect("localhost", server.getPort(), "Mestre", true, null, "mestre");
            waitFor(() -> gm.scene != null, "mestre entrou");
            gmC.sendCampaign(campaign);
            waitFor(() -> !ana.campaigns.isEmpty(), "Ana recebeu as datas");

            anaC.sendSessionAnswer(answer(plan, SessionPlan.YES));
            waitFor(() -> gm.answers.size() == 1, "a resposta chega no mestre");
            NetMessage.SessionAnswer got = gm.answers.get(0);
            assertEquals("ana", got.playerId, "quem responde e quem esta conectado");
            assertEquals("Ana", got.player);
            assertTrue(plan.answer(got.planId, got.optionId, got.playerId, got.player, got.answer));
            gmC.sendCampaign(campaign);
            waitFor(() -> !ana.campaigns.get(ana.campaigns.size() - 1).getNextSession().waitingFor("ana"), "Ana ve a resposta dela");

            web = new WebGatewayTest.WsClient(gateway.getPort());
            final WebGatewayTest.WsClient w = web;
            waitFor(() -> w.got.stream().anyMatch(s -> s.contains("\"challenge\"")), "desafio");
            w.send("{\"type\":\"hello\",\"player\":\"Caio\",\"playerId\":\"web-caio\",\"isGm\":false,\"protocolVersion\":3}");
            waitFor(() -> w.got.stream().anyMatch(s -> s.contains("campaign_sync") && s.contains("nextSession")), "o navegador recebe as datas");
            w.send("{\"type\":\"session_answer\",\"sessionAnswer\":{\"planId\":\"" + plan.getId() + "\",\"optionId\":\""
                    + plan.getOptions().get(0).id + "\",\"answer\":\"NO\",\"playerId\":\"ana\",\"player\":\"Ana\"}}");
            waitFor(() -> gm.answers.size() == 2, "a resposta do navegador chega");
            assertEquals("web-caio", gm.answers.get(1).playerId);
            assertEquals("Caio", gm.answers.get(1).player);

            watcher = new WebGatewayTest.WsClient(gateway.getPort());
            final WebGatewayTest.WsClient s = watcher;
            waitFor(() -> s.got.stream().anyMatch(m -> m.contains("\"challenge\"")), "desafio");
            s.send("{\"type\":\"hello\",\"player\":\"Duda\",\"playerId\":\"web-duda\",\"isGm\":false,\"spectator\":true,\"protocolVersion\":3}");
            waitFor(() -> s.got.stream().anyMatch(m -> m.contains("\"scene_sync\"")), "Duda entrou");
            s.send("{\"type\":\"session_answer\",\"sessionAnswer\":{\"planId\":\"" + plan.getId() + "\",\"optionId\":\""
                    + plan.getOptions().get(0).id + "\",\"answer\":\"YES\"}}");
            anaC.sendSessionAnswer(answer(plan, SessionPlan.MAYBE));
            waitFor(() -> gm.answers.size() >= 3, "a proxima resposta da Ana");
            Thread.sleep(200);
            assertEquals(3, gm.answers.size(), "quem so assiste nao responde");
            assertTrue(gm.answers.stream().noneMatch(a -> "web-duda".equals(a.playerId)));
            assertTrue(ana.answers.isEmpty(), "a resposta so vai pro mestre");
        } finally {
            if (web != null) web.close();
            if (watcher != null) watcher.close();
            gmC.disconnect();
            anaC.disconnect();
            gateway.stop();
            server.stop();
        }
    }
}
