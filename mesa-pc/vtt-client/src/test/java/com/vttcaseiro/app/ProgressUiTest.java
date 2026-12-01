package com.vttcaseiro.app;

import com.vttcaseiro.library.LibraryStorage;
import com.vttcaseiro.model.Campaign;
import com.vttcaseiro.model.ProgressTracker;
import com.vttcaseiro.model.ProgressTracker.Kind;
import com.vttcaseiro.repository.MesaRepository;
import com.vttcaseiro.view.CampaignView;
import com.vttcaseiro.view.ProgressPanel;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Relogios e desafios na janela principal, na TV e na Campanha. */
class ProgressUiTest {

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

    private static void call(Main main, String name) throws ReflectiveOperationException {
        Method m = Main.class.getDeclaredMethod(name);
        m.setAccessible(true);
        m.invoke(main);
    }

    /** So pra olhar, com -Dvtt.fotos=true. */
    private static void snap(Scene scene, String name) throws Exception {
        if (!Boolean.getBoolean("vtt.fotos")) return;
        var shot = scene.snapshot(null);
        BufferedImage o = new BufferedImage((int) shot.getWidth(), (int) shot.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < o.getHeight(); y++) {
            for (int x = 0; x < o.getWidth(); x++) o.setRGB(x, y, shot.getPixelReader().getArgb(x, y));
        }
        javax.imageio.ImageIO.write(o, "png", new java.io.File("target/progresso-" + name + ".png"));
    }

    private static boolean shows(Node root, String text) {
        return root.lookupAll(".label").stream().anyMatch(n -> text.equals(((Label) n).getText()));
    }

    @Test
    void mapTvAndCampaignStayTogether(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(fxReady, "sem tela");
        Path mesa = Files.createDirectories(dir.resolve("Campanha"));
        AtomicReference<Main> app = new AtomicReference<>();
        AtomicReference<Stage> window = new AtomicReference<>();
        ProgressTracker ritual = new ProgressTracker(Kind.CLOCK, "O ritual termina");
        ProgressTracker escape = new ProgressTracker(Kind.CHALLENGE, "Fuga da cidade");
        ProgressTracker secret = new ProgressTracker(Kind.CLOCK, "A traição");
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
                ProgressPanel panel = (ProgressPanel) field("progressPanel").get(main);
                assertFalse(panel.isVisible(), "sem nada, o painel nao aparece");

                ritual.visible = true;
                ritual.danger = true;
                ritual.advance(2);
                escape.visible = true;
                escape.setDc(15);
                Campaign c = (Campaign) field("campaign").get(main);
                c.getProgress().addAll(java.util.List.of(ritual, escape, secret));
                main.refreshProgress();
                assertTrue(panel.isVisible());
                ((Button) panel.lookup("#progressMore")).fire();
                assertEquals(3, ritual.getFilled());

                call(main, "openCampaign");
                call(main, "openTvWindow");
            });
            Thread.sleep(800);
            onFx(() -> {
                Main main = app.get();
                ProgressPanel panel = (ProgressPanel) field("progressPanel").get(main);
                ProgressPanel tv = (ProgressPanel) field("tvProgress").get(main);
                assertTrue(shows(panel, "A traição"), "o mestre ve o escondido");
                assertTrue(shows(tv, "O ritual termina"));
                assertFalse(shows(tv, "A traição"), "a TV nunca mostra o escondido");
                assertTrue(shows(panel, "CD 15"));
                assertFalse(shows(tv, "CD 15"), "nem a CD escondida");
                assertNull(tv.lookup("#progressMore"), "na TV e so pra ver");

                CampaignView view = (CampaignView) field("campaignView").get(main);
                view.showTab("Progresso");
                Scene scene = view.getStage().getScene();
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                javafx.scene.control.ListView<?> list = (javafx.scene.control.ListView<?>) scene.getRoot().lookupAll(".tab-pane").stream()
                        .map(n -> (javafx.scene.control.TabPane) n).findFirst().orElseThrow().getSelectionModel()
                        .getSelectedItem().getContent().lookup(".list-view");
                list.getSelectionModel().select(1);
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                TextField note = (TextField) scene.lookup("#challengeNote");
                note.setText("escalou o muro");
                // o mestre usa o painel do mapa enquanto escreve aqui: o texto continua
                ((Button) panel.lookup("#progressMore")).fire();
                assertEquals(4, ritual.getFilled());
                assertSame(note, scene.lookup("#challengeNote"));
                assertEquals("escalou o muro", note.getText());

                ((Button) scene.lookup("#challengeSuccess")).fire();
                assertEquals("escalou o muro", escape.getResults().get(0).note);
                assertEquals("", note.getText());
                assertTrue(shows(panel, "1/3 sucessos"), "o painel acompanha a Campanha");
                assertTrue(shows(tv, "1/3 sucessos"));
                assertTrue(Files.readString(mesa.resolve("campanha.json")).contains("escalou o muro"), "ja ficou salvo");
            });
            Thread.sleep(800);
            onFx(() -> {
                Main main = app.get();
                snap(window.get().getScene(), "mapa");
                snap(((CampaignView) field("campaignView").get(main)).getStage().getScene(), "campanha");
                Stage tvStage = (Stage) field("tvStage").get(main);
                snap(tvStage.getScene(), "tv");

                // a TV e remontada quando troca de cena: o painel continua nela
                StackPane root = (StackPane) ((ProgressPanel) field("tvProgress").get(main)).getParent();
                Method rebuild = Main.class.getDeclaredMethod("buildTvView", StackPane.class);
                rebuild.setAccessible(true);
                rebuild.invoke(main, root);
                assertEquals(1, root.getChildren().stream().filter(n -> n instanceof ProgressPanel).count());

                // na mesa de outra pessoa, a minha campanha nao aparece
                ProgressPanel panel = (ProgressPanel) field("progressPanel").get(main);
                field("visiting").set(main, true);
                main.refreshProgress();
                assertFalse(panel.isVisible());
                field("visiting").set(main, false);
                main.refreshProgress();
                assertTrue(panel.isVisible());
            });
        } finally {
            onFx(() -> {
                Main main = app.get();
                if (main != null) {
                    Stage tvStage = (Stage) field("tvStage").get(main);
                    if (tvStage != null) tvStage.close();
                    CampaignView view = (CampaignView) field("campaignView").get(main);
                    if (view != null) view.getStage().close();
                }
                if (window.get() != null) window.get().close();
            });
        }
    }
}
