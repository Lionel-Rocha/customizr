package com.vttcaseiro.app;

import com.vttcaseiro.library.LibraryStorage;
import com.vttcaseiro.model.Campaign;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.net.GameClient;
import com.vttcaseiro.net.GameServer;
import com.vttcaseiro.party.Party;
import com.vttcaseiro.repository.MesaRepository;
import com.vttcaseiro.service.NetworkService;
import com.vttcaseiro.service.PartyService;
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
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Revisao de 30/11, com o programa de verdade: o que e meu nao some por reabrir a cena nem por entrar em outra mesa. */
class HomeDataUiTest {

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

    private static Main open(LibraryStorage mesa) throws Exception {
        return fx(() -> {
            Main main = new Main();
            Field sf = Main.class.getDeclaredField("stage");
            sf.setAccessible(true);
            sf.set(main, new Stage());
            call(main, "onMesaChosen", new Class[]{MesaRepository.class}, mesa);
            return main;
        });
    }

    private static void close(Main main) throws Exception {
        fx(() -> {
            ((NetworkService) field(main, "networkService")).disconnect();
            ((Stage) field(main, "stage")).close();
            return null;
        });
    }

    private static GameClient client(String id) {
        return new GameClient((GameClient.Listener) Proxy.newProxyInstance(HomeDataUiTest.class.getClassLoader(),
                new Class[]{GameClient.Listener.class}, (p, m, a) -> null), null, id);
    }

    private static void connect(Main main, int port, boolean asGm) throws Exception {
        fx(() -> call(main.network, "onConnect", new Class[]{String.class, String.class, String.class, String.class, boolean.class,
                String.class}, "Ana", "127.0.0.1", String.valueOf(port), "", asGm, ""));
    }

    private static List<String> tokens(SceneModel s) {
        return s.getTokens().stream().map(TokenModel::getName).toList();
    }

    private static SceneModel scene(String name, String token) {
        SceneModel s = new SceneModel();
        s.setName(name);
        s.addToken(new TokenModel(token, null));
        return s;
    }

    private static Campaign campaign(String notes) throws Exception {
        Campaign c = new Campaign();
        Field f = Campaign.class.getDeclaredField("gmNotes");
        f.setAccessible(true);
        f.set(c, notes);
        return c;
    }

    private static String notes(Campaign c) throws Exception {
        Field f = Campaign.class.getDeclaredField("gmNotes");
        f.setAccessible(true);
        return (String) f.get(c);
    }

    private static Object openScene(Main main, String name) throws Exception {
        return call(main, "openMapFromMesa", new Class[]{String.class, boolean.class}, name, false);
    }

    private static LibraryStorage myTable(Path dir) throws Exception {
        LibraryStorage mine = new LibraryStorage(Files.createDirectories(dir.resolve("MinhaCampanha")));
        campaign("MINHAS ANOTACOES").save(mine.getRoot());
        mine.saveMap(scene("Taverna", "MEU"), "Taverna");
        mine.saveParty(new Party("MEU GRUPO"));
        return mine;
    }

    @Test
    void reopeningTheOpenSceneKeepsTheLastChanges(@TempDir Path dir) throws Exception {
        LibraryStorage lib = new LibraryStorage(Files.createDirectories(dir.resolve("Mesa")));
        lib.saveMap(scene("Cena", "antigo"), "Cena");
        Main main = open(lib);
        try {
            SceneService scenes = field(main, "sceneService");
            fx(() -> {
                openScene(main, "Cena");
                scenes.addToken(new TokenModel("NOVO", null));
                return openScene(main, "Cena"); // antes do salvamento automatico (2 s)
            });
            assertEquals(List.of("antigo", "NOVO"), fx(() -> tokens(scenes.getScene())));
            assertEquals(List.of("antigo", "NOVO"), tokens(lib.loadMap("Cena")));
        } finally {
            close(main);
        }
    }

    @Test
    void anUnnamedBoardNeverReplacesTheOneFromAnotherDay(@TempDir Path dir) throws Exception {
        LibraryStorage lib = new LibraryStorage(Files.createDirectories(dir.resolve("Mesa")));
        lib.saveMap(scene("Cena sem nome", "outro dia"), "Cena sem nome");
        Main main = open(lib);
        try {
            fx(() -> {
                ((SceneService) field(main, "sceneService")).addToken(new TokenModel("hoje", null));
                return call(main, "flushSceneAutosave", new Class[]{});
            });
            assertEquals(List.of("outro dia"), tokens(lib.loadMap("Cena sem nome")));
            assertEquals(List.of("hoje"), tokens(lib.loadMap("Cena sem nome 2")));
        } finally {
            close(main);
        }
    }

    @Test
    void visitingAnotherTableNeverTouchesMine(@TempDir Path dir) throws Exception {
        LibraryStorage mine = myTable(dir);
        mine.saveCharacter(new com.vttcaseiro.character.CharacterSheet("MINHA FICHA"), "MINHA FICHA");
        mine.saveMob(new com.vttcaseiro.mob.MobSheet("MEU MONSTRO"), "MEU MONSTRO");
        GameServer server = new GameServer(0, scene("Taverna", "DELE"));
        server.start();
        GameClient gm = client("mestre");
        Main main = open(mine);
        try {
            gm.connect("127.0.0.1", server.getPort(), "Mestre", true);
            gm.awaitJoined(15_000);
            gm.sendCampaign(campaign("do mestre"));
            gm.sendPartySync(new Party("GRUPO DO MESTRE"));

            SceneService scenes = field(main, "sceneService");
            // na mesa de la o grupo e outro (copia separada): le sempre o que o programa esta usando agora
            java.util.function.Supplier<PartyService> party = () -> {
                try {
                    return field(main, "partyService");
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            };
            NetworkService ns = field(main, "networkService");
            fx(() -> openScene(main, "Taverna"));
            // mudanca ainda nao gravada quando entra: tem que ser gravada na MINHA cena
            fx(() -> { scenes.addToken(new TokenModel("MEU 2", null)); return null; });
            connect(main, server.getPort(), false);
            waitFor(() -> tokens(scenes.getScene()).equals(List.of("DELE"))
                    && party.get().getParty().getName().equals("GRUPO DO MESTRE"), "entrou na mesa do mestre");
            assertFalse(ns.isGm());
            // as fichas, monstros e cenas da minha mesa nao aparecem na mesa dos outros
            // a lista e trocada logo depois da cena (outra volta do JavaFX): espera em vez de conferir no mesmo instante
            waitFor(() -> HomeDataUiTest.<javafx.scene.control.ListView<String>>field(main, "characterListView").getItems().isEmpty()
                    && HomeDataUiTest.<javafx.scene.control.ListView<String>>field(main, "mobListView").getItems().isEmpty(),
                    "fichas e monstros da minha mesa somem na mesa do mestre");

            fx(() -> {
                call(main.partyUi, "savePartyAndSync", new Class[]{String.class}, "item no baú");
                call(main, "pushCampaign", new Class[]{});
                scenes.moveToken(scenes.getScene().getTokens().get(0).getId(), 50, 50);
                return call(main, "leaveTable", new Class[]{});
            });
            waitFor(() -> tokens(scenes.getScene()).equals(List.of("MEU", "MEU 2")), "a minha cena voltou pra tela");
            assertEquals("MEU GRUPO", fx(() -> party.get().getParty().getName()));
            assertEquals(List.of("MINHA FICHA"), fx(() -> new java.util.ArrayList<>(HomeDataUiTest.<javafx.scene.control.ListView<String>>field(main, "characterListView").getItems())));
            assertEquals(List.of("MEU MONSTRO"), fx(() -> new java.util.ArrayList<>(HomeDataUiTest.<javafx.scene.control.ListView<String>>field(main, "mobListView").getItems())));
            assertEquals("MINHAS ANOTACOES", notes(fx(() -> field(main, "campaign"))));

            // e mexer depois de sair grava o que e meu
            fx(() -> {
                call(main, "pushCampaign", new Class[]{});
                scenes.addToken(new TokenModel("MEU 3", null));
                return call(main, "flushSceneAutosave", new Class[]{});
            });
            assertEquals("MINHAS ANOTACOES", notes(Campaign.load(mine.getRoot())));
            assertEquals("MEU GRUPO", mine.loadParty().orElseThrow().getName());
            assertEquals(List.of("MEU", "MEU 2", "MEU 3"), tokens(mine.loadMap("Taverna")));
        } finally {
            close(main);
            gm.disconnect();
            server.stop();
        }
    }

    @Test
    void aSecondMasterDoesNotReplaceTheHostsCampaign(@TempDir Path dir) throws Exception {
        LibraryStorage mine = myTable(dir);
        GameServer server = new GameServer(0, scene("Taverna", "DELE"));
        server.start();
        java.util.concurrent.atomic.AtomicReference<String> seenByHost = new java.util.concurrent.atomic.AtomicReference<>();
        GameClient host = new GameClient((GameClient.Listener) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class[]{GameClient.Listener.class}, (p, m, a) -> {
                    if (m.getName().equals("onCampaignSync")) seenByHost.set(notes((Campaign) a[0]));
                    return null;
                }), null, "dono");
        Main main = open(mine);
        try {
            host.connect("127.0.0.1", server.getPort(), "Dono", true);
            host.awaitJoined(15_000);
            SceneService scenes = field(main, "sceneService");
            NetworkService ns = field(main, "networkService");
            connect(main, server.getPort(), true);
            waitFor(() -> ns.isConnected() && ns.isGm() && tokens(scenes.getScene()).equals(List.of("DELE")), "segundo mestre");
            waitFor(() -> !((boolean) field(main.network, "connecting")), "terminou de entrar");
            // o dono ainda nao mandou a campanha dele: a minha nao pode ir no lugar, nem se eu mexer
            fx(() -> call(main, "pushCampaign", new Class[]{}));
            Thread.sleep(500);
            assertNull(seenByHost.get());

            host.sendCampaign(campaign("DO DONO"));
            waitFor(() -> "DO DONO".equals(notes(field(main, "campaign"))), "campanha do dono");
            fx(() -> call(main, "pushCampaign", new Class[]{})); // agora sim, e a dele que eu edito
            waitFor(() -> "DO DONO".equals(seenByHost.get()), "edicao do segundo mestre chega no dono");
            assertEquals("MINHAS ANOTACOES", notes(Campaign.load(mine.getRoot())), "e nao grava na minha pasta");
        } finally {
            close(main);
            host.disconnect();
            server.stop();
        }
    }

    @Test
    void whileReconnectingAPlayerIsStillAPlayerAndThenGoesHome(@TempDir Path dir) throws Exception {
        LibraryStorage mine = myTable(dir);
        GameServer server = new GameServer(0, scene("Taverna", "DELE"));
        server.start();
        Main main = open(mine);
        try {
            SceneService scenes = field(main, "sceneService");
            NetworkService ns = field(main, "networkService");
            fx(() -> openScene(main, "Taverna"));
            connect(main, server.getPort(), false);
            waitFor(() -> tokens(scenes.getScene()).equals(List.of("DELE"))
                    && !((boolean) field(main.network, "connecting")), "entrou");
            server.stop(); // a internet caiu
            waitFor(ns::isReconnecting, "tentando voltar");
            assertFalse(ns.isGm(), "nao vira mestre enquanto tenta voltar");
            assertFalse((boolean) fx(() -> call(main, "editsCampaign", new Class[]{})));
            fx(() -> {
                scenes.moveToken(scenes.getScene().getTokens().get(0).getId(), 90, 90);
                call(main, "flushSceneAutosave", new Class[]{});
                return call(main, "onConnectionButton", new Class[]{}); // "Cancelar"
            });
            waitFor(() -> tokens(scenes.getScene()).equals(List.of("MEU")), "voltou pra minha cena");
            assertTrue(ns.isGm(), "sozinho de novo: pode tudo");
            assertEquals(List.of("MEU"), tokens(mine.loadMap("Taverna")));
        } finally {
            close(main);
            server.stop();
        }
    }
}
