package com.vttcaseiro.app;

import com.vttcaseiro.library.LibraryStorage;
import com.vttcaseiro.repository.MesaRepository;
import com.vttcaseiro.view.MesaSelectorView;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Layout novo: barra de navegacao abre/fecha o painel, ajuda longa recolhida, mesa online numa pasta escondida. */
class LayoutUiTest {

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
        assertTrue(done.await(60, TimeUnit.SECONDS), "FX travou");
        if (err.get() != null) throw new AssertionError(err.get());
    }

    private static <T extends Node> List<T> all(Node root, Class<T> type) {
        List<T> out = new ArrayList<>();
        if (type.isInstance(root)) out.add(type.cast(root));
        if (root instanceof Parent p) for (Node c : p.getChildrenUnmodifiable()) out.addAll(all(c, type));
        if (root instanceof javafx.scene.control.ScrollPane sp && sp.getContent() != null) out.addAll(all(sp.getContent(), type));
        return out;
    }

    private static Object field(Object o, String name) throws ReflectiveOperationException {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    /** Foto de um pedaco da tela (so com -Dvtt.snap=pasta). */
    private static void snapNode(Node n, String file) {
        String dir = System.getProperty("vtt.snap");
        if (dir == null) return;
        n.applyCss();
        if (n instanceof Parent p) p.layout();
        javafx.scene.image.WritableImage img = n.snapshot(null, null);
        java.awt.image.BufferedImage out = new java.awt.image.BufferedImage((int) img.getWidth(), (int) img.getHeight(),
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < out.getHeight(); y++)
            for (int x = 0; x < out.getWidth(); x++) out.setRGB(x, y, img.getPixelReader().getArgb(x, y));
        try {
            javax.imageio.ImageIO.write(out, "png", new java.io.File(dir, file));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** Foto da janela inteira (so com -Dvtt.snap=pasta). */
    private static void snapStage(Stage stage, String file) {
        String dir = System.getProperty("vtt.snap");
        if (dir == null) return;
        javafx.scene.Parent root = stage.getScene().getRoot();
        root.applyCss();
        root.layout();
        javafx.scene.image.WritableImage img = root.snapshot(null, null);
        java.awt.image.BufferedImage out = new java.awt.image.BufferedImage((int) img.getWidth(), (int) img.getHeight(),
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < out.getHeight(); y++)
            for (int x = 0; x < out.getWidth(); x++) out.setRGB(x, y, img.getPixelReader().getArgb(x, y));
        try {
            javax.imageio.ImageIO.write(out, "png", new java.io.File(dir, file));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void railOpensAndClosesPanels(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(fxReady, "sem tela");
        Path mesa = Files.createDirectories(dir.resolve("Campanha"));
        onFx(() -> {
            try {
                Main main = new Main();
                Stage stage = new Stage();
                Field sf = Main.class.getDeclaredField("stage");
                sf.setAccessible(true);
                sf.set(main, stage);
                Method m = Main.class.getDeclaredMethod("onMesaChosen", MesaRepository.class);
                m.setAccessible(true);
                m.invoke(main, new LibraryStorage(mesa));
                stage.setWidth(1440);
                stage.setHeight(880);
                stage.show();
                snapStage(stage, "tela-mapa.png");

                @SuppressWarnings("unchecked")
                Map<String, ToggleButton> rail = (Map<String, ToggleButton>) field(main, "railButtons");
                assertEquals(List.of("Mesa", "Combate", "Personagens", "Mundo", "Som", "Rede"), new ArrayList<>(rail.keySet()),
                        "uma barra so, com abas agrupadas");
                SplitPane split = (SplitPane) field(main, "mainSplit");
                Node panel = (Node) field(main, "sidePanel");
                assertEquals(2, split.getItems().size(), "mapa e a barra da direita (sem painel separado do chat)");
                assertTrue(split.getItems().contains(panel) && rail.get("Mesa").isSelected(), "abre no chat");

                rail.get("Combate").fire();
                snapStage(stage, "tela-combate.png");
                @SuppressWarnings("unchecked")
                Map<String, Node> contents = (Map<String, Node>) field(main, "panelContents");
                assertTrue(contents.get("Combate").isVisible() && !contents.get("Chat").isVisible(), "so uma secao por vez");
                assertEquals("Combate", ((Label) field(main, "sidePanelTitle")).getText());

                rail.get("Combate").fire();
                assertFalse(split.getItems().contains(panel), "clicar de novo recolhe: mapa maior");
                assertEquals(2, split.getItems().size(), "mapa e a faixa fina de icones");
                snapStage(stage, "tela-recolhida.png");
                rail.get("Rede").fire();
                assertTrue(split.getItems().contains(panel) && contents.get("Rede").isVisible(), "reabre");

                // aba com duas secoes: seletor pequeno
                rail.get("Personagens").fire();
                assertTrue(contents.get("Fichas").isVisible());
                snapStage(stage, "tela-fichas.png");
                Method open = Main.class.getDeclaredMethod("openPanel", String.class);
                open.setAccessible(true);
                open.invoke(main, "Party");
                assertTrue(contents.get("Party").isVisible() && rail.get("Personagens").isSelected());
                open.invoke(main, "Mapa");
                assertTrue(rail.get("Mundo").isSelected(), "cenas ficam na aba Mundo");
                snapStage(stage, "tela-mundo.png");
                if (System.getProperty("vtt.snap") != null) {
                    for (String sec : List.of("Combate", "Fichas", "Party", "Diário", "Som", "Rede")) {
                        open.invoke(main, sec);
                        snapNode(panel, "aba-" + sec.replace("á", "a") + ".png");
                    }
                    open.invoke(main, "Mapa");
                    // foto da tela em cada tema (sem gravar a escolha nas preferencias)
                    java.lang.reflect.Field cur = Theme.class.getDeclaredField("current");
                    cur.setAccessible(true);
                    Object before = cur.get(null);
                    open.invoke(main, "Combate");
                    for (String key : List.of("dnd", "olddragon", "tormenta", "orgulho", "noir")) {
                        cur.set(null, key);
                        Theme.apply(stage.getScene());
                        snapStage(stage, "tema-" + key + ".png");
                    }
                    cur.set(null, before);
                    Theme.apply(stage.getScene());
                    open.invoke(main, "Mapa");
                    // zonas no mapa (o mestre ve todas, com o nome)
                    com.vttcaseiro.service.SceneService ss = (com.vttcaseiro.service.SceneService) field(main, "sceneService");
                    com.vttcaseiro.view.MapView mv = (com.vttcaseiro.view.MapView) field(main, "mapView");
                    String[][] zs = {{"armadilha", "Fosso com estacas"}, {"portal", "Escada pro porão"},
                            {"dano", "Lava"}, {"terreno", ""}, {"aviso", "Inscrição na parede"}};
                    for (int i = 0; i < zs.length; i++) {
                        com.vttcaseiro.model.MapZone z = new com.vttcaseiro.model.MapZone(80 + i * 170, 120 + (i % 2) * 160, 150, 120, zs[i][0]);
                        z.setName(zs[i][1]);
                        ss.getScene().getZones().add(z);
                    }
                    mv.redrawZones();
                    // formatos de token: quadrado, redondo, hexagono, octogono
                    String[] shapes = {"square", "circle", "hex", "octagon"};
                    for (int i = 0; i < shapes.length; i++) {
                        com.vttcaseiro.model.TokenModel tk = new com.vttcaseiro.model.TokenModel(shapes[i], null);
                        tk.setShape(shapes[i]);
                        tk.setX(140 + i * 140);
                        tk.setY(560);
                        tk.setWidthCells(i == 3 ? 2 : i == 0 ? 0.5 : 1);
                        tk.setHeightCells(i == 3 ? 3 : i == 0 ? 0.5 : 1);
                        ss.addToken(tk);
                        assertEquals(shapes[i], tk.getShape());
                    }
                    // formas de desenho e clima (chuva) por cima
                    ss.getScene().addDrawing(com.vttcaseiro.model.Drawing.shape("rect", 760, 560, 940, 680, "#3FB968", 3));
                    ss.getScene().addDrawing(com.vttcaseiro.model.Drawing.shape("circle", 1050, 200, 1100, 260, "#5B9BEF", 3));
                    ss.getScene().addDrawing(com.vttcaseiro.model.Drawing.shape("arrow", 620, 760, 900, 760, "#E2483F", 4));
                    mv.redrawDrawings();
                    mv.setWeather("chuva");
                    Method step = com.vttcaseiro.view.MapView.class.getDeclaredMethod("stepWeather", double.class, long.class);
                    step.setAccessible(true);
                    for (int f = 0; f < 5; f++) step.invoke(mv, 0.016, System.nanoTime());
                    snapStage(stage, "tela-zonas.png");
                    mv.setWeather("");
                    ss.getScene().getDrawings().clear();
                    mv.redrawDrawings();
                    for (String sh : shapes) ss.getScene().getTokens().stream().filter(x -> sh.equals(x.getName())).toList()
                            .forEach(x -> ss.removeToken(x.getId()));
                    ss.getScene().getZones().clear();
                    mv.redrawZones();
                }
                Method cfg = Main.class.getDeclaredMethod("showSceneConfig");
                cfg.setAccessible(true);
                cfg.invoke(main);
                Stage cfgStage = (Stage) field(main, "sceneConfigStage");
                assertTrue(cfgStage.isShowing(), "Configurar cena abre numa janela");
                assertNotNull(field(main, "gridSizeField"), "campos da grade continuam ligados");
                snapStage(cfgStage, "tela-config-cena.png");
                cfgStage.close();

                // modo Preparar (mestre): o token colocado nasce escondido dos jogadores
                Field mode = Main.class.getDeclaredField("gmMode");
                mode.setAccessible(true);
                mode.set(main, "preparar");
                Method add = Main.class.getDeclaredMethod("addTokenToScene", com.vttcaseiro.model.TokenModel.class);
                add.setAccessible(true);
                com.vttcaseiro.model.TokenModel prepared = new com.vttcaseiro.model.TokenModel("Emboscada", null);
                add.invoke(main, prepared);
                assertTrue(prepared.isHiddenFromPlayers(), "preparando: nasce escondido");
                mode.set(main, "jogar");
                com.vttcaseiro.model.TokenModel normal = new com.vttcaseiro.model.TokenModel("Lyra", null);
                add.invoke(main, normal);
                assertFalse(normal.isHiddenFromPlayers(), "jogando: aparece normal");

                // fila de cenas na barra de cima: a atual e as proximas da fila
                com.vttcaseiro.library.JsonListStore<String> q = (com.vttcaseiro.library.JsonListStore<String>) field(main, "sceneQueueStore");
                q.save(new ArrayList<>(List.of("Arena", "Mapa da cidade")));
                Method strip = Main.class.getDeclaredMethod("refreshSceneStrip");
                strip.setAccessible(true);
                strip.invoke(main);
                HBox scenes = (HBox) field(main, "sceneStrip");
                List<String> chips = scenes.getChildren().stream().filter(n -> n instanceof Label)
                        .map(n -> ((Label) n).getText()).toList();
                assertEquals(List.of("Novo mapa", "Arena", "Mapa da cidade"), chips, "atual + fila na barra");
                assertEquals(Main.playerColor("Ana"), Main.playerColor("ana"), "mesma cor sempre pro mesmo nome");

                // fila de turnos: aparece com o combate, o da vez primeiro e maior
                HBox queue = (HBox) field(main.initiative, "turnQueue");
                assertFalse(queue.isVisible(), "sem combate: sem fila");
                normal.setX(300);
                normal.setY(210);
                normal.setMaxHp(20);
                normal.setCurrentHp(9);
                com.vttcaseiro.service.TableService table = (com.vttcaseiro.service.TableService) field(main, "table");
                table.rollInitiativeForAllAndStart();
                assertTrue(queue.isVisible(), "combate: fila no alto do mapa");
                List<Node> cards = queue.getChildren().stream()
                        .filter(n -> n.getStyleClass().contains("turn-card") || n.getStyleClass().contains("turn-card-current")).toList();
                assertEquals(2, cards.size());
                assertTrue(cards.get(0).getStyleClass().contains("turn-card-current"), "o da vez vem primeiro");
                snapStage(stage, "tela-fila.png");
                table.nextTurn();
                List<Node> after = queue.getChildren().stream()
                        .filter(n -> n.getStyleClass().contains("turn-card-current")).toList();
                assertNotEquals(cards.get(0).getUserData(), after.get(0).getUserData(), "a vez passou");

                // anel de acoes: botao direito no token
                com.vttcaseiro.view.MapView mv = (com.vttcaseiro.view.MapView) field(main, "mapView");
                Field tl = com.vttcaseiro.view.MapView.class.getDeclaredField("tokenLayer");
                tl.setAccessible(true);
                javafx.scene.layout.Pane layer = (javafx.scene.layout.Pane) tl.get(mv);
                Node lyraNode = layer.getChildren().stream()
                        .filter(n -> n instanceof com.vttcaseiro.view.TokenNode tn && tn.getModel() == normal).findFirst().orElseThrow();
                javafx.geometry.Bounds lb = lyraNode.localToScene(lyraNode.getBoundsInLocal());
                javafx.event.Event.fireEvent(lyraNode, new javafx.scene.input.ContextMenuEvent(
                        javafx.scene.input.ContextMenuEvent.CONTEXT_MENU_REQUESTED, 10, 10, lb.getCenterX(), lb.getCenterY(), false, null));
                assertSame(normal, mv.ringToken(), "anel aberto no token");
                assertTrue(mv.ringActions().containsAll(List.of("Dano", "Cura", "Condições", "Mirar", "Mais opções")), mv.ringActions().toString());
                assertTrue(mv.ringActions().contains("Esconder dos jogadores"), "mestre pode esconder pelo anel");
                snapStage(stage, "tela-anel.png");
                // aviso na aba Mesa: mensagem nova com outra aba aberta
                @SuppressWarnings("unchecked")
                javafx.collections.ObservableList<com.vttcaseiro.app.LogEntry> log =
                        (javafx.collections.ObservableList<com.vttcaseiro.app.LogEntry>) field(main, "logEntries");
                log.add(com.vttcaseiro.app.LogEntry.system("teste"));
                Method badges = Main.class.getDeclaredMethod("refreshTabBadges");
                badges.setAccessible(true);
                badges.invoke(main);
                @SuppressWarnings("unchecked")
                Map<String, List<Label>> tb = (Map<String, List<Label>>) field(main, "tabBadges");
                assertTrue(tb.get("Mesa").get(0).isVisible(), "numero de mensagens novas na aba Mesa");
                assertTrue(tb.get("Combate").get(0).isVisible(), "bolinha: combate rolando");
                // Alt+1 abre a Mesa e zera o aviso
                javafx.event.Event.fireEvent(stage.getScene().getRoot(), new javafx.scene.input.KeyEvent(
                        javafx.scene.input.KeyEvent.KEY_PRESSED, "", "", javafx.scene.input.KeyCode.DIGIT1, false, false, true, false));
                assertTrue(rail.get("Mesa").isSelected(), "Alt+1 abre a Mesa");
                assertFalse(tb.get("Mesa").get(0).isVisible(), "abriu o chat: aviso some");
                snapStage(stage, "tela-laterais.png");
                // caixa de subferramentas com o nome da categoria
                ToggleButton medir = all(stage.getScene().getRoot(), ToggleButton.class).stream()
                        .filter(t -> t.getStyleClass().contains("tool-category") && "Medir".equals(t.getText())).findFirst().orElseThrow();
                medir.fire();
                assertEquals("Medir", ((Label) field(main, "toolFlyTitle")).getText(), "caixa com o nome da categoria");
                snapStage(stage, "tela-subferramentas.png");
                medir.fire();
                mv.pressRing("Mirar");
                assertTrue(mv.isTargeted(normal), "mirou pelo anel");
                assertNull(mv.ringToken(), "o anel fecha depois da acao");

                List<Label> toggles = all(contents.get("Combate"), Label.class).stream()
                        .filter(l -> l.getStyleClass().contains("hint-toggle")).toList();
                assertFalse(toggles.isEmpty(), "ajuda longa vira 'Como funciona'");
                Label round = (Label) field(main, "roundLabel");
                assertTrue(round.isManaged(), "estado do combate continua a vista");

                // pastas de cenas: a cena aparece dentro da pasta na arvore
                com.vttcaseiro.service.MesaService mesas = (com.vttcaseiro.service.MesaService) field(main, "mesaService");
                mesas.saveMap(new com.vttcaseiro.model.SceneModel(), "Mapa da cidade");
                mesas.saveMap(new com.vttcaseiro.model.SceneModel(), "Arena");
                com.vttcaseiro.library.SceneFolders folders = (com.vttcaseiro.library.SceneFolders) field(main, "sceneFolders");
                folders.addFolder("", "Cidade");
                folders.moveScene("Mapa da cidade", "Cidade");
                Method save = Main.class.getDeclaredMethod("saveSceneFolders");
                save.setAccessible(true);
                save.invoke(main);
                @SuppressWarnings("unchecked")
                javafx.scene.control.TreeView<Object> tree = (javafx.scene.control.TreeView<Object>) field(main, "mapListView");
                var top = tree.getRoot().getChildren();
                assertEquals("Cidade", top.get(0).getValue().toString(), "pasta primeiro");
                assertEquals("Mapa da cidade", top.get(0).getChildren().get(0).getValue().toString(), "cena dentro da pasta");
                assertTrue(top.stream().anyMatch(i -> "Arena".equals(i.getValue().toString())), "cena sem pasta fica na raiz");
                assertTrue(Files.exists(mesa.resolve(com.vttcaseiro.library.SceneFolders.FILE)), "pastas salvas na mesa");
                stage.close();
            } catch (ReflectiveOperationException | java.io.IOException e) {
                throw new RuntimeException(e);
            }
        });
    }

    @Test
    void onlineTablesLiveInAHiddenFolder(@TempDir Path base) {
        MesaSelectorView.JoinRequest byAddress = new MesaSelectorView.JoinRequest("Ana", "100.64.0.5", "55055", "", "", false, false, "");
        MesaSelectorView.JoinRequest byRelay = new MesaSelectorView.JoinRequest("Ana", "ponte.com", "55070", "K7P-Q2X", "", false, false, "");
        Path a = MesaSelectorView.onlineFolder(base, byAddress);
        Path r = MesaSelectorView.onlineFolder(base, byRelay);
        assertEquals(base.resolve(".online"), a.getParent(), "fora da lista de mesas");
        assertEquals("Online - 100.64.0.5 55055", a.getFileName().toString());
        assertEquals("Online - ponte K7P-Q2X", r.getFileName().toString());
        MesaSelectorView.JoinRequest evil = new MesaSelectorView.JoinRequest("Ana", "..\\..\\x", "1", "", "", false, false, "");
        assertTrue(MesaSelectorView.onlineFolder(base, evil).normalize().startsWith(base.resolve(".online")), "nome seguro");
    }
}
