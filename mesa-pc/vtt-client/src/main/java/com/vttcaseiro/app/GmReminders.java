package com.vttcaseiro.app;

import com.vttcaseiro.model.GmReminder;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Spinner;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.List;

/**
 * Lembretes do mestre (rodada do combate ou daqui a X minutos): janela pra criar e a checagem que avisa. Ficam em
 * {@code lembretes.json} na mesa; so o mestre ve e so o programa dele avisa.
 */
final class GmReminders {
    private final Main ui;
    private com.vttcaseiro.library.JsonListStore<GmReminder> store;
    private javafx.animation.Timeline clock;
    private ObservableList<GmReminder> openList;

    GmReminders(Main ui) {
        this.ui = ui;
    }

    /** Abriu outra mesa: le os lembretes dela e liga o relogio (confere a cada 15 s). */
    void useMesa(java.nio.file.Path mesaRoot) {
        store = new com.vttcaseiro.library.JsonListStore<>(mesaRoot, "lembretes.json",
                new com.google.gson.reflect.TypeToken<List<GmReminder>>() { }.getType());
        if (clock == null) {
            clock = new javafx.animation.Timeline(new javafx.animation.KeyFrame(javafx.util.Duration.seconds(15), e -> check()));
            clock.setCycleCount(javafx.animation.Animation.INDEFINITE);
            clock.play();
        }
    }

    /** Chamado a cada mudanca da iniciativa e pelo relogio. */
    void check() {
        if (store == null || !ui.networkService.isGm()) return;
        List<GmReminder> all = store.load();
        if (all.isEmpty()) return;
        var enc = ui.sceneService.getScene().getEncounter();
        List<GmReminder> due = GmReminder.due(all, enc.isActive(), enc.getRound(), System.currentTimeMillis());
        if (due.isEmpty()) return;
        for (GmReminder r : due) r.setDone(true);
        store.save(all);
        for (GmReminder r : due) fire(r);
        if (openList != null) openList.setAll(sorted(all));
    }

    private void fire(GmReminder r) {
        String when = r.isByRound() ? "rodada " + r.getRound() : "hora marcada";
        ui.logEntries.add(LogEntry.system("⏰ Lembrete (" + when + ", só você vê): " + r.getText()));
        ui.alertIfAway("Lembrete", r.getText());
        Alert a = new Alert(Alert.AlertType.INFORMATION, r.getText());
        a.setTitle("Lembrete do mestre");
        a.setHeaderText("⏰ " + (r.isByRound() ? "Rodada " + r.getRound() : "Chegou a hora"));
        if (ui.stage != null && ui.stage.isShowing()) a.initOwner(ui.stage);
        a.getDialogPane().lookupAll(".content").forEach(n -> n.getStyleClass().add(I18n.SKIP));
        a.show(); // nao trava a mesa
    }

    private static List<GmReminder> sorted(List<GmReminder> all) {
        return all.stream().sorted(java.util.Comparator.comparing(GmReminder::isDone)
                .thenComparing(r -> r.isByRound() ? 0 : 1)
                .thenComparingLong(r -> r.isByRound() ? r.getRound() : r.getDueAt())).toList();
    }

    void show() {
        if (store == null) return;
        if (!ui.masterOnly("cria lembretes")) return;
        openList = FXCollections.observableArrayList(sorted(store.load()));
        ListView<GmReminder> list = new ListView<>(openList);
        list.setPrefSize(440, 220);
        list.setPlaceholder(Main.emptyHint("Nenhum lembrete. Ex.: \"reforços chegam\" na rodada 3."));
        java.time.format.DateTimeFormatter hhmm = java.time.format.DateTimeFormatter.ofPattern("HH:mm");
        list.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(GmReminder r, boolean empty) {
                super.updateItem(r, empty);
                if (empty || r == null) {
                    setText(null);
                    setGraphic(null);
                    return;
                }
                Label when = new Label(r.isByRound() ? "Rodada " + r.getRound()
                        : java.time.LocalTime.ofInstant(java.time.Instant.ofEpochMilli(r.getDueAt()),
                        java.time.ZoneId.systemDefault()).format(hhmm));
                when.setMinWidth(80);
                when.getStyleClass().add("label-muted");
                Label text = new Label(r.getText());
                text.getStyleClass().add(I18n.SKIP);
                text.setWrapText(true);
                HBox row = new HBox(8, when, text);
                row.setAlignment(Pos.CENTER_LEFT);
                if (r.isDone()) row.setOpacity(0.5);
                setText(null);
                setGraphic(row);
            }
        });

        TextField text = new TextField();
        text.setPromptText("O que lembrar (ex.: os reforços chegam pela porta norte)");
        text.getStyleClass().add(I18n.SKIP);
        HBox.setHgrow(text, Priority.ALWAYS);
        ComboBox<String> kind = new ComboBox<>(FXCollections.observableArrayList("Na rodada", "Daqui a (minutos)"));
        kind.getSelectionModel().select(0);
        Spinner<Integer> amount = new Spinner<>(1, 600, 3);
        amount.setEditable(true);
        amount.setPrefWidth(80);
        kind.valueProperty().addListener((o, a, b) -> amount.getValueFactory().setValue(kind.getSelectionModel().getSelectedIndex() == 0 ? 3 : 30));
        Button add = new Button("Adicionar", com.vttcaseiro.view.Icons.icon("add", 14));
        add.getStyleClass().add("button-primary");
        add.disableProperty().bind(text.textProperty().isEmpty());
        Runnable addIt = () -> {
            if (text.getText().isBlank()) return;
            int n = amount.getValue() == null ? 1 : amount.getValue();
            GmReminder r = kind.getSelectionModel().getSelectedIndex() == 0 ? GmReminder.atRound(text.getText(), n)
                    : GmReminder.inMinutes(text.getText(), n, System.currentTimeMillis());
            List<GmReminder> all = store.load();
            all.add(r);
            store.save(all);
            openList.setAll(sorted(all));
            text.clear();
            check(); // rodada que ja passou: avisa na hora
        };
        add.setOnAction(e -> addIt.run());
        text.setOnAction(e -> addIt.run());
        Button remove = new Button("Tirar", com.vttcaseiro.view.Icons.icon("trash", 14));
        remove.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        remove.setOnAction(e -> {
            GmReminder sel = list.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            List<GmReminder> all = store.load();
            all.removeIf(x -> x.getId().equals(sel.getId()));
            store.save(all);
            openList.setAll(sorted(all));
        });
        Button again = new Button("Avisar de novo");
        again.setTooltip(new Tooltip("Volta o escolhido pra lista de espera (ex.: rodada de novo no próximo combate)."));
        again.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        again.setOnAction(e -> {
            GmReminder sel = list.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            List<GmReminder> all = store.load();
            for (GmReminder x : all) if (x.getId().equals(sel.getId())) x.setDone(false);
            store.save(all);
            openList.setAll(sorted(all));
        });
        Button clearDone = new Button("Limpar os já avisados");
        clearDone.setOnAction(e -> {
            List<GmReminder> all = store.load();
            all.removeIf(GmReminder::isDone);
            store.save(all);
            openList.setAll(sorted(all));
        });
        Label hint = new Label("Só você vê. De rodada: avisa quando o combate chega nela (vale pro próximo combate, se não "
                + "tiver um agora). De tempo: avisa na hora, com o programa aberto. O aviso aparece numa janela e no chat (só pra você).");
        hint.getStyleClass().add("label-muted");
        hint.setWrapText(true);
        hint.setMaxWidth(440);
        VBox content = new VBox(8, list, new HBox(6, remove, again, clearDone), text,
                new HBox(6, kind, amount, add), hint);
        javafx.scene.control.Dialog<Void> dialog = new javafx.scene.control.Dialog<>();
        dialog.initOwner(ui.stage);
        dialog.setTitle("Lembretes do mestre");
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().add(javafx.scene.control.ButtonType.CLOSE);
        javafx.application.Platform.runLater(text::requestFocus);
        dialog.showAndWait();
        openList = null;
    }
}
