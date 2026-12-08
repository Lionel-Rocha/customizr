package com.vttcaseiro.net;

import com.vttcaseiro.character.CharacterSheet;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.relay.NuvemServer;
import com.vttcaseiro.relay.RelayServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** Servidor 24h: a mesa mora no servidor, sem o PC do mestre, e volta igual depois de reiniciar. */
class NuvemServerTest {
    private static final String KEY = "chave-dos-mestres-123";

    static class Rec extends GameServerSecurityTest.Recorder {
    }

    private static void waitFor(BooleanSupplier c, String what) throws InterruptedException {
        long end = System.currentTimeMillis() + 10_000;
        while (!c.getAsBoolean()) {
            if (System.currentTimeMillis() > end) fail("Timeout: " + what);
            Thread.sleep(20);
        }
    }

    private static NuvemServer start(Path dir) throws IOException {
        NuvemServer s = new NuvemServer(0, dir, new RelayServer.Options(KEY, 0, null));
        s.start();
        return s;
    }

    private static GameClient join(Rec rec, String id, int port, String code, String name, boolean gm, String master)
            throws IOException {
        GameClient c = new GameClient(rec, null, id);
        c.useRelay(code);
        c.connect("127.0.0.1", port, name, gm, "mesa", master);
        c.awaitJoined(10_000);
        return c;
    }

    @Test
    void mesaFicaNoServidorEVoltaDepoisDeReiniciar(@TempDir Path dir) throws Exception {
        NuvemServer server = start(dir);
        String code;
        try {
            IOException wrong = assertThrows(IOException.class,
                    () -> NuvemServer.requestMesa("127.0.0.1", server.getPort(), "chave-errada-errada", "X", "mesa", "m"));
            assertTrue(wrong.getMessage().contains("chave"), wrong.getMessage());
            IOException noMaster = assertThrows(IOException.class,
                    () -> NuvemServer.requestMesa("127.0.0.1", server.getPort(), KEY, "X", "mesa", ""));
            assertTrue(noMaster.getMessage().contains("senha de mestre"), noMaster.getMessage());

            com.vttcaseiro.model.Campaign camp = new com.vttcaseiro.model.Campaign();
            java.lang.reflect.Field notes = com.vttcaseiro.model.Campaign.class.getDeclaredField("gmNotes");
            notes.setAccessible(true);
            notes.set(camp, "NOTAS DO MESTRE");
            code = NuvemServer.requestMesa("127.0.0.1", server.getPort(), KEY, "Mesa da Ana", "mesa", "mestre", camp);
            String saved = java.nio.file.Files.readString(dir.resolve("mesas").resolve(code).resolve("estado.json"));
            assertTrue(saved.contains("NOTAS DO MESTRE"), "o diario do mestre foi junto");
            assertFalse(java.nio.file.Files.readString(dir.resolve("mesas").resolve(code).resolve("mesa.json"))
                    .contains("NOTAS DO MESTRE"), "e nao fica no mesa.json");
            assertTrue(code.matches("[A-Z0-9]{3}-[A-Z0-9]{3}"), code);

            // o mestre entra de longe, mostra uma cena com um token e cria a ficha de um jogador
            Rec gmRec = new Rec();
            GameClient gm = join(gmRec, "gm-id", server.getPort(), code, "Mestre", true, "mestre");
            SceneModel scene = new SceneModel();
            scene.setName("Taverna 24h");
            TokenModel t = new TokenModel("Goblin", null);
            scene.getTokens().add(t);
            gm.sendSceneOpen(scene, "Taverna 24h");
            CharacterSheet sheet = new CharacterSheet("Brina");
            gm.sendCharacterSync(sheet);
            Thread.sleep(500);

            // o mestre sai: o jogador entra mesmo assim e ve a mesa
            gm.disconnect();
            Rec bia = new Rec();
            GameClient biaC = join(bia, "bia-id", server.getPort(), code, "Bia", false, null);
            waitFor(() -> bia.scene != null && "Taverna 24h".equals(bia.scene.getName()), "jogadora viu a cena sem o mestre");
            biaC.disconnect();

            // senha de mestre errada nao vira mestre
            Rec fake = new Rec();
            GameClient fakeC = new GameClient(fake, null, "fake");
            fakeC.useRelay(code);
            try {
                fakeC.connect("127.0.0.1", server.getPort(), "Fake", true, "mesa", "errada");
                fakeC.awaitJoined(5000);
                assertFalse(fakeC.getSession().gm(), "senha de mestre errada entra como jogador");
            } catch (IOException ok) {
                // recusado tambem serve
            } finally {
                fakeC.disconnect();
            }
        } finally {
            server.close(); // grava tudo
        }

        // reiniciou (Railway reinicia o servidor): a mesa volta com a cena e a ficha
        NuvemServer again = start(dir);
        try {
            assertEquals(java.util.List.of(code), again.codes());
            Rec bia = new Rec();
            GameClient biaC = join(bia, "bia-id", again.getPort(), code, "Bia", false, null);
            waitFor(() -> bia.scene != null, "cena voltou");
            assertEquals("Taverna 24h", bia.scene.getName());
            assertEquals(1, bia.scene.getTokens().size());
            waitFor(() -> bia.sheets.stream().anyMatch(s -> "Brina".equals(s.getName())), "ficha voltou");
            biaC.disconnect();
        } finally {
            again.close();
        }
    }

    @Test
    void semChaveNaoLiga(@TempDir Path dir) {
        assertThrows(IllegalArgumentException.class, () -> new NuvemServer(0, dir, new RelayServer.Options("", 0, null)));
    }
}
