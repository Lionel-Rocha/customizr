package com.vttcaseiro.view;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.vttcaseiro.character.Ability;
import com.vttcaseiro.character.CharacterSheet;
import com.vttcaseiro.compendium.Compendium;
import com.vttcaseiro.compendium.CompendiumEntry;
import com.vttcaseiro.content.DndClass;
import com.vttcaseiro.library.LibraryStorage;
import com.vttcaseiro.service.CharacterBuilder.Step;
import com.vttcaseiro.service.CharacterService;
import com.vttcaseiro.service.ClassImportService;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.RadioButton;
import javafx.scene.control.Spinner;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.image.WritableImage;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Criador de personagem pela tela: do primeiro passo ate a ficha salva. */
class CharacterBuilderUiTest {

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

    private static String resource(String path) {
        try (InputStream in = CharacterBuilderUiTest.class.getResourceAsStream(path)) {
            return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (java.io.IOException ex) {
            throw new java.io.UncheckedIOException(ex);
        }
    }

    private CharacterBuilderView view;

    @SuppressWarnings("unchecked")
    private <T extends Node> T find(String id) {
        view.getStage().getScene().getRoot().applyCss();
        view.getStage().getScene().getRoot().layout();
        Node n = view.getStage().getScene().lookup("#" + id);
        assertNotNull(n, id);
        return (T) n;
    }

    private void next() {
        this.<Button>find("builderNext").fire();
    }

    private String message() {
        return this.<Label>find("builderMessage").getText();
    }

    private void pick(String list, String name) {
        ListView<CompendiumEntry> view = find(list);
        view.getSelectionModel().select(view.getItems().stream().filter(e -> e.getName().equals(name)).findFirst().orElseThrow());
    }

    /** Foto de cada passo em target/ (pra olhar como ficou). */
    private void snap(String name) {
        if (!Boolean.getBoolean("vtt.fotos")) return; // so com -Dvtt.fotos=true
        WritableImage shot = view.getStage().getScene().snapshot(null);
        BufferedImage o = new BufferedImage((int) shot.getWidth(), (int) shot.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < o.getHeight(); y++) {
            for (int x = 0; x < o.getWidth(); x++) o.setRGB(x, y, shot.getPixelReader().getArgb(x, y));
        }
        try {
            javax.imageio.ImageIO.write(o, "png", new java.io.File("target/criador-" + name + ".png"));
        } catch (java.io.IOException ignored) {
            // a foto e so pra olhar
        }
    }

    @Test
    void fromTheFirstStepToTheSavedSheet(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(fxReady, "sem tela");
        LibraryStorage storage = new LibraryStorage(dir);
        ClassImportService classService = new ClassImportService(storage);
        classService.importOfficial(name -> resource("/srd/classes/" + name));
        List<CompendiumEntry> entries = new Gson().fromJson(resource("/srd/compendio.json"), new TypeToken<List<CompendiumEntry>>() { }.getType());
        CharacterService characters = new CharacterService(storage);
        characters.create("Lyra"); // nome ocupado
        onFx(() -> {
            view = new CharacterBuilderView(null, classService.getClasses(), new Compendium(entries), characters::save);
            view.show();
            assertTrue(this.<Button>find("builderBack").isDisabled());
            next();
            assertTrue(message().contains("nome") && message().contains("classe"), message());

            this.<TextField>find("builderName").setText("Lyra");
            ComboBox<DndClass> classBox = find("builderClass");
            classBox.setValue(classBox.getItems().stream().filter(c -> c.getClassName().equals("Wizard")).findFirst().orElseThrow());
            assertFalse(view.getStage().getScene().getRoot().lookupAll(".builder-step").stream()
                    .filter(n -> ((Label) n).getText().contains("Magias")).findFirst().orElseThrow().isDisabled(),
                    "Wizard conjura: o passo das magias acende na hora");
            assertTrue(this.<ComboBox<?>>find("builderSubclass").isDisabled(), "nivel 1 ainda nao tem subclasse");
            this.<Spinner<Integer>>find("builderLevel").getValueFactory().setValue(3);
            ComboBox<Object> subclass = find("builderSubclass");
            assertFalse(subclass.isDisabled());
            assertTrue(message().contains("subclasse"), message());
            subclass.setValue(subclass.getItems().get(0));
            assertEquals("", message());
            snap("1-classe");

            next();
            pick("builderBackground", "Sage");
            pick("builderSpecies", "Gnome");
            assertEquals("Pequeno", this.<ComboBox<String>>find("builderSize").getValue());
            snap("2-origem");

            next();
            this.<ComboBox<Integer>>find("builderScoreINTELLIGENCE").setValue(15);
            assertEquals(15, view.getBuilder().getBase(Ability.INTELLIGENCE));
            assertEquals(12, view.getBuilder().getBase(Ability.STRENGTH), "trocou com quem tinha o 15");
            assertTrue(this.<ComboBox<?>>find("builderBonusSTRENGTH").isDisabled(), "Sage nao da FOR");
            this.<ComboBox<Integer>>find("builderBonusINTELLIGENCE").setValue(2);
            this.<ComboBox<Integer>>find("builderBonusCONSTITUTION").setValue(1);
            assertEquals("", message());
            snap("3-atributos");

            next();
            List<CheckBox> checks = view.getBuilder().skillOptions().stream().map(s -> this.<CheckBox>find("builderSkill" + s.name())).toList();
            checks.get(0).fire();
            checks.get(1).fire();
            assertTrue(checks.get(2).isDisabled(), "ja escolheu as 2");
            assertTrue(message().contains("equipamento"), message());
            this.<RadioButton>find("builderClassKitA").fire();
            this.<RadioButton>find("builderBackgroundKitA").fire();
            assertEquals("", message());
            snap("4-pericias");

            next();
            ListView<CompendiumEntry> spells = find("builderSpells");
            int listed = spells.getItems().size();
            this.<CheckBox>find("builderAllSpells").fire();
            assertTrue(spells.getItems().size() > listed);
            this.<CheckBox>find("builderAllSpells").fire();
            this.<TextField>find("builderSpellSearch").setText("magic missile");
            assertEquals(1, spells.getItems().size());
            CompendiumEntry missile = spells.getItems().get(0);
            CheckBox box = (CheckBox) spells.lookupAll(".check-box").stream()
                    .filter(n -> ((CheckBox) n).getText().startsWith("Magic Missile")).findFirst().orElseGet(() -> {
                        find("builderSpells");
                        return spells.lookup(".check-box");
                    });
            box.fire();
            assertTrue(view.getBuilder().hasSpell(missile));
            this.<TextField>find("builderSpellSearch").setText("");
            assertTrue(this.<Label>find("builderSpellCount").getText().contains("1 de 6"), this.<Label>find("builderSpellCount").getText());
            snap("5-magias");

            next();
            String review = this.<TextArea>find("builderReview").getText();
            assertTrue(review.contains("Wizard") && review.contains("Magic Missile") && review.contains("Falta fazer"), review);
            snap("6-revisao");
            assertEquals("Criar personagem", this.<Button>find("builderNext").getText());
            next();
            assertTrue(message().contains("Já existe uma ficha"), message());
            assertTrue(view.getStage().isShowing(), "nao perde as escolhas");

            view.go(Step.BASICS);
            assertEquals("Lyra", this.<TextField>find("builderName").getText());
            this.<TextField>find("builderName").setText("Lyra Faísca");
            for (int i = 0; i < 5; i++) next();
            assertTrue(this.<TextArea>find("builderReview").getText().contains("Magic Missile"), "voltar nao apaga nada");
            next();
            assertFalse(view.getStage().isShowing());
        });

        CharacterSheet saved = new CharacterService(new LibraryStorage(dir)).all().stream()
                .filter(s -> s.getName().equals("Lyra Faísca")).findFirst().orElseThrow();
        assertEquals(17, saved.getIntelligence());
        assertEquals(3, saved.getLevel());
        assertEquals("Gnome", saved.getSpecies());
        assertEquals("Magic Missile", saved.getSpells().get(0).getName());
        assertEquals(2, saved.getSpellSlots().getMax(2));
    }

    @Test
    void classWithoutSpellsSkipsThatStep(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(fxReady, "sem tela");
        ClassImportService classService = new ClassImportService(new LibraryStorage(dir));
        classService.importOfficial(name -> resource("/srd/classes/" + name));
        onFx(() -> {
            view = new CharacterBuilderView(null, classService.getClasses(), new Compendium(List.of()), s -> { });
            view.show();
            view.getBuilder().setDndClass(classService.getClasses().stream()
                    .filter(c -> c.getClassName().equals("Fighter")).findFirst().orElseThrow());
            view.go(Step.REVIEW);
            this.<Button>find("builderBack").fire();
            find("builderSkillATHLETICS"); // volta direto pras pericias
            view.close();
        });
    }
}
