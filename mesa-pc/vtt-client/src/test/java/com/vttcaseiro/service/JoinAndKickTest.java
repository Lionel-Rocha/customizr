package com.vttcaseiro.service;

import com.vttcaseiro.library.LibraryStorage;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.net.GameClient;
import com.vttcaseiro.net.GameServer;
import com.vttcaseiro.net.NetCodec;
import com.vttcaseiro.net.NetMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** Entrar de verdade (com o motivo quando nao da), uma porta so, sair pelo mestre e o que jogador nao pode fazer. */
class JoinAndKickTest {

    static class Rec implements NetworkService.GameListener {
        final List<String> chats = new CopyOnWriteArrayList<>();
        final List<TokenModel> tokens = new CopyOnWriteArrayList<>();
        final AtomicInteger scenes = new AtomicInteger();
        final AtomicInteger updates = new AtomicInteger();
        final AtomicInteger reconnecting = new AtomicInteger();
        volatile SceneModel scene;
        volatile String disconnected;

        @Override public void onSceneSync(SceneModel s) { scene = s; scenes.incrementAndGet(); }
        @Override public void onSceneUpdated(SceneModel s) { scene = s; updates.incrementAndGet(); }
        @Override public void onTokenMoved(String tokenId, double x, double y) { }
        @Override public void onTokenAdded(TokenModel token) { tokens.add(token); }
        @Override public void onTokenRemoved(String tokenId) { }
        @Override public void onRollResult(String player, String detail, int total) { }
        @Override public void onChat(String player, String text) { chats.add(text); }
        @Override public void onDisconnected(String reason) { disconnected = reason; }
        @Override public void onReconnecting(int attempt, int max) { reconnecting.incrementAndGet(); }
    }

    private final int attempts = NetworkService.RECONNECT_ATTEMPTS;
    private final long delay = NetworkService.RECONNECT_DELAY_MS;

    @AfterEach
    void restore() {
        NetworkService.RECONNECT_ATTEMPTS = attempts;
        NetworkService.RECONNECT_DELAY_MS = delay;
    }

    private static void waitFor(BooleanSupplier c, String what) throws InterruptedException {
        long end = System.currentTimeMillis() + 8000;
        while (!c.getAsBoolean()) {
            if (System.currentTimeMillis() > end) fail("Timeout: " + what);
            Thread.sleep(20);
        }
    }

    private static int freePort() throws IOException {
        try (ServerSocket s = new ServerSocket(0)) {
            return s.getLocalPort();
        }
    }

    /** Cliente com id proprio (o NetworkService usa sempre o desta maquina). */
    private static GameClient client(Rec rec, String id, String key) {
        GameClient c = new GameClient((GameClient.Listener) java.lang.reflect.Proxy.newProxyInstance(
                JoinAndKickTest.class.getClassLoader(), new Class[]{GameClient.Listener.class}, (p, m, a) -> {
                    switch (m.getName()) {
                        case "onSceneSync" -> rec.onSceneSync((SceneModel) a[0]);
                        case "onSceneUpdated" -> rec.onSceneUpdated((SceneModel) a[0]);
                        case "onTokenAdded" -> rec.onTokenAdded((TokenModel) a[0]);
                        case "onChat" -> rec.onChat((String) a[0], (String) a[1]);
                        case "onDisconnected" -> rec.onDisconnected((String) a[0]);
                        default -> { }
                    }
                    return null;
                }), null, id);
        c.setPlayerSecret(key);
        return c;
    }

    @Test
    void aWrongPasswordIsAnErrorWithTheReasonAndNeverRetries() throws Exception {
        NetworkService.RECONNECT_DELAY_MS = 50;
        GameServer server = new GameServer(0, new SceneModel(), null, "certa", null);
        server.start();
        NetworkService ns = new NetworkService();
        Rec rec = new Rec();
        try {
            IOException ex = assertThrows(IOException.class, () -> ns.connect("localhost", server.getPort(), "Ana", null,
                    false, "errada", null, rec));
            assertTrue(ex.getMessage().contains("Senha da mesa incorreta"), ex.getMessage());
            assertFalse(ns.isConnected());
            Thread.sleep(300);
            assertEquals(0, rec.reconnecting.get(), "nao fica tentando com a senha errada");
            assertNull(rec.disconnected, "nao chegou a entrar");
            ns.connect("localhost", server.getPort(), "Ana", null, false, "certa", null, rec);
            assertTrue(ns.isConnected());
            assertEquals(1, ns.getConnectionCount());
        } finally {
            ns.disconnect();
            server.stop();
        }
    }

    @Test
    void aPortThatIsNotATableSaysSo() throws Exception {
        try (ServerSocket mute = new ServerSocket(0)) {
            Thread t = new Thread(() -> {
                try (Socket s = mute.accept()) {
                    Thread.sleep(300); // atende e desliga, sem falar a lingua da mesa
                } catch (IOException | InterruptedException ignored) {
                    // fim do teste
                }
            });
            t.setDaemon(true);
            t.start();
            IOException ex = assertThrows(IOException.class,
                    () -> new NetworkService().connect("localhost", mute.getLocalPort(), "Ana", new Rec()));
            assertTrue(ex.getMessage().contains("não é uma mesa do Customizr"), ex.getMessage());
            assertTrue(ex.getMessage().contains("55055"), "diz qual porta usar");
        }
    }

    @Test
    void programAndBrowserUseTheSamePort(@TempDir Path dir) throws Exception {
        LibraryStorage lib = new LibraryStorage(dir);
        NetworkService host = new NetworkService();
        Rec gm = new Rec(), old = new Rec();
        Socket silent = null;
        try {
            host.host(freePort(), new SceneModel(), "Mestre", lib.getImageAssetStore(), gm);
            int port = host.getHostPort();
            assertEquals(port, host.getWebPort(), "o link do navegador usa a porta do jogo");
            silent = new Socket("localhost", port); // alguem conecta e fica calado: nao segura os outros
            HttpURLConnection con = (HttpURLConnection) URI.create("http://localhost:" + port + "/").toURL().openConnection();
            assertEquals(200, con.getResponseCode());
            assertTrue(new String(con.getInputStream().readAllBytes(), StandardCharsets.UTF_8).contains("Customizr"));
            GameClient ana = client(old, "ana", "chave-da-ana-123456");
            long t0 = System.currentTimeMillis();
            ana.connect("localhost", port, "Ana", false);
            ana.awaitJoined(5000);
            assertTrue(System.currentTimeMillis() - t0 < 1200, "o programa entra na hora, sem a espera do programa antigo");
            waitFor(() -> host.getPlayers().size() == 2, "mestre e Ana na lista");
            ana.disconnect();
            // programa antigo: espera o servidor falar primeiro
            try (Socket s = new Socket("localhost", port)) {
                s.setSoTimeout(6000);
                String line = new java.io.BufferedReader(new java.io.InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8)).readLine();
                NetMessage first = NetCodec.decode(line);
                assertEquals("challenge", first.type);
            }
        } finally {
            if (silent != null) silent.close();
            host.disconnect();
        }
    }

    @Test
    void theMasterKicksAndThePlayerDoesNotComeBackAlone() throws Exception {
        NetworkService.RECONNECT_DELAY_MS = 50;
        GameServer server = new GameServer(0, new SceneModel());
        server.start();
        Rec gmRec = new Rec(), betoRec = new Rec(), anaRec = new Rec();
        GameClient gm = client(gmRec, "mestre", "chave-do-mestre-12345");
        GameClient beto = client(betoRec, "beto", "chave-do-beto-1234567");
        NetworkService ana = new NetworkService();
        try {
            gm.connect("localhost", server.getPort(), "Mestre", true);
            gm.awaitJoined(5000);
            beto.connect("localhost", server.getPort(), "Beto", false);
            beto.awaitJoined(5000);
            ana.connect("localhost", server.getPort(), "Ana", anaRec);
            waitFor(() -> server.getConnectedSessions().size() == 3, "todos");
            beto.sendKick(ana.getPlayerId()); // jogador nao tira ninguem
            waitFor(() -> betoRec.chats.stream().anyMatch(c -> c.contains("Só o mestre tira")), "recusa");
            assertEquals(3, server.getConnectedSessions().size());

            gm.sendKick(ana.getPlayerId());
            waitFor(() -> anaRec.disconnected != null, "a Ana saiu");
            assertTrue(anaRec.disconnected.contains("O mestre tirou você"), anaRec.disconnected);
            assertFalse(ana.isConnected());
            Thread.sleep(400);
            assertEquals(0, anaRec.reconnecting.get(), "nao volta sozinha");
            assertEquals(2, server.getConnectedSessions().size());
            waitFor(() -> betoRec.chats.stream().anyMatch(c -> c.contains("Ana foi tirado da mesa")), "todos ficam sabendo");

            ana.connect("localhost", server.getPort(), "Ana", anaRec); // se quiser, entra de novo
            waitFor(() -> server.getConnectedSessions().size() == 3, "voltou por conta propria");
        } finally {
            ana.disconnect();
            beto.disconnect();
            gm.disconnect();
            server.stop();
        }
    }

    @Test
    void anotherKeyEntersAtOnceButAsAnotherPerson() throws Exception {
        GameServer server = new GameServer(0, new SceneModel());
        server.start();
        Rec gmRec = new Rec(), anaRec = new Rec(), newRec = new Rec();
        GameClient gm = client(gmRec, "mestre", "chave-do-mestre-12345");
        GameClient ana = client(anaRec, "ana", "chave-da-ana-12345678");
        GameClient other = client(newRec, "ana", "outra-chave-123456789");
        GameClient again = client(new Rec(), "ana", "outra-chave-123456789");
        try {
            gm.connect("localhost", server.getPort(), "Mestre", true);
            gm.awaitJoined(5000);
            ana.connect("localhost", server.getPort(), "Ana", false);
            ana.awaitJoined(5000);
            TokenModel lyra = new TokenModel("Lyra", null);
            lyra.setOwnerId("ana");
            gm.sendAddToken(lyra);
            waitFor(() -> anaRec.tokens.size() == 1, "token da Ana");

            other.connect("localhost", server.getPort(), "Ana", false);
            other.awaitJoined(5000); // sem esperar o mestre
            assertNotEquals("ana", other.getPlayerId(), "nao vira a Ana");
            assertFalse(other.getSession().owns("ana"), "nao controla os tokens dela");
            other.sendMoveToken(lyra.getId(), 500, 500);
            waitFor(() -> newRec.chats.stream().anyMatch(c -> c.contains("Você não controla")), "recusa");
            waitFor(() -> gmRec.chats.stream().anyMatch(c -> c.contains("Reconhecer jogador")), "o mestre fica sabendo");

            other.disconnect();
            again.connect("localhost", server.getPort(), "Ana", false);
            again.awaitJoined(5000);
            assertEquals(other.getPlayerId(), again.getPlayerId(), "da proxima vez continua sendo a mesma pessoa");
        } finally {
            again.disconnect();
            other.disconnect();
            ana.disconnect();
            gm.disconnect();
            server.stop();
        }
    }

    @Test
    void onlyTheMasterPutsMonstersOnTheMap() throws Exception {
        GameServer server = new GameServer(0, new SceneModel());
        server.start();
        Rec gmRec = new Rec(), anaRec = new Rec();
        GameClient gm = client(gmRec, "mestre", "chave-do-mestre-12345");
        GameClient ana = client(anaRec, "ana", "chave-da-ana-12345678");
        try {
            gm.connect("localhost", server.getPort(), "Mestre", true);
            gm.awaitJoined(5000);
            ana.connect("localhost", server.getPort(), "Ana", false);
            ana.awaitJoined(5000);
            TokenModel goblin = new TokenModel("Goblin", null);
            goblin.setMobSheetId("monstro-1");
            ana.sendAddToken(goblin);
            waitFor(() -> anaRec.chats.stream().anyMatch(c -> c.contains("Só o mestre coloca monstros")), "recusa");
            TokenModel own = new TokenModel("Lyra", null);
            ana.sendAddToken(own);
            waitFor(() -> gmRec.tokens.size() == 1, "o token normal entra");
            assertEquals("Lyra", gmRec.tokens.get(0).getName());
            gm.sendAddToken(goblin);
            waitFor(() -> gmRec.tokens.size() == 2, "o mestre pode");

            // mudar a grade chega como "a mesma cena"
            SceneModel s = NetCodec.deepCopy(gmRec.scene, SceneModel.class);
            s.getGrid().setFeetPerCell(10);
            gm.sendSceneUpdate(s);
            waitFor(() -> anaRec.updates.get() == 1, "mesma cena, sem perder o zoom");
            assertEquals(10, anaRec.scene.getGrid().getFeetPerCell());
            gm.sendSceneSwitch(s);
            waitFor(() -> anaRec.scenes.get() == 2, "trocar de cena continua normal");
        } finally {
            ana.disconnect();
            gm.disconnect();
            server.stop();
        }
    }

    /** O erro do registro de 28/11: a conexao caia e a limpeza morria no meio (lista ligada na tela). */
    @Test
    void losingTheConnectionWithTheListOnScreenStillReconnects() throws Exception {
        boolean fx;
        try {
            java.util.concurrent.CountDownLatch up = new java.util.concurrent.CountDownLatch(1);
            javafx.application.Platform.startup(up::countDown);
            fx = up.await(10, java.util.concurrent.TimeUnit.SECONDS);
        } catch (IllegalStateException already) {
            fx = true;
        } catch (Throwable noScreen) {
            fx = false;
        }
        org.junit.jupiter.api.Assumptions.assumeTrue(fx, "sem tela");
        javafx.application.Platform.setImplicitExit(false);
        NetworkService.RECONNECT_ATTEMPTS = 60;
        NetworkService.RECONNECT_DELAY_MS = 100;
        GameServer first = new GameServer(0, new SceneModel());
        first.start();
        NetworkService ns = new NetworkService();
        List<String> wrongThread = new CopyOnWriteArrayList<>();
        ns.getOnlinePlayers().addListener((javafx.collections.ListChangeListener<String>) c -> {
            if (!javafx.application.Platform.isFxApplicationThread()) {
                wrongThread.add(Thread.currentThread().getName());
                throw new IllegalStateException("Not on FX application thread"); // como a lista da aba Rede fazia
            }
        });
        Rec rec = new Rec();
        GameServer second = null;
        try {
            ns.connect("localhost", first.getPort(), "Ana", rec);
            waitFor(() -> !ns.getPlayers().isEmpty(), "lista de jogadores");
            int port = first.getPort();
            first.stop();
            waitFor(() -> rec.reconnecting.get() > 0, "comecou a tentar voltar");
            second = new GameServer(port, new SceneModel());
            second.start();
            waitFor(() -> ns.getConnectionCount() == 2, "voltou");
            assertEquals(List.of(), wrongThread);
        } finally {
            ns.disconnect();
            if (second != null) second.stop();
            first.stop();
        }
    }
}
