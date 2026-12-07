package com.vttcaseiro.app;

import com.vttcaseiro.library.LibraryStorage;
import com.vttcaseiro.repository.MesaRepository;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.DialogPane;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** "Nova cena": tres caminhos (imagem, geradores, importar), cada um com as opcoes dele. */
class NewSceneChooserUiTest {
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

    private static void all(Node n, List<Node> out) {
        out.add(n);
        if (n instanceof Parent p) for (Node c : p.getChildrenUnmodifiable()) all(c, out);
    }

    @Test
    void threeWaysToCreateAScene(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(fxReady, "sem tela");
        Path mesa = Files.createDirectories(dir.resolve("Campanha"));
        AtomicReference<Main> main = new AtomicReference<>();
        AtomicReference<Stage> stage = new AtomicReference<>();
        onFx(() -> {
            Main m = new Main();
            Stage s = new Stage();
            Field sf = Main.class.getDeclaredField("stage");
            sf.setAccessible(true);
            sf.set(m, s);
            Method chosen = Main.class.getDeclaredMethod("onMesaChosen", MesaRepository.class);
            chosen.setAccessible(true);
            chosen.invoke(m, new LibraryStorage(mesa));
            main.set(m);
            stage.set(s);
        });
        // a janela e modal (showAndWait): abre depois, e o teste olha por fora
        Platform.runLater(() -> main.get().showNewSceneChooser());
        AtomicReference<DialogPane> pane = new AtomicReference<>();
        for (int i = 0; i < 50 && pane.get() == null; i++) {
            Thread.sleep(100);
            onFx(() -> {
                for (Window w : Window.getWindows()) {
                    if (w.getScene() != null && w.getScene().getRoot() instanceof DialogPane dp
                            && "Como você quer criar a cena?".equals(dp.getHeaderText())) {
                        pane.set(dp);
                    }
                }
            });
        }
        assertNotNull(pane.get(), "janela de Nova cena abriu");
        onFx(() -> {
            List<Node> nodes = new ArrayList<>();
            all(pane.get(), nodes);
            long columns = nodes.stream().filter(n -> n.getStyleClass().contains("new-scene-column")).count();
            assertEquals(3, columns, "imagem, geradores e importar");
            List<String> texts = nodes.stream().filter(n -> n instanceof Button).map(n -> ((Button) n).getText()).toList();
            assertTrue(texts.contains("Escolher imagem do computador..."), texts.toString());
            assertTrue(texts.stream().anyMatch(t -> t.startsWith("Masmorra aqui no programa")), texts.toString());
            assertTrue(texts.stream().anyMatch(t -> t.startsWith("Mundo no Azgaar")), texts.toString());
            assertTrue(texts.stream().anyMatch(t -> t.startsWith("Cidade ou vila aqui no programa")), texts.toString());
            assertTrue(texts.stream().anyMatch(t -> t.startsWith("Cidade no site do Watabou")), texts.toString());
            assertTrue(texts.stream().anyMatch(t -> t.startsWith("Dungeondraft")), texts.toString());
            assertTrue(texts.stream().anyMatch(t -> t.startsWith("Masmorra do One Page Dungeon")), texts.toString());
            String snap = System.getProperty("vtt.snap");
            if (snap != null) {
                pane.get().applyCss();
                pane.get().layout();
                var img = pane.get().getScene().snapshot(null);
                BufferedImage o = new BufferedImage((int) img.getWidth(), (int) img.getHeight(), BufferedImage.TYPE_INT_ARGB);
                for (int y = 0; y < o.getHeight(); y++)
                    for (int x = 0; x < o.getWidth(); x++) o.setRGB(x, y, img.getPixelReader().getArgb(x, y));
                javax.imageio.ImageIO.write(o, "png", new java.io.File(snap, "nova-cena.png"));
            }
            pane.get().getScene().getWindow().hide();
            stage.get().close();
        });
    }
}
