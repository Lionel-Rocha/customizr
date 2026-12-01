package com.vttcaseiro.view;

import com.vttcaseiro.character.CharacterSheet;
import com.vttcaseiro.library.SheetHistory;
import com.vttcaseiro.service.CharacterService;
import javafx.collections.FXCollections;
import javafx.scene.Node;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.io.IOException;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/** Janelas do historico das fichas: escolher uma versao (vendo o que muda) e recuperar uma ficha apagada. */
public final class SheetHistoryDialog {
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm");

    private SheetHistoryDialog() {
    }

    public static String when(SheetHistory.Version version) {
        return WHEN.format(version.when());
    }

    /** A versao escolhida pra voltar, ou vazio se a pessoa desistiu. */
    public static Optional<SheetHistory.Version> choose(Window owner, CharacterSheet current, CharacterService service) {
        List<SheetHistory.Version> versions = service.versions(current);
        ButtonType restore = new ButtonType("Voltar pra esta versão", ButtonBar.ButtonData.OK_DONE);
        Dialog<ButtonType> dialog = dialog(owner, "Versões anteriores de " + current.getName(),
                versions.isEmpty() ? "Ainda não há versões guardadas. Elas aparecem conforme a ficha for mudando."
                        : "A ficha de agora também fica guardada. O nome, o dono e se ela está escondida não mudam.");
        if (versions.isEmpty()) {
            dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
            dialog.showAndWait();
            return Optional.empty();
        }
        dialog.getDialogPane().getButtonTypes().addAll(restore, ButtonType.CANCEL);
        Node ok = dialog.getDialogPane().lookupButton(restore);
        TextArea details = new TextArea();
        details.setEditable(false);
        details.setWrapText(true);
        details.setId("sheetHistoryDetails");
        ListView<SheetHistory.Version> list = list(versions, SheetHistoryDialog::when);
        list.getSelectionModel().selectedItemProperty().addListener((o, a, version) -> {
            ok.setDisable(true);
            if (version == null) {
                details.clear();
                return;
            }
            try {
                List<String> changes = SheetHistory.changes(current, service.loadVersion(version));
                details.setText(changes.isEmpty()
                        ? "Nada muda nos dados principais. Pode haver diferença em textos, anotações ou recursos."
                        : String.join("\n", changes));
                ok.setDisable(false);
            } catch (IOException | RuntimeException ex) {
                details.setText("Esta versão não abre: " + ex.getMessage());
            }
        });
        list.getSelectionModel().selectFirst();
        VBox right = new VBox(6, new Label("O que muda se voltar:"), details);
        VBox.setVgrow(details, Priority.ALWAYS);
        HBox.setHgrow(right, Priority.ALWAYS);
        HBox content = new HBox(12, list, right);
        content.setPrefSize(680, 340);
        dialog.getDialogPane().setContent(content);
        return dialog.showAndWait().filter(b -> b == restore).map(b -> list.getSelectionModel().getSelectedItem());
    }

    public static Optional<SheetHistory.Deleted> chooseDeleted(Window owner, List<SheetHistory.Deleted> deleted) {
        ButtonType recover = new ButtonType("Recuperar", ButtonBar.ButtonData.OK_DONE);
        Dialog<ButtonType> dialog = dialog(owner, "Recuperar ficha apagada",
                deleted.isEmpty() ? "Nenhuma ficha apagada pra recuperar nesta mesa." : "A ficha volta como estava quando foi apagada.");
        if (deleted.isEmpty()) {
            dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
            dialog.showAndWait();
            return Optional.empty();
        }
        dialog.getDialogPane().getButtonTypes().addAll(recover, ButtonType.CANCEL);
        ListView<SheetHistory.Deleted> list = list(deleted, d -> d.name() + "  ·  guardada em " + when(d.version()));
        list.setPrefWidth(440);
        list.getSelectionModel().selectFirst();
        dialog.getDialogPane().setContent(list);
        return dialog.showAndWait().filter(b -> b == recover).map(b -> list.getSelectionModel().getSelectedItem());
    }

    private static Dialog<ButtonType> dialog(Window owner, String title, String header) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle(title);
        dialog.setHeaderText(header);
        dialog.setResizable(true);
        return dialog;
    }

    private static <T> ListView<T> list(List<T> items, Function<T, String> text) {
        ListView<T> list = new ListView<>(FXCollections.observableArrayList(items));
        list.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(T item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : text.apply(item));
            }
        });
        list.setPrefSize(210, 300);
        return list;
    }
}
