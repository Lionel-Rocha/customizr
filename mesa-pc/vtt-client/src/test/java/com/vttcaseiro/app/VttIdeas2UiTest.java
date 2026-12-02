package com.vttcaseiro.app;

import com.vttcaseiro.library.LibraryStorage;
import com.vttcaseiro.library.PrefabStore;
import com.vttcaseiro.model.MapEffect;
import com.vttcaseiro.model.MapObject;
import com.vttcaseiro.model.Prefab;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.model.Wall;
import com.vttcaseiro.repository.MesaRepository;
import com.vttcaseiro.service.ImageAssetService;
import com.vttcaseiro.service.SceneService;
import com.vttcaseiro.view.MapView;
import com.vttcaseiro.view.TokenNode;
import javafx.application.Platform;
import javafx.collections.ObservableList;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.stage.Stage;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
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

/** Na janela de verdade: marca da vez, tocha tremulando, carimbo de conjunto, efeito de magia e dado animado. */
class VttIdeas2UiTest {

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

    private static Object field(Object o, Class<?> c, String name) throws ReflectiveOperationException {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    private static List<Node> all(Node n) {
        List<Node> out = new ArrayList<>();
        out.add(n);
        if (n instanceof Parent p) for (Node c : p.getChildrenUnmodifiable()) out.addAll(all(c));
        return out;
    }

    private static TokenNode nodeOf(MapView map, TokenModel t) {
        return all(map).stream().filter(n -> n instanceof TokenNode tn && tn.getModel() == t).map(n -> (TokenNode) n)
                .findFirst().orElseThrow();
    }

    private static byte[] png() throws Exception {
        BufferedImage img = new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    @Test
    @SuppressWarnings("unchecked")
    void turnFlickerStampEffectAndDice(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(fxReady, "sem tela");
        Path mesa = Files.createDirectories(dir.resolve("Campanha"));
        AtomicReference<Stage> window = new AtomicReference<>();
        AtomicReference<javafx.scene.Group> fxRef = new AtomicReference<>();
        try {
            onFx(() -> {
                Main main = new Main();
                Stage stage = new Stage();
                window.set(stage);
                Field st = Main.class.getDeclaredField("stage");
                st.setAccessible(true);
                st.set(main, stage);
                Method open = Main.class.getDeclaredMethod("onMesaChosen", MesaRepository.class);
                open.setAccessible(true);
                open.invoke(main, new LibraryStorage(mesa));
                stage.setWidth(1280);
                stage.setHeight(800);
                stage.show();
                SceneService scenes = (SceneService) field(main, Main.class, "sceneService");
                MapView map = (MapView) field(main, Main.class, "mapView");

                // marca da vez + tocha que tremula
                TokenModel lyra = new TokenModel("Lyra", null);
                lyra.setLightFeet(20);
                lyra.setLightFlicker(true);
                TokenModel goblin = new TokenModel("Goblin", null);
                goblin.setX(210);
                scenes.addToken(lyra);
                scenes.addToken(goblin);
                SceneModel s = scenes.getScene();
                s.getEncounter().setActive(true);
                s.getEncounter().setCurrentTokenId(goblin.getId());
                scenes.encounterChanged();
                assertTrue(nodeOf(map, goblin).isTurn(), "anel na vez do goblin");
                assertFalse(nodeOf(map, lyra).isTurn());
                assertNotNull(nodeOf(map, lyra).getFlickerGlow(), "a tocha dela tremula");
                assertNull(nodeOf(map, goblin).getFlickerGlow());

                // conjunto: guardado na mesa e carimbado com um clique
                ImageAssetService images = (ImageAssetService) field(main, Main.class, "imageAssetService");
                String asset = images.storeBytes(png(), "barraca.png");
                Prefab camp = new Prefab();
                camp.getObjects().add(new MapObject(asset, 0, 0, 70, 70));
                camp.getWalls().add(new Wall(0, 0, 140, 0, false));
                new PrefabStore(mesa).save("Acampamento", camp);
                Method stamp = Main.class.getDeclaredMethod("startStamping", String.class);
                stamp.setAccessible(true);
                stamp.invoke(main, "Acampamento");
                var handler = (java.util.function.BiConsumer<Double, Double>) field(map, MapView.class, "stampHandler");
                handler.accept(280.0, 140.0);
                handler.accept(560.0, 140.0);
                assertEquals(2, s.getObjects().size(), "dois carimbos");
                assertEquals(280, s.getObjects().get(0).getX());
                assertEquals(2, s.getWalls().size());
                assertNotEquals(s.getWalls().get(0).getId(), s.getWalls().get(1).getId());

                // efeito de magia: aparece e some sozinho
                javafx.scene.Group fx = (javafx.scene.Group) field(map, MapView.class, "fxLayer");
                fxRef.set(fx);
                map.playEffect(MapEffect.burst(100, 100, 140, "fire"));
                map.playEffect(MapEffect.bolt(0, 0, 200, 0, 35, "cold"));
                assertEquals(2, fx.getChildren().size());
                MapEffect other = MapEffect.glow(0, 0, 70, "healing");
                other.floor = 3; // andar que nao existe -> base, que e o que esta na tela
                map.playEffect(other);
                assertEquals(3, fx.getChildren().size());

                // dado animado no canto do mapa
                ObservableList<LogEntry> log = (ObservableList<LogEntry>) field(main, Main.class, "logEntries");
                log.add(LogEntry.roll("Ana", "d20", 23, 20));
                Node stack = (Node) field(main, Main.class, "mapStack");
                assertTrue(all(stack).stream().anyMatch(n -> n.getStyleClass().contains("dice-animation")), "o dado rola");
            });
            long end = System.currentTimeMillis() + 5000;
            while (System.currentTimeMillis() < end && !fxRef.get().getChildren().isEmpty()) Thread.sleep(100);
            onFx(() -> assertTrue(fxRef.get().getChildren().isEmpty(), "os efeitos somem sozinhos"));
        } finally {
            onFx(() -> {
                if (window.get() != null) window.get().close();
            });
        }
    }
}
