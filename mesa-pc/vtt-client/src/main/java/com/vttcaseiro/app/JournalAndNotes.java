package com.vttcaseiro.app;

import com.vttcaseiro.model.TokenModel;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Tooltip;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Diario do mestre, anotacoes dos jogadores, folhetos (handouts) e a barra de macros.
 * Separado do Main pra ele ficar menor; o resto da tela e acessado por {@code ui}.
 */
final class JournalAndNotes {
    private final Main ui;

    JournalAndNotes(Main ui) {
        this.ui = ui;
        super();
    }

    // ---------------- Diario (anotacoes que o mestre revela) ----------------

    Tab buildJournalTab() {
        VBox box = new VBox(8);
        box.setPadding(new Insets(12));
        ui.journalList = new ListView<>(ui.journalItems);
        ui.journalList.setPrefHeight(170);
        ui.journalList.setPlaceholder(ui.emptyHint("Nada no diário ainda."));
        ui.journalList.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(com.vttcaseiro.model.Handout h, boolean empty) {
                super.updateItem(h, empty);
                if (empty || h == null) {
                    setText(null);
                    setStyle("");
                    return;
                }
                boolean gm = ui.networkService.isGm();
                String to = h.getRecipients().isEmpty() ? "" : "  \u2192 " + String.join(", ", h.getRecipients());
                setText((gm ? (h.isRevealed() ? "\u25CF  " : "\u25CB  ") + h.getTitle() + to : h.getTitle()) + tagSuffix(h));
                setStyle(gm && h.isRevealed() ? "-fx-text-fill: -c-accent-text;" : "");
                setTooltip(new Tooltip(gm ? (h.isRevealed() ? (h.getRecipients().isEmpty() ? "Revelada: todos os jogadores veem"
                        : "Revelada só pra " + String.join(", ", h.getRecipients())) : "Só você vê")
                        : "Clique duplo abre em janela"));
            }
        });
        ui.journalViewer = new VBox(6);
        ui.journalList.getSelectionModel().selectedItemProperty().addListener((o, a, h) -> showHandout(h));
        ui.journalList.setOnMouseClicked(e -> {
            com.vttcaseiro.model.Handout h = ui.journalList.getSelectionModel().getSelectedItem();
            if (e.getClickCount() == 2 && h != null) openHandoutWindow(h);
        });

        Button add = new Button("Nova anotação", com.vttcaseiro.view.Icons.icon("add", 14));
        add.setOnAction(e -> editHandout(null));
        Button edit = new Button("Editar a escolhida", com.vttcaseiro.view.Icons.icon("edit", 14));
        edit.setOnAction(e -> {
            com.vttcaseiro.model.Handout h = ui.journalList.getSelectionModel().getSelectedItem();
            if (h != null) editHandout(h);
        });
        Button duplicate = new Button("Duplicar a escolhida", com.vttcaseiro.view.Icons.icon("copy", 14));
        duplicate.setTooltip(new Tooltip("Cria uma cópia (escondida) com o mesmo texto, imagem e etiquetas. "
                + "Bom pra modelos: NPC, lugar, pista..."));
        duplicate.setOnAction(e -> {
            com.vttcaseiro.model.Handout h = ui.journalList.getSelectionModel().getSelectedItem();
            if (h == null) return;
            List<com.vttcaseiro.model.Handout> all = ui.handoutStore.load();
            com.vttcaseiro.model.Handout copy = h.duplicate(com.vttcaseiro.model.Handout.copyTitle(h.getTitle(), linkPool()));
            all.add(copy);
            ui.handoutStore.save(all);
            refreshJournal();
            selectIn(ui.journalList, journalFilter, allJournal, copy, this::refreshJournal);
            editHandout(copy);
        });
        Button reveal = new Button("Revelar / esconder", com.vttcaseiro.view.Icons.icon("eye", 14));
        reveal.setTooltip(new Tooltip("Revelar manda a anotação pra todos os jogadores (e pra quem entrar depois)."));
        reveal.setOnAction(e -> {
            com.vttcaseiro.model.Handout h = ui.journalList.getSelectionModel().getSelectedItem();
            if (h != null) setHandoutRevealed(h, !h.isRevealed());
        });
        Button sendImage = new Button("Mandar imagem pra...", com.vttcaseiro.view.Icons.icon("image", 14));
        sendImage.setTooltip(new Tooltip("Escolhe uma imagem (bilhete, mapa, retrato), pra quem vai, e ela abre na tela deles. "
                + "Fica guardada no Diário de cada um."));
        sendImage.setOnAction(e -> sendImageToPlayers());
        Button show = new Button("Abrir na tela deles", com.vttcaseiro.view.Icons.icon("send", 14));
        show.setTooltip(new Tooltip("Revela a escolhida (se ainda não estava) e já abre na tela de quem recebe."));
        show.setOnAction(e -> {
            com.vttcaseiro.model.Handout h = ui.journalList.getSelectionModel().getSelectedItem();
            if (h != null) showHandoutToPlayers(h);
        });
        Button remove = new Button("Apagar", com.vttcaseiro.view.Icons.icon("trash", 14));
        remove.setOnAction(e -> {
            com.vttcaseiro.model.Handout h = ui.journalList.getSelectionModel().getSelectedItem();
            if (h == null) return;
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION, "Apagar \"" + h.getTitle() + "\" do diário?\n\n"
                    + "Ela vai pra lixeira da mesa: dá pra restaurar por " + com.vttcaseiro.library.TableTrash.KEEP_DAYS + " dias.");
            confirm.setHeaderText(null);
            confirm.initOwner(ui.stage);
            confirm.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).ifPresent(b -> {
                toTrash(com.vttcaseiro.library.TableTrash.JOURNAL, h);
                List<com.vttcaseiro.model.Handout> all = ui.handoutStore.load();
                all.removeIf(x -> x.getId().equals(h.getId()));
                ui.handoutStore.save(all);
                if (h.isRevealed()) ui.networkService.sendHandoutRemove(h.getId());
                refreshJournal();
            });
        });
        journalFilter = filterField(this::refreshJournal);
        HBox gmButtons = new HBox(4, ui.iconize(add), ui.iconize(sendImage), ui.iconize(edit), ui.iconize(duplicate), ui.iconize(reveal),
                ui.iconize(show), ui.iconize(remove));
        gmButtons.setAlignment(Pos.CENTER_RIGHT);
        Label hint = new Label();
        hint.getStyleClass().add("label-muted");
        hint.setWrapText(true);
        ui.gmOnlyJournalControls = List.of(gmButtons);
        Runnable byRole = () -> {
            boolean gm = ui.networkService.isGm();
            gmButtons.setVisible(gm);
            gmButtons.setManaged(gm);
            hint.setText(gm ? "Só você vê as anotações até revelar (\u25CF = revelada, \u2192 = só pra esses jogadores). "
                    + "Clique duplo abre em janela."
                    : "Aqui aparecem as anotações que o mestre revelar. Clique duplo abre em janela.");
            refreshJournal();
        };
        ui.networkService.statusProperty().addListener((o, a, b) -> Platform.runLater(() -> {
            byRole.run();
            // Mestre que acabou de hospedar/conectar: manda o que ja estava revelado.
            if (ui.networkService.isConnected() && ui.networkService.isGm()) {
                for (com.vttcaseiro.model.Handout h : ui.handoutStore.load()) if (h.isRevealed()) ui.networkService.sendHandout(h);
            }
        }));
        byRole.run();
        Button export = new Button("Exportar o diário (HTML)", com.vttcaseiro.view.Icons.icon("save", 14));
        export.setTooltip(new Tooltip("Grava tudo o que você vê do diário num arquivo que abre em qualquer navegador "
                + "(links funcionando, imagens dentro) e dá pra imprimir."));
        export.setOnAction(e -> exportJournal());
        Button trashButton = new Button("Lixeira da mesa", com.vttcaseiro.view.Icons.icon("trash", 14));
        trashButton.setTooltip(new Tooltip("Cenas e anotações apagadas nos últimos " + com.vttcaseiro.library.TableTrash.KEEP_DAYS
                + " dias: dá pra restaurar."));
        trashButton.setOnAction(e -> showTrash());
        HBox headerButtons = new HBox(4, gmButtons, ui.iconize(export), ui.iconize(trashButton));
        headerButtons.setAlignment(Pos.CENTER_RIGHT);
        box.getChildren().addAll(ui.sectionHeader("Diário da mesa", headerButtons), journalFilter, ui.journalList, ui.journalViewer, hint,
                buildPlayerNotesSection(), ui.gmTools.buildTablesSection(), ui.gmTools.buildDecksSection());
        return new Tab("Diário", ui.wrapInScroll(box));
    }

    // ---------------- anotacoes dos jogadores (so minhas ou do grupo)

    private javafx.scene.Node buildPlayerNotesSection() {
        ui.playerNotesList = new ListView<>(ui.playerNoteItems);
        ui.playerNotesList.setPrefHeight(130);
        ui.playerNotesList.setPlaceholder(ui.emptyHint("Nenhuma anotação ainda.\nUse + pra escrever (só pra você ou pro grupo)."));
        ui.playerNotesList.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(com.vttcaseiro.model.Handout h, boolean empty) {
                super.updateItem(h, empty);
                if (empty || h == null) {
                    setText(null);
                    setTooltip(null);
                    return;
                }
                boolean shared = ui.groupNotes.containsKey(h.getId());
                setText((shared ? (h.getAuthor() == null ? "?" : h.getAuthor()) + ": " + h.getTitle() : "(só eu) " + h.getTitle())
                        + tagSuffix(h));
                setTooltip(new Tooltip(shared ? "Compartilhada com o grupo" : "Só você vê (fica neste computador)"));
            }
        });
        ui.playerNoteViewer = new VBox(6);
        ui.playerNotesList.getSelectionModel().selectedItemProperty().addListener((o, a, h) -> showPlayerNote(h));
        playerNotesFilter = filterField(this::refreshPlayerNotes);
        Button add = new Button("Nova anotação", com.vttcaseiro.view.Icons.icon("add", 14));
        add.setOnAction(e -> editPlayerNote(null));
        Button edit = new Button("Editar a escolhida", com.vttcaseiro.view.Icons.icon("edit", 14));
        edit.setOnAction(e -> {
            com.vttcaseiro.model.Handout h = ui.playerNotesList.getSelectionModel().getSelectedItem();
            if (h == null) return;
            if (!canEditPlayerNote(h)) {
                ui.showError("Essa anotação é de " + h.getAuthor() + ": só quem escreveu (ou o mestre) muda.");
                return;
            }
            editPlayerNote(h);
        });
        Button duplicate = new Button("Duplicar a escolhida", com.vttcaseiro.view.Icons.icon("copy", 14));
        duplicate.setTooltip(new Tooltip("Cria uma cópia só sua (neste computador) com o mesmo texto e etiquetas."));
        duplicate.setOnAction(e -> {
            com.vttcaseiro.model.Handout h = ui.playerNotesList.getSelectionModel().getSelectedItem();
            if (h == null || ui.myNotesStore == null) return;
            com.vttcaseiro.model.Handout copy = h.duplicate(com.vttcaseiro.model.Handout.copyTitle(h.getTitle(), linkPool()));
            List<com.vttcaseiro.model.Handout> mine = ui.myNotesStore.load();
            mine.add(copy);
            ui.myNotesStore.save(mine);
            refreshPlayerNotes();
            selectIn(ui.playerNotesList, playerNotesFilter, allPlayerNotes, copy, this::refreshPlayerNotes);
            editPlayerNote(copy);
        });
        Button remove = new Button("Apagar a escolhida", com.vttcaseiro.view.Icons.icon("trash", 14));
        remove.setOnAction(e -> {
            com.vttcaseiro.model.Handout h = ui.playerNotesList.getSelectionModel().getSelectedItem();
            if (h == null) return;
            if (!canEditPlayerNote(h)) {
                ui.showError("Essa anotação é de " + h.getAuthor() + ": só quem escreveu (ou o mestre) apaga.");
                return;
            }
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION, "Apagar \"" + h.getTitle() + "\"?");
            confirm.setHeaderText(null);
            confirm.initOwner(ui.stage);
            confirm.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).ifPresent(b -> deletePlayerNote(h));
        });
        Label hint = new Label("Suas anotações da campanha. \"Só eu\" fica neste computador; compartilhada aparece no Diário "
                + "de todo mundo (e de quem entrar depois).");
        hint.getStyleClass().add("label-muted");
        hint.setWrapText(true);
        if (ui.networkService.isGm() && !ui.visiting && ui.groupNotesStore != null) {
            for (com.vttcaseiro.model.Handout h : ui.groupNotesStore.load()) ui.groupNotes.put(h.getId(), h);
        }
        ui.networkService.statusProperty().addListener((o, a, b) -> Platform.runLater(() -> {
            // mestre que acabou de hospedar/conectar: manda de novo o que o grupo tinha compartilhado
            if (ui.networkService.isConnected() && ui.networkService.getHostPort() > 0 && ui.groupNotesStore != null) {
                for (com.vttcaseiro.model.Handout h : ui.groupNotesStore.load()) ui.networkService.sendGroupNote(h);
            }
            refreshPlayerNotes();
        }));
        refreshPlayerNotes();
        VBox box = new VBox(8, ui.sectionHeader("Anotações dos jogadores", ui.iconize(add), ui.iconize(edit), ui.iconize(duplicate), ui.iconize(remove)),
                playerNotesFilter, ui.playerNotesList, ui.playerNoteViewer, hint);
        box.getStyleClass().add("panel-section");
        return box;
    }

    boolean canEditPlayerNote(com.vttcaseiro.model.Handout h) {
        if (!ui.groupNotes.containsKey(h.getId())) return true; // so minha
        return ui.networkService.isGm() || java.util.Objects.equals(h.getAuthor(), ui.networkService.getPlayerName());
    }

    void refreshPlayerNotes() {
        if (ui.playerNotesList == null) return;
        String selected = ui.playerNotesList.getSelectionModel().getSelectedItem() == null ? null
                : ui.playerNotesList.getSelectionModel().getSelectedItem().getId();
        List<com.vttcaseiro.model.Handout> all = new ArrayList<>(ui.myNotesStore == null ? List.of() : ui.myNotesStore.load());
        all.addAll(ui.groupNotes.values());
        allPlayerNotes = all;
        String f = playerNotesFilter == null ? "" : playerNotesFilter.getText();
        ui.playerNoteItems.setAll(all.stream().filter(h -> com.vttcaseiro.model.JournalLinks.matches(h, f)).toList());
        ui.playerNotesList.refresh();
        for (com.vttcaseiro.model.Handout h : ui.playerNoteItems) {
            if (h.getId().equals(selected)) {
                ui.playerNotesList.getSelectionModel().select(h);
                showPlayerNote(h);
                return;
            }
        }
        showPlayerNote(null);
    }

    void editPlayerNote(com.vttcaseiro.model.Handout existing) {
        editPlayerNote(existing, null);
    }

    void editPlayerNote(com.vttcaseiro.model.Handout existing, String presetTitle) {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
        dialog.setTitle(existing == null ? "Nova anotação" : "Editar anotação");
        dialog.setHeaderText(null);
        dialog.initOwner(ui.stage);
        TextField title = new TextField(existing == null ? (presetTitle == null ? "" : presetTitle) : existing.getTitle());
        title.setPromptText("Pistas sobre o culto");
        javafx.scene.control.TextArea text = new javafx.scene.control.TextArea(existing == null ? "" : existing.getText());
        text.setWrapText(true);
        text.setPrefRowCount(10);
        boolean wasShared = existing != null && ui.groupNotes.containsKey(existing.getId());
        CheckBox share = new CheckBox("Compartilhar com o grupo");
        share.setSelected(wasShared);
        share.setDisable(!ui.networkService.isConnected() && !wasShared);
        if (!ui.networkService.isConnected()) share.setTooltip(new Tooltip("Conecte numa mesa pra compartilhar."));
        TextField tags = new TextField(existing == null ? "" : String.join(", ", existing.getTags()));
        VBox content = new VBox(8, new Label("Título"), title, new Label("Texto"), text, linkHint(),
                tagsAndTemplates(existing == null, text, tags), share);
        content.setPrefWidth(460);
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        dialog.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).ifPresent(b -> {
            if (title.getText().isBlank() && text.getText().isBlank()) return;
            savePlayerNote(existing, title.getText(), text.getText(), share.isSelected(),
                    com.vttcaseiro.model.Handout.parseTags(tags.getText()));
        });
    }

    /** Guarda (so minha) ou manda pro grupo; mudar de um pro outro tira do lugar antigo. */
    void savePlayerNote(com.vttcaseiro.model.Handout existing, String title, String text, boolean shared) {
        savePlayerNote(existing, title, text, shared, existing == null ? List.of() : existing.getTags());
    }

    void savePlayerNote(com.vttcaseiro.model.Handout existing, String title, String text, boolean shared, List<String> tags) {
        com.vttcaseiro.model.Handout h = existing == null ? new com.vttcaseiro.model.Handout() : existing;
        h.setTitle(title);
        h.setText(text);
        h.setTags(tags);
        boolean wasShared = existing != null && ui.groupNotes.containsKey(existing.getId());
        List<com.vttcaseiro.model.Handout> mine = ui.myNotesStore.load();
        if (shared && ui.networkService.isConnected()) {
            if (!wasShared) {
                mine.removeIf(x -> x.getId().equals(h.getId()));
                ui.myNotesStore.save(mine);
            }
            ui.networkService.sendGroupNote(h); // volta do servidor carimbada com o autor
            ui.logEntries.add(LogEntry.system("Anotação compartilhada com o grupo: " + h.getTitle()));
        } else {
            if (wasShared) {
                ui.groupNotes.remove(h.getId());
                ui.networkService.sendGroupNoteRemove(h.getId());
                h.setAuthor(null);
                if (ui.networkService.isGm() && ui.savesHere()) ui.groupNotesStore.save(new ArrayList<>(ui.groupNotes.values()));
            }
            mine.removeIf(x -> x.getId().equals(h.getId()));
            mine.add(h);
            ui.myNotesStore.save(mine);
        }
        refreshPlayerNotes();
    }

    void deletePlayerNote(com.vttcaseiro.model.Handout h) {
        toTrash(com.vttcaseiro.library.TableTrash.MY_NOTE, h);
        if (ui.groupNotes.remove(h.getId()) != null) {
            ui.networkService.sendGroupNoteRemove(h.getId());
            if (ui.networkService.isGm() && ui.savesHere()) ui.groupNotesStore.save(new ArrayList<>(ui.groupNotes.values()));
        } else {
            List<com.vttcaseiro.model.Handout> mine = ui.myNotesStore.load();
            mine.removeIf(x -> x.getId().equals(h.getId()));
            ui.myNotesStore.save(mine);
        }
        refreshPlayerNotes();
    }

    /** Anotacao do grupo chegou (nova ou mudada). */
    void onGroupNoteReceived(com.vttcaseiro.model.Handout h) {
        boolean isNew = !ui.groupNotes.containsKey(h.getId());
        ui.groupNotes.put(h.getId(), h);
        if (ui.networkService.isGm() && ui.savesHere() && ui.groupNotesStore != null) ui.groupNotesStore.save(new ArrayList<>(ui.groupNotes.values()));
        if (isNew && h.getAuthor() != null && !h.getAuthor().equals(ui.networkService.getPlayerName())) {
            ui.logEntries.add(LogEntry.system(h.getAuthor() + " compartilhou no Diário: " + h.getTitle()));
        }
        refreshPlayerNotes();
    }

    void refreshJournal() {
        if (ui.journalList == null) return;
        String selected = ui.journalList.getSelectionModel().getSelectedItem() == null ? null
                : ui.journalList.getSelectionModel().getSelectedItem().getId();
        List<com.vttcaseiro.model.Handout> all = ui.networkService.isGm() ? ui.handoutStore.load()
                : new ArrayList<>(ui.receivedHandouts.values());
        allJournal = all;
        String f = journalFilter == null ? "" : journalFilter.getText();
        ui.journalItems.setAll(all.stream().filter(h -> com.vttcaseiro.model.JournalLinks.matches(h, f)).toList());
        ui.journalList.refresh();
        for (com.vttcaseiro.model.Handout h : ui.journalItems) {
            if (h.getId().equals(selected)) {
                ui.journalList.getSelectionModel().select(h);
                showHandout(h);
                return;
            }
        }
        showHandout(null);
    }

    private javafx.scene.image.Image handoutImage(com.vttcaseiro.model.Handout h) {
        if (h.getImageAssetId() == null || ui.imageAssetService == null) return null;
        try {
            // imagem do diario: ate 4096 de lado (da pra ler um mapa de mao), sem estourar a placa de video
            com.vttcaseiro.view.SafeImage.Loaded l = com.vttcaseiro.view.SafeImage.read(
                    ui.imageAssetService.readBytes(h.getImageAssetId()), 4096, 4096L * 4096L);
            return l == null ? null : l.image();
        } catch (IOException ex) {
            return null; // ainda chegando pela rede
        }
    }

    private void showHandout(com.vttcaseiro.model.Handout h) {
        if (ui.journalViewer == null) return;
        ui.journalViewer.getChildren().clear();
        if (h == null) return;
        Label title = new Label(h.getTitle());
        title.getStyleClass().add("label-title");
        title.setWrapText(true);
        ui.journalViewer.getChildren().add(title);
        javafx.scene.image.Image img = handoutImage(h);
        if (img != null) {
            javafx.scene.image.ImageView view = new javafx.scene.image.ImageView(img);
            view.setPreserveRatio(true);
            view.setFitWidth(Math.min(330, img.getWidth()));
            ui.journalViewer.getChildren().add(view);
        } else if (h.getImageAssetId() != null) {
            ui.journalViewer.getChildren().add(new Label("(imagem chegando... selecione de novo em instantes)"));
        }
        ui.journalViewer.getChildren().add(renderText(h, 0, this::openLinked));
        addTagsAndCitations(ui.journalViewer, h, this::openLinked);
    }

    /** Janela grande (pra imagem de mapa/carta e leitura confortavel). */
    void openHandoutWindow(com.vttcaseiro.model.Handout h) {
        VBox content = new VBox(10);
        content.setPadding(new Insets(16));
        content.setStyle("-fx-background-color: -c-bg;");
        Label title = new Label(h.getTitle());
        title.getStyleClass().add("label-title");
        content.getChildren().add(title);
        javafx.scene.image.ImageView view = new javafx.scene.image.ImageView();
        view.setPreserveRatio(true);
        java.util.function.Predicate<javafx.scene.image.Image> put = img -> {
            if (img == null) return false;
            view.setImage(img);
            view.setFitWidth(Math.min(760, img.getWidth()));
            return true;
        };
        if (h.getImageAssetId() != null) {
            content.getChildren().add(view);
            if (!put.test(handoutImage(h))) {
                // a imagem ainda esta chegando pela rede: tenta de novo por uns segundos
                Label wait = new Label("(imagem chegando...)");
                wait.getStyleClass().add("label-muted");
                content.getChildren().add(wait);
                javafx.animation.Timeline retry = new javafx.animation.Timeline();
                retry.getKeyFrames().add(new javafx.animation.KeyFrame(javafx.util.Duration.millis(500), e -> {
                    if (put.test(handoutImage(h))) {
                        content.getChildren().remove(wait);
                        retry.stop();
                    }
                }));
                retry.setCycleCount(40);
                retry.setOnFinished(e -> wait.setText("(a imagem não chegou; abra de novo pelo Diário)"));
                retry.play();
            }
        }
        content.getChildren().add(renderText(h, 14, this::openHandoutWindow));
        addTagsAndCitations(content, h, this::openHandoutWindow);
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        javafx.stage.Stage window = new javafx.stage.Stage();
        window.initOwner(ui.stage);
        window.setTitle(h.getTitle());
        Scene scene = new Scene(scroll, 820, 640);
        scene.getStylesheets().add(getClass().getResource("/style.css").toExternalForm());
        window.setScene(scene);
        window.show();
    }

    private void editHandout(com.vttcaseiro.model.Handout existing) {
        editHandout(existing, null, null, false);
    }

    /** Escolhe a imagem e abre o dialogo ja com ela, marcado pra abrir na tela de quem recebe. */
    private void sendImageToPlayers() {
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        chooser.getExtensionFilters().add(com.vttcaseiro.view.ImageFiles.filter());
        java.io.File f = com.vttcaseiro.view.ImagePicker.open(chooser, ui.stage);
        if (f == null) return;
        try {
            String asset = ui.imageAssetService.importFile(f.toPath());
            String title = f.getName().replaceFirst("\\.[^.]+$", "");
            editHandout(null, asset, title, true);
        } catch (IOException ex) {
            ui.showError("Não foi possível usar a imagem: " + ex.getMessage());
        }
    }

    /** Revela (se precisar) e abre na tela de quem recebe. */
    private void showHandoutToPlayers(com.vttcaseiro.model.Handout handout) {
        List<com.vttcaseiro.model.Handout> all = ui.handoutStore.load();
        for (com.vttcaseiro.model.Handout h : all) {
            if (!h.getId().equals(handout.getId())) continue;
            h.setRevealed(true);
            ui.handoutStore.save(all);
            ui.networkService.sendHandoutShow(h);
            ui.logEntries.add(LogEntry.system("Mostrando \"" + h.getTitle() + "\" pra "
                    + (h.getRecipients().isEmpty() ? "todos os jogadores" : String.join(", ", h.getRecipients())) + "."));
            break;
        }
        refreshJournal();
    }

    /** Nomes pra "pra quem": quem esta conectado (menos eu) e quem ja estava na lista. */
    List<String> handoutRecipientChoices(com.vttcaseiro.model.Handout existing) {
        java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<>();
        String me = ui.networkService.getPlayerName();
        for (String n : ui.networkService.getOnlinePlayers()) if (n != null && !n.equals(me)) names.add(n);
        if (existing != null) names.addAll(existing.getRecipients());
        return new ArrayList<>(names);
    }

    private void editHandout(com.vttcaseiro.model.Handout existing, String presetAsset, String presetTitle, boolean presetShow) {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
        dialog.setTitle(existing == null ? (presetAsset != null ? "Mandar imagem" : "Nova anotação") : "Editar anotação");
        dialog.setHeaderText(existing != null && existing.isRevealed() ? "Revelada: os jogadores recebem a mudança" : null);
        dialog.initOwner(ui.stage);
        TextField title = new TextField(existing == null ? (presetTitle == null ? "" : presetTitle) : existing.getTitle());
        title.setPromptText("Carta do Barao");
        javafx.scene.control.TextArea text = new javafx.scene.control.TextArea(existing == null ? "" : existing.getText());
        text.setWrapText(true);
        text.setPrefRowCount(10);
        String[] assetId = {existing == null ? presetAsset : existing.getImageAssetId()};
        Label imageInfo = new Label(assetId[0] == null ? "Sem imagem" : "Com imagem");
        imageInfo.getStyleClass().add("label-muted");
        Button chooseImage = new Button("Escolher imagem...");
        chooseImage.setOnAction(e -> {
            javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
            chooser.getExtensionFilters().add(com.vttcaseiro.view.ImageFiles.filter());
            java.io.File f = com.vttcaseiro.view.ImagePicker.open(chooser, ui.stage);
            if (f == null) return;
            try {
                assetId[0] = ui.imageAssetService.importFile(f.toPath());
                imageInfo.setText("Com imagem: " + f.getName());
            } catch (IOException ex) {
                ui.showError("Não foi possível usar a imagem: " + ex.getMessage());
            }
        });
        Button noImage = new Button("Tirar imagem");
        noImage.setOnAction(e -> {
            assetId[0] = null;
            imageInfo.setText("Sem imagem");
        });
        // pra quem vai: todos, ou so alguns (cada um ve so o que e dele)
        List<String> names = handoutRecipientChoices(existing);
        javafx.scene.control.ToggleGroup toWhom = new javafx.scene.control.ToggleGroup();
        javafx.scene.control.RadioButton toAll = new javafx.scene.control.RadioButton("Todos os jogadores");
        javafx.scene.control.RadioButton toSome = new javafx.scene.control.RadioButton("Só pra:");
        toAll.setToggleGroup(toWhom);
        toSome.setToggleGroup(toWhom);
        javafx.scene.layout.FlowPane picks = new javafx.scene.layout.FlowPane(10, 6);
        List<CheckBox> pickBoxes = new ArrayList<>();
        for (String n : names) {
            CheckBox cb = new CheckBox(n);
            cb.setSelected(existing != null && existing.getRecipients().contains(n));
            pickBoxes.add(cb);
            picks.getChildren().add(cb);
        }
        if (names.isEmpty()) {
            Label none = new Label("(ninguém conectado agora)");
            none.getStyleClass().add("label-muted");
            picks.getChildren().add(none);
            toSome.setDisable(true);
        }
        boolean some = existing != null && !existing.getRecipients().isEmpty();
        (some ? toSome : toAll).setSelected(true);
        picks.disableProperty().bind(toSome.selectedProperty().not());
        CheckBox showNow = new CheckBox("Revelar e abrir agora na tela de quem recebe");
        showNow.setSelected(presetShow);
        TextField tags = new TextField(existing == null ? "" : String.join(", ", existing.getTags()));
        VBox content = new VBox(8, new Label("Título"), title, new Label("Texto"), text, linkHint(),
                tagsAndTemplates(existing == null && presetAsset == null, text, tags),
                new HBox(8, chooseImage, noImage, imageInfo), new Label("Pra quem"), new HBox(12, toAll, toSome), picks, showNow);
        content.setPrefWidth(460);
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK,
                javafx.scene.control.ButtonType.CANCEL);
        dialog.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).ifPresent(b -> {
            if (title.getText().isBlank() && text.getText().isBlank()) return;
            List<com.vttcaseiro.model.Handout> all = ui.handoutStore.load();
            com.vttcaseiro.model.Handout h = existing == null ? new com.vttcaseiro.model.Handout()
                    : all.stream().filter(x -> x.getId().equals(existing.getId())).findFirst().orElse(existing);
            h.setTitle(title.getText());
            h.setText(text.getText());
            h.setTags(com.vttcaseiro.model.Handout.parseTags(tags.getText()));
            h.setImageAssetId(assetId[0]);
            List<String> chosen = new ArrayList<>();
            if (toSome.isSelected()) for (CheckBox cb : pickBoxes) if (cb.isSelected()) chosen.add(cb.getText());
            h.setRecipients(chosen);
            if (showNow.isSelected()) h.setRevealed(true);
            if (all.stream().noneMatch(x -> x.getId().equals(h.getId()))) all.add(h);
            ui.handoutStore.save(all);
            if (showNow.isSelected()) {
                ui.networkService.sendHandoutShow(h);
                ui.logEntries.add(LogEntry.system("Mostrando \"" + h.getTitle() + "\" pra "
                        + (chosen.isEmpty() ? "todos os jogadores" : String.join(", ", chosen)) + "."));
            } else if (h.isRevealed()) {
                ui.networkService.sendHandout(h);
            }
            refreshJournal();
            ui.journalItems.stream().filter(x -> x.getId().equals(h.getId())).findFirst()
                    .ifPresent(x -> ui.journalList.getSelectionModel().select(x));
        });
    }

    private void setHandoutRevealed(com.vttcaseiro.model.Handout handout, boolean revealed) {
        List<com.vttcaseiro.model.Handout> all = ui.handoutStore.load();
        for (com.vttcaseiro.model.Handout h : all) {
            if (!h.getId().equals(handout.getId())) continue;
            h.setRevealed(revealed);
            ui.handoutStore.save(all);
            ui.networkService.sendHandout(h);
            if (revealed) ui.announce("O mestre revelou no diário: " + h.getTitle());
            else ui.logEntries.add(LogEntry.system("\"" + h.getTitle() + "\" voltou a ser só do mestre."));
            break;
        }
        refreshJournal();
    }

    // ---------------- links [[Pagina]], quem cita, previa, etiquetas e modelos

    private TextField journalFilter;
    private TextField playerNotesFilter;
    /** Tudo o que esta na lista (antes do filtro): o diario e as anotacoes dos jogadores. */
    private List<com.vttcaseiro.model.Handout> allJournal = List.of();
    private List<com.vttcaseiro.model.Handout> allPlayerNotes = List.of();

    private TextField filterField(Runnable onChange) {
        TextField f = new TextField();
        f.setPromptText("Filtrar: palavra ou #etiqueta");
        f.textProperty().addListener((o, a, b) -> onChange.run());
        return f;
    }

    private void toTrash(String kind, com.vttcaseiro.model.Handout h) {
        if (ui.trash == null) return;
        try {
            ui.trash.putNote(kind, h);
        } catch (IOException | RuntimeException ex) {
            ui.logEntries.add(LogEntry.system("Não deu pra guardar \"" + h.getTitle() + "\" na lixeira: " + ex.getMessage()));
        }
    }

    /** Lixeira da mesa: restaurar ou apagar de vez cenas e anotacoes. */
    void showTrash() {
        if (ui.trash == null) return;
        javafx.collections.ObservableList<com.vttcaseiro.library.TableTrash.Item> items =
                javafx.collections.FXCollections.observableArrayList(ui.trash.list());
        ListView<com.vttcaseiro.library.TableTrash.Item> list = new ListView<>(items);
        list.setPrefSize(460, 300);
        list.setPlaceholder(ui.emptyHint("A lixeira está vazia."));
        java.time.format.DateTimeFormatter when = java.time.format.DateTimeFormatter.ofPattern("dd/MM HH:mm");
        list.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(com.vttcaseiro.library.TableTrash.Item it, boolean empty) {
                super.updateItem(it, empty);
                if (empty || it == null) {
                    setText(null);
                    setGraphic(null);
                    return;
                }
                Label kind = new Label(switch (it.kind()) {
                    case com.vttcaseiro.library.TableTrash.SCENE -> "Cena";
                    case com.vttcaseiro.library.TableTrash.JOURNAL -> "Diário";
                    default -> "Anotação";
                });
                kind.getStyleClass().add("label-muted");
                kind.setMinWidth(70);
                Label name = new Label(it.name());
                name.getStyleClass().add(I18n.SKIP);
                Label at = new Label(java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(it.deletedAt()),
                        java.time.ZoneId.systemDefault()).format(when));
                at.getStyleClass().addAll("label-muted", I18n.SKIP);
                javafx.scene.layout.Region grow = new javafx.scene.layout.Region();
                HBox.setHgrow(grow, javafx.scene.layout.Priority.ALWAYS);
                HBox row = new HBox(8, kind, name, grow, at);
                row.setAlignment(Pos.CENTER_LEFT);
                setText(null);
                setGraphic(row);
            }
        });
        Button restore = new Button("Restaurar", com.vttcaseiro.view.Icons.icon("undo", 14));
        restore.getStyleClass().add("button-primary");
        Button forget = new Button("Apagar de vez");
        Button emptyAll = new Button("Esvaziar a lixeira");
        restore.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        forget.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        emptyAll.disableProperty().bind(javafx.beans.binding.Bindings.isEmpty(items));
        restore.setOnAction(e -> {
            com.vttcaseiro.library.TableTrash.Item it = list.getSelectionModel().getSelectedItem();
            if (it != null && restoreFromTrash(it)) items.setAll(ui.trash.list());
        });
        forget.setOnAction(e -> {
            com.vttcaseiro.library.TableTrash.Item it = list.getSelectionModel().getSelectedItem();
            if (it == null || !ui.sheetFiles.confirmDelete("Apagar \"" + it.name() + "\" de vez? Não dá pra desfazer.")) return;
            ui.trash.remove(it.id());
            items.setAll(ui.trash.list());
        });
        emptyAll.setOnAction(e -> {
            if (!ui.sheetFiles.confirmDelete("Esvaziar a lixeira (" + items.size() + ")? Não dá pra desfazer.")) return;
            ui.trash.empty();
            items.setAll(ui.trash.list());
        });
        Label hint = new Label("Fica aqui por " + com.vttcaseiro.library.TableTrash.KEEP_DAYS + " dias (no máximo "
                + com.vttcaseiro.library.TableTrash.MAX_ITEMS + " coisas). Anotação do diário volta escondida; "
                + "cena volta fora das pastas.");
        hint.getStyleClass().add("label-muted");
        hint.setWrapText(true);
        hint.setMaxWidth(460);
        HBox buttons = new HBox(6, restore, forget, emptyAll);
        javafx.scene.control.Dialog<Void> dialog = new javafx.scene.control.Dialog<>();
        dialog.initOwner(ui.stage);
        dialog.setTitle("Lixeira da mesa");
        dialog.getDialogPane().setContent(new VBox(8, list, buttons, hint));
        dialog.getDialogPane().getButtonTypes().add(javafx.scene.control.ButtonType.CLOSE);
        dialog.showAndWait();
    }

    private boolean restoreFromTrash(com.vttcaseiro.library.TableTrash.Item it) {
        try {
            switch (it.kind()) {
                case com.vttcaseiro.library.TableTrash.SCENE -> {
                    com.vttcaseiro.model.SceneModel scene = ui.trash.loadScene(it);
                    String name = ui.mesaService.createMap(scene, ui.mesaService.freeMapName(it.name()));
                    ui.refreshMapList();
                    ui.logEntries.add(LogEntry.system("Cena restaurada da lixeira: " + name));
                }
                case com.vttcaseiro.library.TableTrash.JOURNAL -> {
                    com.vttcaseiro.model.Handout h = ui.trash.loadNote(it);
                    h.setRevealed(false);
                    List<com.vttcaseiro.model.Handout> all = ui.handoutStore.load();
                    if (all.stream().noneMatch(x -> x.getId().equals(h.getId()))) all.add(h);
                    ui.handoutStore.save(all);
                    refreshJournal();
                    ui.logEntries.add(LogEntry.system("Anotação restaurada no diário (escondida): " + h.getTitle()));
                }
                default -> {
                    if (ui.myNotesStore == null) return false;
                    com.vttcaseiro.model.Handout h = ui.trash.loadNote(it);
                    h.setAuthor(null);
                    List<com.vttcaseiro.model.Handout> mine = ui.myNotesStore.load();
                    if (mine.stream().noneMatch(x -> x.getId().equals(h.getId()))) mine.add(h);
                    ui.myNotesStore.save(mine);
                    refreshPlayerNotes();
                    ui.logEntries.add(LogEntry.system("Anotação restaurada (só sua): " + h.getTitle()));
                }
            }
            ui.trash.remove(it.id());
            return true;
        } catch (IOException | RuntimeException ex) {
            ui.showError("Não deu pra restaurar: " + ex.getMessage());
            return false;
        }
    }

    /** O diario (o que eu vejo) num HTML so, pra abrir fora do programa ou imprimir. */
    private void exportJournal() {
        java.util.LinkedHashMap<String, com.vttcaseiro.model.Handout> pages = new java.util.LinkedHashMap<>();
        for (com.vttcaseiro.model.Handout h : linkPool()) pages.putIfAbsent(h.getId(), h);
        if (pages.isEmpty()) {
            ui.showError("Nada no diário pra exportar ainda.");
            return;
        }
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        chooser.setTitle("Exportar o diário");
        String mesaName = ui.mesaRepository == null ? "" : ui.mesaRepository.getRoot().getFileName().toString();
        chooser.setInitialFileName(("Diario " + mesaName).strip().replaceAll("[\\\\/:*?\"<>|]", "_") + ".html");
        chooser.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("Página (HTML)", "*.html"));
        java.io.File file = chooser.showSaveDialog(ui.stage);
        if (file == null) return;
        String html = com.vttcaseiro.library.JournalExport.toHtml(mesaName.isBlank() ? "Diário" : mesaName,
                new ArrayList<>(pages.values()), this::imageDataUri, I18n::tr, "pt".equals(I18n.lang()) ? "pt-BR" : I18n.lang());
        try {
            com.vttcaseiro.library.AtomicFiles.writeString(file.toPath(), html);
            ui.logEntries.add(LogEntry.system("Diário exportado (" + pages.size() + "): " + file.getName()));
            ui.getHostServices().showDocument(file.toURI().toString());
        } catch (IOException ex) {
            ui.showError("Não deu pra gravar: " + ex.getMessage());
        }
    }

    private String imageDataUri(String assetId) {
        if (assetId == null || ui.imageAssetService == null) return null;
        try {
            byte[] bytes = ui.imageAssetService.readBytes(assetId);
            if (bytes == null || bytes.length == 0 || bytes.length > 8 * 1024 * 1024) return null;
            String lower = assetId.toLowerCase(java.util.Locale.ROOT);
            String mime = lower.endsWith(".png") ? "image/png" : lower.endsWith(".gif") ? "image/gif"
                    : lower.endsWith(".webp") ? "image/webp" : "image/jpeg";
            return "data:" + mime + ";base64," + java.util.Base64.getEncoder().encodeToString(bytes);
        } catch (IOException | RuntimeException ex) {
            return null;
        }
    }

    private static String tagSuffix(com.vttcaseiro.model.Handout h) {
        if (h.getTags().isEmpty()) return "";
        StringBuilder sb = new StringBuilder("   ");
        for (String t : h.getTags()) sb.append('#').append(t).append(' ');
        return sb.toString().stripTrailing();
    }

    /** As paginas que eu posso ver: o diario (todo, pro mestre; o revelado, pro jogador) e as anotacoes. */
    List<com.vttcaseiro.model.Handout> linkPool() {
        List<com.vttcaseiro.model.Handout> pool = new ArrayList<>(ui.networkService.isGm() ? ui.handoutStore.load()
                : new ArrayList<>(ui.receivedHandouts.values()));
        if (ui.myNotesStore != null) pool.addAll(ui.myNotesStore.load());
        pool.addAll(ui.groupNotes.values());
        return pool;
    }

    private static Label linkHint() {
        Label l = new Label("Dica: o título de outra anotação entre [[ ]] vira link pra ela.");
        l.getStyleClass().add("label-muted");
        return l;
    }

    /** Texto com os [[links]] clicaveis (previa ao passar o mouse). Link pra pagina que nao existe: clique cria. */
    javafx.scene.Node renderText(com.vttcaseiro.model.Handout h, double fontSize,
                                 java.util.function.Consumer<com.vttcaseiro.model.Handout> open) {
        return renderRaw(h.getText(), fontSize, fontSize > 0 ? 760 : 330, open);
    }

    /** Qualquer texto (ex.: o de um pin do mapa) com os [[links]] pro diario clicaveis. */
    javafx.scene.Node renderRaw(String text, double fontSize, double width,
                                java.util.function.Consumer<com.vttcaseiro.model.Handout> open) {
        List<com.vttcaseiro.model.JournalLinks.Part> parts = com.vttcaseiro.model.JournalLinks.split(text);
        javafx.scene.text.TextFlow flow = new javafx.scene.text.TextFlow();
        flow.getStyleClass().add(I18n.SKIP);
        flow.setMinWidth(0);
        flow.setPrefWidth(width);
        List<com.vttcaseiro.model.Handout> pool = parts.stream().anyMatch(com.vttcaseiro.model.JournalLinks.Part::isLink)
                ? linkPool() : List.of();
        String style = fontSize > 0 ? "-fx-font-size: " + fontSize + "px;" : "";
        for (com.vttcaseiro.model.JournalLinks.Part p : parts) {
            if (!p.isLink()) {
                javafx.scene.text.Text t = new javafx.scene.text.Text(p.text());
                t.getStyleClass().add("chat-flow-text");
                t.setStyle(style);
                flow.getChildren().add(t);
                continue;
            }
            com.vttcaseiro.model.Handout target = com.vttcaseiro.model.JournalLinks.find(p.target(), pool);
            javafx.scene.control.Hyperlink link = new javafx.scene.control.Hyperlink(p.text());
            link.getStyleClass().add("journal-link");
            link.setStyle(style);
            if (target != null) {
                link.setTooltip(previewTooltip(target));
                link.setOnAction(e -> open.accept(target));
            } else {
                link.setStyle(style + "-fx-text-fill: -c-muted;");
                link.setTooltip(new Tooltip("Ainda não tem anotação chamada \"" + p.target() + "\" (ou não foi revelada). "
                        + "Clique pra criar."));
                link.setOnAction(e -> createLinked(p.target()));
            }
            flow.getChildren().add(link);
        }
        return flow;
    }

    /** Previa: titulo, imagem pequena e o comeco do texto. */
    private Tooltip previewTooltip(com.vttcaseiro.model.Handout h) {
        Label title = new Label(h.getTitle());
        title.setStyle("-fx-font-weight: bold;");
        VBox box = new VBox(4, title);
        javafx.scene.image.Image img = handoutImage(h);
        if (img != null) {
            javafx.scene.image.ImageView view = new javafx.scene.image.ImageView(img);
            view.setPreserveRatio(true);
            view.setFitWidth(Math.min(180, img.getWidth()));
            view.setFitHeight(Math.min(140, img.getHeight()));
            box.getChildren().add(view);
        }
        String text = com.vttcaseiro.model.JournalLinks.preview(h, 240);
        if (!text.isEmpty()) {
            Label body = new Label(text);
            body.setWrapText(true);
            body.setMaxWidth(260);
            box.getChildren().add(body);
        }
        if (!h.getTags().isEmpty()) {
            Label tags = new Label(tagSuffix(h).strip());
            tags.getStyleClass().add("label-muted");
            box.getChildren().add(tags);
        }
        box.getStyleClass().add(I18n.SKIP);
        Tooltip tip = new Tooltip();
        tip.setGraphic(box);
        tip.setShowDelay(javafx.util.Duration.millis(250));
        tip.setShowDuration(javafx.util.Duration.seconds(20));
        return tip;
    }

    /** Etiquetas (clique filtra) e "Citada em" (clique abre). */
    private void addTagsAndCitations(javafx.scene.layout.Pane into, com.vttcaseiro.model.Handout h,
                                     java.util.function.Consumer<com.vttcaseiro.model.Handout> open) {
        if (!h.getTags().isEmpty()) {
            javafx.scene.layout.FlowPane row = new javafx.scene.layout.FlowPane(4, 4);
            for (String t : h.getTags()) {
                Label chip = new Label("#" + t);
                chip.getStyleClass().addAll("journal-tag", I18n.SKIP);
                chip.setTooltip(new Tooltip("Mostrar só as anotações com esta etiqueta"));
                chip.setOnMouseClicked(e -> filterByTag(t));
                row.getChildren().add(chip);
            }
            into.getChildren().add(row);
        }
        List<com.vttcaseiro.model.Handout> cited = com.vttcaseiro.model.JournalLinks.citedBy(h, linkPool());
        if (!cited.isEmpty()) {
            javafx.scene.layout.FlowPane row = new javafx.scene.layout.FlowPane(4, 2);
            Label label = new Label("Citada em:");
            label.getStyleClass().add("label-muted");
            row.getChildren().add(label);
            for (com.vttcaseiro.model.Handout c : cited) {
                javafx.scene.control.Hyperlink link = new javafx.scene.control.Hyperlink(c.getTitle());
                link.getStyleClass().addAll("journal-link", I18n.SKIP);
                link.setTooltip(previewTooltip(c));
                link.setOnAction(e -> open.accept(c));
                row.getChildren().add(link);
            }
            into.getChildren().add(row);
        }
    }

    private void filterByTag(String tag) {
        String f = "#" + tag.replace(' ', '-');
        if (tag.contains(" ")) f = "#" + tag.split(" ")[0];
        if (journalFilter != null) journalFilter.setText(f);
        if (playerNotesFilter != null) playerNotesFilter.setText(f);
    }

    /** Abre a pagina do link onde ela mora: no diario, nas anotacoes ou numa janela. */
    void openLinked(com.vttcaseiro.model.Handout target) {
        if (selectIn(ui.journalList, journalFilter, allJournal, target, this::refreshJournal)) return;
        if (selectIn(ui.playerNotesList, playerNotesFilter, allPlayerNotes, target, this::refreshPlayerNotes)) return;
        openHandoutWindow(target);
    }

    private static boolean selectIn(ListView<com.vttcaseiro.model.Handout> list, TextField filter,
                                    List<com.vttcaseiro.model.Handout> all, com.vttcaseiro.model.Handout target, Runnable refresh) {
        if (list == null || all.stream().noneMatch(x -> x.getId().equals(target.getId()))) return false;
        if (list.getItems().stream().noneMatch(x -> x.getId().equals(target.getId())) && filter != null) {
            filter.clear();
            refresh.run();
        }
        for (com.vttcaseiro.model.Handout x : list.getItems()) {
            if (x.getId().equals(target.getId())) {
                list.getSelectionModel().select(x);
                list.scrollTo(x);
                return true;
            }
        }
        return false;
    }

    /** Link pra pagina que ainda nao existe: o mestre cria no diario; o jogador, nas anotacoes dele. */
    private void createLinked(String title) {
        if (ui.networkService.isGm()) editHandout(null, null, title, false);
        else editPlayerNote(null, title);
    }

    private void showPlayerNote(com.vttcaseiro.model.Handout h) {
        if (ui.playerNoteViewer == null) return;
        ui.playerNoteViewer.getChildren().clear();
        if (h == null) return;
        ui.playerNoteViewer.getChildren().add(renderText(h, 0, this::openLinked));
        addTagsAndCitations(ui.playerNoteViewer, h, this::openLinked);
    }

    private com.vttcaseiro.library.NoteTemplateStore templates() {
        return new com.vttcaseiro.library.NoteTemplateStore(Main.stickerHome().resolve("modelos").resolve("anotacoes.json"));
    }

    /** Etiquetas (com as ja usadas pra clicar) e, em anotacao nova, os modelos. */
    private VBox tagsAndTemplates(boolean isNew, javafx.scene.control.TextArea text, TextField tags) {
        tags.setPromptText("pdm, lugar, pista");
        tags.getStyleClass().add(I18n.SKIP);
        javafx.scene.layout.FlowPane used = new javafx.scene.layout.FlowPane(4, 4);
        for (String t : com.vttcaseiro.model.JournalLinks.allTags(linkPool())) {
            Label chip = new Label("#" + t);
            chip.getStyleClass().addAll("journal-tag", I18n.SKIP);
            chip.setOnMouseClicked(e -> {
                List<String> now = com.vttcaseiro.model.Handout.parseTags(tags.getText());
                if (now.stream().noneMatch(x -> x.equalsIgnoreCase(t))) {
                    now.add(t);
                    tags.setText(String.join(", ", now));
                }
            });
            used.getChildren().add(chip);
        }
        VBox box = new VBox(6, new Label("Etiquetas (separadas por vírgula)"), tags);
        if (!used.getChildren().isEmpty()) box.getChildren().add(used);
        ComboBox<com.vttcaseiro.library.NoteTemplateStore.Template> model = new ComboBox<>();
        Runnable fill = () -> {
            model.getItems().setAll(templates().all());
        };
        fill.run();
        model.setPromptText("Começar de um modelo...");
        model.setConverter(new javafx.util.StringConverter<>() {
            @Override
            public String toString(com.vttcaseiro.library.NoteTemplateStore.Template t) {
                return t == null ? "" : t.builtIn() ? I18n.tr(t.name()) : t.name() + " (meu)";
            }

            @Override
            public com.vttcaseiro.library.NoteTemplateStore.Template fromString(String s) {
                return null;
            }
        });
        model.getStyleClass().add(I18n.SKIP);
        Button delete = new Button("Apagar modelo");
        delete.setDisable(true);
        model.valueProperty().addListener((o, a, t) -> {
            delete.setDisable(t == null || t.builtIn());
            if (t == null) return;
            if (!text.getText().isBlank() && !text.getText().equals(a == null ? "" : templateText(a))) {
                Alert ask = new Alert(Alert.AlertType.CONFIRMATION, "Trocar o texto que já está escrito pelo do modelo?");
                ask.setHeaderText(null);
                ask.initOwner(ui.stage);
                if (ask.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isEmpty()) return;
            }
            text.setText(templateText(t));
            List<String> now = com.vttcaseiro.model.Handout.parseTags(tags.getText());
            for (String tag : t.tags()) if (now.stream().noneMatch(x -> x.equalsIgnoreCase(tag))) now.add(tag);
            tags.setText(String.join(", ", now));
        });
        delete.setOnAction(e -> {
            var t = model.getValue();
            if (t == null || t.builtIn()) return;
            try {
                templates().delete(t.name());
                model.setValue(null);
                fill.run();
            } catch (IOException ex) {
                ui.showError("Não deu pra apagar o modelo: " + ex.getMessage());
            }
        });
        Button saveAs = new Button("Salvar como modelo...");
        saveAs.setTooltip(new Tooltip("Guarda este texto e estas etiquetas como modelo (vale em todas as mesas deste computador)."));
        saveAs.setOnAction(e -> {
            javafx.scene.control.TextInputDialog d = new javafx.scene.control.TextInputDialog();
            d.setTitle("Salvar como modelo");
            d.setHeaderText("Nome do modelo");
            d.initOwner(ui.stage);
            d.showAndWait().map(String::strip).filter(n -> !n.isEmpty()).ifPresent(n -> {
                try {
                    templates().save(n, text.getText(), com.vttcaseiro.model.Handout.parseTags(tags.getText()));
                    fill.run();
                } catch (IOException ex) {
                    ui.showError(ex.getMessage());
                }
            });
        });
        HBox row = new HBox(6, saveAs);
        if (isNew) row.getChildren().add(0, model);
        row.getChildren().add(delete);
        delete.setVisible(isNew);
        delete.setManaged(isNew);
        row.setAlignment(Pos.CENTER_LEFT);
        box.getChildren().add(row);
        return box;
    }

    /** O texto do modelo (os prontos passam pela traducao do programa). */
    private static String templateText(com.vttcaseiro.library.NoteTemplateStore.Template t) {
        if (!t.builtIn()) return t.text();
        StringBuilder sb = new StringBuilder();
        for (String line : t.text().split("\n", -1)) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(line.isEmpty() ? "" : I18n.tr(line));
        }
        return sb.toString();
    }

    /** Dialogo da salvaguarda em grupo (CD, atributo, alvos, dano opcional). */
    void onGroupSave() {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
        dialog.setTitle("Salvaguarda em grupo");
        dialog.setHeaderText("Todos rolam; o resultado vai pro chat");
        dialog.initOwner(ui.stage);
        ComboBox<com.vttcaseiro.character.Ability> ability = new ComboBox<>(
                FXCollections.observableArrayList(com.vttcaseiro.character.Ability.values()));
        ability.setValue(com.vttcaseiro.character.Ability.DEXTERITY);
        ability.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(com.vttcaseiro.character.Ability a) { return a == null ? "" : a.abbreviationPt(); }
            @Override public com.vttcaseiro.character.Ability fromString(String s) { return null; }
        });
        TextField dc = new TextField("15");
        dc.setPrefColumnCount(4);
        ComboBox<String> who = new ComboBox<>(FXCollections.observableArrayList(
                "Alvos marcados", "Todos os tokens", "Só personagens (fichas)", "Só monstros e outros"));
        who.setValue(ui.mapView.getTargets().isEmpty() ? "Todos os tokens" : "Alvos marcados");
        ComboBox<String> dmgType = new ComboBox<>(FXCollections.observableArrayList("(sem tipo)", "acido",
                "contundente", "frio", "fogo", "energia", "eletrico", "necrotico", "perfurante", "veneno",
                "psiquico", "radiante", "cortante", "trovejante"));
        dmgType.setValue("(sem tipo)");
        TextField damage = new TextField();
        damage.setPromptText("ex.: 8d6 (vazio = sem dano)");
        CheckBox half = new CheckBox("Quem passa leva metade");
        half.setSelected(true);
        javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        grid.addRow(0, new Label("Atributo"), ability);
        grid.addRow(1, new Label("CD"), dc);
        grid.addRow(2, new Label("Quem rola"), who);
        grid.addRow(3, new Label("Dano"), damage);
        grid.addRow(4, new Label("Tipo"), dmgType);
        grid.add(half, 1, 5);
        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK,
                javafx.scene.control.ButtonType.CANCEL);
        dialog.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).ifPresent(b -> {
            int cd;
            try {
                cd = Integer.parseInt(dc.getText().trim());
            } catch (NumberFormatException ex) {
                ui.showError("CD inválida: " + dc.getText());
                return;
            }
            List<TokenModel> targets = new java.util.ArrayList<>();
            if (who.getValue().startsWith("Alvos")) targets.addAll(ui.mapView.getTargets());
            else for (TokenModel t : ui.sceneService.getScene().getTokens()) {
                boolean pc = t.getCharacterSheetId() != null;
                if (who.getValue().startsWith("Todos") || (pc == who.getValue().startsWith("Só personagens"))) {
                    targets.add(t);
                }
            }
            ui.table.groupSave(ability.getValue(), cd, targets, damage.getText(), half.isSelected(),
                    com.vttcaseiro.character.DamageTypes.find(dmgType.getValue()));
        });
    }

    // ---------------- Macros ----------------

    void refreshMacroRow() {
        if (ui.macroRow == null) return;
        ui.macroRow.getChildren().clear();
        List<com.vttcaseiro.library.MacroStore.Macro> macros = ui.macroStore.load();
        for (com.vttcaseiro.library.MacroStore.Macro m : macros) {
            Button b = new Button(m.getName());
            b.getStyleClass().addAll("chip", "chip-macro");
            b.setMinWidth(Region.USE_PREF_SIZE);
            b.setTooltip(new Tooltip(String.join("\n", m.lines()) + "\n\n(botão direito: editar/remover)"));
            b.setOnAction(e -> runMacro(m));
            javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu();
            javafx.scene.control.MenuItem edit = new javafx.scene.control.MenuItem("Editar...");
            edit.setOnAction(e -> editMacro(m));
            javafx.scene.control.MenuItem remove = new javafx.scene.control.MenuItem("Remover");
            remove.setOnAction(e -> {
                List<com.vttcaseiro.library.MacroStore.Macro> all = ui.macroStore.load();
                all.removeIf(x -> x.getName().equals(m.getName()));
                ui.macroStore.save(all);
                refreshMacroRow();
            });
            menu.getItems().addAll(edit, remove);
            b.setContextMenu(menu);
            ui.macroRow.getChildren().add(b);
        }
        Button add = new Button("+ Macro");
        add.getStyleClass().add("chip");
        add.setMinWidth(Region.USE_PREF_SIZE);
        add.setTooltip(new Tooltip("Cria um botão que roda uma ou mais linhas do chat (ex.: /r 1d20+7)"));
        add.setOnAction(e -> editMacro(null));
        ui.macroRow.getChildren().add(add);
    }

    /** Roda cada linha da macro como se fosse digitada no chat. */
    private void runMacro(com.vttcaseiro.library.MacroStore.Macro macro) {
        for (String line : macro.lines()) ui.onChatInput(line);
    }

    private void editMacro(com.vttcaseiro.library.MacroStore.Macro existing) {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
        dialog.setTitle(existing == null ? "Nova macro" : "Editar macro");
        dialog.setHeaderText("Uma linha por comando do chat");
        dialog.initOwner(ui.stage);
        TextField name = new TextField(existing == null ? "" : existing.getName());
        name.setPromptText("Ataque furtivo");
        javafx.scene.control.TextArea commands = new javafx.scene.control.TextArea(
                existing == null ? "" : existing.getCommands());
        commands.setPromptText("/r 1d20+7\n/r 1d6+4+3d6\nAtaque furtivo!");
        commands.setPrefRowCount(5);
        Label hint = new Label("Vale tudo que o chat aceita: /r (rolar), /gr (escondida), /w Nome (sussurro), texto.");
        hint.getStyleClass().add("label-muted");
        hint.setWrapText(true);
        VBox content = new VBox(8, new Label("Nome do botão"), name, new Label("Comandos"), commands, hint);
        content.setPrefWidth(380);
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK,
                javafx.scene.control.ButtonType.CANCEL);
        dialog.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).ifPresent(b -> {
            if (name.getText().isBlank() || commands.getText().isBlank()) return;
            List<com.vttcaseiro.library.MacroStore.Macro> all = ui.macroStore.load();
            if (existing != null) all.removeIf(x -> x.getName().equals(existing.getName()));
            all.removeIf(x -> x.getName().equalsIgnoreCase(name.getText().trim()));
            all.add(new com.vttcaseiro.library.MacroStore.Macro(name.getText(), commands.getText()));
            ui.macroStore.save(all);
            refreshMacroRow();
        });
    }

}
