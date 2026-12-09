package com.vttcaseiro.net;

import com.vttcaseiro.library.ImageAssetStore;
import com.vttcaseiro.model.SceneModel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** Proxima cena pre-baixada: o mestre avisa as imagens; o jogador pede so o que falta (e quem entra depois tambem). */
class PrefetchNetTest {
    private static final byte[] GIF = java.util.Base64.getDecoder().decode("R0lGODlhAQABAIAAAP///wAAACwAAAAAAQABAAACAkQBADs=");
    private static final byte[] GIF2 = java.util.Base64.getDecoder().decode("R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==");

    private static void waitFor(BooleanSupplier c, String what) throws InterruptedException {
        long end = System.currentTimeMillis() + 8000;
        while (!c.getAsBoolean()) {
            if (System.currentTimeMillis() > end) fail("Timeout: " + what);
            Thread.sleep(20);
        }
    }

    @Test
    void jogadorRecebeAsImagensDaProximaCenaAntes(@TempDir Path dir) throws Exception {
        ImageAssetStore hostStore = new ImageAssetStore(Files.createDirectories(dir.resolve("host")));
        ImageAssetStore anaStore = new ImageAssetStore(Files.createDirectories(dir.resolve("ana")));
        ImageAssetStore biaStore = new ImageAssetStore(Files.createDirectories(dir.resolve("bia")));
        String map = hostStore.store(GIF, "masmorra.gif");
        String token = hostStore.store(GIF2, "ogro.gif");
        GameServer server = new GameServer(0, new SceneModel(), hostStore);
        server.start();
        GameClient gmC = new GameClient(new GameServerSecurityTest.Recorder(), hostStore, "gm");
        GameClient anaC = new GameClient(new GameServerSecurityTest.Recorder(), anaStore, "ana");
        GameClient biaC = new GameClient(new GameServerSecurityTest.Recorder(), biaStore, "bia");
        try {
            gmC.connect("localhost", server.getPort(), "Mestre", true);
            anaC.connect("localhost", server.getPort(), "Ana", false);
            Thread.sleep(200);
            gmC.sendImagePrefetch(List.of(map, token, "../../segredo.png"));
            waitFor(() -> anaStore.exists(map) && anaStore.exists(token), "imagens chegaram antes da troca de cena");
            assertArrayEquals(GIF, anaStore.read(map));

            biaC.connect("localhost", server.getPort(), "Bia", false);
            waitFor(() -> biaStore.exists(map) && biaStore.exists(token), "quem entra depois tambem pre-baixa");
        } finally {
            biaC.disconnect();
            anaC.disconnect();
            gmC.disconnect();
            server.stop();
        }
    }
}
