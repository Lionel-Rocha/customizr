package com.vttcaseiro.app;

import com.vttcaseiro.library.SceneFolders;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Pastas de uma lista (fichas ou monstros), como as das cenas: so organizam. Em cima da lista, "Pasta: (todas)"
 * escolhe o que aparece; o botao direito de cada um tem "Mover para pasta". Guardado num arquivo da mesa.
 */
final class ListFolders {
    static final String ALL = "(todas)";
    static final String NONE = "(sem pasta)";

    private final Main ui;
    private final String file;
    private final Runnable refresh;
    private final ComboBox<String> picker = new ComboBox<>();
    private SceneFolders folders;
    private Path root;

    ListFolders(Main ui, String file, Runnable refresh) {
        this.ui = ui;
        this.file = file;
        this.refresh = refresh;
        picker.getItems().setAll(ALL, NONE);
        picker.setValue(ALL);
        picker.setMaxWidth(Double.MAX_VALUE);
        picker.setOnAction(e -> {
            if (picker.getValue() != null) refresh.run();
        });
    }

    /** Pastas da mesa aberta (troca de mesa: le de novo). */
    private SceneFolders folders() {
        Path now = ui.mesaRepository == null ? null : ui.mesaRepository.getRoot();
        if (folders == null || !java.util.Objects.equals(now, root)) {
            root = now;
            folders = now == null ? new SceneFolders() : SceneFolders.load(now, file);
            fillPicker(ALL);
        }
        return folders;
    }

    private void fillPicker(String select) {
        List<String> items = new ArrayList<>(List.of(ALL, NONE));
        items.addAll(folders.subfolders(""));
        picker.getItems().setAll(items);
        picker.setValue(items.contains(select) ? select : ALL);
    }

    private void save() {
        if (root == null) return;
        try {
            folders.save(root, file);
        } catch (IOException ex) {
            ui.showError("Não deu pra salvar as pastas: " + ex.getMessage());
        }
    }

    /** Barra "Pasta: [escolha] [Pastas]" pra pôr em cima da lista. */
    HBox bar() {
        folders();
        MenuButton manage = new MenuButton("Pastas");
        manage.getStyleClass().add("button-flat");
        MenuItem add = new MenuItem("Nova pasta...");
        add.setOnAction(e -> askName("Nova pasta", "").ifPresent(n -> {
            try {
                String path = folders().addFolder("", n);
                save();
                fillPicker(path);
                refresh.run();
            } catch (IllegalArgumentException ex) {
                ui.showError(ex.getMessage());
            }
        }));
        MenuItem rename = new MenuItem("Renomear a pasta escolhida...");
        rename.setOnAction(e -> {
            String cur = picker.getValue();
            if (isAllOrNone(cur)) return;
            askName("Renomear pasta", cur).ifPresent(n -> {
                try {
                    String path = folders().renameFolder(cur, n);
                    save();
                    fillPicker(path);
                    refresh.run();
                } catch (IllegalArgumentException ex) {
                    ui.showError(ex.getMessage());
                }
            });
        });
        MenuItem remove = new MenuItem("Apagar a pasta escolhida");
        remove.setOnAction(e -> {
            String cur = picker.getValue();
            if (isAllOrNone(cur)) return;
            if (!ui.sheetFiles.confirmDelete("Apagar a pasta \"" + cur + "\"? O que está nela volta pra \"sem pasta\" "
                    + "(nada é apagado).")) return;
            folders().removeFolder(cur);
            save();
            fillPicker(ALL);
            refresh.run();
        });
        manage.setOnShowing(e -> {
            boolean real = !isAllOrNone(picker.getValue());
            rename.setDisable(!real);
            remove.setDisable(!real);
        });
        manage.getItems().addAll(add, rename, remove);
        manage.setTooltip(new Tooltip("Criar, renomear ou apagar pastas. Pra pôr algo numa pasta: botão direito > Mover para pasta."));
        Label label = new Label("Pasta");
        label.getStyleClass().add("label-muted");
        HBox.setHgrow(picker, Priority.ALWAYS);
        HBox row = new HBox(6, label, picker, manage);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private static boolean isAllOrNone(String v) {
        return v == null || ALL.equals(v) || NONE.equals(v);
    }

    /** So o que a pasta escolhida mostra. */
    List<String> filter(List<String> items) {
        return filter(items, folders(), picker.getValue());
    }

    static List<String> filter(List<String> items, SceneFolders folders, String choice) {
        if (choice == null || ALL.equals(choice)) return items;
        String want = NONE.equals(choice) ? "" : choice;
        return items.stream().filter(i -> folders.folderOf(i).equals(want)).toList();
    }

    /** "Mover para pasta" do botao direito. */
    Menu moveMenu(String item) {
        Menu menu = new Menu("Mover para pasta");
        String here = folders().folderOf(item);
        List<String> targets = new ArrayList<>();
        targets.add("");
        targets.addAll(folders.subfolders(""));
        for (String t : targets) {
            MenuItem mi = new MenuItem(t.isEmpty() ? NONE : t);
            mi.setMnemonicParsing(false);
            mi.setDisable(t.equals(here));
            mi.setOnAction(e -> move(item, t));
            menu.getItems().add(mi);
        }
        MenuItem fresh = new MenuItem("Nova pasta...");
        fresh.setOnAction(e -> askName("Nova pasta", "").ifPresent(n -> {
            try {
                String path = folders().addFolder("", n);
                fillPicker(picker.getValue());
                move(item, path);
            } catch (IllegalArgumentException ex) {
                ui.showError(ex.getMessage());
            }
        }));
        menu.getItems().addAll(new javafx.scene.control.SeparatorMenuItem(), fresh);
        return menu;
    }

    private void move(String item, String folder) {
        folders().moveScene(item, folder);
        save();
        refresh.run();
    }

    /** Renomeou (o arquivo mudou de nome): a pasta vai junto. */
    void renamed(String oldName, String newName) {
        if (oldName == null || newName == null || oldName.equals(newName)) return;
        folders().renameScene(oldName, newName);
        save();
    }

    void deleted(String item) {
        folders().forget(item);
        save();
    }

    private Optional<String> askName(String title, String current) {
        TextInputDialog d = new TextInputDialog(current);
        d.setTitle(title);
        d.setHeaderText(null);
        d.setContentText("Nome da pasta:");
        if (ui.stage != null) d.initOwner(ui.stage);
        return d.showAndWait().map(String::strip).filter(s -> !s.isEmpty());
    }
}
