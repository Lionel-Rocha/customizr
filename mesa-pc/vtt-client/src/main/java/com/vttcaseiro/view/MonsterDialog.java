package com.vttcaseiro.view;

import javafx.scene.Node;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** Escolher um monstro da mesa pelo nome (com busca) e mais algumas opcoes. Devolve o nome. */
public final class MonsterDialog extends Dialog<String> {

    private final ListView<String> list = new ListView<>();

    public MonsterDialog(Window owner, String title, String okText, List<String> names, Consumer<String> onPick, Node options) {
        if (owner != null) initOwner(owner);
        setTitle(title);
        setHeaderText(null);
        ButtonType ok = new ButtonType(okText, ButtonBar.ButtonData.OK_DONE);
        getDialogPane().getButtonTypes().addAll(ok, ButtonType.CANCEL);
        getDialogPane().lookupButton(ok).disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        TextField search = new TextField();
        search.setId("monsterSearch");
        search.setPromptText("Procurar monstro desta mesa...");
        search.textProperty().addListener((o, a, b) -> {
            String t = b.strip().toLowerCase(Locale.ROOT);
            list.getItems().setAll(names.stream().filter(n -> n.toLowerCase(Locale.ROOT).contains(t)).toList());
            if (list.getItems().size() == 1) list.getSelectionModel().select(0);
        });
        list.setId("monsterList");
        list.getItems().setAll(names);
        list.setPrefHeight(220);
        list.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> { if (b != null) onPick.accept(b); });
        VBox box = new VBox(8, search, list, options);
        box.setPrefWidth(440);
        getDialogPane().setContent(box);
        setResultConverter(b -> b == ok ? list.getSelectionModel().getSelectedItem() : null);
        setOnShown(e -> search.requestFocus());
    }
}
