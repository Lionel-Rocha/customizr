package com.vttcaseiro.view;

import com.vttcaseiro.model.StoryScene;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.HashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/** A cena de historia por cima do mapa (programa e TV). */
public final class StoryView extends StackPane {

    private final Function<String, Image> images;
    private final BooleanSupplier canEnd;
    private final Runnable end;
    /** Guarda as imagens da cena aberta (ler de novo a cada mudanca seria lento). */
    private final Map<String, Image> cache = new HashMap<>();
    private StoryScene scene;
    private Runnable centerBackground = () -> { };

    /** {@code end} null = TV (sem botoes). */
    public StoryView(Function<String, Image> images, BooleanSupplier canEnd, Runnable end) {
        this.images = images;
        this.canEnd = canEnd;
        this.end = end;
        widthProperty().addListener((o, a, b) -> centerBackground.run());
        heightProperty().addListener((o, a, b) -> centerBackground.run());
        getStyleClass().add("story-view");
        setMinSize(0, 0);
        setVisible(false);
        setManaged(false);
    }

    /** Mostra (ou esconde, com null). */
    public void show(StoryScene s) {
        scene = s;
        cache.clear();
        build();
    }

    public StoryScene current() {
        return scene;
    }

    /** Uma imagem que faltava chegou pela rede. */
    public void imageArrived(String assetId) {
        if (scene != null && scene.images().contains(assetId)) {
            cache.remove(assetId);
            build();
        }
    }

    private Image image(String id) {
        if (id == null) return null;
        Image img = cache.get(id);
        if (img == null) {
            img = images.apply(id);
            if (img != null) cache.put(id, img);
        }
        return img;
    }

    private void build() {
        getChildren().clear();
        centerBackground = () -> { };
        setVisible(scene != null);
        setManaged(scene != null);
        if (scene == null) return;
        Image back = image(scene.imageAssetId);
        if (back != null) {
            ImageView v = new ImageView(back);
            v.setPreserveRatio(true);
            v.fitWidthProperty().bind(widthProperty());
            v.fitHeightProperty().bind(heightProperty());
            v.setManaged(false); // a imagem segue a tela, e nao a tela a imagem
            Runnable center = () -> {
                var b = v.getLayoutBounds();
                v.relocate((getWidth() - b.getWidth()) / 2, (getHeight() - b.getHeight()) / 2);
            };
            v.layoutBoundsProperty().addListener((o, a, b) -> center.run());
            centerBackground = center;
            center.run();
            getChildren().add(v);
        }
        HBox left = new HBox(12), right = new HBox(12);
        left.setAlignment(Pos.BOTTOM_LEFT);
        right.setAlignment(Pos.BOTTOM_RIGHT);
        for (StoryScene.Portrait p : scene.portraits) (p.right ? right : left).getChildren().add(portrait(p));
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox people = new HBox(12, left, gap, right);
        people.setAlignment(Pos.BOTTOM_CENTER);
        VBox bottom = new VBox(8, people);
        bottom.setAlignment(Pos.BOTTOM_CENTER);
        bottom.setPadding(new Insets(0, 24, 20, 24));
        if (!scene.title.isBlank() || !scene.text.isBlank()) {
            VBox words = new VBox(6);
            words.getStyleClass().add("story-words");
            words.setMaxWidth(900);
            if (!scene.title.isBlank()) words.getChildren().add(label(scene.title, "story-title"));
            if (!scene.text.isBlank()) {
                ScrollPane text = new ScrollPane(label(scene.text, "story-text"));
                text.setFitToWidth(true);
                text.maxHeightProperty().bind(heightProperty().multiply(0.28));
                text.getStyleClass().add("story-scroll");
                words.getChildren().add(text);
            }
            bottom.getChildren().add(words);
        }
        getChildren().add(bottom);
        if (end != null) {
            HBox buttons = new HBox(8);
            buttons.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
            Button hide = new Button("Esconder só pra mim");
            hide.setId("storyHide");
            hide.setOnAction(e -> show(null));
            buttons.getChildren().add(hide);
            if (canEnd.getAsBoolean()) {
                Button stop = new Button("Encerrar cena");
                stop.setId("storyEnd");
                stop.getStyleClass().add("button-primary");
                stop.setOnAction(e -> end.run());
                buttons.getChildren().add(stop);
            }
            getChildren().add(buttons);
            StackPane.setAlignment(buttons, Pos.TOP_RIGHT);
            StackPane.setMargin(buttons, new Insets(14));
        }
    }

    private Node portrait(StoryScene.Portrait p) {
        VBox box = new VBox(4);
        box.setAlignment(Pos.BOTTOM_CENTER);
        Image img = image(p.imageAssetId);
        if (img != null) {
            ImageView v = new ImageView(img);
            v.setPreserveRatio(true);
            v.fitHeightProperty().bind(heightProperty().multiply(0.38));
            // muitos retratos: cada um fica com a sua parte da largura
            v.fitWidthProperty().bind(widthProperty().multiply(0.86).divide(Math.max(4, scene.portraits.size())));
            box.getChildren().add(v);
        }
        if (!p.name.isBlank()) {
            Label name = new Label(p.name);
            name.getStyleClass().add("story-name");
            name.setMaxWidth(220);
            box.getChildren().add(name);
        }
        return box;
    }

    private static Label label(String text, String style) {
        Label l = new Label(text);
        l.setWrapText(true);
        l.setMinHeight(Region.USE_PREF_SIZE);
        l.getStyleClass().add(style);
        return l;
    }
}
