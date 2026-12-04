package com.vttcaseiro.app;

import com.vttcaseiro.library.LibraryStorage;
import com.vttcaseiro.model.Encounter;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.repository.MesaRepository;
import com.vttcaseiro.service.SceneService;
import com.vttcaseiro.service.TableService;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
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
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Na janela principal: reacao nos cartoes de turno e o botao do criador (com a mesa vazia). */
class ReactionsUiTest {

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
        assertTrue(done.await(30, TimeUnit.SECONDS), "FX travou");
        if (err.get() != null) throw new AssertionError(err.get());
    }

    private static Object field(Object o, String name) throws ReflectiveOperationException {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    private static List<Label> reactions(HBox queue) {
        return queue.lookupAll(".turn-reaction").stream().map(n -> (Label) n).toList();
    }

    private static Label reaction(HBox queue, String text) {
        return reactions(queue).stream().filter(l -> l.getText().equals(text)).findFirst()
                .orElseThrow(() -> new AssertionError(text + " em " + reactions(queue).stream().map(Label::getText).toList()));
    }

    private static void click(Node n) {
        n.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 1, 1, 1, 1, MouseButton.PRIMARY, 1, false, false, false, false,
                true, false, false, true, false, true, null));
    }

    @Test
    void reactionOnTheCardsAndTheCreatorOnAnEmptyTable(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(fxReady, "sem tela");
        Path mesa = Files.createDirectories(dir.resolve("Campanha"));
        AtomicReference<Stage> window = new AtomicReference<>();
        onFx(() -> {
            try {
                Main main = new Main();
                Stage stage = new Stage();
                window.set(stage);
                Field sf = Main.class.getDeclaredField("stage");
                sf.setAccessible(true);
                sf.set(main, stage);
                Method m = Main.class.getDeclaredMethod("onMesaChosen", MesaRepository.class);
                m.setAccessible(true);
                m.invoke(main, new LibraryStorage(mesa));
                stage.setWidth(1440);
                stage.setHeight(880);
                stage.show();

                SceneService scenes = (SceneService) field(main, "sceneService");
                TokenModel lyra = new TokenModel("Lyra", null);
                lyra.setInitiative(18);
                scenes.addToken(lyra);
                for (int i = 1; i <= 2; i++) {
                    TokenModel goblin = new TokenModel("Goblin " + i, null);
                    goblin.setMobSheetId("goblin");
                    goblin.setInitiative(9);
                    scenes.addToken(goblin);
                }
                Encounter enc = scenes.getScene().getEncounter();
                enc.setGroupMonsters(true);
                TableService table = (TableService) field(main, "table");
                table.startEncounter();
                HBox queue = (HBox) field(main.initiative, "turnQueue");
                assertNotNull(reaction(queue, "Reações: 2/2"), "o grupo mostra quantas sobram");

                click(reaction(queue, "Reação livre"));
                assertTrue(enc.isReactionUsed(lyra.getId()));
                click(reaction(queue, "Reação usada"));
                assertFalse(enc.isReactionUsed(lyra.getId()), "clicar de novo devolve");
                click(reaction(queue, "Reação livre"));
                table.setReactionUsed(scenes.getScene().getTokens().get(1), true);
                assertNotNull(reaction(queue, "Reações: 1/2"));

                if (Boolean.getBoolean("vtt.fotos")) { // so pra olhar
                    var shot = stage.getScene().snapshot(null);
                    BufferedImage o = new BufferedImage((int) shot.getWidth(), (int) shot.getHeight(), BufferedImage.TYPE_INT_ARGB);
                    for (int y = 0; y < o.getHeight(); y++) {
                        for (int x = 0; x < o.getWidth(); x++) o.setRGB(x, y, shot.getPixelReader().getArgb(x, y));
                    }
                    javax.imageio.ImageIO.write(o, "png", new java.io.File("target/reacoes.png"));
                }

                table.nextTurn();
                assertNotNull(reaction(queue, "Reações: 2/2"), "comecou o turno do grupo");
                assertNotNull(reaction(queue, "Reação usada"), "a da Lyra so volta no turno dela");

                // a mesa esta vazia: o criador usa o conteudo do programa e nao grava nada nela
                main.onGuidedCharacter();
                Stage creator = (Stage) Window.getWindows().stream()
                        .filter(w -> w instanceof Stage s && s.getTitle() != null && s.getTitle().startsWith("Criar personagem"))
                        .findFirst().orElseThrow(() -> new AssertionError("o criador nao abriu"));
                creator.close();
                var compendium = (com.vttcaseiro.service.CompendiumService) field(main, "compendiumService");
                assertTrue(compendium.getCompendium().getEntries().isEmpty(), "o compendio da mesa continua vazio");
            } catch (Exception ex) {
                throw new AssertionError(ex);
            } finally {
                if (window.get() != null) window.get().close();
            }
        });
    }
}
