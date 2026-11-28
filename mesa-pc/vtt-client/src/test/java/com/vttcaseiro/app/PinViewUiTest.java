package com.vttcaseiro.app;

import com.vttcaseiro.library.LibraryStorage;
import com.vttcaseiro.model.MapPin;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.repository.MesaRepository;
import com.vttcaseiro.service.SceneService;
import com.vttcaseiro.view.MapView;
import com.vttcaseiro.view.PinView;
import javafx.application.Platform;
import javafx.geometry.Point2D;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.stage.Popup;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Tamanho dos pins (geral e de cada um) e filtro por tipo: so muda a tela, e o pin nunca sai do ponto marcado. */
class PinViewUiTest {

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

    private interface Action {
        void run() throws Exception;
    }

    private static void onFx(Action r) throws Exception {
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
        assertTrue(done.await(40, TimeUnit.SECONDS), "FX travou");
        if (err.get() != null) throw new AssertionError(err.get());
    }

    private static Object field(Object o, String name) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    private static void shot(Node n, String file) throws Exception {
        String dir = System.getProperty("vtt.snap");
        if (dir == null) return;
        n.applyCss();
        var img = n.snapshot(null, null);
        var out = new java.awt.image.BufferedImage((int) img.getWidth(), (int) img.getHeight(),
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < out.getHeight(); y++) {
            for (int x = 0; x < out.getWidth(); x++) out.setRGB(x, y, img.getPixelReader().getArgb(x, y));
        }
        javax.imageio.ImageIO.write(out, "png", new java.io.File(dir, file));
    }

    @Test
    void sizesAndFiltersOnlyChangeHowPinsLook(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(fxReady, "sem tela");
        double pins = PinView.pinScale(); // preferencia de quem roda o teste: devolve no fim
        Path mesa = Files.createDirectories(dir.resolve("Campanha"));
        try {
            onFx(() -> {
                Main main = new Main();
                Stage stage = new Stage();
                Field sf = Main.class.getDeclaredField("stage");
                sf.setAccessible(true);
                sf.set(main, stage);
                Method m = Main.class.getDeclaredMethod("onMesaChosen", MesaRepository.class);
                m.setAccessible(true);
                m.invoke(main, new LibraryStorage(mesa));
                stage.setWidth(1200);
                stage.setHeight(800);
                stage.show();
                SceneModel scene = new SceneModel();
                MapPin capital = new MapPin(500, 300, "Lavewvein", "capital");
                capital.setScale(2.2);
                scene.getPins().add(capital);
                scene.getPins().add(new MapPin(800, 420, "Vau", "vila"));
                scene.getPins().add(new MapPin(300, 500, "Covil", "masmorra"));
                MapPin label = new MapPin(650, 180, "CUROWYA", MapPin.LABEL);
                label.setLabelStyle(MapPin.STYLE_TITLE);
                label.setLabelSize(40);
                scene.getPins().add(label);
                ((SceneService) field(main, "sceneService")).replaceScene(scene);

                MapView map = (MapView) field(main, "mapView");
                Group layer = (Group) field(map, "pinLayer");
                assertEquals(4, layer.getChildren().size());
                for (double size : new double[]{0.4, 1, 2.5}) {
                    PinView.setPinScale(size);
                    for (double zoom : new double[]{0.3, 1, 3.5}) {
                        map.applyView(500, 300, zoom);
                        map.updatePinScale();
                        Node n = layer.getChildren().get(0);
                        Point2D at = n.localToParent(0, 0);
                        assertEquals(500, at.getX(), 0.001, "o ponto marcado nao sai do lugar (zoom " + zoom + ")");
                        assertEquals(300, at.getY(), 0.001);
                        double onScreen = n.localToParent(16, 0).subtract(at).magnitude() * map.getZoom();
                        assertEquals(16 * size * 2.2, onScreen, 0.01, "mesmo tamanho na tela com qualquer zoom");
                    }
                }
                PinView.setPinScale(1);
                map.fitToView();

                PinView.setShown("vila", false);
                Method redraw = Main.class.getDeclaredMethod("redrawAllPins");
                redraw.setAccessible(true);
                redraw.invoke(main);
                assertEquals(3, layer.getChildren().size(), "so a vila some");
                assertTrue(((Node) field(main, "pinViewBtn")).getStyleClass().contains("tool-button-active"), "botao aceso");
                assertEquals(4, scene.getPins().size(), "a cena nao muda");

                Method open = Main.class.getDeclaredMethod("showPinView", Node.class);
                open.setAccessible(true);
                open.invoke(main, field(main, "pinViewBtn"));
                shot(stage.getScene().getRoot(), "pins-tela.png");
                for (Window w : new java.util.ArrayList<>(Window.getWindows())) {
                    if (w instanceof Popup p) {
                        shot(p.getScene().getRoot(), "pins-janelinha.png");
                        p.hide();
                    }
                }

                Method reveal = Main.class.getDeclaredMethod("revealPinKind", String.class);
                reveal.setAccessible(true);
                reveal.invoke(main, "vila"); // procurou ou criou uma vila: aparece de novo
                assertEquals(4, layer.getChildren().size());
                PinView.showAll(false);
                redraw.invoke(main);
                assertEquals(0, layer.getChildren().size());
                stage.close();
            });
        } finally {
            PinView.showAll(true);
            PinView.setPinScale(pins);
        }
    }
}
