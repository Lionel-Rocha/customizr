package com.vttcaseiro.app;

import com.vttcaseiro.library.LibraryStorage;
import com.vttcaseiro.model.Campaign;
import com.vttcaseiro.model.SafetyLimit;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.net.NetMessage;
import com.vttcaseiro.repository.MesaRepository;
import com.vttcaseiro.service.SceneService;
import com.vttcaseiro.service.TableService;
import com.vttcaseiro.view.SafetyView;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;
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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Pausa na janela principal e na TV, e a janela dos limites. */
class SafetyUiTest {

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

    /** So pra olhar, com -Dvtt.fotos=true. */
    private static void snap(Scene scene, String name) throws Exception {
        if (!Boolean.getBoolean("vtt.fotos")) return;
        var shot = scene.snapshot(null);
        BufferedImage o = new BufferedImage((int) shot.getWidth(), (int) shot.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < o.getHeight(); y++) {
            for (int x = 0; x < o.getWidth(); x++) o.setRGB(x, y, shot.getPixelReader().getArgb(x, y));
        }
        javax.imageio.ImageIO.write(o, "png", new java.io.File("target/pausa-" + name + ".png"));
    }

    @Test
    void pauseStopsTheClockAndLimitsStayWithTheHost() throws Exception {
        Assumptions.assumeTrue(fxReady, "sem tela");
        // pasta propria (nao @TempDir): o salvamento em segundo plano do programa pode estar escrevendo nela quando o
        // teste acaba, e no Windows o JUnit falhava o teste por nao conseguir apagar
        Path dir = Files.createTempDirectory("vtt-pausa");
        Path mesa = Files.createDirectories(dir.resolve("Campanha"));
        AtomicReference<Main> app = new AtomicReference<>();
        AtomicReference<Stage> window = new AtomicReference<>();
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
                TokenModel lyra = new TokenModel("Lyra", null);
                lyra.setInitiative(10);
                scenes.addToken(lyra);
                TableService table = (TableService) field("table").get(main);
                table.startEncounter();
                table.setTurnTimer(60);
                Method tv = Main.class.getDeclaredMethod("openTvWindow");
                tv.setAccessible(true);
                tv.invoke(main);
                main.requestPause();
                assertTrue(scenes.getScene().getEncounter().isTimerPaused(), "o relogio para junto");
            });
            Thread.sleep(600);
            onFx(() -> {
                Main main = app.get();
                Scene scene = window.get().getScene();
                assertTrue(scene.lookup("#pauseBanner").isVisible());
                assertTrue(((Node) field("tvPause").get(main)).isVisible(), "a TV tambem mostra");
                assertNotNull(scene.lookup("#pauseButton"));
                snap(scene, "mapa");
                ((Button) scene.lookup("#pauseResume")).fire();
                assertFalse(scene.lookup("#pauseBanner").isVisible());
                assertFalse(((Node) field("tvPause").get(main)).isVisible());
                SceneService scenes = (SceneService) field("sceneService").get(main);
                assertFalse(scenes.getScene().getEncounter().isTimerPaused(), "e volta junto");
                // relogio que o mestre ja tinha parado continua parado depois da pausa
                ((TableService) field("table").get(main)).setTurnTimerPaused(true);
                main.requestPause();
                main.endPause();
                assertTrue(scenes.getScene().getEncounter().isTimerPaused());

                NetMessage.LimitRequest r = new NetMessage.LimitRequest();
                r.kind = "VEIL";
                r.text = "aranhas";
                r.key = "chave-de-teste-0001";
                field("visiting").set(main, true);
                main.applyLimit(r);
                Campaign c = (Campaign) field("campaign").get(main);
                assertTrue(c.getLimits().isEmpty(), "na mesa de outra pessoa quem grava e ela");
                field("visiting").set(main, false);
                main.applyLimit(r);
                assertEquals(1, c.getLimits().size());
                String file = Files.readString(mesa.resolve("campanha.json"));
                assertTrue(file.contains("aranhas"));
                assertFalse(file.contains(r.key));
            });
        } finally {
            onFx(() -> {
                Main main = app.get();
                if (main != null) {
                    Stage tv = (Stage) field("tvStage").get(main);
                    if (tv != null) tv.close();
                }
                if (window.get() != null) window.get().close();
            });
            deleteQuietly(dir);
        }
    }

    private static void deleteQuietly(Path dir) {
        try (var walk = Files.walk(dir)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (java.io.IOException | RuntimeException ignored) {
            // arquivo ainda aberto: fica pro limpador do sistema
        }
    }

    /** Guarda o que a janela pediu. */
    static class Fake implements SafetyView.Actions {
        final List<SafetyLimit> list = new ArrayList<>();
        final List<String> removed = new ArrayList<>();
        String saved = "estragado{";
        boolean write = true;
        boolean host;

        @Override public List<SafetyLimit> limits() { return List.copyOf(list); }
        @Override public boolean canWrite() { return write; }
        @Override public boolean canRemoveAny() { return host; }
        @Override public void add(SafetyLimit.Kind kind, String text, String key) { SafetyLimit.add(list, kind, text, key); }
        @Override public void removeMine(String key) { removed.add(key); SafetyLimit.removeMine(list, key); }
        @Override public void removeAny(SafetyLimit l) { list.remove(l); }
        @Override public String loadMine() { return saved; }
        @Override public void saveMine(String json) { saved = json; }
    }

    private static long removeButtons(SafetyView v) {
        Scene s = v.getStage().getScene();
        s.getRoot().applyCss();
        s.getRoot().layout();
        return s.getRoot().lookupAll(".limit-remove").stream().distinct().count();
    }

    @Test
    void eachOneRemovesOnlyTheirOwn() throws Exception {
        Assumptions.assumeTrue(fxReady, "sem tela");
        Fake actions = new Fake();
        SafetyLimit.add(actions.list, SafetyLimit.Kind.LINE, "cobras", "chave-de-outra-pessoa");
        AtomicReference<SafetyView> view = new AtomicReference<>();
        onFx(() -> {
            SafetyView v = new SafetyView(null, actions);
            view.set(v);
            v.getStage().getScene().getStylesheets().add(SafetyView.class.getResource("/style.css").toExternalForm());
            v.show();
            assertEquals(0, removeButtons(v), "o de outra pessoa eu nao tiro");
            TextField text = (TextField) v.getStage().getScene().lookup("#limitText");
            text.setText("  aranhas   gigantes ");
            ((Button) v.getStage().getScene().lookup("#limitAdd")).fire();
            assertEquals(2, actions.list.size());
            assertEquals("", text.getText());
            text.setText("ainda escrevendo");
            v.refresh();
            assertEquals("ainda escrevendo", text.getText());
        });
        Thread.sleep(500);
        onFx(() -> {
            SafetyView v = view.get();
            assertEquals(1, removeButtons(v));
            snap(v.getStage().getScene(), "limites");
            v.getStage().close();
            // abriu de novo: continua sabendo qual e o meu
            SafetyView again = new SafetyView(null, actions);
            again.show();
            assertEquals(1, removeButtons(again));
            ((Button) again.getStage().getScene().getRoot().lookup(".limit-remove")).fire();
            assertEquals(1, actions.list.size());
            assertEquals("cobras", actions.list.get(0).getText());
            actions.host = true;
            again.refresh();
            assertEquals(1, removeButtons(again), "quem hospeda tira qualquer um");
            actions.write = false;
            again.refresh();
            assertEquals(0, removeButtons(again));
            assertTrue(again.getStage().getScene().lookup("#limitAdd").isDisabled());
            again.getStage().close();
        });
    }
}
