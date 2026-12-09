package com.vttcaseiro.net;

import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.service.PublicNames;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** Regua compartilhada e nome falso do token pros jogadores. */
class Round9NetTest {

    static class Rec extends GameServerSecurityTest.Recorder {
        final List<String> measures = new CopyOnWriteArrayList<>();

        @Override public void onMapMeasure(String player, List<Double> path, String text, boolean done) {
            measures.add(player + "|" + path.size() + "|" + text + "|" + done);
        }
    }

    private static void waitFor(BooleanSupplier c, String what) throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        while (!c.getAsBoolean()) {
            if (System.currentTimeMillis() > end) fail("Timeout: " + what);
            Thread.sleep(20);
        }
    }

    @Test
    void rulerGoesToTheOthersAndBadOnesAreDropped() throws Exception {
        GameServer server = new GameServer(0, new SceneModel());
        server.start();
        Rec gm = new Rec();
        Rec ana = new Rec();
        GameClient gmC = new GameClient(gm, null, "gm");
        GameClient anaC = new GameClient(ana, null, "ana");
        try {
            gmC.connect("localhost", server.getPort(), "Mestre", true);
            anaC.connect("localhost", server.getPort(), "Ana", false);
            waitFor(() -> gm.scene != null && ana.scene != null, "entraram");
            anaC.sendMapMeasure(List.of(0.0, 0.0, 100.0, 0.0, 100.0, 50.0), "30 pés", false);
            waitFor(() -> gm.measures.contains("Ana|6|30 pés|false"), "mestre ve a regua da Ana");
            anaC.sendMapMeasure(List.of(1.0, 2.0, 3.0), "torta", true); // numero impar de coordenadas: descarta
            anaC.sendMapMeasure(List.of(0.0, 0.0, 10.0, 10.0), "5 pés", true);
            waitFor(() -> gm.measures.contains("Ana|4|5 pés|true"), "soltou");
            assertFalse(gm.measures.stream().anyMatch(m -> m.contains("torta")));
            assertTrue(ana.measures.isEmpty(), "quem mediu nao recebe de volta");
        } finally {
            anaC.disconnect();
            gmC.disconnect();
            server.stop();
        }
    }

    @Test
    void playersOnlyEverSeeThePublicName() throws Exception {
        GameServer server = new GameServer(0, new SceneModel());
        server.start();
        Rec gm = new Rec();
        Rec ana = new Rec();
        GameClient gmC = new GameClient(gm, null, "gm");
        GameClient anaC = new GameClient(ana, null, "ana");
        try {
            gmC.connect("localhost", server.getPort(), "Mestre", true);
            anaC.connect("localhost", server.getPort(), "Ana", false);
            waitFor(() -> gm.scene != null && ana.scene != null, "entraram");
            TokenModel lich = new TokenModel("Lich", null);
            lich.setPublicName("Figura encapuzada");
            gmC.sendAddToken(lich);
            waitFor(() -> !ana.tokensAdded.isEmpty() && !gm.tokensAdded.isEmpty(), "token chegou");
            TokenModel seen = ana.tokensAdded.get(0);
            assertEquals("Figura encapuzada", seen.getName());
            assertNull(seen.getPublicName(), "o nome verdadeiro nem chega no jogador");
            assertEquals("Lich", gm.tokensAdded.get(0).getName());

            lich.setCurrentHp(30);
            gmC.sendUpdateToken(lich);
            waitFor(() -> !ana.tokenUpdates.isEmpty(), "mudanca chegou");
            assertEquals("Figura encapuzada", ana.tokenUpdates.get(ana.tokenUpdates.size() - 1).getName());

            // quem entra depois recebe a cena ja com o nome falso
            Rec beto = new Rec();
            GameClient betoC = new GameClient(beto, null, "beto");
            betoC.connect("localhost", server.getPort(), "Beto", false);
            try {
                waitFor(() -> beto.scene != null, "Beto entrou");
                assertEquals("Figura encapuzada", beto.scene.getTokens().get(0).getName());
            } finally {
                betoC.disconnect();
            }
        } finally {
            anaC.disconnect();
            gmC.disconnect();
            server.stop();
        }
    }

    @Test
    void chatTextUsesThePublicName() {
        TokenModel lich = new TokenModel("Lich", null);
        lich.setPublicName("Figura encapuzada");
        TokenModel orc1 = new TokenModel("Orc 1", null);
        orc1.setPublicName("Brutamontes");
        TokenModel orc2 = new TokenModel("Orc 2", null);
        List<TokenModel> all = List.of(lich, orc1, orc2);
        assertEquals("Turno de: Figura encapuzada", PublicNames.mask("Turno de: Lich", all));
        assertEquals("Brutamontes acerta Kael; Orc 2 erra.", PublicNames.mask("Orc 1 acerta Kael; Orc 2 erra.", all));
        assertEquals("Orc: Greataxe", PublicNames.mask("Orc: Greataxe", all), "o Orc 2 nao esta escondido: o nome base fica");
        assertEquals("Lichen e liches", PublicNames.mask("Lichen e liches", all), "so a palavra inteira");
        assertEquals("Figura encapuzada: Ray of Frost", PublicNames.mask("lich: Ray of Frost", all));
    }
}
