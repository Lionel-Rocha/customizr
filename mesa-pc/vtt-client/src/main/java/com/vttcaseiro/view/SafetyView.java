package com.vttcaseiro.view;

import com.google.gson.Gson;
import com.vttcaseiro.model.SafetyLimit;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Janela "Limites da mesa": todos leem, e cada um escreve sem aparecer o nome. */
public final class SafetyView {

    /** O que eu escrevi (fica so neste computador): a chave serve pra tirar depois. */
    private record Mine(String text, String key) {
    }

    public interface Actions {
        List<SafetyLimit> limits();

        /** Da pra escrever agora? (na mesa de outra pessoa, so conectado) */
        boolean canWrite();

        /** O mestre que guarda a lista pode tirar qualquer um. */
        boolean canRemoveAny();

        void add(SafetyLimit.Kind kind, String text, String key);

        void removeMine(String key);

        void removeAny(SafetyLimit limit);

        String loadMine();

        void saveMine(String json);
    }

    static final String[] KINDS = {"Não entra no jogo", "Só fora de cena"};

    private final Actions actions;
    private final Stage stage = new Stage();
    private final VBox list = new VBox(6);
    private final Label message = new Label();
    private final Button add = new Button("Enviar sem nome");
    private final List<Mine> mine = new ArrayList<>();

    public SafetyView(Window owner, Actions actions) {
        this.actions = actions;
        if (owner != null) stage.initOwner(owner);
        stage.setTitle("Limites da mesa");
        try {
            Mine[] saved = new Gson().fromJson(actions.loadMine(), Mine[].class);
            if (saved != null) for (Mine m : saved) if (m != null && m.text() != null && m.key() != null) mine.add(m);
        } catch (RuntimeException ignored) {
            // preferencia estragada: so perde o botao de tirar
        }
        Label intro = muted("Assuntos que a mesa combinou de evitar. Ninguém vê quem escreveu: o nome não é guardado nem "
                + "enviado ao mestre. Numa mesa pequena, ainda dá pra alguém adivinhar pelo assunto ou pela hora.");
        ComboBox<String> kind = new ComboBox<>();
        kind.getItems().addAll(KINDS);
        kind.setValue(KINDS[0]);
        kind.setMinWidth(Region.USE_PREF_SIZE);
        TextField text = new TextField();
        text.setId("limitText");
        text.setPromptText("Assunto (ex.: aranhas)");
        HBox.setHgrow(text, Priority.ALWAYS);
        add.setId("limitAdd");
        add.getStyleClass().add("button-primary");
        add.setMinWidth(Region.USE_PREF_SIZE);
        add.setOnAction(e -> {
            String t = text.getText().replaceAll("\\s+", " ").strip();
            if (t.isEmpty()) return;
            if (t.length() > SafetyLimit.MAX_TEXT) {
                message.setText("Texto longo demais (até " + SafetyLimit.MAX_TEXT + " letras).");
                return;
            }
            if (actions.limits().stream().anyMatch(l -> l.getText().equalsIgnoreCase(t))) {
                message.setText("Esse assunto já está na lista.");
                return;
            }
            String key = UUID.randomUUID().toString();
            mine.removeIf(m -> m.text().equalsIgnoreCase(t));
            mine.add(new Mine(t, key));
            actions.saveMine(new Gson().toJson(mine));
            message.setText("Enviado. Aparece na lista quando o programa do mestre gravar.");
            text.clear();
            actions.add(SafetyLimit.Kind.values()[kind.getSelectionModel().getSelectedIndex()], t, key);
            refresh();
        });
        HBox form = new HBox(6, kind, text, add);
        form.setAlignment(Pos.CENTER_LEFT);
        message.setWrapText(true);
        message.getStyleClass().add("label-muted");
        ScrollPane scroll = new ScrollPane(list);
        scroll.setFitToWidth(true);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        VBox root = new VBox(10, intro, form, message, scroll);
        root.setPadding(new Insets(14));
        stage.setScene(new Scene(root, 620, 460));
        refresh();
    }

    public Stage getStage() {
        return stage;
    }

    public void show() {
        refresh();
        stage.show();
        stage.toFront();
    }

    /** A lista mudou (o que a pessoa esta escrevendo continua). */
    public void refresh() {
        add.setDisable(!actions.canWrite());
        if (!actions.canWrite()) message.setText("Pra escrever, entre na mesa com o mestre online.");
        List<Node> rows = new ArrayList<>();
        SafetyLimit.Kind last = null;
        for (SafetyLimit l : actions.limits()) {
            if (l.getKind() != last) {
                last = l.getKind();
                Label title = new Label(KINDS[last.ordinal()]);
                title.getStyleClass().add("label-section");
                rows.add(title);
            }
            Label text = new Label(l.getText());
            text.setWrapText(true);
            text.getStyleClass().add("limit-text");
            HBox.setHgrow(text, Priority.ALWAYS);
            text.setMaxWidth(Double.MAX_VALUE);
            HBox row = new HBox(8, text);
            row.setAlignment(Pos.CENTER_LEFT);
            Mine own = mine.stream().filter(m -> m.text().equalsIgnoreCase(l.getText())).findFirst().orElse(null);
            if (actions.canWrite() && (own != null || actions.canRemoveAny())) {
                Button del = new Button("Tirar");
                del.getStyleClass().addAll("button-flat", "limit-remove");
                del.setMinWidth(Region.USE_PREF_SIZE);
                del.setOnAction(e -> {
                    // o mestre tira por fora da chave: assim o botao dele e igual em todos e nao entrega os seus
                    if (actions.canRemoveAny()) actions.removeAny(l);
                    else actions.removeMine(own.key());
                    refresh();
                });
                row.getChildren().add(del);
            }
            rows.add(row);
        }
        if (rows.isEmpty()) rows.add(muted("Nenhum limite ainda."));
        list.getChildren().setAll(rows);
    }

    private static Label muted(String text) {
        Label l = new Label(text);
        l.setWrapText(true);
        l.setMinHeight(Region.USE_PREF_SIZE);
        l.getStyleClass().add("label-muted");
        return l;
    }
}
