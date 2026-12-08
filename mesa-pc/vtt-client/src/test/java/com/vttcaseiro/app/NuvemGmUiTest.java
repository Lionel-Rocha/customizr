package com.vttcaseiro.app;

import com.vttcaseiro.library.LibraryStorage;
import com.vttcaseiro.model.Campaign;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.relay.NuvemServer;
import com.vttcaseiro.relay.RelayServer;
import com.vttcaseiro.repository.MesaRepository;
import com.vttcaseiro.service.NetworkService;
import com.vttcaseiro.service.SceneService;
import javafx.application.Platform;
import javafx.stage.Stage;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Mesa na nuvem com o programa de verdade: o mestre leva a mesa, entra de longe e o que ele mostra fica no servidor. */
class NuvemGmUiTest {
    private static final String KEY = "chave-dos-mestres-123";
    private static boolean fxReady;

    @BeforeAll
    static void startFx() {
        if (Boolean.getBoolean("vtt.skipUi") || java.awt.GraphicsEnvironment.isHeadless()) return;
        try {
            CountDownLatch up = new CountDownLatch(1);
            Platform.startup(up::countDown);
            fxReady = up.await(10, TimeUnit.SECONDS);
        } catch (IllegalStateException already) {
            fxReady = true;
        } catch (Throwable ex) {
            fxReady = false;
        }
        if (fxReady) Platform.setImplicitExit(false);
    }

    @BeforeEach
    void needsScreen() {
        Assumptions.assumeTrue(fxReady, "sem tela");
    }

    private static <T> T fx(Callable<T> c) throws Exception {
        CompletableFuture<T> f = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                f.complete(c.call());
            } catch (Throwable t) {
                f.completeExceptionally(t instanceof InvocationTargetException i ? i.getCause() : t);
            }
        });
        return f.get(30, TimeUnit.SECONDS);
    }

    private static void waitFor(Callable<Boolean> c, String what) throws Exception {
        long end = System.currentTimeMillis() + 15_000;
        while (!fx(c)) {
            if (System.currentTimeMillis() > end) fail("Timeout: " + what);
            Thread.sleep(30);
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T field(Object o, String name) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return (T) f.get(o);
    }

    private static Object call(Object o, String name, Class<?>[] types, Object... args) throws Exception {
        Method m = o.getClass().getDeclaredMethod(name, types);
        m.setAccessible(true);
        return m.invoke(o, args);
    }

    @Test
    void mestreAbreAMesaDeleEElaVaiProServidorSemChave(@TempDir Path dir) throws Exception {
        LibraryStorage mine = new LibraryStorage(Files.createDirectories(dir.resolve("mesas").resolve("Campanha")));
        SceneModel taverna = new SceneModel();
        taverna.setName("Taverna");
        taverna.addToken(new TokenModel("Taverneiro", null));
        mine.saveMap(taverna, "Taverna");

        NuvemServer cloud = new NuvemServer(0, dir.resolve("servidor"), new RelayServer.Options(KEY, 0, null, true));
        cloud.start();
        Main main = null;
        try {
            Main m = fx(() -> {
                Main mm = new Main();
                Field sf = Main.class.getDeclaredField("stage");
                sf.setAccessible(true);
                sf.set(mm, new Stage());
                call(mm, "onMesaChosen", new Class[]{MesaRepository.class}, mine);
                call(mm, "openMapFromMesa", new Class[]{String.class, boolean.class}, "Taverna", false);
                return mm;
            });
            main = m;
            NetworkService ns = field(m, "networkService");
            fx(() -> {
                m.network.openOwnInCloud(new com.vttcaseiro.relay.RelayInvite.Address("127.0.0.1", cloud.getPort()),
                        field(m, "cloudInfo"), field(m, "cloudCopyInvite"));
                return null;
            });
            waitFor(() -> ns.isConnected() && ns.isGm(), "mestre entrou na mesa do servidor, como mestre");
            assertEquals(0, ns.getHostPort(), "nao hospeda no PC");
            assertEquals(1, cloud.codes().size());
            String code = cloud.codes().get(0);
            java.util.Properties p = new java.util.Properties();
            try (var r = Files.newBufferedReader(mine.getRoot().resolve("nuvem.properties"))) { p.load(r); }
            assertEquals(code, p.getProperty("codigo"), "o codigo fica guardado pra voltar na mesma mesa");
            // a cena que estava aberta foi pra la
            long end = System.currentTimeMillis() + 15_000;
            String state = "";
            while (System.currentTimeMillis() < end) {
                cloud.saveAll();
                state = Files.readString(dir.resolve("servidor").resolve("mesas").resolve(code).resolve("estado.json"));
                if (state.contains("Taverneiro")) break;
                Thread.sleep(200);
            }
            assertTrue(state.contains("Taverneiro"), "a cena do mestre esta no servidor");
            assertNotNull(m.network.relayInvite, "tem convite pros jogadores");
        } finally {
            if (main != null) {
                Main mm = main;
                fx(() -> {
                    ((NetworkService) field(mm, "networkService")).disconnect();
                    ((Stage) field(mm, "stage")).close();
                    return null;
                });
            }
            cloud.close();
        }
    }

    @Test
    void mestreLevaAMesaEOQueEleMostraFicaNoServidor(@TempDir Path dir) throws Exception {
        // a mesa do mestre, com uma cena e o diario
        LibraryStorage mine = new LibraryStorage(Files.createDirectories(dir.resolve("mesas").resolve("Campanha")));
        SceneModel taverna = new SceneModel();
        taverna.setName("Taverna");
        taverna.addToken(new TokenModel("Taverneiro", null));
        mine.saveMap(taverna, "Taverna");
        Campaign camp = new Campaign();
        Field notes = Campaign.class.getDeclaredField("gmNotes");
        notes.setAccessible(true);
        notes.set(camp, "SEGREDOS");
        camp.save(mine.getRoot());

        NuvemServer cloud = new NuvemServer(0, dir.resolve("servidor"), new RelayServer.Options(KEY, 0, null));
        cloud.start();
        Main main = null;
        try {
            // o que o botao faz: cria la e copia a mesa pra pasta da mesa online
            String code = NuvemServer.requestMesa("127.0.0.1", cloud.getPort(), KEY, "Campanha", null, "mestre",
                    Campaign.load(mine.getRoot()));
            Path copy = dir.resolve("mesas").resolve(com.vttcaseiro.view.MesaSelectorView.ONLINE_DIR).resolve("Nuvem - " + code);
            NetworkActions.copyMesa(mine.getRoot(), copy);
            assertTrue(Files.exists(copy.resolve("maps")) || new LibraryStorage(copy).listMaps().contains("Taverna"));

            LibraryStorage cloudCopy = new LibraryStorage(copy);
            Main m = fx(() -> {
                Main mm = new Main();
                Field sf = Main.class.getDeclaredField("stage");
                sf.setAccessible(true);
                sf.set(mm, new Stage());
                call(mm, "onMesaChosen", new Class[]{MesaRepository.class}, cloudCopy);
                return mm;
            });
            main = m;
            NetworkService ns = field(m, "networkService");
            SceneService scenes = field(m, "sceneService");
            fx(() -> {
                ns.connectThroughRelay(code);
                call(m.network, "onConnect", new Class[]{String.class, String.class, String.class, String.class, boolean.class,
                        String.class}, "Mestre", "127.0.0.1", String.valueOf(cloud.getPort()), "", true, "mestre");
                return null;
            });
            waitFor(() -> ns.isConnected() && ns.isGm(), "mestre entrou na mesa da nuvem");
            waitFor(() -> !((boolean) field(m.network, "connecting")), "terminou de entrar");
            waitFor(() -> "SEGREDOS".equals(notes.get(field(m, "campaign"))), "o diario dele veio da nuvem");

            // mostra a cena da biblioteca dele: ela vai pro servidor
            fx(() -> call(m, "openMapFromMesa", new Class[]{String.class, boolean.class}, "Taverna", false));
            waitFor(() -> "Taverna".equals(scenes.getScene().getName()), "cena aberta");
            long end = System.currentTimeMillis() + 10_000;
            String state = "";
            while (System.currentTimeMillis() < end) {
                cloud.saveAll();
                state = Files.readString(dir.resolve("servidor").resolve("mesas").resolve(code).resolve("estado.json"));
                if (state.contains("Taverneiro")) break;
                Thread.sleep(200);
            }
            assertTrue(state.contains("Taverneiro"), "a cena que o mestre mostrou ficou no servidor");
        } finally {
            if (main != null) {
                Main mm = main;
                fx(() -> {
                    ((NetworkService) field(mm, "networkService")).disconnect();
                    ((Stage) field(mm, "stage")).close();
                    return null;
                });
            }
            cloud.close();
        }
    }
}
