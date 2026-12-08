package com.vttcaseiro.view;

import com.vttcaseiro.model.SceneModel;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Minimapa: so com o mapa maior que a tela; a miniatura e o mapa inteiro (esquerda vermelha, direita azul); clique leva a vista. */
class MiniMapUiTest {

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
        assertTrue(done.await(60, TimeUnit.SECONDS), "FX travou");
        if (err.get() != null) throw new AssertionError(err.get());
    }

    @Test
    void showsWholeMapAndJumps() throws Exception {
        Assumptions.assumeTrue(fxReady, "sem tela");
        BufferedImage img = new BufferedImage(2000, 1000, BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = img.createGraphics();
        g.setColor(java.awt.Color.RED);
        g.fillRect(0, 0, 1000, 1000);
        g.setColor(java.awt.Color.BLUE);
        g.fillRect(1000, 0, 1000, 1000);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(img, "png", out);
        SceneModel scene = new SceneModel();
        scene.setBackgroundImageData(java.util.Base64.getEncoder().encodeToString(out.toByteArray()));
        scene.getGrid().setVisible(false);
        onFx(() -> {
            MapView view = new MapView(scene);
            MiniMap mini = new MiniMap(view);
            StackPane root = new StackPane(view, mini);
            Stage stage = new Stage();
            stage.setScene(new Scene(root, 800, 500));
            stage.show();
            view.loadBackgroundImage();
            view.fitToView();
            root.layout();
            mini.tick();
            assertFalse(mini.isVisible(), "o mapa cabe inteiro: sem minimapa");

            view.applyView(1500, 500, 1.0, false); // zoom 1 num mapa de 2000: nao cabe
            mini.tick();
            assertTrue(mini.isVisible());
            javafx.scene.image.WritableImage shot = mini.shotForTest();
            assertNotNull(shot);
            javafx.scene.paint.Color left = shot.getPixelReader().getColor((int) (shot.getWidth() * 0.25), (int) (shot.getHeight() / 2));
            javafx.scene.paint.Color right = shot.getPixelReader().getColor((int) (shot.getWidth() * 0.75), (int) (shot.getHeight() / 2));
            assertTrue(left.getRed() > 0.8 && left.getBlue() < 0.2, "esquerda vermelha: " + left);
            assertTrue(right.getBlue() > 0.8 && right.getRed() < 0.2, "direita azul: " + right);
            assertEquals(MiniMap.SIDE, shot.getWidth(), 1.5, "mapa inteiro na largura da miniatura");

            // clique no quarto esquerdo: a vista vai pra la
            mini.jumpForTest(shot.getWidth() * 0.25, shot.getHeight() / 2);
            double[] c = view.viewCenter();
            assertEquals(500, c[0], 15);
            assertEquals(500, c[1], 15);

            mini.setEnabled(false);
            mini.tick();
            assertFalse(mini.isVisible(), "desligado nas configuracoes");
            mini.stop();
            stage.close();
        });
    }
}
