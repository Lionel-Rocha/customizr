package com.vttcaseiro.view;

import com.vttcaseiro.model.Campaign;
import com.vttcaseiro.model.RelationMap;
import com.vttcaseiro.model.RelationMap.Link;
import com.vttcaseiro.model.RelationMap.Person;
import com.vttcaseiro.model.RelationMap.Spot;
import com.vttcaseiro.model.RelationMap.Tone;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Line;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Aba "Relações": o desenho de quem se liga a quem. O mestre arrasta, liga e escolhe o que os jogadores veem. */
final class RelationsPane extends BorderPane {

    private static final String[] TONES = {"Boa", "Neutra", "Ruim"};

    private final Campaign data;
    private final boolean gm;
    private final Runnable changed;
    private final Pane surface = new Pane();
    private final VBox linkList = new VBox(6);
    private final ComboBox<Person> from = people("De");
    private final ComboBox<Person> to = people("Para");
    private final ComboBox<Person> focus = people("Todos");
    private final CheckBox asPlayers = new CheckBox("Ver como os jogadores");
    private boolean filling;
    private double zoom = 1;

    RelationsPane(Campaign data, boolean gm, Runnable changed) {
        this.data = data;
        this.gm = gm;
        this.changed = changed;
        surface.setPrefSize(RelationMap.WIDTH, RelationMap.HEIGHT);
        surface.setMinSize(RelationMap.WIDTH, RelationMap.HEIGHT);
        surface.getStyleClass().add("relations-surface");
        // encaixa na janela; + e - aproximam a partir dai
        javafx.scene.transform.Scale scale = new javafx.scene.transform.Scale(1, 1);
        surface.getTransforms().add(scale);
        ScrollPane scroll = new ScrollPane(new javafx.scene.Group(surface));
        scroll.setPannable(true);
        Runnable fit = () -> {
            var view = scroll.getViewportBounds();
            if (view.getWidth() < 50 || view.getHeight() < 50) return;
            double s = zoom * Math.min((view.getWidth() - 4) / RelationMap.WIDTH, (view.getHeight() - 4) / RelationMap.HEIGHT);
            if (Math.abs(s - scale.getX()) < 0.001) return;
            scale.setX(s);
            scale.setY(s);
        };
        scroll.viewportBoundsProperty().addListener((o, a, b) -> fit.run());
        setCenter(scroll);
        setPadding(new Insets(10));

        focus.setId("relationFocus");
        focus.valueProperty().addListener((o, a, b) -> { if (!filling) draw(); });
        Button all = new Button("Todos");
        all.setOnAction(e -> focus.setValue(null));
        Button out = new Button("−");
        out.setTooltip(new Tooltip("Afastar"));
        out.setOnAction(e -> { zoom = Math.max(1, zoom / 1.25); fit.run(); });
        Button in = new Button("+");
        in.setTooltip(new Tooltip("Aproximar (arraste o fundo pra andar)"));
        in.setOnAction(e -> { zoom = Math.min(4, zoom * 1.25); fit.run(); });
        FlowPane top = new FlowPane(8, 6, new Label("Mostrar ligações de"), focus, all, out, in);
        top.setAlignment(Pos.CENTER_LEFT);
        VBox head = new VBox(8, top);
        head.setPadding(new Insets(0, 0, 8, 0));
        setTop(head);
        if (gm) {
            asPlayers.setId("relationAsPlayers");
            asPlayers.selectedProperty().addListener((o, a, b) -> draw());
            top.getChildren().add(asPlayers);
            from.setId("relationFrom");
            to.setId("relationTo");
            TextField label = new TextField();
            label.setId("relationLabel");
            label.setPromptText("Qual é a relação (ex.: irmã, deve dinheiro)");
            label.setPrefWidth(260);
            ComboBox<String> tone = new ComboBox<>();
            tone.getItems().addAll(TONES);
            tone.setValue(TONES[1]);
            Button add = new Button("Ligar", Icons.icon("add", 14));
            add.setId("relationAdd");
            add.setOnAction(e -> {
                Person a = from.getValue(), b = to.getValue();
                if (a == null || b == null) return;
                Link l = data.getRelations().connect(a.id(), b.id(), label.getText(), Tone.values()[tone.getSelectionModel().getSelectedIndex()]);
                if (l == null) return;
                label.clear();
                changed.run();
                draw();
            });
            FlowPane connect = new FlowPane(8, 6, from, to, label, tone, add);
            connect.setAlignment(Pos.CENTER_LEFT);
            Label hint = new Label("Arraste cada um pro lugar. Uma ligação só aparece pros jogadores com a caixa dela marcada e os dois lados visíveis.");
            hint.getStyleClass().add("label-muted");
            hint.setWrapText(true);
            head.getChildren().addAll(connect, hint);
            ScrollPane side = new ScrollPane(linkList);
            side.setFitToWidth(true);
            side.setPrefWidth(290);
            linkList.setPadding(new Insets(0, 4, 0, 10));
            setRight(side);
        }
        refresh();
    }

    private static ComboBox<Person> people(String prompt) {
        ComboBox<Person> box = new ComboBox<>();
        box.setPromptText(prompt);
        box.setPrefWidth(170);
        box.setCellFactory(l -> new PersonCell(prompt));
        box.setButtonCell(new PersonCell(prompt));
        return box;
    }

    private static final class PersonCell extends ListCell<Person> {
        private final String prompt;

        PersonCell(String prompt) {
            this.prompt = prompt;
        }

        @Override
        protected void updateItem(Person p, boolean empty) {
            super.updateItem(p, empty);
            setText(p == null || empty ? prompt : p.name());
        }
    }

    /** Alguem pode ter mudado de nome ou sido criado em outra aba. */
    void refresh() {
        filling = true;
        Map<String, Person> people = RelationMap.people(data);
        for (ComboBox<Person> box : List.of(from, to, focus)) {
            String keep = box.getValue() == null ? null : box.getValue().id();
            box.getItems().setAll(people.values());
            box.setValue(keep == null ? null : people.get(keep));
        }
        filling = false;
        draw();
    }

    private void draw() {
        drawMap();
        if (gm) fillList();
    }

    /** So o desenho (a lista fica como esta: a pessoa pode estar mexendo nela). */
    private void drawMap() {
        boolean preview = gm && asPlayers.isSelected();
        Campaign shown = preview ? data.publicCopy() : data;
        Map<String, Person> people = RelationMap.people(shown);
        List<Link> links = new ArrayList<>();
        Set<String> auto = new HashSet<>();
        for (Link l : RelationMap.memberships(shown)) {
            links.add(l);
            auto.add(l.id);
        }
        for (Link l : shown.getRelations().getLinks()) if (people.containsKey(l.from) && people.containsKey(l.to)) links.add(l);
        Map<String, Spot> spots = shown.getRelations().layout(people);
        Person only = focus.getValue();
        if (only != null) {
            links.removeIf(l -> !l.from.equals(only.id()) && !l.to.equals(only.id()));
            Set<String> keep = new HashSet<>(Set.of(only.id()));
            links.forEach(l -> keep.addAll(List.of(l.from, l.to)));
            people.keySet().retainAll(keep);
        }

        Map<String, Label> nodes = new HashMap<>();
        for (Person p : people.values()) nodes.put(p.id(), person(p, spots.get(p.id()), gm && !preview));
        surface.getChildren().clear();
        List<Node> labels = new ArrayList<>();
        Map<String, Integer> pairs = new HashMap<>();
        for (Link l : links) {
            Label a = nodes.get(l.from), b = nodes.get(l.to);
            Line line = new Line();
            line.startXProperty().bind(a.layoutXProperty().add(a.widthProperty().divide(2)));
            line.startYProperty().bind(a.layoutYProperty().add(a.heightProperty().divide(2)));
            line.endXProperty().bind(b.layoutXProperty().add(b.widthProperty().divide(2)));
            line.endYProperty().bind(b.layoutYProperty().add(b.heightProperty().divide(2)));
            line.getStyleClass().addAll("relation-line", toneStyle(l.tone));
            if (auto.contains(l.id) || gm && !preview && !l.visible) line.getStrokeDashArray().setAll(6.0, 6.0);
            surface.getChildren().add(line);
            if (l.label == null || l.label.isBlank()) continue;
            // duas ligacoes entre os mesmos: um texto embaixo do outro
            String pair = l.from.compareTo(l.to) < 0 ? l.from + l.to : l.to + l.from;
            int n = pairs.merge(pair, 1, Integer::sum) - 1;
            Label text = new Label((gm && !preview && !auto.contains(l.id) && !l.visible ? "🙈 " : "") + l.label);
            text.getStyleClass().add("relation-label");
            text.setMouseTransparent(true);
            text.layoutXProperty().bind(line.startXProperty().add(line.endXProperty()).subtract(text.widthProperty()).divide(2));
            text.layoutYProperty().bind(line.startYProperty().add(line.endYProperty()).subtract(text.heightProperty()).divide(2).add(n * 20));
            labels.add(text);
        }
        surface.getChildren().addAll(labels);
        surface.getChildren().addAll(nodes.values());
        if (people.isEmpty()) {
            Label empty = new Label(gm ? "Crie jogadores, PdMs ou facções nas outras abas." : "Nada conhecido ainda.");
            empty.getStyleClass().add("empty-hint");
            empty.setLayoutX(RelationMap.WIDTH / 2 - 160);
            empty.setLayoutY(RelationMap.HEIGHT / 2);
            surface.getChildren().add(empty);
        }
    }

    private static String toneStyle(Tone t) {
        return t == Tone.GOOD ? "relation-good" : t == Tone.BAD ? "relation-bad" : "relation-neutral";
    }

    private Label person(Person p, Spot spot, boolean movable) {
        Label l = new Label(p.name());
        l.getStyleClass().addAll("relation-person", "relation-" + p.kind().name().toLowerCase());
        l.setMaxWidth(190);
        l.setUserData(p.id());
        l.setTooltip(new Tooltip(p.name() + " (" + switch (p.kind()) {
            case PLAYER -> "personagem";
            case NPC -> "PdM";
            case FACTION -> "facção";
        } + ")"));
        // o lugar guardado e o centro
        double[] center = {spot.x, spot.y};
        Runnable put = () -> {
            l.setLayoutX(Math.max(0, Math.min(RelationMap.WIDTH - l.getWidth(), center[0] - l.getWidth() / 2)));
            l.setLayoutY(Math.max(0, Math.min(RelationMap.HEIGHT - l.getHeight(), center[1] - l.getHeight() / 2)));
        };
        l.widthProperty().addListener((o, a, b) -> put.run());
        l.heightProperty().addListener((o, a, b) -> put.run());
        put.run();
        if (!movable) return l;
        l.setCursor(Cursor.HAND);
        double[] grab = new double[2];
        boolean[] moved = new boolean[1];
        l.setOnMousePressed(e -> {
            var at = surface.sceneToLocal(e.getSceneX(), e.getSceneY());
            grab[0] = at.getX() - center[0];
            grab[1] = at.getY() - center[1];
            moved[0] = false;
            e.consume();
        });
        l.setOnMouseDragged(e -> {
            var at = surface.sceneToLocal(e.getSceneX(), e.getSceneY());
            center[0] = Math.max(0, Math.min(RelationMap.WIDTH, at.getX() - grab[0]));
            center[1] = Math.max(0, Math.min(RelationMap.HEIGHT, at.getY() - grab[1]));
            moved[0] = true;
            put.run();
            e.consume(); // sem arrastar a tela junto
        });
        l.setOnMouseReleased(e -> {
            if (moved[0]) {
                data.getRelations().place(p.id(), center[0], center[1]);
                changed.run();
            }
            e.consume();
        });
        return l;
    }

    private void fillList() {
        Map<String, Person> people = RelationMap.people(data);
        List<Node> rows = new ArrayList<>();
        Label title = new Label("Ligações");
        title.getStyleClass().add("label-section");
        rows.add(title);
        for (Link l : data.getRelations().getLinks()) {
            Person a = people.get(l.from), b = people.get(l.to);
            if (a == null || b == null) continue;
            Label names = new Label(a.name() + " – " + b.name());
            names.setWrapText(true);
            TextField text = new TextField(l.label);
            text.setPromptText("relação");
            text.textProperty().addListener((o, x, v) -> {
                l.label = v.length() > 80 ? v.substring(0, 80) : v;
                changed.run();
                drawMap();
            });
            HBox.setHgrow(text, Priority.ALWAYS);
            ComboBox<String> tone = new ComboBox<>();
            tone.getItems().addAll(TONES);
            tone.getSelectionModel().select(l.tone.ordinal());
            tone.setPrefWidth(95);
            tone.setMinWidth(95);
            tone.valueProperty().addListener((o, x, v) -> {
                l.tone = Tone.values()[tone.getSelectionModel().getSelectedIndex()];
                changed.run();
                drawMap();
            });
            CheckBox show = new CheckBox("Jogadores veem");
            show.getStyleClass().add("relation-show");
            show.setSelected(l.visible);
            show.selectedProperty().addListener((o, x, v) -> {
                l.visible = v;
                changed.run();
                drawMap();
            });
            Button del = new Button(null, Icons.icon("trash", 13));
            del.getStyleClass().add("panel-icon-button");
            del.setTooltip(new Tooltip("Apagar esta ligação"));
            del.setOnAction(e -> {
                data.getRelations().getLinks().remove(l);
                changed.run();
                draw();
            });
            HBox second = new HBox(6, show, del);
            second.setAlignment(Pos.CENTER_LEFT);
            rows.add(new VBox(3, names, new HBox(4, text, tone), second));
        }
        linkList.getChildren().setAll(rows);
    }
}
