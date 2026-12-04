package com.vttcaseiro.fivetools;

import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** A janela abre e o "Voltar ao conteudo que veio com o programa" apaga a pasta montada. */
class FiveToolsDialogUiTest {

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

    private static <T> T onFx(java.util.concurrent.Callable<T> work) throws Exception {
        AtomicReference<T> out = new AtomicReference<>();
        AtomicReference<Throwable> err = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                out.set(work.call());
            } catch (Throwable t) {
                err.set(t);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(30, TimeUnit.SECONDS));
        if (err.get() != null) throw new AssertionError(err.get());
        return out.get();
    }

    private static List<String> texts(Parent root) {
        List<String> out = new ArrayList<>();
        for (Node n : root.getChildrenUnmodifiable()) {
            if (n instanceof Labeled l) out.add(l.getText());
            if (n instanceof Parent p) out.addAll(texts(p));
        }
        return out;
    }

    private static Stage dialog() {
        return Window.getWindows().stream().filter(w -> w instanceof Stage s && "Baixar do 5etools".equals(s.getTitle()))
                .map(w -> (Stage) w).findFirst().orElseThrow();
    }

    @Test
    void opensAndGoesBackToTheBuiltInContent(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(fxReady, "sem tela");
        Path target = dir.resolve("conteudo-5etools");
        Files.createDirectories(target);
        Files.writeString(target.resolve(FiveToolsPack.INFO_FILE), "{\"livros\":[\"XPHB\",\"XMM\"]}");
        try {
            List<String> shown = onFx(() -> {
                FiveToolsDialog.show(null, target, () -> { });
                return texts(dialog().getScene().getRoot());
            });
            assertTrue(shown.contains("Baixar do 5etools agora"), shown.toString());
            assertTrue(shown.stream().anyMatch(t -> t.contains("Montado agora: XMM, XPHB")), shown.toString());
            onFx(() -> {
                texts(dialog().getScene().getRoot());
                Button back = find(dialog().getScene().getRoot(), "Voltar ao conteúdo que veio com o programa");
                back.fire();
                return null;
            });
            assertFalse(Files.exists(target));
            List<String> after = onFx(() -> texts(dialog().getScene().getRoot()));
            assertTrue(after.stream().anyMatch(t -> t.startsWith("Pronto: o programa voltou")), after.toString());
            assertEquals(Set.of(), FiveToolsPack.lastChosen(target));
        } finally {
            onFx(() -> {
                Window.getWindows().stream().filter(w -> w instanceof Stage s && "Baixar do 5etools".equals(s.getTitle()))
                        .toList().forEach(Window::hide);
                return null;
            });
        }
    }

    private static Button find(Parent root, String text) {
        for (Node n : root.getChildrenUnmodifiable()) {
            if (n instanceof Button b && text.equals(b.getText())) return b;
            if (n instanceof Parent p) {
                Button inside = find(p, text);
                if (inside != null) return inside;
            }
        }
        return null;
    }
}
