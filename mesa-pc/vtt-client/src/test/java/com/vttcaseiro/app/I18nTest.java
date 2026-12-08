package com.vttcaseiro.app;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/** Programa em ingles/espanhol: dicionario, pedacos de frase e a troca na tela. */
class I18nTest {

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

    @AfterAll
    static void backToPortuguese() {
        I18n.load("pt"); // os outros testes rodam na mesma JVM
    }

    @Test
    void portugueseTouchesNothing() {
        I18n.load("pt");
        assertEquals("Salvar", I18n.tr("Salvar"));
        assertEquals("pt", I18n.chosen(), "nos testes o idioma vem de vtt.idioma (padrao pt), nao das preferencias");
    }

    @Test
    void wholeTextsPiecesAndSpaces() {
        I18n.load("en");
        assertEquals("Save", I18n.tr("Salvar"));
        assertEquals("  Save ", I18n.tr("  Salvar "));
        assertEquals("Round 3", I18n.tr("Rodada 3"));
        assertEquals("TARGETS: none", I18n.tr("ALVOS: nenhum"));
        // frase quebrada em duas linhas no codigo: os dois pedacos trocam
        String joined = "Vai junto: tema, atalhos, volume e outras configurações, o cofre de personagens, os ícones de "
                + "condição, as figurinhas e os GIFs. As mesas não vão (use o backup da mesa).";
        String en = I18n.tr(joined);
        assertFalse(en.contains("figurinhas"), en);
        assertTrue(en.startsWith("Goes along: theme"), en);
        // palavra curta nao troca dentro de outra palavra nem sozinha no meio de nome
        assertEquals("Corredor", I18n.tr("Corredor"));
        assertEquals("Goblin Chefe", I18n.tr("Goblin Chefe"));
        I18n.load("es");
        assertEquals("Guardar", I18n.tr("Salvar"));
        assertEquals("Ronda 3", I18n.tr("Rodada 3"));
    }

    @Test
    void dictionariesKeepPlaceholdersAndCommands() throws Exception {
        for (String lang : new String[] {"en", "es"}) {
            Map<String, String> map;
            try (var in = I18n.class.getResourceAsStream("/i18n/" + lang + ".json")) {
                assertNotNull(in, lang);
                com.google.gson.reflect.TypeToken<Map<String, String>> t = new com.google.gson.reflect.TypeToken<>() { };
                map = new com.google.gson.Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), t.getType());
            }
            assertTrue(map.size() > 2500, lang + ": " + map.size());
            Pattern keep = Pattern.compile("\\[\\[[^\\]]*\\]\\]|::nome::|(?<![\\p{L}/])/(?:r|gr|w|tabela|votar|ajuda|ausente)(?=\\s|$)|https?://");
            for (var e : map.entrySet()) {
                Matcher m = keep.matcher(e.getKey());
                while (m.find()) {
                    String mark = m.group();
                    if (mark.equals("::nome::")) continue; // vira ::name:: / ::nombre:: no texto (o comando aceita qualquer nome)
                    assertTrue(e.getValue().contains(mark), lang + ": \"" + e.getKey() + "\" perdeu " + mark);
                }
            }
        }
    }

    @Test
    void screenIsTranslatedAndFollowsChanges() throws Exception {
        Assumptions.assumeTrue(fxReady, "sem tela");
        I18n.load("en");
        AtomicReference<Label> label = new AtomicReference<>();
        AtomicReference<Button> button = new AtomicReference<>();
        AtomicReference<MenuButton> menu = new AtomicReference<>();
        AtomicReference<Label> chat = new AtomicReference<>();
        onFx(() -> {
            Label l = new Label("Cancelar");
            Button b = new Button("Salvar");
            b.setTooltip(new Tooltip("Desfazer"));
            MenuButton mb = new MenuButton("Mais", null, new MenuItem("Apagar"));
            Label c = new Label("Salvar");
            c.getStyleClass().add(I18n.SKIP);
            VBox box = new VBox(l, b, mb, c);
            new Scene(box);
            I18n.hookNode(box);
            label.set(l);
            button.set(b);
            menu.set(mb);
            chat.set(c);
            box.getChildren().add(new Label("Fechar")); // entrou depois: traduz tambem
            assertEquals("Close", ((Label) box.getChildren().get(4)).getText());
            l.setText("Rodada 2"); // texto mudado depois
        });
        onFx(() -> {
            assertEquals("Round 2", label.get().getText());
            assertEquals("Save", button.get().getText());
            assertEquals("Undo", button.get().getTooltip().getText());
            assertEquals("More", menu.get().getText());
            assertEquals("Delete", menu.get().getItems().get(0).getText());
            assertEquals("Salvar", chat.get().getText(), "o que tem no-translate fica como esta");
        });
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
}
