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
                setText(gm ? (h.isRevealed() ? "\u25CF  " : "\u25CB  ") + h.getTitle() + to : h.getTitle());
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
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION, "Apagar \"" + h.getTitle() + "\" do diário?");
            confirm.setHeaderText(null);
            confirm.initOwner(ui.stage);
            confirm.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).ifPresent(b -> {
                List<com.vttcaseiro.model.Handout> all = ui.handoutStore.load();
                all.removeIf(x -> x.getId().equals(h.getId()));
                ui.handoutStore.save(all);
                if (h.isRevealed()) ui.networkService.sendHandoutRemove(h.getId());
                refreshJournal();
            });
        });
        HBox gmButtons = new HBox(4, ui.iconize(add), ui.iconize(sendImage), ui.iconize(edit), ui.iconize(reveal), ui.iconize(show), ui.iconize(remove));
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
        box.getChildren().addAll(ui.sectionHeader("Diário da mesa", gmButtons), ui.journalList, ui.journalViewer, hint,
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
                setText(shared ? (h.getAuthor() == null ? "?" : h.getAuthor()) + ": " + h.getTitle() : "(só eu) " + h.getTitle());
                setTooltip(new Tooltip(shared ? "Compartilhada com o grupo" : "Só você vê (fica neste computador)"));
            }
        });
        ui.playerNoteViewer = new Label();
        ui.playerNoteViewer.setWrapText(true);
        ui.playerNotesList.getSelectionModel().selectedItemProperty().addListener((o, a, h) ->
                ui.playerNoteViewer.setText(h == null ? "" : h.getText()));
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
        VBox box = new VBox(8, ui.sectionHeader("Anotações dos jogadores", ui.iconize(add), ui.iconize(edit), ui.iconize(remove)),
                ui.playerNotesList, ui.playerNoteViewer, hint);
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
        ui.playerNoteItems.setAll(all);
        ui.playerNotesList.refresh();
        for (com.vttcaseiro.model.Handout h : ui.playerNoteItems) {
            if (h.getId().equals(selected)) {
                ui.playerNotesList.getSelectionModel().select(h);
                ui.playerNoteViewer.setText(h.getText());
                return;
            }
        }
        ui.playerNoteViewer.setText("");
    }

    void editPlayerNote(com.vttcaseiro.model.Handout existing) {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
        dialog.setTitle(existing == null ? "Nova anotação" : "Editar anotação");
        dialog.setHeaderText(null);
        dialog.initOwner(ui.stage);
        TextField title = new TextField(existing == null ? "" : existing.getTitle());
        title.setPromptText("Pistas sobre o culto");
        javafx.scene.control.TextArea text = new javafx.scene.control.TextArea(existing == null ? "" : existing.getText());
        text.setWrapText(true);
        text.setPrefRowCount(10);
        boolean wasShared = existing != null && ui.groupNotes.containsKey(existing.getId());
        CheckBox share = new CheckBox("Compartilhar com o grupo");
        share.setSelected(wasShared);
        share.setDisable(!ui.networkService.isConnected() && !wasShared);
        if (!ui.networkService.isConnected()) share.setTooltip(new Tooltip("Conecte numa mesa pra compartilhar."));
        VBox content = new VBox(8, new Label("Título"), title, new Label("Texto"), text, share);
        content.setPrefWidth(440);
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        dialog.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).ifPresent(b -> {
            if (title.getText().isBlank() && text.getText().isBlank()) return;
            savePlayerNote(existing, title.getText(), text.getText(), share.isSelected());
        });
    }

    /** Guarda (so minha) ou manda pro grupo; mudar de um pro outro tira do lugar antigo. */
    void savePlayerNote(com.vttcaseiro.model.Handout existing, String title, String text, boolean shared) {
        com.vttcaseiro.model.Handout h = existing == null ? new com.vttcaseiro.model.Handout() : existing;
        h.setTitle(title);
        h.setText(text);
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
        if (ui.networkService.isGm()) ui.journalItems.setAll(ui.handoutStore.load());
        else ui.journalItems.setAll(ui.receivedHandouts.values());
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
        Label text = new Label(h.getText());
        text.setWrapText(true);
        ui.journalViewer.getChildren().add(text);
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
        Label text = new Label(h.getText());
        text.setWrapText(true);
        text.setStyle("-fx-font-size: 14px;");
        content.getChildren().add(text);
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
        VBox content = new VBox(8, new Label("Título"), title, new Label("Texto"), text,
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
