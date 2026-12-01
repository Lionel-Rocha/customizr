package com.vttcaseiro.service;

import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.net.GameClient;
import com.vttcaseiro.net.TlsSupport;
import com.vttcaseiro.relay.RelayHostLink;
import com.vttcaseiro.relay.RelayServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

/** Mesa de verdade pela ponte com chave: o jogador so tem o codigo. */
class RelayTableTest {

    private static final String KEY = "chave-so-de-teste-123456";

    @AfterEach
    void normalTlsFolder() {
        TlsSupport.setBaseDir(Path.of(System.getProperty("user.home"), ".vttcaseiro", "tls"));
    }

    private static void waitFor(Callable<Boolean> c, String what) throws Exception {
        long end = System.currentTimeMillis() + 15_000;
        while (!c.call()) {
            if (System.currentTimeMillis() > end) fail("Timeout: " + what);
            Thread.sleep(20);
        }
    }

    private static NetworkService.GameListener quiet() {
        return new NetworkService.GameListener() {
            @Override public void onSceneSync(SceneModel scene) { }
            @Override public void onTokenMoved(String tokenId, double x, double y) { }
            @Override public void onTokenAdded(com.vttcaseiro.model.TokenModel token) { }
            @Override public void onTokenRemoved(String tokenId) { }
            @Override public void onRollResult(String player, String detail, int total) { }
            @Override public void onChat(String player, String text) { }
            @Override public void onDisconnected(String reason) { }
        };
    }

    private static GameClient player(List<String> scenes) {
        return new GameClient((GameClient.Listener) Proxy.newProxyInstance(RelayTableTest.class.getClassLoader(),
                new Class[]{GameClient.Listener.class}, (p, m, a) -> {
                    if (m.getName().equals("onSceneSync")) scenes.add(((SceneModel) a[0]).getName());
                    return null;
                }), null, "ana");
    }

    @Test
    void withOnlyTheCodeAnEncryptedTableIsEncrypted(@TempDir Path dir) throws Exception {
        TlsSupport.setBaseDir(dir);
        RelayServer relay = new RelayServer(0, new RelayServer.Options(KEY, 0, null));
        relay.start();
        NetworkService host = new NetworkService();
        List<String> scenes = new CopyOnWriteArrayList<>();
        List<String> seen = new CopyOnWriteArrayList<>();
        GameClient ana = player(scenes);
        try {
            SceneModel scene = new SceneModel();
            scene.setName("Cripta");
            host.host(0, scene, "Mestre", null, "senha", null, true, quiet());
            String code = RelayHostLink.newCode();
            assertTrue(host.openRelay("127.0.0.1", relay.getPort(), code, RelayHostLink.newSecret(), KEY, true, s -> { }));
            assertEquals(code, host.getRelayCode());

            ana.useRelay(code);
            ana.setTlsPrompt((where, fingerprint, previous) -> seen.add(fingerprint)); // NAO marcou "criptografada"
            ana.connect("127.0.0.1", relay.getPort(), "Ana", false, "senha", null);
            ana.awaitJoined(15_000);
            waitFor(() -> scenes.contains("Cripta"), "a cena chegou");
            assertTrue(ana.isTls());
            assertEquals(List.of(host.getHostFingerprint()), seen, "o codigo conferido e o do mestre, nao o da ponte");
        } finally {
            ana.disconnect();
            host.disconnect();
            waitFor(() -> relay.mesaCount() == 0, "fechou a mesa: saiu da ponte");
            relay.close();
        }
        assertNull(host.getRelayCode());
    }

    @Test
    void askingForEncryptionIsNeverTurnedOffByTheRelay(@TempDir Path dir) throws Exception {
        TlsSupport.setBaseDir(dir);
        RelayServer relay = new RelayServer(0);
        relay.start();
        NetworkService host = new NetworkService();
        GameClient ana = player(new CopyOnWriteArrayList<>());
        try {
            host.host(0, new SceneModel(), "Mestre", quiet());
            String code = RelayHostLink.newCode();
            host.openRelay("127.0.0.1", relay.getPort(), code, RelayHostLink.newSecret(), s -> { });
            ana.useRelay(code);
            ana.useTls((where, fingerprint, previous) -> true);
            assertThrows(IOException.class, () -> ana.connect("127.0.0.1", relay.getPort(), "Ana", false));
        } finally {
            ana.disconnect();
            host.disconnect();
            relay.close();
        }
    }

    @Test
    void aWrongKeyLeavesTheTableOpenAndOffTheRelay() throws Exception {
        RelayServer relay = new RelayServer(0, new RelayServer.Options(KEY, 0, null));
        relay.start();
        NetworkService host = new NetworkService();
        assertThrows(IllegalStateException.class, () -> host.openRelay("127.0.0.1", relay.getPort(), "AAA-111",
                RelayHostLink.newSecret(), KEY, true, s -> { }), "primeiro hospeda");
        try {
            host.host(0, new SceneModel(), "Mestre", quiet());
            assertThrows(RelayHostLink.RefusedException.class, () -> host.openRelay("127.0.0.1", relay.getPort(), "AAA-111",
                    RelayHostLink.newSecret(), "chave-errada-12345678", true, s -> { }));
            assertNull(host.getRelayCode());
            assertTrue(host.isConnected(), "a mesa continua aberta");
            assertEquals(0, relay.mesaCount());
        } finally {
            host.disconnect();
            relay.close();
        }
    }
}
