package com.vttcaseiro.app;

import com.vttcaseiro.library.ImageShortcuts;
import com.vttcaseiro.library.LibraryStorage;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.repository.MesaRepository;
import com.vttcaseiro.service.ImageAssetService;
import com.vttcaseiro.service.SceneService;
import com.vttcaseiro.view.MapView;
import javafx.application.Platform;
import javafx.collections.ObservableList;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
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
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Ideias do Firecast na janela de verdade: seguir, grade das cenas novas e ::atalho:: no chat (sem rede). */
class FirecastIdeasUiTest {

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

    private static Object call(Object o, Class<?> c, String name, Class<?>[] types, Object... args) throws ReflectiveOperationException {
        Method m = c.getDeclaredMethod(name, types);
        m.setAccessible(true);
        return m.invoke(o, args);
    }

    private static List<String> texts(ContextMenu menu) {
        return menu.getItems().stream().map(MenuItem::getText).filter(java.util.Objects::nonNull).toList();
    }

    private static Optional<Button> button(Node n, String text) {
        if (n instanceof Button b && text.equals(b.getText())) return Optional.of(b);
        if (n instanceof Parent p) {
            for (Node c : p.getChildrenUnmodifiable()) {
                Optional<Button> found = button(c, text);
                if (found.isPresent()) return found;
            }
        }
        return Optional.empty();
    }

    private static byte[] png() throws Exception {
        BufferedImage img = new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    @Test
    @SuppressWarnings("unchecked")
    void followGridDefaultAndShortcuts(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(fxReady, "sem tela");
        Path mesa = Files.createDirectories(dir.resolve("Campanha"));
        AtomicReference<Stage> window = new AtomicReference<>();
        try {
            onFx(() -> {
                Main main = new Main();
                Stage stage = new Stage();
                window.set(stage);
                Field st = Main.class.getDeclaredField("stage");
                st.setAccessible(true);
                st.set(main, stage);
                call(main, Main.class, "onMesaChosen", new Class<?>[]{MesaRepository.class}, new LibraryStorage(mesa));
                stage.setWidth(1280);
                stage.setHeight(800);
                stage.show();

                // seguir: o menu oferece, e arrastar quem vai na frente leva junto
                SceneService scenes = (SceneService) field(main, Main.class, "sceneService");
                TokenModel lyra = new TokenModel("Lyra", null);
                TokenModel owl = new TokenModel("Coruja", null);
                lyra.setX(70);
                owl.setX(140);
                scenes.addToken(lyra);
                scenes.addToken(owl);
                MapView map = (MapView) field(main, Main.class, "mapView");
                ContextMenu menu = (ContextMenu) call(map, MapView.class, "buildTokenMenu",
                        new Class<?>[]{TokenModel.class, boolean.class}, owl, true);
                assertTrue(texts(menu).contains("Seguir outro token..."), texts(menu).toString());
                MapView.TokenActions actions = (MapView.TokenActions) field(main, Main.class, "tokenActions");
                actions.follow(owl, lyra.getId());
                assertEquals(lyra.getId(), owl.getFollowingId());
                menu = (ContextMenu) call(map, MapView.class, "buildTokenMenu", new Class<?>[]{TokenModel.class, boolean.class}, owl, true);
                assertTrue(texts(menu).contains("Parar de seguir Lyra"), texts(menu).toString());
                call(map, MapView.class, "moveToken", new Class<?>[]{TokenModel.class, double.class, double.class}, lyra, 140.0, 70.0);
                assertEquals(210, owl.getX());
                assertEquals(70, owl.getY());
                // Ctrl+Z sem rede: quem segue volta junto
                call(main, Main.class, "onUndoToken", new Class<?>[]{});
                assertEquals(70, lyra.getX());
                assertEquals(140, owl.getX(), "a coruja voltou com ela");
                actions.follow(owl, null);
                assertNull(owl.getFollowingId());

                // grade padrao: guardar a da cena aberta pras proximas
                SceneModel s = scenes.getScene();
                s.getGrid().setCellSize(100);
                s.getGrid().setFeetPerCell(10);
                Node config = (Node) field(main, Main.class, "sceneConfigBox");
                button(config, "Usar esta grade nas cenas novas").orElseThrow().fire();
                assertTrue(Files.exists(mesa.resolve("grade-padrao.json")));
                SceneModel next = new SceneModel();
                assertTrue(new com.vttcaseiro.library.GridDefaults(mesa).applyTo(next.getGrid()));
                assertEquals(100, next.getGrid().getCellSize());
                button(config, "Voltar à grade do programa").orElseThrow().fire();
                assertFalse(Files.exists(mesa.resolve("grade-padrao.json")));

                // ::atalho:: no chat manda a imagem, com o resto como legenda
                ImageAssetService images = (ImageAssetService) field(main, Main.class, "imageAssetService");
                String asset = images.storeBytes(png(), "risada.png");
                new ImageShortcuts(mesa).put("risada", asset);
                ObservableList<LogEntry> log = (ObservableList<LogEntry>) field(main, Main.class, "logEntries");
                call(main, Main.class, "onChatInput", new Class<?>[]{String.class}, "boa ::risada::");
                LogEntry last = log.get(log.size() - 1);
                assertEquals(asset, last.imageAssetId());
                assertEquals("boa", last.text());
                call(main, Main.class, "onChatInput", new Class<?>[]{String.class}, "::outro::");
                assertFalse(log.get(log.size() - 1).hasImage(), "atalho que nao existe vai como texto");

                // ausente sem rede: so explica
                call(main, Main.class, "onChatInput", new Class<?>[]{String.class}, "/ausente");
                assertTrue(log.get(log.size() - 1).text().contains("mesa em rede"));
            });
        } finally {
            onFx(() -> {
                if (window.get() != null) window.get().close();
            });
        }
    }
}
