package com.vttcaseiro.app;

import com.vttcaseiro.model.MapSound;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.model.Wall;
import com.vttcaseiro.view.MapView;
import javafx.application.Platform;
import javafx.geometry.Point2D;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.image.WritableImage;
import javafx.stage.Stage;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Som preso no mapa (icone so do mestre, de onde cada um ouve), mouse dos outros e a ferramenta de alinhar a grade. */
class MapExtrasUiTest {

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

    private static void onFx(Runnable r) throws Exception {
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
        assertTrue(done.await(20, TimeUnit.SECONDS), "FX travou");
        if (err.get() != null) throw new AssertionError(err.get());
    }

    private static <T> T field(MapView view, String name) {
        try {
            Field f = MapView.class.getDeclaredField(name);
            f.setAccessible(true);
            @SuppressWarnings("unchecked") T t = (T) f.get(view);
            return t;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** Jogador que controla o token com dono "p". */
    private static MapView.TokenActions player() {
        return (MapView.TokenActions) Proxy.newProxyInstance(MapView.class.getClassLoader(),
                new Class<?>[]{MapView.TokenActions.class}, (p, m, a) -> {
                    if (m.getName().equals("isGm")) return false;
                    if (m.getName().equals("canControl")) return a[0] instanceof TokenModel t && "p".equals(t.getOwnerId());
                    Class<?> t = m.getReturnType();
                    if (t == boolean.class) return false;
                    if (t == int.class) return 0;
                    if (t == double.class) return 0.0;
                    if (t == long.class) return 0L;
                    return null;
                });
    }

    private static void snap(Node view, String name) {
        String dir = System.getProperty("vtt.snapDir");
        if (dir == null) return;
        WritableImage img = view.snapshot(null, null);
        java.awt.image.BufferedImage out = new java.awt.image.BufferedImage((int) img.getWidth(), (int) img.getHeight(),
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < out.getHeight(); y++)
            for (int x = 0; x < out.getWidth(); x++) out.setRGB(x, y, img.getPixelReader().getArgb(x, y));
        try {
            javax.imageio.ImageIO.write(out, "png", new java.io.File(dir, name));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    @Test
    void soundIconIsTheMastersAndEachOneHearsFromTheirToken() throws Exception {
        Assumptions.assumeTrue(fxReady, "sem tela");
        SceneModel scene = new SceneModel();
        scene.getGrid().setCellSize(70);
        scene.getGrid().setFeetPerCell(5);
        scene.getWalls().add(new Wall(420, 0, 420, 560, false));
        MapSound fire = new MapSound("Fogueira", 210, 280, 30);
        fire.setSound("fogo.ogg", "fogo");
        scene.getSounds().add(fire);
        TokenModel hero = new TokenModel("Heroi", null);
        hero.setX(140);
        hero.setY(140);
        hero.setOwnerId("p");
        scene.addToken(hero);

        onFx(() -> {
            MapView view = new MapView(scene);
            Stage stage = new Stage();
            stage.setScene(new Scene(view, 900, 600));
            view.redrawWalls();
            Group lights = field(view, "lightLayer");
            assertEquals(1, lights.getChildren().size(), "mestre ve o som (raio + alto-falante)");
            assertEquals(14, view.pxPerFoot(), 1e-9);
            assertEquals(1, view.soundsHere().size());
            assertEquals(1, view.listenerPoints().size(), "mestre sem token selecionado: ouve pelo meio da tela");

            view.showCursor("Ana", 300.0, 200.0);
            view.showCursor("Beto", 500.0, 350.0);
            Group cursors = field(view, "cursorLayer");
            assertEquals(2, cursors.getChildren().size());
            assertTrue(cursors.getChildren().get(0).isVisible());
            snap(view, "mestre.png");
            java.util.Map<String, Group> byName = field(view, "cursors");
            view.showCursor("Ana", null, null);
            assertFalse(byName.get("Ana").isVisible(), "saiu do mapa: some");
            view.showCursor("Ana", 310.0, 210.0);
            assertEquals(2, cursors.getChildren().size(), "a mesma setinha, nao uma nova");
            assertTrue(byName.get("Ana").isVisible());
            assertEquals(310, byName.get("Ana").getLayoutX(), 1e-9);

            view.setTokenActions(player());
            view.redrawWalls();
            assertEquals(0, lights.getChildren().size(), "jogador nao ve o icone do som");
            List<double[]> ears = view.listenerPoints();
            assertEquals(1, ears.size());
            assertEquals(175, ears.get(0)[0], 1e-9, "ouve pelo centro do proprio token");
            assertEquals(175, ears.get(0)[1], 1e-9);
            double g = com.vttcaseiro.service.SoundReach.gain(fire, ears, view.wallsHere(), view.pxPerFoot());
            assertTrue(g > 0.6 && g < 0.8, "perto da fogueira: " + g);
        });
    }

    @Test
    void playerWithAConeSeesOnlyInFront() throws Exception {
        Assumptions.assumeTrue(fxReady, "sem tela");
        SceneModel scene = new SceneModel();
        scene.getGrid().setCellSize(70);
        scene.getGrid().setFeetPerCell(5);
        scene.setVisionEnabled(true);
        TokenModel hero = new TokenModel("Heroi", null);
        hero.setX(630);
        hero.setY(420);
        hero.setOwnerId("p");
        hero.setVisionAngle(90);
        hero.setFacingDegrees(0.0);
        scene.addToken(hero);
        onFx(() -> {
            MapView view = new MapView(scene);
            Stage stage = new Stage();
            stage.setScene(new Scene(view, 900, 600));
            view.setTokenActions(player());
            view.updateVision();
            javafx.scene.shape.Shape seen = field(view, "visibleArea");
            assertTrue(seen.contains(1200, 455), "na frente (direita)");
            assertFalse(seen.contains(200, 455), "atras");
            assertFalse(seen.contains(665, 1000), "do lado");
            assertTrue(seen.contains(610, 455), "encostado");
            snap(view, "cone.png");
        });
    }

    @Test
    void gridAlignToolGivesTheRawRectangle() throws Exception {
        Assumptions.assumeTrue(fxReady, "sem tela");
        SceneModel scene = new SceneModel();
        scene.getGrid().setCellSize(70);
        double[] got = new double[4];
        onFx(() -> {
            MapView view = new MapView(scene);
            Stage stage = new Stage();
            stage.setScene(new Scene(view, 900, 600));
            stage.show();
            view.setWallHandler(new MapView.WallHandler() {
                @Override public void add(Wall w) { }
                @Override public void remove(Wall w) { }
                @Override public void toggleDoor(Wall w) { }
                @Override public void gridArea(double x, double y, double w, double h) {
                    got[0] = x; got[1] = y; got[2] = w; got[3] = h;
                }
            });
            view.setWallTool(MapView.TOOL_GRID_ALIGN);
            Node content = field(view, "content");
            Point2D a = content.localToScene(263, 151); // fora da grade de 70: nao pode encaixar
            Point2D b = content.localToScene(113, 51);  // arrastado de baixo pra cima
            PinDragUiTest.mouse(view, MouseEvent.MOUSE_PRESSED, a, MouseButton.PRIMARY);
            PinDragUiTest.mouse(view, MouseEvent.MOUSE_DRAGGED, b, MouseButton.PRIMARY);
            PinDragUiTest.mouse(view, MouseEvent.MOUSE_RELEASED, b, MouseButton.PRIMARY);
            stage.close();
        });
        assertEquals(113, got[0], 0.5);
        assertEquals(51, got[1], 0.5);
        assertEquals(150, got[2], 0.5);
        assertEquals(100, got[3], 0.5);
    }
}
