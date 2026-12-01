package com.vttcaseiro.app;

import com.vttcaseiro.library.LibraryStorage;
import com.vttcaseiro.model.MapZone;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.model.Wall;
import com.vttcaseiro.repository.MesaRepository;
import com.vttcaseiro.service.ImageAssetService;
import com.vttcaseiro.service.SceneService;
import com.vttcaseiro.service.TableService;
import com.vttcaseiro.view.MapView;
import com.vttcaseiro.view.TokenNode;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Andares na janela principal: botoes, mapa, TV, escada, neblina e apagar. */
class FloorUiTest {

    private static boolean fxReady;

    @BeforeAll
    static void startFx() {
        if (Boolean.getBoolean("vtt.skipUi") || java.awt.GraphicsEnvironment.isHeadless()) return;
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            fxReady = started.await(10, TimeUnit.SECONDS);
        } catch (IllegalStateException alreadyStarted) {
            fxReady = true;
        } catch (Throwable ex) {
            fxReady = false;
        }
        if (fxReady) Platform.setImplicitExit(false);
    }

    private interface Step {
        void run() throws Exception;
    }

    private static void onFx(Step r) throws Exception {
        AtomicReference<Throwable> err = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                r.run();
            } catch (Throwable t) {
                err.set(t);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(30, TimeUnit.SECONDS), "FX travou");
        if (err.get() != null) throw new AssertionError(err.get());
    }

    private static Field field(String name) throws ReflectiveOperationException {
        Field f = Main.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static Set<String> shown(Node n) {
        Set<String> out = new TreeSet<>();
        if (n instanceof TokenNode t) out.add(t.getModel().getName());
        else if (n instanceof Parent p) for (Node c : p.getChildrenUnmodifiable()) out.addAll(shown(c));
        return out;
    }

    /** So pra olhar, com -Dvtt.fotos=true. */
    private static void snap(Scene scene, String name) throws Exception {
        if (!Boolean.getBoolean("vtt.fotos")) return;
        var shot = scene.snapshot(null);
        BufferedImage o = new BufferedImage((int) shot.getWidth(), (int) shot.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < o.getHeight(); y++) {
            for (int x = 0; x < o.getWidth(); x++) o.setRGB(x, y, shot.getPixelReader().getArgb(x, y));
        }
        javax.imageio.ImageIO.write(o, "png", new java.io.File("target/andar-" + name + ".png"));
    }

    private static byte[] picture(int w, int h, Color c, String text) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(c);
        g.fillRect(0, 0, w, h);
        g.setColor(Color.WHITE);
        g.setFont(g.getFont().deriveFont(60f));
        g.drawString(text, w / 3, h / 2);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    @Test
    void theViewWaitsUntilTheMapHasASize() throws Exception {
        Assumptions.assumeTrue(fxReady, "sem tela");
        java.util.concurrent.atomic.AtomicInteger ran = new java.util.concurrent.atomic.AtomicInteger();
        AtomicReference<MapView> map = new AtomicReference<>();
        onFx(() -> {
            map.set(new MapView(new SceneModel()));
            Main.whenSized(map.get(), () -> {
                assertTrue(map.get().getWidth() > 0 && map.get().getHeight() > 0);
                ran.incrementAndGet();
            });
        });
        onFx(() -> assertEquals(0, ran.get(), "sem tamanho, espera"));
        onFx(() -> map.get().resize(738, 0));
        onFx(() -> assertEquals(0, ran.get(), "so a largura nao basta"));
        onFx(() -> map.get().resize(738, 500));
        onFx(() -> assertEquals(1, ran.get()));
        onFx(() -> map.get().resize(900, 600));
        onFx(() -> {
            assertEquals(1, ran.get(), "uma vez so: mudar a janela depois nao mexe na vista");
            Main.whenSized(map.get(), ran::incrementAndGet);
            assertEquals(2, ran.get(), "ja tem tamanho: na hora");
        });
    }

    @Test
    void eachFloorHasItsOwnThings(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(fxReady, "sem tela");
        Path mesa = Files.createDirectories(dir.resolve("Campanha"));
        AtomicReference<Main> app = new AtomicReference<>();
        AtomicReference<Stage> window = new AtomicReference<>();
        int[] up = new int[1];
        TokenModel lyra = new TokenModel("Lyra", null);
        TokenModel guard = new TokenModel("Guarda", null);
        try {
            onFx(() -> {
                Main main = new Main();
                app.set(main);
                Stage stage = new Stage();
                window.set(stage);
                field("stage").set(main, stage);
                Method m = Main.class.getDeclaredMethod("onMesaChosen", MesaRepository.class);
                m.setAccessible(true);
                m.invoke(main, new LibraryStorage(mesa));
                stage.setWidth(1440);
                stage.setHeight(880);
                stage.show();

                SceneService scenes = (SceneService) field("sceneService").get(main);
                ImageAssetService images = (ImageAssetService) field("imageAssetService").get(main);
                assertFalse(((VBox) field("floorBar").get(main)).isVisible(), "cena comum: sem botoes");
                SceneModel s = scenes.getScene();
                s.setBackgroundImageAssetId(images.storeBytes(picture(1400, 840, new Color(40, 70, 50), "TERREO"), "a.png"));
                up[0] = s.addFloor("1º andar", true).id;
                // imagem de outro tamanho: o andar continua alinhado com a base
                s.findFloor(up[0]).orElseThrow().imageAssetId =
                        images.storeBytes(picture(700, 420, new Color(80, 50, 40), "CIMA"), "b.png");
                scenes.replaceScene(s);
                MapView map = (MapView) field("mapView").get(main);
                assertEquals(1400, map.mapWidth());

                // o ajuste de mapa grande atrasou (PC lento): nao tira o zoom escolhido nem mexe em outro mapa
                double before = map.getZoom();
                map.applyView(700, 420, 1.4);
                main.fitNewMap(map, before);
                assertEquals(1.4, map.getZoom(), 0.001);
                main.fitNewMap(new MapView(new SceneModel()), 1.4);
                assertEquals(1.4, map.getZoom(), 0.001);
                main.fitNewMap(map, 1.4);
                assertTrue(map.getZoom() < 1.4, "sem ninguem mexer, continua mostrando o mapa inteiro");

                lyra.setOwnerId("ana");
                lyra.setX(280);
                lyra.setY(280);
                scenes.addToken(lyra);
                guard.setFloor(up[0]);
                guard.setX(420);
                guard.setY(280);
                scenes.addToken(guard);
                assertEquals(Set.of("Lyra"), shown((MapView) field("mapView").get(main)));
                Method tv = Main.class.getDeclaredMethod("openTvWindow");
                tv.setAccessible(true);
                tv.invoke(main);
            });
            Thread.sleep(700);
            onFx(() -> {
                Main main = app.get();
                SceneService scenes = (SceneService) field("sceneService").get(main);
                MapView map = (MapView) field("mapView").get(main);
                assertTrue(map.getWidth() > 0);
                map.applyView(300, 420, 1.2, false);
                // muda o tamanho duas vezes com a tela ainda deslizando: guarda o destino, nao o meio do caminho
                map.applyView(1050, 420, 1.2);
                assertEquals(1050, map.viewTarget()[0], 1);
                assertNotEquals(1050, map.viewCenter()[0], 20, "ainda esta deslizando");
                main.changeGrid(() -> scenes.setMapSizeCells(10, 6)); // 700 x 420
                main.changeGrid(() -> scenes.setMapSizeCells(20, 12)); // 1400 x 840
            });
            Thread.sleep(700);
            onFx(() -> {
                Main main = app.get();
                MapView after = (MapView) field("mapView").get(main);
                assertEquals(1050, after.viewCenter()[0], 2, "mudancas seguidas nao deslocam a tela");
                assertEquals(420, after.viewCenter()[1], 2);
                assertEquals(1.2, after.getZoom(), 0.001);
                SceneService scenes = (SceneService) field("sceneService").get(main);
                TableService table = (TableService) field("table").get(main);
                MapView map = (MapView) field("mapView").get(main);
                MapView tv = (MapView) field("tvView").get(main);
                VBox bar = (VBox) field("floorBar").get(main);
                assertTrue(bar.isVisible());
                assertEquals("1º andar", ((Button) bar.getChildren().get(0)).getText(), "o de cima em cima");
                ((Button) bar.getChildren().get(0)).fire();
                assertEquals(up[0], map.getViewFloor());
                assertEquals(1400, map.mapWidth(), "o tamanho e o da base");
                assertEquals(Set.of("Guarda"), shown(map));
                assertEquals(0, tv.getViewFloor(), "ninguem la em cima: a TV nao segue o mestre");
                assertEquals(Set.of("Lyra"), shown(tv));

                // neblina e paredes valem so neste andar
                table.setFogEnabled(true);
                assertTrue(scenes.getScene().fogAt(up[0]).isEnabled());
                assertFalse(scenes.getScene().getFog().isEnabled());
                table.setFogEnabled(false);
                Wall below = new Wall(0, 0, 200, 0, false);
                table.addWall(below);
                Wall above = new Wall(0, 70, 200, 70, false);
                above.setFloor(up[0]);
                table.addWall(above);
                table.clearWalls();
                assertEquals(1, scenes.getScene().getWalls().size());
                assertSame(below, scenes.getScene().getWalls().get(0));

                // escada: entra na zona e sobe, e a TV vai junto
                MapZone stairs = new MapZone();
                stairs.setKind(MapZone.PORTAL);
                stairs.setName("Escada");
                stairs.setTargetFloor(up[0]);
                stairs.setBounds(560, 280, 70, 70);
                scenes.getScene().getZones().add(stairs);
                main.onZoneEntered(stairs, lyra, null, "Ana");
                assertEquals(up[0], lyra.getFloor());
                assertEquals(Set.of("Guarda", "Lyra"), shown(map));
                assertEquals(up[0], tv.getViewFloor());
                assertEquals(Set.of("Guarda", "Lyra"), shown(tv));

                // trocar a cena na tela (ela voltou do servidor) mantem o andar
                scenes.replaceScene(scenes.getScene());
                assertEquals(up[0], ((MapView) field("mapView").get(main)).getViewFloor());
            });
            Thread.sleep(900);
            onFx(() -> {
                Main main = app.get();
                snap(window.get().getScene(), "cima");
                SceneService scenes = (SceneService) field("sceneService").get(main);
                main.moveToFloor(guard, 0);
                assertEquals(0, guard.getFloor());
                main.showFloor(0);
                MapView map = (MapView) field("mapView").get(main);
                assertEquals(Set.of("Guarda"), shown(map));
                scenes.getScene().removeFloor(up[0]);
                scenes.replaceScene(scenes.getScene());
                assertFalse(((VBox) field("floorBar").get(main)).isVisible());
                assertEquals(Set.of("Guarda", "Lyra"), shown((MapView) field("mapView").get(main)));
            });
            Thread.sleep(700);
            onFx(() -> snap(window.get().getScene(), "base"));
        } finally {
            onFx(() -> {
                Main main = app.get();
                if (main != null) {
                    Stage tv = (Stage) field("tvStage").get(main);
                    if (tv != null) tv.close();
                }
                if (window.get() != null) window.get().close();
            });
        }
    }
}
