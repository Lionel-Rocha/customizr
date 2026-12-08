package com.vttcaseiro.view;

import com.vttcaseiro.model.Condition;
import com.vttcaseiro.model.TokenModel;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Janela pra marcar/desmarcar condicoes (status effects) num token -- ver
 * {@link Condition} (lista fixa de condicoes do 5e) e {@link TokenNode}
 * (onde os selinhos coloridos aparecem depois, em cima do token). Aberta
 * com o botao direito num token (ver MapView.editConditions).
 * <p>
 * So existe localmente nesta janela por enquanto -- nao sincroniza pela
 * rede (mesma limitacao que o PV editado por clique duplo no token ja
 * tinha; ver HANDOFF.md).
 */
public class ConditionsPickerView {

    private final TokenModel token;
    private final Consumer<List<String>> onApplied;

    /**
     * @param onApplied chamado com a nova lista de Condition.name() quando
     *   o usuario clica "Aplicar" -- quem chama decide o que fazer com
     *   isso (setar no TokenModel e reconstruir a tela, ver MapView).
     */
    public ConditionsPickerView(TokenModel token, Consumer<List<String>> onApplied) {
        this.token = token;
        this.onApplied = onApplied;
    }

    /** Quem recebe os marcadores so visuais escolhidos (null = a janela nao mostra essa parte). */
    private Consumer<List<String>> onMarkers;

    /** Mostra tambem os marcadores do pacote de imagens (voando, em chamas...), que nao mudam regra nenhuma. */
    public ConditionsPickerView withMarkers(Consumer<List<String>> onMarkers) {
        this.onMarkers = onMarkers;
        return this;
    }

    public void show() {
        Stage stage = new Stage();
        Icons.applyTo(stage);
        stage.setTitle("Condições de " + token.getName());
        VBox root = new VBox(8);
        root.setPadding(new Insets(12));
        root.setStyle("-fx-background-color: -c-bg;");
        fill(root, stage, new java.util.HashSet<>(token.getConditions()), new java.util.LinkedHashSet<>(token.getMarkers()));

        Scene scene = new Scene(root, 470, 620);
        scene.getStylesheets().add(getClass().getResource("/style.css").toExternalForm());
        stage.setScene(scene);
        stage.show();
    }

    private void fill(VBox root, Stage stage, java.util.Set<String> conditions, java.util.Set<String> markers) {
        Label header = new Label("Condições ativas em " + token.getName() + " (valem nas rolagens):");
        header.getStyleClass().add("label-muted");
        header.setWrapText(true);
        javafx.scene.layout.FlowPane official = new javafx.scene.layout.FlowPane(6, 6);
        for (Condition c : Condition.values()) {
            javafx.scene.control.ToggleButton b = toggle(StatusIcons.nameFor(c), c.label(), conditions, c.name());
            javafx.scene.control.Tooltip tip = new javafx.scene.control.Tooltip(c.tooltip());
            tip.setWrapText(true);
            tip.setMaxWidth(360);
            b.setTooltip(tip);
            official.getChildren().add(b);
        }
        VBox content = new VBox(8, header, official);
        if (onMarkers != null) {
            List<String> names = StatusIcons.markers();
            for (String m : markers) if (!names.contains(m)) names.add(m);
            Label more = new Label(names.isEmpty()
                    ? "Você tem um pacote de imagens de condições? Importe aqui: elas aparecem nos tokens, e os jogadores da sua mesa também veem."
                    : "Marcadores (só aparecem no token, não mudam nenhuma regra):");
            more.getStyleClass().add("label-muted");
            more.setWrapText(true);
            javafx.scene.layout.FlowPane extra = new javafx.scene.layout.FlowPane(6, 6);
            for (String name : names) extra.getChildren().add(toggle(name, StatusIcons.label(name), markers, name));
            content.getChildren().addAll(more, extra);
        }
        javafx.scene.control.ScrollPane scroll = new javafx.scene.control.ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        VBox.setVgrow(scroll, javafx.scene.layout.Priority.ALWAYS);

        Button applyButton = new Button("Aplicar");
        applyButton.getStyleClass().add("button-primary");
        applyButton.setOnAction(e -> {
            List<String> selected = new ArrayList<>();
            for (Condition c : Condition.values()) if (conditions.contains(c.name())) selected.add(c.name());
            // um aviso so por coisa que mudou de verdade
            if (!new java.util.HashSet<>(selected).equals(new java.util.HashSet<>(token.getConditions()))) onApplied.accept(selected);
            if (onMarkers != null && !new ArrayList<>(markers).equals(token.getMarkers())) onMarkers.accept(new ArrayList<>(markers));
            stage.close();
        });
        javafx.scene.layout.HBox buttons = new javafx.scene.layout.HBox(8, applyButton);
        if (onMarkers != null) {
            javafx.scene.control.MenuItem folder = new javafx.scene.control.MenuItem("De uma pasta...");
            folder.setOnAction(e -> {
                java.io.File f = new javafx.stage.DirectoryChooser().showDialog(stage);
                if (f != null) importIcons(f, root, stage, conditions, markers);
            });
            javafx.scene.control.MenuItem zip = new javafx.scene.control.MenuItem("De um arquivo .zip...");
            zip.setOnAction(e -> {
                javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
                chooser.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("Pacote (.zip)", "*.zip"));
                java.io.File f = chooser.showOpenDialog(stage);
                if (f != null) importIcons(f, root, stage, conditions, markers);
            });
            buttons.getChildren().add(new javafx.scene.control.MenuButton("Importar imagens", null, folder, zip));
        }
        root.getChildren().setAll(scroll, buttons);
    }

    private void importIcons(java.io.File source, VBox root, Stage stage, java.util.Set<String> conditions, java.util.Set<String> markers) {
        javafx.scene.control.Alert a;
        try {
            int n = StatusIcons.importFrom(source.toPath());
            a = new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.INFORMATION, n == 0
                    ? "Não achei nenhum PNG ali." : n + " imagens importadas. Elas ficam neste computador; quando você "
                    + "hospedar, os jogadores da mesa também veem.");
            if (n > 0) {
                imported.run();
                fill(root, stage, conditions, markers);
            }
        } catch (java.io.IOException ex) {
            a = new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.ERROR, "Não deu pra importar: " + ex.getMessage());
        }
        a.initOwner(stage);
        a.setHeaderText(null);
        a.showAndWait();
    }

    /** O que fazer depois de importar imagens (redesenhar os tokens e mandar pra mesa). */
    private static Runnable imported = () -> { };

    public static void setOnImported(Runnable r) {
        imported = r == null ? () -> { } : r;
    }

    private static javafx.scene.control.ToggleButton toggle(String icon, String text, java.util.Set<String> chosen, String key) {
        javafx.scene.image.Image img = StatusIcons.get(icon);
        javafx.scene.control.ToggleButton b = new javafx.scene.control.ToggleButton(text);
        if (img != null) {
            javafx.scene.image.ImageView view = new javafx.scene.image.ImageView(img);
            view.setFitWidth(24);
            view.setFitHeight(24);
            view.setPreserveRatio(true);
            b.setGraphic(view);
        }
        b.setSelected(chosen.contains(key));
        b.setOnAction(e -> {
            if (b.isSelected()) chosen.add(key);
            else chosen.remove(key);
        });
        return b;
    }
}
