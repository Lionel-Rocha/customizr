package com.vttcaseiro.view;

import com.vttcaseiro.character.Ability;
import com.vttcaseiro.character.CharacterSheet;
import com.vttcaseiro.character.Skill;
import com.vttcaseiro.compendium.Compendium;
import com.vttcaseiro.compendium.CompendiumEntry;
import com.vttcaseiro.compendium.CompendiumEntryType;
import com.vttcaseiro.content.DndClass;
import com.vttcaseiro.content.Subclass;
import com.vttcaseiro.service.CharacterBuilder;
import com.vttcaseiro.service.CharacterBuilder.Kit;
import com.vttcaseiro.service.CharacterBuilder.ScoreMethod;
import com.vttcaseiro.service.CharacterBuilder.SpellLimits;
import com.vttcaseiro.service.CharacterBuilder.Step;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Spinner;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.StringConverter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

/** Janela do criador de personagem, passo a passo. As regras ficam todas no {@link CharacterBuilder}. */
public class CharacterBuilderView {

    /** Salva a ficha pronta. */
    public interface OnCreate {
        /** @throws Exception nao deu pra salvar (a mensagem aparece e a janela continua aberta) */
        void create(CharacterSheet sheet) throws Exception;
    }

    private static final List<String> TITLES = List.of("1. Classe", "2. Origem", "3. Atributos", "4. Perícias e itens",
            "5. Magias", "6. Revisão");

    private final CharacterBuilder builder;
    private final List<DndClass> classes;
    private final Compendium compendium;
    private final OnCreate onCreate;
    private final Stage stage = new Stage();
    private final VBox steps = new VBox(4);
    private final BorderPane root = new BorderPane();
    private final Label message = new Label();
    private final Button back = new Button("Voltar");
    private final Button next = new Button("Continuar");
    private Step step = Step.BASICS;

    public CharacterBuilderView(Window owner, List<DndClass> classes, Compendium compendium, OnCreate onCreate) {
        this.builder = new CharacterBuilder(compendium);
        this.classes = new ArrayList<>(classes);
        // as de 2024 primeiro em cada nome
        this.classes.sort(Comparator.comparing(DndClass::getClassName)
                .thenComparing(c -> !List.of("SRD52", "XPHB").contains(String.valueOf(c.getSourceCode()).toUpperCase(Locale.ROOT))));
        this.compendium = compendium;
        this.onCreate = onCreate;
        if (owner != null) {
            stage.initOwner(owner);
            stage.initModality(Modality.WINDOW_MODAL);
        }
        stage.setTitle("Criar personagem (D&D 5e)");
        Icons.applyTo(stage);

        steps.setPadding(new Insets(14));
        steps.setMinWidth(150);
        message.setWrapText(true);
        message.setId("builderMessage");
        HBox.setHgrow(message, Priority.ALWAYS);
        message.setMaxWidth(Double.MAX_VALUE);
        back.setId("builderBack");
        back.getStyleClass().add("button-flat");
        back.setOnAction(e -> go(previous()));
        next.setId("builderNext");
        next.getStyleClass().add("button-primary");
        next.setOnAction(e -> onNext());
        for (Button b : List.of(back, next)) b.setMinWidth(Region.USE_PREF_SIZE);
        HBox bottom = new HBox(10, message, back, next);
        bottom.setAlignment(Pos.CENTER_RIGHT);
        bottom.setPadding(new Insets(10, 14, 12, 14));
        root.setLeft(steps);
        root.setBottom(bottom);
        Scene scene = new Scene(root, 880, 600);
        var css = getClass().getResource("/style.css");
        if (css != null) scene.getStylesheets().add(css.toExternalForm());
        stage.setScene(scene);
        stage.setMinWidth(720);
        stage.setMinHeight(480);
        go(Step.BASICS);
    }

    public void show() { stage.show(); }

    public void close() { stage.close(); }

    Stage getStage() { return stage; }

    CharacterBuilder getBuilder() { return builder; }

    // ------------------------------------------------------------------ passos

    private boolean skipped(Step s) {
        return s == Step.SPELLS && !builder.casts();
    }

    private Step previous() {
        int i = step.ordinal() - 1;
        while (i > 0 && skipped(Step.values()[i])) i--;
        return Step.values()[Math.max(0, i)];
    }

    void onNext() {
        List<String> problems = builder.problems(step);
        if (!problems.isEmpty()) {
            message.setText(String.join(" ", problems));
            return;
        }
        if (step != Step.REVIEW) {
            int i = step.ordinal() + 1;
            while (skipped(Step.values()[i])) i++;
            go(Step.values()[i]);
            return;
        }
        try {
            onCreate.create(builder.build());
            stage.close();
        } catch (Exception ex) {
            message.setText("Não deu pra criar: " + ex.getMessage());
        }
    }

    void go(Step to) {
        step = to;
        steps.getChildren().clear();
        for (Step s : Step.values()) {
            Label l = new Label(TITLES.get(s.ordinal()));
            l.setMinWidth(Region.USE_PREF_SIZE);
            l.setPadding(new Insets(5, 8, 5, 8));
            l.getStyleClass().add(s == step ? "builder-step-current" : "builder-step");
            l.setDisable(skipped(s));
            if (s.ordinal() < step.ordinal() && !skipped(s)) { // so da pra pular pra tras
                l.setCursor(javafx.scene.Cursor.HAND);
                l.setOnMouseClicked(e -> go(s));
            }
            steps.getChildren().add(l);
        }
        Node content = switch (step) {
            case BASICS -> basics();
            case ORIGIN -> origin();
            case ABILITIES -> abilities();
            case SKILLS -> skills();
            case SPELLS -> spells();
            case REVIEW -> review();
        };
        BorderPane.setMargin(content, new Insets(14, 14, 4, 4));
        root.setCenter(content);
        back.setDisable(step == Step.BASICS);
        next.setText(step == Step.REVIEW ? "Criar personagem" : "Continuar");
        changed();
    }

    /** Mostra o que falta neste passo. */
    private void changed() {
        for (Step s : Step.values()) steps.getChildren().get(s.ordinal()).setDisable(skipped(s)); // a classe pode ter mudado
        message.setText(String.join(" ", builder.problems(step)));
    }

    private Node basics() {
        TextField name = new TextField(builder.getName());
        name.setId("builderName");
        name.setPromptText("Nome do personagem");
        name.textProperty().addListener((o, a, b) -> {
            builder.setName(b);
            changed();
        });
        Spinner<Integer> level = spinner(1, 20, builder.getLevel());
        level.setId("builderLevel");
        ComboBox<DndClass> classBox = combo(classes, DndClass::toString);
        classBox.setId("builderClass");
        classBox.setValue(builder.getDndClass());
        ComboBox<Subclass> subclassBox = combo(List.of(), s -> s.getName()
                + (s.getSourceCode() == null ? "" : " (" + s.getSourceCode() + ")"));
        subclassBox.setId("builderSubclass");
        TextArea text = text();
        boolean[] filling = {false};
        Runnable fill = () -> {
            filling[0] = true;
            subclassBox.getItems().setAll(builder.subclassOptions());
            subclassBox.setValue(builder.getSubclass());
            filling[0] = false;
            boolean none = builder.subclassOptions().isEmpty();
            subclassBox.setDisable(none);
            subclassBox.setPromptText(none && builder.getDndClass() != null
                    ? "No nível " + builder.getDndClass().getSubclassUnlockLevel() : "Escolha");
            text.setText(classText());
            changed();
        };
        level.valueProperty().addListener((o, a, b) -> {
            builder.setLevel(b);
            fill.run();
        });
        classBox.valueProperty().addListener((o, a, b) -> {
            builder.setDndClass(b);
            fill.run();
        });
        subclassBox.valueProperty().addListener((o, a, b) -> {
            if (filling[0]) return;
            builder.setSubclass(b);
            text.setText(classText());
            changed();
        });
        fill.run();
        GridPane grid = grid();
        grid.addRow(0, new Label("Nome"), name);
        grid.addRow(1, new Label("Nível"), level);
        grid.addRow(2, new Label("Classe"), classBox);
        grid.addRow(3, new Label("Subclasse"), subclassBox);
        for (Region r : List.of(name, classBox, subclassBox)) r.setPrefWidth(360);
        return column(grid, text);
    }

    private String classText() {
        DndClass c = builder.getDndClass();
        if (c == null) return "Escolha uma classe pra ver o que ela dá.";
        List<String> out = new ArrayList<>();
        out.add("Dado de vida: d" + c.getHitDieFaces() + (builder.casts() ? "  ·  conjura magias" : ""));
        c.featuresUpToLevel(builder.getLevel(), builder.getSubclass()).stream().filter(g -> g.getFeature() != null)
                .forEach(g -> out.add("Nível " + g.getLevel() + ": " + g.getFeature().getName()));
        return String.join("\n", out);
    }

    private Node origin() {
        ComboBox<String> size = combo(builder.sizeOptions(), s -> s);
        size.setId("builderSize");
        size.setValue(builder.getSize());
        size.setOnAction(e -> {
            if (size.getValue() != null) builder.setSize(size.getValue());
        });
        VBox background = picker("Antecedente", CompendiumEntryType.BACKGROUND, builder.getBackground(), "builderBackground",
                builder::setBackground);
        VBox species = picker("Espécie", CompendiumEntryType.SPECIES, builder.getSpecies(), "builderSpecies", s -> {
            builder.setSpecies(s);
            String chosen = builder.getSize();
            size.getItems().setAll(builder.sizeOptions());
            size.setValue(chosen);
        });
        HBox sizeRow = new HBox(8, new Label("Tamanho"), size);
        sizeRow.setAlignment(Pos.CENTER_LEFT);
        species.getChildren().add(sizeRow);
        HBox both = new HBox(12, background, species);
        for (VBox v : List.of(background, species)) {
            HBox.setHgrow(v, Priority.ALWAYS);
            v.setPrefWidth(100); // as duas com a mesma largura
        }
        return both;
    }

    private VBox picker(String title, CompendiumEntryType type, CompendiumEntry chosen, String id, Consumer<CompendiumEntry> set) {
        ListView<CompendiumEntry> list = new ListView<>();
        list.setId(id);
        list.getStyleClass().add("boxed-list");
        list.setCellFactory(lv -> cell(e -> e.getName() + " (" + e.getSource() + ")"));
        List<CompendiumEntry> entries = new ArrayList<>(compendium.byType(type));
        entries.sort(Comparator.comparing(CompendiumEntry::getName, String.CASE_INSENSITIVE_ORDER));
        list.getItems().setAll(entries);
        list.setPrefHeight(190);
        TextArea text = text();
        list.getSelectionModel().selectedItemProperty().addListener((o, a, e) -> {
            if (e == null) return;
            text.setText(e.getFullText() == null ? "" : e.getFullText());
            text.setScrollTop(0);
            if (e != chosenOf(type)) set.accept(e);
            changed();
        });
        if (chosen != null) list.getSelectionModel().select(chosen);
        Label label = new Label(title);
        label.getStyleClass().add("section-label");
        return column(label, list, text);
    }

    private CompendiumEntry chosenOf(CompendiumEntryType type) {
        return type == CompendiumEntryType.BACKGROUND ? builder.getBackground() : builder.getSpecies();
    }

    private Node abilities() {
        ComboBox<ScoreMethod> method = combo(List.of(ScoreMethod.values()), m -> switch (m) {
            case STANDARD_ARRAY -> "Valores prontos (15, 14, 13, 12, 10, 8)";
            case POINT_BUY -> "Compra de pontos (" + CharacterBuilder.POINTS + ")";
            case MANUAL -> "Digitar (o que você rolou)";
        });
        method.setId("builderMethod");
        method.setValue(builder.getMethod());
        method.setOnAction(e -> {
            builder.setMethod(method.getValue());
            go(Step.ABILITIES);
        });
        Label points = new Label();
        GridPane grid = grid();
        grid.addRow(0, new Label("Atributo"), new Label("Valor"), new Label("Bônus do antecedente"), new Label("Total"));
        List<Label> totals = new ArrayList<>();
        Runnable refresh = () -> {
            int i = 0;
            for (Ability a : Ability.values()) {
                int mod = CharacterSheet.abilityModifier(builder.score(a));
                totals.get(i++).setText(builder.score(a) + "  (" + (mod >= 0 ? "+" : "") + mod + ")");
            }
            points.setText(builder.getMethod() != ScoreMethod.POINT_BUY ? ""
                    : "Pontos usados: " + Math.max(0, builder.pointsSpent()) + " de " + CharacterBuilder.POINTS);
            changed();
        };
        int row = 1;
        for (Ability a : Ability.values()) {
            Node value;
            if (builder.getMethod() == ScoreMethod.STANDARD_ARRAY) {
                ComboBox<Integer> box = combo(CharacterBuilder.STANDARD_ARRAY, String::valueOf);
                box.setId("builderScore" + a.name());
                box.setValue(builder.getBase(a));
                box.setOnAction(e -> {
                    // troca com quem estava com esse valor, pra nunca repetir
                    int old = builder.getBase(a), chosen = box.getValue();
                    if (old == chosen) return;
                    for (Ability other : Ability.values()) if (other != a && builder.getBase(other) == chosen) builder.setBase(other, old);
                    builder.setBase(a, chosen);
                    go(Step.ABILITIES);
                });
                value = box;
            } else {
                boolean buy = builder.getMethod() == ScoreMethod.POINT_BUY;
                Spinner<Integer> spinner = spinner(buy ? 8 : 3, buy ? 15 : 18, builder.getBase(a));
                spinner.setId("builderScore" + a.name());
                spinner.valueProperty().addListener((o, before, now) -> {
                    builder.setBase(a, now);
                    refresh.run();
                });
                value = spinner;
            }
            ComboBox<Integer> bonus = combo(List.of(0, 1, 2), n -> "+" + n);
            bonus.setId("builderBonus" + a.name());
            bonus.setValue(builder.getBonus(a));
            bonus.setDisable(!builder.bonusOptions().contains(a));
            bonus.setOnAction(e -> {
                builder.setBonus(a, bonus.getValue());
                refresh.run();
            });
            Label total = new Label();
            total.setMinWidth(70);
            totals.add(total);
            grid.addRow(row++, new Label(a.abbreviationPt()), value, bonus, total);
        }
        refresh.run();
        HBox top = new HBox(12, method, points);
        top.setAlignment(Pos.CENTER_LEFT);
        Label hint = new Label("Bônus: +2 em um e +1 em outro, ou +1 em três.");
        hint.setWrapText(true);
        return scroll(new VBox(12, top, grid, hint));
    }

    private Node skills() {
        VBox box = new VBox(12);
        List<Skill> given = builder.backgroundInfo().skills();
        if (!given.isEmpty()) {
            Label l = new Label("Do antecedente: " + String.join(", ", given.stream().map(Skill::getDisplayNamePt).toList()));
            l.setWrapText(true);
            box.getChildren().add(l);
        }
        Label count = new Label();
        FlowPane checks = new FlowPane(12, 8);
        Runnable refresh = () -> {
            boolean full = builder.getClassSkills().size() >= builder.skillCount();
            count.setText("Perícias da classe: " + builder.getClassSkills().size() + " de " + builder.skillCount());
            for (Node n : checks.getChildren()) n.setDisable(full && !((CheckBox) n).isSelected());
            changed();
        };
        for (Skill s : builder.skillOptions()) {
            CheckBox check = new CheckBox(s.getDisplayNamePt());
            check.setId("builderSkill" + s.name());
            check.setSelected(builder.getClassSkills().contains(s));
            check.setOnAction(e -> {
                if (!builder.setSkill(s, check.isSelected())) check.setSelected(builder.getClassSkills().contains(s));
                refresh.run();
            });
            checks.getChildren().add(check);
        }
        box.getChildren().addAll(count, checks,
                kits("Equipamento da classe", "builderClassKit", builder.classKits(), builder.getClassKit(), builder::setClassKit),
                kits("Equipamento do antecedente", "builderBackgroundKit", builder.backgroundKits(), builder.getBackgroundKit(),
                        builder::setBackgroundKit));
        refresh.run();
        return scroll(box);
    }

    private Node kits(String title, String id, List<Kit> kits, Kit chosen, Consumer<Kit> set) {
        Label label = new Label(title);
        label.getStyleClass().add("section-label");
        VBox box = new VBox(6, label);
        if (kits.isEmpty()) box.getChildren().add(new Label("Adicione na ficha depois, seguindo o livro."));
        ToggleGroup group = new ToggleGroup();
        for (Kit kit : kits) {
            RadioButton radio = new RadioButton(kit.toString());
            radio.setId(id + kit.letter());
            radio.setWrapText(true);
            radio.setMinHeight(Region.USE_PREF_SIZE);
            radio.setToggleGroup(group);
            radio.setSelected(Objects.equals(kit, chosen));
            radio.setOnAction(e -> {
                set.accept(kit);
                changed();
            });
            box.getChildren().add(radio);
        }
        return box;
    }

    private Node spells() {
        TextField search = new TextField();
        search.setPromptText("Procurar magia");
        search.setId("builderSpellSearch");
        HBox.setHgrow(search, Priority.ALWAYS);
        CheckBox all = new CheckBox("Mostrar de todas as classes");
        all.setId("builderAllSpells");
        all.setMinWidth(Region.USE_PREF_SIZE);
        Label count = new Label();
        count.setId("builderSpellCount");
        count.setWrapText(true);
        TextArea text = text();
        ListView<CompendiumEntry> list = new ListView<>();
        list.setId("builderSpells");
        list.getStyleClass().add("boxed-list");
        Runnable refresh = () -> {
            SpellLimits limits = builder.spellLimits();
            count.setText(limits == null ? "Escolhidas: " + builder.getSpells().size() + ". Confira no livro quantas a classe tem."
                    : "Truques: " + builder.chosen(true) + " de " + limits.cantrips() + "   ·   Magias preparadas: "
                    + builder.chosen(false) + " de " + limits.prepared() + " (até o nível " + limits.maxLevel() + ")");
            list.refresh();
        };
        Runnable fill = () -> {
            String wanted = search.getText().strip().toLowerCase(Locale.ROOT);
            // a escolhida continua na lista, mesmo fora do filtro de classe, pra dar pra tirar
            List<CompendiumEntry> shown = new ArrayList<>(builder.spellOptions(all.isSelected()));
            for (CompendiumEntry s : builder.getSpells()) if (!shown.contains(s)) shown.add(0, s);
            list.setItems(FXCollections.observableArrayList(shown.stream()
                    .filter(s -> s.getName().toLowerCase(Locale.ROOT).contains(wanted)).toList()));
        };
        list.setCellFactory(lv -> new ListCell<>() {
            private final CheckBox check = new CheckBox();

            {
                check.setOnAction(e -> {
                    CompendiumEntry spell = getItem();
                    if (spell == null) return;
                    if (!builder.setSpell(spell, check.isSelected()) && check.isSelected()) {
                        message.setText("Você já escolheu todas as que pode. Desmarque uma pra trocar.");
                    } else {
                        changed();
                    }
                    getListView().getSelectionModel().select(spell);
                    refresh.run();
                });
            }

            @Override
            protected void updateItem(CompendiumEntry spell, boolean empty) {
                super.updateItem(spell, empty);
                if (empty || spell == null) {
                    setGraphic(null);
                    return;
                }
                int level = spell.getSpellLevel() == null ? 0 : spell.getSpellLevel();
                check.setText(spell.getName() + "  ·  " + (level == 0 ? "truque" : "nível " + level));
                check.setSelected(builder.hasSpell(spell));
                setGraphic(check);
            }
        });
        list.getSelectionModel().selectedItemProperty().addListener((o, a, s) -> {
            text.setText(s == null || s.getFullText() == null ? "" : s.getFullText());
            text.setScrollTop(0);
        });
        search.textProperty().addListener((o, a, b) -> fill.run());
        all.setOnAction(e -> fill.run());
        fill.run();
        refresh.run();
        HBox top = new HBox(10, search, all);
        top.setAlignment(Pos.CENTER_LEFT);
        HBox both = new HBox(12, list, text);
        for (Region r : List.of(list, text)) {
            HBox.setHgrow(r, Priority.ALWAYS);
            r.setPrefWidth(100);
            r.setMaxWidth(Double.MAX_VALUE);
        }
        VBox.setVgrow(both, Priority.ALWAYS);
        return new VBox(8, count, top, both);
    }

    private Node review() {
        TextArea text = text();
        text.setId("builderReview");
        List<String> out = new ArrayList<>();
        if (builder.problems(Step.REVIEW).isEmpty()) {
            out.addAll(builder.summary(builder.build()));
            out.add("");
            out.add("Falta fazer na ficha (a lista fica salva nela):");
            for (String p : builder.pending()) out.add("- " + p);
        } else {
            out.add("Ainda falta:");
            for (String p : builder.problems(Step.REVIEW)) out.add("- " + p);
        }
        text.setText(String.join("\n", out));
        return column(new Label("Confira antes de criar. Dá pra mudar tudo na ficha depois."), text);
    }

    // ------------------------------------------------------------------ pecas

    private static VBox column(Node... nodes) {
        VBox box = new VBox(10, nodes);
        VBox.setVgrow(nodes[nodes.length - 1], Priority.ALWAYS);
        return box;
    }

    private static GridPane grid() {
        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(8);
        return grid;
    }

    private static ScrollPane scroll(Region content) {
        ScrollPane pane = new ScrollPane(content);
        content.setPadding(new Insets(2, 10, 2, 2));
        pane.setFitToWidth(true);
        pane.getStyleClass().add("edge-to-edge");
        return pane;
    }

    private static TextArea text() {
        TextArea area = new TextArea();
        area.setEditable(false);
        area.setWrapText(true);
        area.setMinHeight(80);
        return area;
    }

    private static Spinner<Integer> spinner(int min, int max, int value) {
        Spinner<Integer> spinner = new Spinner<>(min, max, value);
        spinner.setPrefWidth(90);
        return spinner;
    }

    private static <T> ComboBox<T> combo(List<T> items, Function<T, String> text) {
        ComboBox<T> box = new ComboBox<>(FXCollections.observableArrayList(items));
        box.setConverter(new StringConverter<>() {
            @Override public String toString(T value) { return value == null ? "" : text.apply(value); }
            @Override public T fromString(String s) { return null; }
        });
        return box;
    }

    private static <T> ListCell<T> cell(Function<T, String> text) {
        return new ListCell<>() {
            @Override
            protected void updateItem(T item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : text.apply(item));
            }
        };
    }
}
