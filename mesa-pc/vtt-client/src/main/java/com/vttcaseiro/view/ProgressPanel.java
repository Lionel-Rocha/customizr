package com.vttcaseiro.view;

import com.vttcaseiro.model.ProgressTracker;
import com.vttcaseiro.model.ProgressTracker.Kind;
import com.vttcaseiro.model.ProgressTracker.State;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Arc;
import javafx.scene.shape.ArcType;
import javafx.scene.shape.Circle;

import java.util.List;
import java.util.function.Supplier;

/** Relogios e desafios por cima do mapa (e na TV, so pra ver). Quem edita a campanha tem os botoes de avancar. */
public final class ProgressPanel extends VBox {

    /** Quantos cabem; o resto fica na aba da Campanha. */
    static final int MAX_SHOWN = 4;

    /** O que muda num relogio ou desafio. */
    public interface Actions {
        void advance(ProgressTracker tracker, int amount);

        void result(ProgressTracker tracker, String who, boolean success, String note);

        void undo(ProgressTracker tracker);

        /** Personagens da campanha, pra escolher quem tentou. */
        List<String> names();
    }

    /** null = so pra ver. */
    private final Actions actions;
    private final Supplier<Boolean> canEdit;
    private final Label title = new Label("Progresso");
    private final Button toggle = new Button();
    private final VBox rows = new VBox(8);
    private boolean collapsed;

    public ProgressPanel(Actions actions, Supplier<Boolean> canEdit) {
        super(6);
        this.actions = actions;
        this.canEdit = canEdit;
        getStyleClass().add("progress-panel");
        setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        title.getStyleClass().add("turn-round");
        title.setMinWidth(Region.USE_PREF_SIZE);
        toggle.getStyleClass().add("panel-icon-button");
        toggle.setId("progressToggle");
        toggle.setOnAction(e -> setCollapsed(!collapsed));
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        HBox head = new HBox(8, title, grow);
        head.setAlignment(Pos.CENTER_LEFT);
        if (actions != null) head.getChildren().add(toggle); // na TV ninguem clica
        getChildren().addAll(head, rows);
        setCollapsed(false);
        update(List.of());
    }

    private void setCollapsed(boolean collapsed) {
        this.collapsed = collapsed;
        rows.setVisible(!collapsed);
        rows.setManaged(!collapsed);
        toggle.setText(collapsed ? "Mostrar" : "Esconder");
        toggle.setTooltip(new Tooltip("Só na sua tela"));
    }

    /** Mostra os marcados pra aparecer no mapa (o painel some quando nao tem nenhum). */
    public void update(List<ProgressTracker> trackers) {
        List<ProgressTracker> shown = trackers.stream().filter(t -> t.onMap).toList();
        setVisible(!shown.isEmpty());
        setManaged(!shown.isEmpty());
        rows.getChildren().setAll(shown.stream().limit(MAX_SHOWN).map(this::row).toList());
        if (shown.size() > MAX_SHOWN) rows.getChildren().add(small("+" + (shown.size() - MAX_SHOWN) + " em Campanha > Progresso"));
    }

    private Node row(ProgressTracker t) {
        boolean edit = actions != null && canEdit.get();
        Label name = new Label(t.getName().isBlank() ? "Sem nome" : t.getName());
        name.getStyleClass().add("progress-name");
        name.setWrapText(true);
        name.setMaxWidth(190);
        VBox info = new VBox(3, name);
        if (t.getKind() == Kind.CHALLENGE) info.getChildren().add(marks(t));
        String text = t.getKind() == Kind.CLOCK ? t.progressText() : t.getDc() > 0 ? "CD " + t.getDc() : "";
        if (!t.stateText().isEmpty()) text = t.stateText() + (text.isEmpty() ? "" : "  ·  " + text);
        if (!text.isEmpty()) info.getChildren().add(small(text));
        if (edit) info.getChildren().add(buttons(t));
        HBox row = new HBox(10);
        row.setAlignment(Pos.CENTER_LEFT);
        if (t.getKind() == Kind.CLOCK) row.getChildren().add(clock(t, 46));
        row.getChildren().add(info);
        if (edit && !t.visible) {
            row.setOpacity(0.6);
            Tooltip.install(row, new Tooltip("Escondido: só você vê."));
        }
        if (!t.getDescription().isBlank()) name.setTooltip(new Tooltip(t.getDescription()));
        return row;
    }

    private Node buttons(ProgressTracker t) {
        HBox box = new HBox(4);
        boolean running = t.state() == State.RUNNING;
        if (t.getKind() == Kind.CLOCK) {
            Button less = button("−", "Voltar uma parte", () -> actions.advance(t, -1));
            less.setDisable(t.getFilled() == 0);
            Button more = button("+", "Avançar uma parte", () -> actions.advance(t, 1));
            more.setId("progressMore");
            more.setDisable(!running);
            box.getChildren().addAll(less, more);
        } else {
            Button ok = button("Sucesso", "Quem conseguiu?", () -> { });
            ok.setId("progressSuccess");
            ok.setOnAction(e -> whoMenu(t, true).show(ok, javafx.geometry.Side.BOTTOM, 0, 2));
            Button bad = button("Falha", "Quem falhou?", () -> { });
            bad.setId("progressFailure");
            bad.setOnAction(e -> whoMenu(t, false).show(bad, javafx.geometry.Side.BOTTOM, 0, 2));
            Button undo = new Button(null, Icons.icon("undo", 12));
            undo.getStyleClass().add("panel-icon-button");
            undo.setId("progressUndo");
            undo.setTooltip(new Tooltip("Desfazer a última tentativa"));
            undo.setOnAction(e -> actions.undo(t));
            ok.setDisable(!running);
            bad.setDisable(!running);
            undo.setDisable(t.getResults().isEmpty());
            box.getChildren().addAll(ok, bad, undo);
        }
        return box;
    }

    ContextMenu whoMenu(ProgressTracker t, boolean success) {
        ContextMenu menu = new ContextMenu();
        for (String n : actions.names()) menu.getItems().add(item(n, () -> actions.result(t, n, success, "")));
        if (!menu.getItems().isEmpty()) menu.getItems().add(new SeparatorMenuItem());
        menu.getItems().add(item("O grupo", () -> actions.result(t, "O grupo", success, "")));
        menu.getItems().add(item("Outra pessoa...", () -> {
            TextInputDialog d = new TextInputDialog();
            if (getScene() != null) d.initOwner(getScene().getWindow());
            d.setTitle(t.getName());
            d.setHeaderText(null);
            d.setContentText("Quem tentou?");
            d.showAndWait().map(String::strip).filter(n -> !n.isEmpty()).ifPresent(n -> actions.result(t, n, success, ""));
        }));
        return menu;
    }

    private static MenuItem item(String text, Runnable action) {
        MenuItem m = new MenuItem(text);
        m.setMnemonicParsing(false); // nome com "_"
        m.setOnAction(e -> action.run());
        return m;
    }

    private static Button button(String text, String tip, Runnable action) {
        Button b = new Button(text);
        b.getStyleClass().add("progress-button");
        b.setMinWidth(Region.USE_PREF_SIZE);
        b.setTooltip(new Tooltip(tip));
        b.setOnAction(e -> action.run());
        return b;
    }

    private static Label small(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("label-muted");
        l.setMinWidth(Region.USE_PREF_SIZE);
        return l;
    }

    // ------------------------------------------------------------------ desenho (tambem usado na aba da Campanha)

    /** Circulo dividido em partes; as que ja passaram ficam pintadas, comecando do alto. */
    static Node clock(ProgressTracker t, double size) {
        Pane pane = new Pane();
        pane.setMinSize(size, size);
        pane.setMaxSize(size, size);
        double c = size / 2, angle = 360.0 / t.getParts();
        for (int i = 0; i < t.getParts(); i++) {
            Arc slice = new Arc(c, c, c - 2, c - 2, 90 - angle * (i + 1), angle);
            slice.setType(ArcType.ROUND);
            slice.getStyleClass().addAll("progress-slice", i >= t.getFilled() ? "progress-empty" : t.danger ? "progress-danger" : "progress-good");
            pane.getChildren().add(slice);
        }
        pane.setAccessibleText(t.getName() + ": " + t.progressText());
        return pane;
    }

    /** Uma bolinha por sucesso e por falha que cabe. Passar o mouse mostra quem tentou. */
    static Node marks(ProgressTracker t) {
        VBox box = new VBox(3, line(t, true, t.successes(), t.getGoal()), line(t, false, t.failures(), t.getFailLimit()));
        box.setAccessibleText(t.getName() + ": " + t.progressText());
        return box;
    }

    private static Node line(ProgressTracker t, boolean success, int count, int limit) {
        FlowPane line = new FlowPane(4, 3);
        line.setPrefWrapLength(180);
        line.setAlignment(Pos.CENTER_LEFT);
        List<ProgressTracker.Result> results = t.getResults().stream().filter(r -> r.success == success).toList();
        for (int i = 0; i < Math.max(limit, count); i++) {
            Circle dot = new Circle(6);
            dot.getStyleClass().addAll("progress-slice", i >= count ? "progress-empty" : success ? "progress-good" : "progress-danger");
            if (i < count) Tooltip.install(dot, new Tooltip(resultText(results.get(i))));
            line.getChildren().add(dot);
        }
        line.getChildren().add(small(success ? count + "/" + limit + " sucessos" : count + "/" + limit + " falhas"));
        return line;
    }

    static String resultText(ProgressTracker.Result r) {
        return (r.who.isBlank() ? "Alguém" : r.who) + ": " + (r.success ? "sucesso" : "falha") + (r.note.isBlank() ? "" : " (" + r.note + ")");
    }
}
