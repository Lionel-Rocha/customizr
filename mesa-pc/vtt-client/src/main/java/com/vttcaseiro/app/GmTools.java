package com.vttcaseiro.app;

import com.vttcaseiro.mob.MobSheet;
import com.vttcaseiro.model.TokenModel;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Tooltip;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Ferramentas do mestre no chat: tabelas aleatorias, baralhos de cartas e a calculadora de encontro (2024).
 * Separado do Main pra ele ficar menor; o resto da tela e acessado por {@code ui}.
 */
final class GmTools {
    private final Main ui;

    GmTools(Main ui) {
        this.ui = ui;
        super();
    }

    // ---------------- Tabelas aleatorias ----------------

    private java.util.Optional<com.vttcaseiro.model.RandomTable> findTable(String name) {
        String key = java.text.Normalizer.normalize(name == null ? "" : name, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(java.util.Locale.ROOT).strip();
        com.vttcaseiro.model.RandomTable prefix = null;
        for (com.vttcaseiro.model.RandomTable t : ui.tableStore.load()) {
            String n = java.text.Normalizer.normalize(t.getName(), java.text.Normalizer.Form.NFD)
                    .replaceAll("\\p{M}", "").toLowerCase(java.util.Locale.ROOT);
            if (n.equals(key)) return java.util.Optional.of(t);
            if (prefix == null && !key.isEmpty() && n.startsWith(key)) prefix = t;
        }
        return java.util.Optional.ofNullable(prefix);
    }

    /** Rola a tabela e anuncia ("Tabela Clima (d6 = 3): Garoa fina"); escondida vai so pro mestre. */
    void rollRandomTable(String name, boolean hidden) {
        if (name == null || name.isBlank()) {
            List<String> names = ui.tableStore.load().stream().map(com.vttcaseiro.model.RandomTable::getName).toList();
            ui.logEntries.add(LogEntry.system(names.isEmpty() ? "Nenhuma tabela nesta mesa (aba Diário > Tabelas)."
                    : "Tabelas: " + String.join(", ", names) + ".  Use /tabela Nome"));
            return;
        }
        java.util.Optional<com.vttcaseiro.model.RandomTable> table = findTable(name);
        if (table.isEmpty()) {
            ui.logEntries.add(LogEntry.error("Tabela \"" + name + "\" não encontrada. Digite /tabela pra ver a lista."));
            return;
        }
        String result = table.get().rollExpanded(n -> java.util.concurrent.ThreadLocalRandom.current().nextInt(1, n + 1),
                this::findTable);
        String text = "Tabela " + table.get().getName() + " (" + result + ")";
        if (hidden) ui.tablePort.announceGm(text); else ui.announce(text);
    }

    // ---------------- baralhos de cartas (mestre)

    /** Secao "Baralhos" no Diario: criar (comum, taro, de imagens, de texto), comprar, dar a um jogador, embaralhar. */
    javafx.scene.Node buildDecksSection() {
        ListView<com.vttcaseiro.model.CardDeck> list = new ListView<>();
        list.setPrefHeight(110);
        list.setPlaceholder(ui.emptyHint("Nenhum baralho.\nUse + pra criar um (comum, tarô, de imagens ou de texto)."));
        list.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(com.vttcaseiro.model.CardDeck d, boolean empty) {
                super.updateItem(d, empty);
                setText(empty || d == null ? null : d.getName() + "  ·  " + d.remaining() + " de " + d.getCards().size() + " no monte");
            }
        });
        Runnable reload = () -> {
            int sel = list.getSelectionModel().getSelectedIndex();
            list.getItems().setAll(ui.deckStore.load());
            if (!list.getItems().isEmpty()) list.getSelectionModel().select(Math.max(0, Math.min(sel, list.getItems().size() - 1)));
        };
        reload.run();
        java.util.function.Consumer<com.vttcaseiro.model.CardDeck> persist = changed -> {
            List<com.vttcaseiro.model.CardDeck> all = ui.deckStore.load();
            all.removeIf(d -> d.getId().equals(changed.getId()));
            all.add(Math.min(Math.max(0, list.getSelectionModel().getSelectedIndex()), all.size()), changed);
            ui.deckStore.save(all);
            reload.run();
        };
        javafx.scene.control.MenuButton add = new javafx.scene.control.MenuButton("Novo baralho", com.vttcaseiro.view.Icons.icon("add", 14));
        javafx.scene.control.MenuItem std = new javafx.scene.control.MenuItem("Baralho comum (52 + coringas)");
        std.setOnAction(e -> addDeck(com.vttcaseiro.model.CardDeck.standard(), reload));
        javafx.scene.control.MenuItem tarot = new javafx.scene.control.MenuItem("Tarô (22 arcanos maiores)");
        tarot.setOnAction(e -> addDeck(com.vttcaseiro.model.CardDeck.tarot(), reload));
        javafx.scene.control.MenuItem fromImages = new javafx.scene.control.MenuItem("De imagens (uma carta por imagem)...");
        fromImages.setOnAction(e -> {
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Imagens das cartas");
            chooser.getExtensionFilters().add(com.vttcaseiro.view.ImageFiles.filter());
            List<File> files = chooser.showOpenMultipleDialog(ui.stage);
            if (files == null || files.isEmpty()) return;
            List<com.vttcaseiro.model.CardDeck.Card> cards = new ArrayList<>();
            for (File f : files) {
                try {
                    String id = ui.imageAssetService.importFile(f.toPath());
                    cards.add(new com.vttcaseiro.model.CardDeck.Card(f.getName().replaceAll("\\.[^.]+$", ""), "", id));
                } catch (IOException ex) {
                    ui.showError(f.getName() + ": " + ex.getMessage());
                }
            }
            if (cards.isEmpty()) return;
            TextInputDialog name = new TextInputDialog("Cartas");
            name.initOwner(ui.stage);
            name.setHeaderText(null);
            name.setContentText("Nome do baralho:");
            addDeck(new com.vttcaseiro.model.CardDeck(name.showAndWait().orElse("Cartas"), cards), reload);
        });
        javafx.scene.control.MenuItem fromText = new javafx.scene.control.MenuItem("De texto (uma carta por linha)...");
        fromText.setOnAction(e -> {
            javafx.scene.control.Dialog<javafx.scene.control.ButtonType> d = new javafx.scene.control.Dialog<>();
            d.initOwner(ui.stage);
            d.setTitle("Novo baralho");
            d.setHeaderText("Uma carta por linha. \"Nome: texto\" põe um texto na carta.");
            TextField name = new TextField();
            name.setPromptText("Eventos da estrada");
            javafx.scene.control.TextArea lines = new javafx.scene.control.TextArea();
            lines.setPromptText("Emboscada: 1d4 bandidos\nTempestade: viagem mais lenta\nMercador perdido");
            lines.setPrefRowCount(10);
            d.getDialogPane().setContent(new VBox(8, new Label("Nome"), name, new Label("Cartas"), lines));
            d.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
            d.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).ifPresent(b -> {
                com.vttcaseiro.model.CardDeck deck = com.vttcaseiro.model.CardDeck.fromLines(name.getText(), lines.getText());
                if (deck.getCards().isEmpty()) ui.showError("Escreva pelo menos uma carta.");
                else addDeck(deck, reload);
            });
        });
        add.getItems().addAll(std, tarot, fromImages, fromText);
        add.setTooltip(new Tooltip("Novo baralho"));
        Button shuffle = new Button("Embaralhar (junta todas)", com.vttcaseiro.view.Icons.icon("undo", 14));
        shuffle.setOnAction(e -> {
            com.vttcaseiro.model.CardDeck d = list.getSelectionModel().getSelectedItem();
            if (d == null) return;
            d.shuffle(new java.util.Random());
            persist.accept(d);
            ui.announce("O mestre embaralhou " + d.getName() + ".");
        });
        Button remove = new Button("Apagar o baralho", com.vttcaseiro.view.Icons.icon("trash", 14));
        remove.setOnAction(e -> {
            com.vttcaseiro.model.CardDeck d = list.getSelectionModel().getSelectedItem();
            if (d == null) return;
            Alert c = new Alert(Alert.AlertType.CONFIRMATION, "Apagar o baralho \"" + d.getName() + "\"?");
            c.initOwner(ui.stage);
            c.setHeaderText(null);
            if (c.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isEmpty()) return;
            List<com.vttcaseiro.model.CardDeck> all = ui.deckStore.load();
            all.removeIf(x -> x.getId().equals(d.getId()));
            ui.deckStore.save(all);
            reload.run();
        });
        Button show = new Button("Comprar", com.vttcaseiro.view.Icons.icon("eye", 14));
        show.setTooltip(new Tooltip("Compra a de cima e mostra a todos no chat"));
        show.getStyleClass().add("button-primary");
        show.setOnAction(e -> drawCard(list.getSelectionModel().getSelectedItem(), null, false, persist));
        Button secret = new Button("Só pra mim", com.vttcaseiro.view.Icons.icon("hidden", 14));
        secret.setTooltip(new Tooltip("Compra a de cima e só você vê"));
        secret.setOnAction(e -> drawCard(list.getSelectionModel().getSelectedItem(), null, true, persist));
        Button give = new Button("Dar a um jogador...", com.vttcaseiro.view.Icons.icon("send", 14));
        javafx.scene.control.ContextMenu giveMenu = new javafx.scene.control.ContextMenu();
        give.setOnAction(e -> {
            javafx.scene.control.ContextMenu give2 = giveMenu;
            give2.getItems().clear();
            List<String> names = new ArrayList<>(ui.networkService.getPlayerIdsByName().keySet());
            if (names.isEmpty()) {
                javafx.scene.control.MenuItem none = new javafx.scene.control.MenuItem("Nenhum jogador conectado");
                none.setDisable(true);
                give2.getItems().add(none);
            }
            for (String p : names) {
                javafx.scene.control.MenuItem it = new javafx.scene.control.MenuItem(p);
                it.setOnAction(a -> drawCard(list.getSelectionModel().getSelectedItem(), p, true, persist));
                give2.getItems().add(it);
            }
            give2.show(give, javafx.geometry.Side.BOTTOM, 0, 4);
        });
        give.setTooltip(new Tooltip("Compra e manda só pra um jogador (sussurro)"));
        javafx.scene.layout.TilePane actions = ui.buttonGrid(show, secret, give);
        Label hint = new Label("A carta comprada sai do monte até embaralhar de novo. \"Comprar\" põe a carta no "
                + "chat (com a imagem, se tiver); \"Só pra mim\" só você vê; \"Dar a...\" manda só pro jogador.");
        hint.getStyleClass().add("label-muted");
        hint.setWrapText(true);
        VBox box = new VBox(8, ui.sectionHeader("Baralhos", ui.iconize(add), ui.iconize(shuffle), ui.iconize(remove)), list, actions, hint);
        box.getStyleClass().add("panel-section");
        Runnable gmOnly = () -> {
            boolean gm = ui.networkService.isGm();
            box.setVisible(gm);
            box.setManaged(gm);
        };
        ui.networkService.statusProperty().addListener((o, a, b) -> Platform.runLater(gmOnly));
        gmOnly.run();
        return box;
    }

    private void addDeck(com.vttcaseiro.model.CardDeck deck, Runnable reload) {
        List<com.vttcaseiro.model.CardDeck> all = ui.deckStore.load();
        all.add(deck);
        ui.deckStore.save(all);
        reload.run();
        ui.logEntries.add(LogEntry.system("Baralho criado: " + deck.getName() + " (" + deck.getCards().size() + " cartas)."));
    }

    /** Compra a carta de cima: mostra a todos, so pro mestre, ou so pro jogador {@code to}. */
    private void drawCard(com.vttcaseiro.model.CardDeck deck, String to, boolean secret,
                          java.util.function.Consumer<com.vttcaseiro.model.CardDeck> persist) {
        if (deck == null) {
            ui.showError("Escolha um baralho na lista.");
            return;
        }
        com.vttcaseiro.model.CardDeck.Card card = deck.draw();
        if (card == null) {
            ui.showError("O monte de \"" + deck.getName() + "\" acabou. Use Embaralhar.");
            return;
        }
        persist.accept(deck);
        String text = "Carta de " + deck.getName() + ": " + card.getName() + (card.getText().isBlank() ? "" : " -- " + card.getText());
        if (to != null) {
            if (card.getImageAssetId() != null && ui.networkService.isConnected()) ui.networkService.sendChatImage(card.getImageAssetId(), text, to);
            else ui.onChatInput("/w \"" + to + "\" " + text);
            ui.logEntries.add(LogEntry.system("Você deu a " + to + ": " + card.getName() + "."));
        } else if (secret) {
            ui.logEntries.add(card.getImageAssetId() != null
                    ? LogEntry.image(ui.networkService.getPlayerName(), text + " (só você vê)", card.getImageAssetId(), ui.networkService.getPlayerName())
                    : LogEntry.system(text + " (só você vê)"));
        } else if (card.getImageAssetId() != null) {
            if (ui.networkService.isConnected()) ui.networkService.sendChatImage(card.getImageAssetId(), text, null);
            else ui.logEntries.add(LogEntry.image(ui.networkService.getPlayerName(), text, card.getImageAssetId(), null));
        } else {
            ui.announce(text);
        }
    }

    javafx.scene.Node buildTablesSection() {
        ListView<String> list = new ListView<>();
        list.setPrefHeight(130);
        Runnable reload = () -> list.getItems().setAll(ui.tableStore.load().stream()
                .map(com.vttcaseiro.model.RandomTable::getName).toList());
        reload.run();
        CheckBox hidden = new CheckBox("Só pra mim");
        Button roll = new Button("Rolar a escolhida", com.vttcaseiro.view.Icons.icon("dice", 14));
        roll.getStyleClass().add("button-primary");
        roll.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(roll, Priority.ALWAYS);
        hidden.setMinWidth(Region.USE_PREF_SIZE);
        roll.setOnAction(e -> {
            String n = list.getSelectionModel().getSelectedItem();
            if (n != null) rollRandomTable(n, hidden.isSelected());
        });
        list.setOnMouseClicked(e -> {
            String n = list.getSelectionModel().getSelectedItem();
            if (e.getClickCount() == 2 && n != null) rollRandomTable(n, hidden.isSelected());
        });
        Button add = new Button("Nova tabela", com.vttcaseiro.view.Icons.icon("add", 14));
        add.setOnAction(e -> {
            editTable(null);
            reload.run();
        });
        Button edit = new Button("Editar a escolhida", com.vttcaseiro.view.Icons.icon("edit", 14));
        edit.setOnAction(e -> {
            String n = list.getSelectionModel().getSelectedItem();
            if (n != null) findTable(n).ifPresent(t -> {
                editTable(t);
                reload.run();
            });
        });
        Button remove = new Button("Apagar a escolhida", com.vttcaseiro.view.Icons.icon("trash", 14));
        remove.setOnAction(e -> {
            String n = list.getSelectionModel().getSelectedItem();
            if (n == null) return;
            List<com.vttcaseiro.model.RandomTable> all = ui.tableStore.load();
            all.removeIf(t -> t.getName().equals(n));
            ui.tableStore.save(all);
            reload.run();
        });
        Label hint = new Label("Clique duplo rola. No chat: /tabela Nome. Linhas com faixa: \"1-3: goblins\". "
                + "Dados no resultado já saem rolados (\"2d4 lobos\" vira \"2d4 [5] lobos\") e [[Outra tabela]] sorteia a outra.");
        hint.getStyleClass().add("label-muted");
        hint.setWrapText(true);
        HBox rollRow = new HBox(8, roll, hidden);
        rollRow.setAlignment(Pos.CENTER_LEFT);
        VBox box = new VBox(8, ui.sectionHeader("Tabelas aleatórias", ui.iconize(add), ui.iconize(edit), ui.iconize(remove)), list,
                rollRow, hint);
        box.getStyleClass().add("panel-section");
        Runnable gmOnly = () -> {
            boolean gm = ui.networkService.isGm();
            box.setVisible(gm);
            box.setManaged(gm);
        };
        ui.networkService.statusProperty().addListener((o, a, b) -> Platform.runLater(gmOnly));
        gmOnly.run();
        return box;
    }

    private void editTable(com.vttcaseiro.model.RandomTable existing) {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
        dialog.setTitle(existing == null ? "Nova tabela" : "Editar tabela");
        dialog.setHeaderText("Uma linha por resultado (sem faixa, cada linha vale 1 no dado)");
        dialog.initOwner(ui.stage);
        TextField name = new TextField(existing == null ? "" : existing.getName());
        name.setPromptText("Encontros na floresta");
        javafx.scene.control.TextArea entries = new javafx.scene.control.TextArea(existing == null ? "" : existing.getEntries());
        entries.setPromptText("1-3: 2d4 lobos\n4-5: um urso-coruja\n6: um druida perdido com [[Tesouro rapido]]");
        entries.setPrefRowCount(10);
        VBox content = new VBox(8, new Label("Nome"), name, new Label("Resultados"), entries);
        content.setPrefWidth(420);
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK,
                javafx.scene.control.ButtonType.CANCEL);
        dialog.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).ifPresent(b -> {
            if (name.getText().isBlank() || entries.getText().isBlank()) return;
            List<com.vttcaseiro.model.RandomTable> all = ui.tableStore.load();
            if (existing != null) all.removeIf(t -> t.getId().equals(existing.getId()));
            all.removeIf(t -> t.getName().equalsIgnoreCase(name.getText().strip()));
            all.add(new com.vttcaseiro.model.RandomTable(name.getText(), entries.getText()));
            ui.tableStore.save(all);
        });
    }

    // ---------------- Calculadora de encontro (2024) ----------------

    void onEncounterCalculator() {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
        dialog.setTitle("Calculadora de encontro (regras 2024)");
        dialog.setHeaderText("Grupo e monstros já vem do mapa; ajuste a vontade");
        dialog.initOwner(ui.stage);
        List<Integer> levels = new java.util.ArrayList<>();
        java.util.Set<String> seenSheets = new java.util.HashSet<>();
        ObservableList<String> monsters = FXCollections.observableArrayList();
        java.util.Map<String, Integer> monsterXp = new java.util.HashMap<>();
        List<TokenModel> pool = ui.mapView.getSelectedTokens().size() > 1 ? ui.mapView.getSelectedTokens()
                : ui.sceneService.getScene().getTokens();
        for (TokenModel t : ui.sceneService.getScene().getTokens()) {
            ui.table.linkedSheet(t).ifPresent(s -> {
                if (seenSheets.add(s.getId())) levels.add(s.getLevel());
            });
        }
        int idx = 0;
        for (TokenModel t : pool) {
            if (t.getMobSheetId() == null) continue;
            java.util.Optional<MobSheet> mob = ui.mobService.findById(t.getMobSheetId());
            if (mob.isEmpty()) continue;
            String label = t.getName() + " (" + mob.get().getExperiencePoints() + " XP)#" + (idx++);
            monsters.add(label);
            monsterXp.put(label, mob.get().getExperiencePoints());
        }
        TextField party = new TextField(levels.stream().map(String::valueOf).reduce((a, b) -> a + ", " + b).orElse("3, 3, 3, 3"));
        party.setPromptText("níveis separados por virgula: 3, 3, 4, 3");
        ListView<String> monsterList = new ListView<>(monsters);
        monsterList.setPrefHeight(140);
        monsterList.setCellFactory(lv -> new ListCell<>() {
            @Override protected void updateItem(String s, boolean empty) {
                super.updateItem(s, empty);
                setText(empty || s == null ? null : s.substring(0, s.lastIndexOf('#')));
            }
        });
        ComboBox<String> bestiary = new ComboBox<>(FXCollections.observableArrayList(ui.mobService.list()));
        bestiary.setEditable(false);
        javafx.util.Callback<ListView<String>, ListCell<String>> mobCells = lv -> new ListCell<>() {
            @Override protected void updateItem(String f, boolean empty) {
                super.updateItem(f, empty);
                setText(empty || f == null ? null : ui.mobLabel(f));
            }
        };
        bestiary.setCellFactory(mobCells);
        bestiary.setButtonCell(mobCells.call(null));
        bestiary.setPromptText("Monstro do bestiário");
        javafx.scene.control.Spinner<Integer> count = new javafx.scene.control.Spinner<>(1, 30, 1);
        count.setPrefWidth(70);
        Label result = new Label();
        result.setWrapText(true);
        result.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: -c-accent-text;");
        Runnable recalc = () -> {
            List<Integer> lv = new java.util.ArrayList<>();
            for (String p : party.getText().split("[,;\\s]+")) {
                try {
                    if (!p.isBlank()) lv.add(Integer.parseInt(p.strip()));
                } catch (NumberFormatException ignored) {
                }
            }
            List<Integer> xp = new java.util.ArrayList<>();
            for (String m : monsters) xp.add(monsterXp.getOrDefault(m, 0));
            result.setText(com.vttcaseiro.service.EncounterCalculator.evaluate(lv, xp).summary());
        };
        Button addMob = new Button("Adicionar");
        addMob.setOnAction(e -> {
            String name = bestiary.getValue();
            if (name == null) return;
            try {
                MobSheet mob = ui.mobService.open(name);
                for (int i = 0; i < count.getValue(); i++) {
                    String label = mob.getName() + " (" + mob.getExperiencePoints() + " XP)#" + System.nanoTime() + i;
                    monsters.add(label);
                    monsterXp.put(label, mob.getExperiencePoints());
                }
                recalc.run();
            } catch (IOException ex) {
                ui.showError("Não foi possível abrir o monstro: " + ex.getMessage());
            }
        });
        Button removeMob = new Button("Tirar selecionado");
        removeMob.setOnAction(e -> {
            String sel = monsterList.getSelectionModel().getSelectedItem();
            if (sel != null) {
                monsters.remove(sel);
                recalc.run();
            }
        });
        party.textProperty().addListener((o, a, b) -> recalc.run());
        recalc.run();
        VBox content = new VBox(8, new Label("Níveis do grupo"), party,
                new Label(pool == ui.sceneService.getScene().getTokens() ? "Monstros (do mapa)" : "Monstros (selecionados)"),
                monsterList, new HBox(6, bestiary, count, addMob, removeMob), result,
                new Label("Baixa: desafio leve | Moderada: gasta recursos | Alta: perigoso, pode derrubar alguém."));
        content.setPrefWidth(560);
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().add(javafx.scene.control.ButtonType.CLOSE);
        dialog.showAndWait();
    }

}
