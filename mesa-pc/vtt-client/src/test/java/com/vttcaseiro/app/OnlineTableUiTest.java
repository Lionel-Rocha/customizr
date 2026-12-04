package com.vttcaseiro.app;

import com.vttcaseiro.character.CharacterSheet;
import com.vttcaseiro.library.LibraryStorage;
import com.vttcaseiro.model.MapPin;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.model.Wall;
import com.vttcaseiro.net.GameClient;
import com.vttcaseiro.net.GameServer;
import com.vttcaseiro.net.NetCodec;
import com.vttcaseiro.net.NetMessage;
import com.vttcaseiro.party.Party;
import com.vttcaseiro.repository.MesaRepository;
import com.vttcaseiro.service.CharacterService;
import com.vttcaseiro.service.NetworkService;
import com.vttcaseiro.service.SceneService;
import com.vttcaseiro.service.TableService;
import com.vttcaseiro.view.MapView;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.DialogPane;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * O programa inteiro numa mesa online de verdade (servidor e conexoes reais): o que deu errado no teste de 28/11.
 * O outro lado da mesa e um cliente de rede, porque dois programas no mesmo computador teriam a mesma identidade.
 */
class OnlineTableUiTest {

    private static boolean fxReady;
    private final List<Throwable> unexpected = new CopyOnWriteArrayList<>();
    private Thread.UncaughtExceptionHandler oldHandler;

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
    void watchErrors() throws Exception {
        Assumptions.assumeTrue(fxReady, "sem tela");
        oldHandler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> unexpected.add(e));
        fx(() -> {
            Thread.currentThread().setUncaughtExceptionHandler((t, e) -> unexpected.add(e));
            return null;
        });
    }

    @AfterEach
    void noErrors() {
        Thread.setDefaultUncaughtExceptionHandler(oldHandler);
        assertEquals(List.of(), unexpected, "nenhum erro inesperado (os do registro de 28/11 apareciam aqui)");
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
        long end = System.currentTimeMillis() + 10_000;
        while (!c.call()) {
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

    private static Main open(Path mesa) throws Exception {
        return fx(() -> {
            Main main = new Main();
            Stage stage = new Stage();
            Field sf = Main.class.getDeclaredField("stage");
            sf.setAccessible(true);
            sf.set(main, stage);
            call(main, "onMesaChosen", new Class[]{MesaRepository.class}, new LibraryStorage(Files.createDirectories(mesa)));
            stage.setWidth(1200);
            stage.setHeight(800);
            stage.show();
            return main;
        });
    }

    private static void close(Main main) throws Exception {
        fx(() -> {
            NetworkService ns = field(main, "networkService");
            ns.disconnect();
            Stage stage = field(main, "stage");
            stage.close();
            return null;
        });
    }

    /** O outro lado da mesa. */
    static class Peer {
        final Map<String, CharacterSheet> sheets = new ConcurrentHashMap<>();
        final List<String> chats = new CopyOnWriteArrayList<>();
        final List<TokenModel> updated = new CopyOnWriteArrayList<>();
        final Set<String> images = ConcurrentHashMap.newKeySet();
        volatile SceneModel scene;
        volatile boolean sameScene;
        volatile Party party;
        volatile Map<String, String> icons = Map.of();
        volatile String gone;
        final GameClient client;

        Peer(String id, LibraryStorage lib) {
            client = new GameClient((GameClient.Listener) java.lang.reflect.Proxy.newProxyInstance(
                    Peer.class.getClassLoader(), new Class[]{GameClient.Listener.class}, (p, m, a) -> {
                        switch (m.getName()) {
                            case "onSceneSync" -> { scene = (SceneModel) a[0]; sameScene = false; }
                            case "onSceneUpdated" -> { scene = (SceneModel) a[0]; sameScene = true; }
                            case "onCharacterSync" -> sheets.put(((CharacterSheet) a[0]).getId(), (CharacterSheet) a[0]);
                            case "onPartySync" -> party = (Party) a[0];
                            case "onStatusIcons" -> { @SuppressWarnings("unchecked") Map<String, String> i = (Map<String, String>) a[0]; icons = i; }
                            case "onTokenUpdated" -> updated.add((TokenModel) a[0]);
                            case "onImageStored" -> images.add((String) a[0]);
                            case "onChat" -> chats.add((String) a[1]);
                            case "onDisconnected" -> gone = (String) a[0];
                            default -> { }
                        }
                        return null;
                    }), lib == null ? null : lib.getImageAssetStore(), id);
            client.setPlayerSecret("chave-secreta-de-" + id);
        }
    }

    private static int freePort() throws IOException {
        try (ServerSocket s = new ServerSocket(0)) {
            return s.getLocalPort();
        }
    }

    private static List<String> openDialogs() throws Exception {
        return fx(() -> {
            List<String> out = new java.util.ArrayList<>();
            for (Window w : new java.util.ArrayList<>(Window.getWindows())) {
                if (w.getScene() != null && w.getScene().getRoot() instanceof DialogPane d) {
                    out.add(String.valueOf(d.getContentText()));
                    w.hide();
                }
            }
            return out;
        });
    }

    private static byte[] picture(int w, int h, int color) throws IOException {
        var img = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < w; x++) for (int y = 0; y < h; y++) img.setRGB(x, y, color);
        var out = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    private static void shot(Node n, String file) throws Exception {
        String dir = System.getProperty("vtt.snap");
        if (dir == null) return;
        n.applyCss();
        var img = n.snapshot(null, null);
        var out = new java.awt.image.BufferedImage((int) img.getWidth(), (int) img.getHeight(), 2);
        for (int y = 0; y < out.getHeight(); y++) for (int x = 0; x < out.getWidth(); x++) out.setRGB(x, y, img.getPixelReader().getArgb(x, y));
        javax.imageio.ImageIO.write(out, "png", new java.io.File(dir, file));
    }

    @Test
    void theMasterSeesPlayerSheetsMakesThePartyResizesTheMapAndKicks(@TempDir Path dir) throws Exception {
        Main main = open(dir.resolve("Campanha"));
        LibraryStorage anaLib = new LibraryStorage(dir.resolve("ana"));
        Peer ana = new Peer("ana", anaLib);
        Peer late = new Peer("beto", null);
        Peer again = new Peer("ana", null);
        NetworkService ns = field(main, "networkService");
        try {
            CharacterService chars = field(main, "characterService");
            SceneService scenes = field(main, "sceneService");
            TableService table = field(main, "table");
            LibraryStorage lib = fx(() -> Main_repo(main));
            String map = lib.getImageAssetStore().store(picture(1400, 700, 0x335577), "mapa.png");
            // a mesma pessoa ja tinha uma ficha com o nome que a Ana vai usar
            CharacterSheet mine = fx(() -> chars.create("Personagem"));
            fx(() -> {
                SceneModel s = new SceneModel();
                s.setName("Praia");
                s.setBackgroundImageAssetId(map);
                s.setVisionEnabled(true);
                s.setWalls(new java.util.ArrayList<>(List.of(new Wall(700, 0, 700, 350, false))));
                s.getPins().add(new MapPin(1050, 350, "Farol", "info"));
                scenes.replaceScene(s);
                call(main.network, "onHost", new Class[]{String.class, String.class, String.class, String.class}, "Mestre",
                        String.valueOf(freePort()), "", "");
                return null;
            });
            waitFor(() -> ns.getHostPort() > 0 && !ns.getPlayers().isEmpty(), "mesa aberta");
            assertEquals(List.of(), openDialogs());
            Button button = field(main, "connectionButton");
            waitFor(() -> fx(() -> "Fechar mesa".equals(button.getText())), "o botão do alto vira \"Fechar mesa\"");

            ana.client.connect("localhost", ns.getHostPort(), "Ana", false);
            ana.client.awaitJoined(5000);
            waitFor(() -> ana.images.contains(map), "a imagem do mapa chega sozinha");

            // a ficha criada pela jogadora aparece pro mestre (e nao apaga a dele, que tem o mesmo nome)
            CharacterSheet lyra = new CharacterSheet("Personagem");
            lyra.setOwnerPlayerId("ana");
            lyra.setPlayerName("Ana");
            ana.client.sendCharacterSync(lyra);
            waitFor(() -> fx(() -> chars.all().stream().map(CharacterSheet::getId).toList()).containsAll(
                    List.of(lyra.getId(), mine.getId())), "as duas fichas na mesa do mestre");

            // grupo: o mestre escolhe, todos recebem (com as fichas)
            fx(() -> {
                main.partyUi.setPartyMembers(Set.of(lyra.getId(), mine.getId()));
                return null;
            });
            waitFor(() -> ana.party != null && ana.party.getCharacterIds().size() == 2, "o grupo chega na Ana");
            waitFor(() -> ana.sheets.containsKey(mine.getId()), "com a ficha que ela ainda nao tinha");

            // o token dela esta na metade direita; o mapa diminui pra metade
            TokenModel token = new TokenModel("Lyra", null);
            token.setCharacterSheetId(lyra.getId());
            token.setX(1015);
            token.setY(315);
            ana.client.sendAddToken(token);
            waitFor(() -> fx(() -> scenes.getScene().getTokens().size() == 1), "token no mapa");
            fx(() -> {
                MapView mv = field(main, "mapView");
                mv.applyView(1050, 350, 1.4);
                return null;
            });
            Thread.sleep(500);
            fx(() -> {
                main.changeGrid(() -> scenes.setMapSizeCells(10, 5)); // 700 x 350
                return null;
            });
            waitFor(() -> ana.sameScene && ana.scene.getGrid().getMapWidthCells() == 10, "a Ana recebe o tamanho novo");
            TokenModel hers = ana.scene.getTokens().get(0);
            assertEquals(525, hers.getX() + 35, 0.5, "o token continua no mesmo lugar do desenho");
            assertEquals(175, hers.getY() + 35, 0.5);
            assertEquals(350, ana.scene.getWalls().get(0).getX1(), 0.5, "as paredes tambem");
            assertEquals(525, ana.scene.getPins().get(0).getX(), 0.5, "e os pins");
            Thread.sleep(600);
            fx(() -> {
                MapView mv = field(main, "mapView");
                assertEquals(1.4, mv.getZoom(), 0.01, "o mestre nao perde o zoom");
                assertEquals(525, mv.viewCenter()[0], 2, "nem a posicao");
                main.changeGrid(() -> scenes.setGridFeetPerCell(10));
                return null;
            });
            waitFor(() -> ana.scene.getGrid().getFeetPerCell() == 10, "os pés por casa vão pra mesa");

            // trocar a imagem do mapa (o dobro do tamanho) e desfazer
            String night = lib.getImageAssetStore().store(picture(1600, 900, 0x111133), "noite.png");
            fx(() -> {
                main.changeMapImage(night);
                return null;
            });
            waitFor(() -> ana.sameScene && night.equals(ana.scene.getBackgroundImageAssetId()) && ana.images.contains(night),
                    "a imagem nova chega na Ana");

            // pin travado nao se move
            fx(() -> {
                MapPin pin = scenes.getScene().getPins().get(0);
                double x = pin.getX();
                table.lockPins(List.of(pin), true);
                table.movePin(pin, 10, 10);
                assertEquals(x, pin.getX(), 0.001);
                table.lockPins(List.of(pin), false);
                table.movePin(pin, 10, 10);
                assertEquals(10, pin.getX(), 0.001);
                return null;
            });

            // trocar a imagem do token: quem recebe ganha a imagem, e nenhum caminho deste computador
            String face = lib.getImageAssetStore().store(picture(64, 64, 0xAA3355), "rosto.png");
            fx(() -> {
                TokenModel t = scenes.getScene().getTokens().get(0);
                table.setTokenImage(t, face, "C:\\Users\\Pedro\\Pictures\\rosto.png");
                return null;
            });
            waitFor(() -> ana.images.contains(face), "a imagem trocada chega");
            waitFor(() -> ana.updated.stream().anyMatch(t -> face.equals(t.getImageAssetId())), "com o id dela");
            assertTrue(ana.updated.stream().allMatch(t -> t.getImagePath() == null), "sem o caminho do arquivo");
            assertTrue(ana.sheets.values().stream().allMatch(s -> s.getPortraitImagePath() == null));

            // quem entra depois recebe o grupo e as fichas
            late.client.connect("localhost", ns.getHostPort(), "Beto", false);
            late.client.awaitJoined(5000);
            waitFor(() -> late.party != null && late.party.getCharacterIds().size() == 2
                    && late.sheets.containsKey(lyra.getId()) && late.sheets.containsKey(mine.getId()), "grupo completo pro Beto");
            fx(() -> {
                shot(((Stage) field(main, "stage")).getScene().getRoot(), "online-mestre.png");
                call(main, "openPanel", new Class[]{String.class}, "Rede");
                return null;
            });
            Thread.sleep(500);
            fx(() -> {
                shot(((Stage) field(main, "stage")).getScene().getRoot(), "online-rede.png");
                return null;
            });

            // tirar da mesa
            ns.sendKick("ana");
            waitFor(() -> ana.gone != null, "a Ana saiu");
            assertTrue(ana.gone.contains("O mestre tirou você"), ana.gone);
            waitFor(() -> ns.getPlayers().size() == 2, "lista sem a Ana");

            // fecha, abre de novo: o servidor novo volta com as fichas dos jogadores e o grupo
            late.client.disconnect();
            fx(() -> {
                call(main, "leaveTable", new Class[0]);
                return null;
            });
            waitFor(() -> fx(() -> {
                main.refreshConnectionButton();
                return "Conectar".equals(button.getText());
            }), "o botão volta a \"Conectar\"");
            fx(() -> {
                call(main.network, "onHost", new Class[]{String.class, String.class, String.class, String.class}, "Mestre",
                        String.valueOf(freePort()), "", "");
                return null;
            });
            waitFor(() -> ns.getHostPort() > 0 && !ns.getPlayers().isEmpty(), "mesa reaberta");
            Thread.sleep(500);
            again.client.connect("localhost", ns.getHostPort(), "Ana", false);
            again.client.awaitJoined(5000);
            waitFor(() -> again.sheets.containsKey(lyra.getId()) && again.party != null
                    && again.party.getCharacterIds().size() == 2, "a ficha da Ana e o grupo voltam");

            // trocou de computador: o mestre devolve o que era dela
            fx(() -> {
                assertTrue(main.moveOwnership("ana", "novo-123") >= 1);
                assertEquals("novo-123", chars.findById(lyra.getId()).orElseThrow().getOwnerPlayerId());
                return null;
            });
            assertEquals(List.of(), openDialogs());
        } finally {
            again.client.disconnect();
            late.client.disconnect();
            ana.client.disconnect();
            close(main);
        }
    }

    private static LibraryStorage Main_repo(Main main) throws Exception {
        return (LibraryStorage) OnlineTableUiTest.<MesaRepository>field(main, "mesaRepository");
    }

    @Test
    void thePlayerJoinsWithoutAFalseErrorAndKeepsSeeingTheMap(@TempDir Path dir) throws Exception {
        LibraryStorage gmLib = new LibraryStorage(dir.resolve("mestre"));
        String map = gmLib.getImageAssetStore().store(picture(1400, 900, 0x446688), "mapa.png");
        SceneModel scene = new SceneModel();
        scene.setName("Cena");
        scene.setBackgroundImageAssetId(map);
        scene.setVisionEnabled(true);
        scene.setWalls(new java.util.ArrayList<>(List.of(new Wall(100, 100, 100, 800, false))));
        GameServer server = new GameServer(0, scene, gmLib.getImageAssetStore());
        server.start();
        Peer gm = new Peer("mestre", gmLib);
        Main main = open(dir.resolve(".online").resolve("Online - teste"));
        NetworkService ns = field(main, "networkService");
        try {
            gm.client.connect("localhost", server.getPort(), "Mestre", true);
            gm.client.awaitJoined(5000);
            CharacterService chars = field(main, "characterService");
            // criada antes de conectar, nesta mesa: chega no mestre ao entrar
            CharacterSheet before = fx(() -> {
                CharacterSheet s = chars.create("Antes");
                s.setOwnerPlayerId(ns.getPlayerId());
                chars.save(s);
                return s;
            });
            fx(() -> {
                call(main.network, "onConnect", new Class[]{String.class, String.class, String.class, String.class, boolean.class, String.class},
                        "Ana", "localhost", String.valueOf(server.getPort()), "", false, "");
                return null;
            });
            waitFor(() -> ns.getConnectionCount() == 1 && !ns.getPlayers().isEmpty(), "entrou");
            Thread.sleep(700);
            assertEquals(List.of(), openDialogs(), "antes aparecia \"Não foi possível conectar: null\" em toda conexão que dava certo");
            waitFor(() -> gm.sheets.containsKey(before.getId()), "a ficha criada antes chega no mestre");
            CharacterSheet now = fx(() -> {
                CharacterSheet s = chars.create("José");
                s.setOwnerPlayerId(ns.getPlayerId());
                chars.save(s);
                call(main, "shareNewSheet", new Class[]{CharacterSheet.class}, s);
                return s;
            });
            waitFor(() -> gm.sheets.containsKey(now.getId()), "e a criada agora tambem");

            TokenModel t = new TokenModel("Aria", null);
            t.setOwnerId(ns.getPlayerId());
            t.setX(700);
            t.setY(420);
            gm.client.sendAddToken(t);
            SceneService scenes = field(main, "sceneService");
            waitFor(() -> fx(() -> scenes.getScene().getTokens().size() == 1), "token da Ana");
            waitFor(() -> fx(() -> ((MapView) field(main, "mapView")).backgroundImage() != null), "imagem do mapa");
            fx(() -> {
                ((MapView) field(main, "mapView")).applyView(735, 455, 1.2);
                return null;
            });
            Thread.sleep(500);

            // o mestre diminui o mapa, mas o token fica de fora (mesa de uma versao que nao leva tudo junto)
            SceneModel smaller = NetCodec.decode(NetCodec.encode(NetMessage.sceneSwitch(scene))).scene;
            smaller.getTokens().clear();
            smaller.getTokens().add(t);
            smaller.getGrid().setMapSizeCells(10, 6);
            gm.client.sendSceneUpdate(smaller);
            waitFor(() -> fx(() -> ((MapView) field(main, "mapView")).mapWidth() == 700), "tamanho novo");
            Thread.sleep(700);
            fx(() -> {
                MapView mv = field(main, "mapView");
                assertEquals(1.2, mv.getZoom(), 0.01, "o zoom continua");
                assertEquals(735 / 1400.0 * 700, mv.viewCenter()[0], 25, "no mesmo pedaço do mapa");
                Field area = MapView.class.getDeclaredField("visibleArea");
                area.setAccessible(true);
                javafx.scene.shape.Shape visible = (javafx.scene.shape.Shape) area.get(mv);
                assertTrue(visible.getLayoutBounds().getWidth() > 100, "mesmo com o token fora do mapa, ele continua vendo");
                shot(mv, "online-jogador.png");
                return null;
            });

            // monstro e do mestre
            fx(() -> {
                Platform.runLater(() -> { // fecha o aviso que vai abrir
                    for (Window w : new java.util.ArrayList<>(Window.getWindows())) {
                        if (w.getScene() != null && w.getScene().getRoot() instanceof DialogPane) w.hide();
                    }
                });
                assertEquals(false, call(main, "masterOnly", new Class[]{String.class}, "coloca monstros no mapa"));
                return null;
            });

            // um alvo por vez; com Ctrl+Shift, mais de um
            fx(() -> {
                MapView mv = field(main, "mapView");
                TokenModel a = scenes.getScene().getTokens().get(0);
                TokenModel b = new TokenModel("Goblin", null);
                scenes.getScene().getTokens().add(b);
                mv.toggleTarget(a);
                mv.toggleTarget(b);
                assertEquals(List.of(b), mv.getTargets(), "o anterior sai");
                mv.toggleExtraTarget(a);
                assertEquals(2, mv.getTargets().size());
                mv.toggleTarget(a);
                assertEquals(0, mv.getTargets().size(), "mirar de novo num alvo tira a mira");
                return null;
            });
        } finally {
            close(main);
            gm.client.disconnect();
            server.stop();
        }
    }
}
