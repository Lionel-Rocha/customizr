package com.vttcaseiro.net;

import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import org.junit.jupiter.api.Test;

import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** Forma e invocacao pela rede: so o mestre muda. */
class FormNetTest {

    private static void waitFor(BooleanSupplier c, String what) throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        while (!c.getAsBoolean()) {
            if (System.currentTimeMillis() > end) fail("Timeout: " + what);
            Thread.sleep(20);
        }
    }

    @Test
    void playersCannotChangeFormsOrSummons() throws Exception {
        SceneModel scene = new SceneModel();
        TokenModel lyra = new TokenModel("Lyra", null);
        lyra.setOwnerId("ana");
        lyra.setForm("bear", true);
        lyra.setSummoner("druida", true);
        scene.addToken(lyra);
        GameServer server = new GameServer(0, scene, null, null, "mestre");
        server.start();
        CampaignNetTest.Rec ana = new CampaignNetTest.Rec();
        // o servidor usa uma copia da cena: confere pelo que o mestre recebe
        java.util.Map<String, TokenModel> seen = new java.util.concurrent.ConcurrentHashMap<>();
        CampaignNetTest.Rec gm = new CampaignNetTest.Rec() {
            @Override public void onTokenUpdated(TokenModel t) { seen.put(t.getId(), t); }
            @Override public void onTokenAdded(TokenModel t) { seen.put(t.getId(), t); }
        };
        GameClient gmC = new GameClient(gm, null, "gm");
        GameClient anaC = new GameClient(ana, null, "ana");
        try {
            anaC.connect("localhost", server.getPort(), "Ana", false);
            gmC.connect("localhost", server.getPort(), "Mestre", true, null, "mestre");
            waitFor(() -> ana.scene != null && gm.scene != null, "entraram");
            TokenModel mine = ana.scene.findToken(lyra.getId()).orElseThrow();
            assertEquals("bear", mine.getFormId());
            mine.setForm("dragon", false);
            mine.setSummoner(null, false);
            mine.setCurrentHp(7);
            anaC.sendUpdateToken(mine);
            waitFor(() -> seen.containsKey(lyra.getId()), "a mudanca chega");
            TokenModel now = seen.get(lyra.getId());
            assertEquals(7, now.getCurrentHp(), "o PV ela pode mudar");
            assertEquals("bear", now.getFormId());
            assertTrue(now.isFormKeepsMind());
            assertEquals("druida", now.getSummonerId());

            TokenModel fresh = new TokenModel("Novo", null);
            fresh.setForm("dragon", false);
            fresh.setSummoner(lyra.getId(), false);
            anaC.sendAddToken(fresh);
            waitFor(() -> seen.containsKey(fresh.getId()), "ela pode por um token dela");
            assertNull(seen.get(fresh.getId()).getFormId());
            assertNull(seen.get(fresh.getId()).getSummonerId());
        } finally {
            anaC.disconnect();
            gmC.disconnect();
            server.stop();
        }
    }
}
