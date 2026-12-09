package com.vttcaseiro.app;

import com.vttcaseiro.model.Handout;
import com.vttcaseiro.model.InvestigationBoard;
import com.vttcaseiro.model.InvestigationBoard.Card;
import com.vttcaseiro.model.InvestigationBoard.Link;
import com.vttcaseiro.model.InvestigationBoard.Op;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.text.Text;
import javafx.stage.Stage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Janela do quadro de investigacao dos jogadores: um mural de cortica onde o grupo prega pistas e liga com fios.
 * Conectado, cada mudanca vai pro servidor e volta pra todos; sem rede, fica so aqui. Quem guarda o quadro na mesa
 * e o mestre (ou quem joga sozinho), em quadro-investigacao.json.
 */
final class InvestigationBoardUi {
    static final String FILE = "quadro-investigacao.json";
    private static final double CARD_W = 180;
    private static final double BOARD_W = 3000;
    private static final double BOARD_H = 2000;

    private final Main ui;
    private InvestigationBoard board = new InvestigationBoard();
    private Stage window;
    private Pane canvas;
    private Label status;
    /** Cartao escolhido em "Ligar com outra pista": o proximo clique num cartao faz o fio. */
    private String linkingFrom;
    private final Map<String, VBox> cardNodes = new HashMap<>();

    InvestigationBoardUi(Main ui) {
        this.ui = ui;
    }

    // ------------------------------------------------------------------ guardar

    private Path file() {
        return ui.mesaRepository == null ? null : ui.mesaRepository.getRoot().resolve(FILE);
    }

    /** Sou eu que guardo o quadro na mesa? (mestre ou sozinho, na minha propria mesa) */
    private boolean keeper() {
        return (ui.networkService.isGm() || !ui.networkService.isConnected()) && ui.savesHere();
    }

    void load() {
        Path f = file();
        if (f == null || !Files.isRegularFile(f) || !keeper()) return;
        try {
            InvestigationBoard b = com.vttcaseiro.net.NetCodec.fromJson(Files.readString(f), InvestigationBoard.class);
            if (b != null) board = b.sanitize();
        } catch (IOException | RuntimeException ex) {
            ErrorLog.problem("ler o quadro de investigação", ex);
        }
    }

    private void save() {
        Path f = file();
        if (f == null || !keeper()) return;
        try {
            Path tmp = f.resolveSibling(FILE + ".tmp");
            Files.writeString(tmp, com.vttcaseiro.net.NetCodec.toJson(board));
            Files.move(tmp, f, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException | RuntimeException ex) {
            ErrorLog.problem("gravar o quadro de investigação", ex);
        }
    }

    /**
     * A conexao mudou. Mestre que acabou de hospedar devolve pro servidor o quadro guardado na mesa; jogador que
     * entrou espera o do servidor; desconectou, volta o quadro desta mesa.
     */
    void onConnectionChanged() {
        if (ui.networkService.isConnected()) {
            if (ui.networkService.isGm() && ui.networkService.getHostPort() > 0) {
                load();
                if (!board.getCards().isEmpty()) ui.networkService.sendBoardState(board);
            } else if (!ui.networkService.isGm() && stateConnection != ui.networkService.getConnectionCount()) {
                // o quadro da mesa pode ter chegado antes deste aviso: so limpa se ainda nao veio nada nesta conexao
                board = new InvestigationBoard();
            }
        } else {
            board = new InvestigationBoard();
            load();
        }
        redraw();
    }

    // ------------------------------------------------------------------ mudancas

    private boolean readOnly() {
        return ui.networkService.isConnected() && ui.networkService.isSpectator();
    }

    private void change(Op op) {
        if (readOnly()) return;
        if (ui.networkService.isConnected()) {
            ui.networkService.sendBoardOp(op); // volta do servidor pra todos (inclusive pra mim)
        } else if (board.apply(op, ui.networkService.getPlayerName())) {
            save();
            redraw();
        }
    }

    /** Em que conexao chegou o ultimo quadro inteiro da mesa (ver {@link #onConnectionChanged()}). */
    private int stateConnection = -1;

    void onRemoteState(InvestigationBoard b) {
        stateConnection = ui.networkService.getConnectionCount();
        board = b == null ? new InvestigationBoard() : b;
        save();
        redraw();
    }

    void onRemoteOp(Op op) {
        boolean isNew = op != null && "card".equals(op.type) && op.card != null && board.findCard(op.card.id) == null;
        if (board.apply(op, null)) {
            save();
            redraw();
            if (isNew && op.card.author != null && !op.card.author.equals(ui.networkService.getPlayerName())
                    && (window == null || !window.isShowing())) {
                ui.logEntries.add(LogEntry.system("📌 " + op.card.author + " pregou uma pista no quadro de investigação."));
            }
        }
    }

    // ------------------------------------------------------------------ janela

    void show() {
        if (window == null) build();
        redraw();
        window.show();
        window.toFront();
    }

    private void build() {
        canvas = new Pane();
        canvas.setPrefSize(BOARD_W, BOARD_H);
        canvas.setMinSize(BOARD_W, BOARD_H);
        canvas.setStyle("-fx-background-color: #9a7550; -fx-background-image: none;");
        canvas.setOnMouseClicked(e -> {
            if (e.getTarget() != canvas) return;
            if (linkingFrom != null) {
                linkingFrom = null;
                redraw();
                return;
            }
            if (e.getClickCount() == 2 && !readOnly()) newCard(e.getX(), e.getY());
        });
        ScrollPane scroll = new ScrollPane(canvas);
        scroll.setPannable(true);
        Button add = new Button("Nova pista", com.vttcaseiro.view.Icons.icon("add", 14));
        add.setOnAction(e -> newCard(scroll.getHvalue() * (BOARD_W - scroll.getViewportBounds().getWidth()) + 60,
                scroll.getVvalue() * (BOARD_H - scroll.getViewportBounds().getHeight()) + 60));
        Button page = new Button("Pregar página do Diário", com.vttcaseiro.view.Icons.icon("journal", 14));
        page.setOnAction(e -> pinPage(scroll.getHvalue() * (BOARD_W - scroll.getViewportBounds().getWidth()) + 80,
                scroll.getVvalue() * (BOARD_H - scroll.getViewportBounds().getHeight()) + 80));
        status = new Label();
        status.getStyleClass().add("label-muted");
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        HBox bar = new HBox(8, add, page, grow, status);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(8, 10, 8, 10));
        Label hint = new Label("Clique duplo no mural: pista nova. Arraste as pistas. Botão direito numa pista: editar, cor, "
                + "ligar com outra, apagar. Arraste o espaço vazio pra andar pelo mural.");
        hint.getStyleClass().add("label-muted");
        hint.setWrapText(true);
        hint.setPadding(new Insets(0, 10, 6, 10));
        VBox root = new VBox(bar, hint, scroll);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        window = new Stage();
        window.initOwner(ui.stage);
        window.setTitle("Quadro de investigação do grupo");
        Scene sc = new Scene(root, 1000, 680);
        sc.getStylesheets().add(getClass().getResource("/style.css").toExternalForm());
        window.setScene(sc);
        com.vttcaseiro.view.Icons.applyTo(window);
        WindowMemory.remember(window, "quadro");
        window.setOnHidden(e -> linkingFrom = null);
    }

    void redraw() {
        if (canvas == null) return;
        Platform.runLater(this::redrawNow);
    }

    private void redrawNow() {
        canvas.getChildren().clear();
        cardNodes.clear();
        List<javafx.scene.Node> cardsLayer = new ArrayList<>();
        for (Card c : board.getCards()) {
            VBox n = cardNode(c);
            cardNodes.put(c.id, n);
            cardsLayer.add(n);
        }
        for (Link l : board.getLinks()) {
            VBox a = cardNodes.get(l.from), b = cardNodes.get(l.to);
            if (a == null || b == null) continue;
            canvas.getChildren().addAll(linkNodes(l, a, b));
        }
        canvas.getChildren().addAll(cardsLayer);
        if (status != null) {
            status.setText(board.getCards().size() + " pistas · " + board.getLinks().size() + " fios"
                    + (readOnly() ? " · espectador: só olha" : "")
                    + (linkingFrom != null ? " · clique na pista pra ligar (clicar no mural cancela)" : ""));
        }
    }

    private VBox cardNode(Card c) {
        Label text = new Label(c.text.isBlank() ? "(sem texto)" : c.text);
        text.setWrapText(true);
        text.setMaxWidth(CARD_W - 20);
        text.setStyle("-fx-text-fill: #2a2118; -fx-font-size: 13px;");
        text.getStyleClass().add(I18n.SKIP);
        VBox box = new VBox(4);
        Circle pin = new Circle(6, Color.web("#c0392b"));
        pin.setStroke(Color.web("#5a1a12"));
        HBox pinRow = new HBox(pin);
        pinRow.setAlignment(Pos.CENTER);
        box.getChildren().add(pinRow);
        if (c.handoutId != null) {
            Label kind = new Label("📜 Página do Diário");
            kind.setStyle("-fx-text-fill: #5a4630; -fx-font-size: 10px; -fx-font-weight: bold;");
            box.getChildren().add(kind);
        }
        box.getChildren().add(text);
        if (c.author != null && !c.author.isBlank()) {
            Label by = new Label("— " + c.author);
            by.setStyle("-fx-text-fill: #6b5a48; -fx-font-size: 10px; -fx-font-style: italic;");
            by.getStyleClass().add(I18n.SKIP);
            box.getChildren().add(by);
        }
        box.setPadding(new Insets(4, 10, 10, 10));
        box.setPrefWidth(CARD_W);
        box.setMaxWidth(CARD_W);
        boolean picked = c.id.equals(linkingFrom);
        box.setStyle("-fx-background-color: " + c.color + "; -fx-background-radius: 3;"
                + "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.45), 8, 0.2, 2, 3);"
                + (picked ? "-fx-border-color: #c0392b; -fx-border-width: 3; -fx-border-radius: 3;" : ""));
        box.setLayoutX(c.x);
        box.setLayoutY(c.y);
        box.setRotate(((c.id.hashCode() % 5) - 2) * 0.8); // papel pregado meio torto
        box.setCursor(readOnly() ? Cursor.DEFAULT : Cursor.MOVE);
        double[] grab = new double[2];
        boolean[] moved = {false};
        box.setOnMousePressed(e -> {
            if (!e.isPrimaryButtonDown()) return;
            grab[0] = e.getSceneX() - box.getLayoutX();
            grab[1] = e.getSceneY() - box.getLayoutY();
            moved[0] = false;
            box.toFront();
            e.consume();
        });
        box.setOnMouseDragged(e -> {
            if (readOnly() || !e.isPrimaryButtonDown()) return;
            box.setLayoutX(Math.max(0, Math.min(BOARD_W - CARD_W, e.getSceneX() - grab[0])));
            box.setLayoutY(Math.max(0, Math.min(BOARD_H - 60, e.getSceneY() - grab[1])));
            moved[0] = true;
            e.consume();
        });
        box.setOnMouseReleased(e -> {
            if (!moved[0]) return;
            Card copy = copy(c);
            copy.x = box.getLayoutX();
            copy.y = box.getLayoutY();
            change(Op.card(copy));
            e.consume();
        });
        box.setOnMouseClicked(e -> {
            e.consume();
            if (moved[0]) return;
            if (linkingFrom != null && e.getButton() == javafx.scene.input.MouseButton.PRIMARY) {
                if (!linkingFrom.equals(c.id)) {
                    Link l = new Link();
                    l.from = linkingFrom;
                    l.to = c.id;
                    change(Op.link(l));
                }
                linkingFrom = null;
                redraw();
                return;
            }
            if (e.getClickCount() == 2) {
                if (c.handoutId != null) openPage(c.handoutId);
                else editText(c);
            }
        });
        box.setOnContextMenuRequested(e -> {
            cardMenu(c).show(box, e.getScreenX(), e.getScreenY());
            e.consume();
        });
        return box;
    }

    private List<javafx.scene.Node> linkNodes(Link l, VBox a, VBox b) {
        double ax = a.getLayoutX() + CARD_W / 2, ay = a.getLayoutY() + 8;
        double bx = b.getLayoutX() + CARD_W / 2, by = b.getLayoutY() + 8;
        Line line = new Line(ax, ay, bx, by);
        line.setStroke(Color.web("#b3261e"));
        line.setStrokeWidth(2.5);
        // o fio acompanha o cartao enquanto arrasta
        a.layoutXProperty().addListener((o, x, y) -> line.setStartX(a.getLayoutX() + CARD_W / 2));
        a.layoutYProperty().addListener((o, x, y) -> line.setStartY(a.getLayoutY() + 8));
        b.layoutXProperty().addListener((o, x, y) -> line.setEndX(b.getLayoutX() + CARD_W / 2));
        b.layoutYProperty().addListener((o, x, y) -> line.setEndY(b.getLayoutY() + 8));
        Line hit = new Line();
        hit.startXProperty().bind(line.startXProperty());
        hit.startYProperty().bind(line.startYProperty());
        hit.endXProperty().bind(line.endXProperty());
        hit.endYProperty().bind(line.endYProperty());
        hit.setStroke(Color.TRANSPARENT);
        hit.setStrokeWidth(12);
        hit.setCursor(Cursor.HAND);
        Tooltip.install(hit, new Tooltip(l.label.isBlank() ? "Fio (botão direito: escrever ou tirar)" : l.label));
        hit.setOnContextMenuRequested(e -> {
            if (readOnly()) return;
            MenuItem label = new MenuItem("Escrever no fio...");
            label.setOnAction(ev -> {
                TextInputDialog d = new TextInputDialog(l.label);
                d.initOwner(window);
                d.setTitle("Fio");
                d.setHeaderText("O que liga essas duas pistas?");
                d.setContentText("Texto:");
                d.showAndWait().ifPresent(t -> {
                    Link copy = new Link();
                    copy.id = l.id;
                    copy.from = l.from;
                    copy.to = l.to;
                    copy.label = t;
                    change(Op.link(copy));
                });
            });
            MenuItem cut = new MenuItem("Tirar o fio");
            cut.setOnAction(ev -> change(Op.removeLink(l.id)));
            new ContextMenu(label, cut).show(hit, e.getScreenX(), e.getScreenY());
            e.consume();
        });
        List<javafx.scene.Node> out = new ArrayList<>(List.of(line, hit));
        if (!l.label.isBlank()) {
            Text t = new Text(l.label);
            t.setStyle("-fx-font-size: 12px; -fx-font-weight: bold;");
            t.setFill(Color.web("#fff6e0"));
            t.setStroke(Color.web("#3a2a1a"));
            t.setStrokeWidth(0.4);
            t.xProperty().bind(line.startXProperty().add(line.endXProperty()).divide(2).subtract(t.getLayoutBounds().getWidth() / 2));
            t.yProperty().bind(line.startYProperty().add(line.endYProperty()).divide(2).subtract(4));
            t.setMouseTransparent(true);
            out.add(t);
        }
        return out;
    }

    private ContextMenu cardMenu(Card c) {
        ContextMenu m = new ContextMenu();
        if (c.handoutId != null) {
            MenuItem open = new MenuItem("Abrir a página do Diário");
            open.setOnAction(e -> openPage(c.handoutId));
            m.getItems().add(open);
        }
        if (readOnly()) return m;
        MenuItem edit = new MenuItem("Editar o texto...");
        edit.setOnAction(e -> editText(c));
        Menu color = new Menu("Cor");
        String[] names = {"Amarelo", "Rosa", "Azul", "Verde", "Branco"};
        for (int i = 0; i < InvestigationBoard.COLORS.size(); i++) {
            String hex = InvestigationBoard.COLORS.get(i);
            MenuItem it = new MenuItem(names[i], new Circle(6, Color.web(hex)));
            it.setOnAction(e -> {
                Card copy = copy(c);
                copy.color = hex;
                change(Op.card(copy));
            });
            color.getItems().add(it);
        }
        MenuItem link = new MenuItem("Ligar com outra pista...");
        link.setOnAction(e -> {
            linkingFrom = c.id;
            redraw();
        });
        MenuItem del = new MenuItem("Tirar do quadro");
        del.setOnAction(e -> change(Op.removeCard(c.id)));
        m.getItems().addAll(edit, color, link, new SeparatorMenuItem(), del);
        return m;
    }

    private static Card copy(Card c) {
        Card n = new Card();
        n.id = c.id;
        n.x = c.x;
        n.y = c.y;
        n.text = c.text;
        n.color = c.color;
        n.handoutId = c.handoutId;
        n.author = c.author;
        return n;
    }

    private void newCard(double x, double y) {
        if (readOnly()) return;
        String text = askText("Pista nova", "");
        if (text == null || text.isBlank()) return;
        Card c = new Card();
        c.x = Math.max(0, x - CARD_W / 2);
        c.y = Math.max(0, y - 20);
        c.text = text;
        change(Op.card(c));
    }

    private void editText(Card c) {
        if (readOnly()) return;
        String text = askText("Editar pista", c.text);
        if (text == null) return;
        Card copy = copy(c);
        copy.text = text;
        change(Op.card(copy));
    }

    private String askText(String title, String initial) {
        javafx.scene.control.Dialog<String> d = new javafx.scene.control.Dialog<>();
        d.initOwner(window);
        d.setTitle(title);
        d.setHeaderText("O que vocês descobriram? (até " + InvestigationBoard.MAX_TEXT + " letras)");
        TextArea area = new TextArea(initial);
        area.setWrapText(true);
        area.setPrefSize(360, 140);
        d.getDialogPane().setContent(area);
        d.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        d.setResultConverter(b -> b == javafx.scene.control.ButtonType.OK ? area.getText() : null);
        Platform.runLater(area::requestFocus);
        return d.showAndWait().orElse(null);
    }

    /** Paginas do Diario que eu posso pregar: as que eu vejo (o mestre so as ja reveladas, pra nao vazar titulo). */
    private List<Handout> pages() {
        List<Handout> out = new ArrayList<>();
        if (ui.networkService.isGm() || !ui.networkService.isConnected()) {
            for (Handout h : ui.handoutStore.load()) if (h.isRevealed() || !ui.networkService.isConnected()) out.add(h);
        } else {
            out.addAll(ui.receivedHandouts.values());
        }
        out.addAll(ui.groupNotes.values());
        return out;
    }

    private void pinPage(double x, double y) {
        if (readOnly()) return;
        List<Handout> pages = pages();
        if (pages.isEmpty()) {
            ui.showError("Nenhuma página do Diário pra pregar ainda.");
            return;
        }
        List<String> titles = new ArrayList<>();
        for (Handout h : pages) titles.add(h.getTitle());
        javafx.scene.control.ChoiceDialog<String> d = new javafx.scene.control.ChoiceDialog<>(titles.get(0), titles);
        d.initOwner(window);
        d.setTitle("Pregar página do Diário");
        d.setHeaderText("Qual página vai pro quadro? (clique duplo nela abre)");
        d.setContentText("Página:");
        d.showAndWait().ifPresent(t -> {
            Handout h = pages.get(titles.indexOf(t));
            Card c = new Card();
            c.x = x;
            c.y = y;
            c.text = h.getTitle();
            c.handoutId = h.getId();
            c.color = InvestigationBoard.COLORS.get(4);
            change(Op.card(c));
        });
    }

    private void openPage(String handoutId) {
        for (Handout h : pages()) {
            if (h.getId().equals(handoutId)) {
                ui.journalUi.openHandoutWindow(h);
                return;
            }
        }
        ui.showError("Essa página não está no seu Diário.");
    }
}
