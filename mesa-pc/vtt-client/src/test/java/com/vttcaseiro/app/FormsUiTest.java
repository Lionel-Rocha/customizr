package com.vttcaseiro.app;

import com.vttcaseiro.character.CharacterSheet;
import com.vttcaseiro.library.LibraryStorage;
import com.vttcaseiro.mob.MobSheet;
import com.vttcaseiro.model.Campaign;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.repository.MesaRepository;
import com.vttcaseiro.service.CharacterService;
import com.vttcaseiro.service.FormService;
import com.vttcaseiro.service.MobService;
import com.vttcaseiro.service.SceneService;
import com.vttcaseiro.service.TableService;
import com.vttcaseiro.service.TokenLink;
import com.vttcaseiro.view.MonsterDialog;
import javafx.application.Platform;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Invocar e transformar na janela principal, com ficha ligada, PV temporario e concentracao. */
class FormsUiTest {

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

    private static Object get(Main main, String name) throws ReflectiveOperationException {
        Field f = Main.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(main);
    }

    @SuppressWarnings("unchecked")
    private static long logged(Main main, String text) throws ReflectiveOperationException {
        return ((List<LogEntry>) get(main, "logEntries")).stream().filter(e -> e.toString().contains(text)).count();
    }

    @Test
    void druidChangesShapeAndSummons(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(fxReady, "sem tela");
        Path mesa = Files.createDirectories(dir.resolve("Campanha"));
        AtomicReference<Stage> window = new AtomicReference<>();
        try {
            onFx(() -> {
                Main main = new Main();
                Stage stage = new Stage();
                window.set(stage);
                Field sf = Main.class.getDeclaredField("stage");
                sf.setAccessible(true);
                sf.set(main, stage);
                Method m = Main.class.getDeclaredMethod("onMesaChosen", MesaRepository.class);
                m.setAccessible(true);
                m.invoke(main, new LibraryStorage(mesa));
                stage.setWidth(1300);
                stage.setHeight(800);
                stage.show();

                CharacterSheet sheet = ((CharacterService) get(main, "characterService")).create("Lyra");
                sheet.setHpMax(30);
                sheet.setHpCurrent(21);
                sheet.setHpTemp(2);
                sheet.setConcentratingOn("Conjure Animals");
                ((CharacterService) get(main, "characterService")).save(sheet);
                MobService mobs = (MobService) get(main, "mobService");
                MobSheet bear = mobs.create("Brown Bear");
                bear.setArmorClass(17);
                bear.setHitPointsAverage(22);
                bear.setSize("Grande");
                bear.getDamageResistances().add("cold");
                bear.setSpeedWalk(40);
                mobs.save(bear);

                SceneService scenes = (SceneService) get(main, "sceneService");
                TableService table = (TableService) get(main, "table");
                Campaign c = (Campaign) get(main, "campaign");
                TokenModel lyra = TokenLink.tokenFromSheet(sheet);
                scenes.addToken(lyra);
                int ownAc = table.armorClassOf(lyra).orElseThrow();
                assertNotEquals(17, ownAc);

                main.transform(lyra, bear, 22, false, true, true);
                assertEquals(17, table.armorClassOf(lyra).orElseThrow(), "vale a CA da forma");
                assertFalse(table.defensesOf(lyra).resist().isEmpty());
                assertEquals(2, lyra.getWidthCells());
                assertEquals(21, lyra.getCurrentHp());
                assertEquals(22, lyra.getTempHp(), "os PV temporarios da forma (o maior, nao somam)");
                assertEquals(1, c.getOriginalForms().size());
                assertTrue(Files.readString(mesa.resolve("campanha.json")).contains("originalForms"));
                assertEquals(1, logged(main, "se transformou em Brown Bear"));
                assertEquals(0, logged(main, "Acabaram os PV"), "nao avisa ao entrar na forma");
                main.transform(lyra, bear, 99, false, true, true);
                assertEquals(22, lyra.getTempHp(), "ja transformada: nao perde a original");

                table.damage(lyra, 25);
                assertEquals(18, lyra.getCurrentHp(), "o que passa dos temporarios vai pra ficha");
                assertEquals(1, logged(main, "Acabaram os PV"));
                table.heal(lyra, 1);
                assertEquals(1, logged(main, "Acabaram os PV"), "avisa uma vez so");
                assertNotNull(lyra.getFormId(), "nada volta sozinho");

                main.revertForm(lyra);
                assertEquals(ownAc, table.armorClassOf(lyra).orElseThrow());
                assertEquals(1, lyra.getWidthCells());
                assertEquals(19, lyra.getCurrentHp());
                assertTrue(c.getOriginalForms().isEmpty());

                // a forma com menos temporarios do que ja tinha: ficam os de antes, e nao somem no fim
                table.setHp(lyra, 19, 30, 10);
                main.transform(lyra, bear, 5, true, true, false);
                assertEquals(10, lyra.getTempHp());
                main.revertForm(lyra);
                assertEquals(10, lyra.getTempHp());

                main.summon(lyra, bear, 3, true, 1);
                List<TokenModel> made = FormService.summonsOf(scenes.getScene(), lyra);
                assertEquals(3, made.size());
                assertTrue(made.stream().allMatch(t -> t.getInitiative() != null));
                assertEquals(0, logged(main, "parou de se concentrar"));
                CharacterSheet live = table.linkedSheet(lyra).orElseThrow();
                live.setConcentratingOn(null);
                table.afterSheetEditedOutside(live);
                assertEquals(1, logged(main, "parou de se concentrar"));
                assertEquals(3, FormService.summonsOf(scenes.getScene(), lyra).size(), "quem tira e o mestre");
                main.dismissSummons(lyra);
                assertEquals(1, scenes.getScene().getTokens().size());

                // PdM disfarcado: sem aviso no chat
                TokenModel npc = new TokenModel("Velho mendigo", null);
                npc.setHiddenFromPlayers(true);
                scenes.addToken(npc);
                main.transform(npc, bear, 0, false, false, true);
                assertEquals(1, logged(main, "Velho mendigo se transformou em Brown Bear. (escondido"));

                MonsterDialog d = new MonsterDialog(stage, "Invocar", "Invocar", List.of("Brown Bear", "Wolf", "Dire Wolf"),
                        n -> { }, new Label("opções"));
                d.show();
                ListView<?> list = (ListView<?>) d.getDialogPane().lookup("#monsterList");
                ((TextField) d.getDialogPane().lookup("#monsterSearch")).setText(" WOLF");
                assertEquals(2, list.getItems().size());
                ((TextField) d.getDialogPane().lookup("#monsterSearch")).setText("bear");
                assertEquals("Brown Bear", list.getSelectionModel().getSelectedItem());
                d.close();
            });
        } finally {
            onFx(() -> {
                if (window.get() != null) window.get().close();
            });
        }
    }
}
