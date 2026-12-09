package com.vttcaseiro.view;

import com.vttcaseiro.app.LogEntry;
import javafx.geometry.Insets;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * Uma linha do chat. Rolagens mostram o total em destaque, marcam critico
 * (20 natural) e falha critica (1 natural), e tem menu de botao direito
 * pra aplicar o total como dano/cura no token selecionado no mapa -- o
 * atalho "rolou o dano, aplica no goblin" que mestre usa toda hora.
 */
public class ChatListCell extends ListCell<LogEntry> {

    /** Enquete pra desenhar: pergunta, opcoes, votos de cada uma e o meu voto (null = nao votei). */
    public record PollView(String question, java.util.List<String> options, java.util.List<Integer> counts, Integer myVote) {
    }

    /** O que o chat pede pro resto do programa. */
    public interface ChatActions {
        /** multiplier: 1 = normal, 0.5 = resistencia, 2 = vulnerabilidade. */
        void applyToSelectedToken(int total, double multiplier, boolean heal);

        /** Mesmo, nos tokens mirados (o texto da rolagem da o tipo de dano). */
        default void applyToTargets(int total, double multiplier, boolean heal, String rollText) {
        }

        /** Texto do botao "Rolar dano" se esta rolagem for um ataque meu com dano conhecido (null = sem botao). */
        default String followUpButton(LogEntry entry) {
            return null;
        }

        /** Rola o dano do ataque desta rolagem (dobrado se foi critico). */
        default void followUp(LogEntry entry) {
        }

        /** Imagem de um asset (null = ainda nao chegou pela rede). */
        default javafx.scene.image.Image chatImage(String assetId) {
            return null;
        }

        /** Retrato do personagem de quem escreveu ("Lyra", "Lyra (Ana)" ou o nome do jogador); null = sem retrato. */
        default javafx.scene.image.Image portraitFor(String author) {
            return null;
        }

        /** Abre a imagem grande. */
        default void openImage(String assetId) {
        }

        /** Salva a imagem num arquivo. */
        default void saveImage(String assetId) {
        }

        /** Enquete desta linha (null = nao e enquete). */
        default PollView pollFor(LogEntry entry) {
            return null;
        }

        /** Votar na opcao {@code option} da enquete desta linha. */
        default void vote(LogEntry entry, int option) {
        }

        /** Esta linha (dano/cura aplicado) pode ser desfeita? Devolve o que fazer, ou null. */
        default Runnable undoFor(LogEntry entry) {
            return null;
        }

        /** Reacoes desta linha: emoji -> quem reagiu (vazio = nenhuma). */
        default java.util.Map<String, java.util.Set<String>> reactionsOf(LogEntry entry) {
            return java.util.Map.of();
        }

        /** Da pra reagir nesta linha (veio da mesa online, com id)? */
        default boolean canReact(LogEntry entry) {
            return false;
        }

        /** Poe ou tira a minha reacao. */
        default void react(LogEntry entry, String emoji) {
        }

        /** Eu ja reagi com este emoji? */
        default boolean reactedByMe(LogEntry entry, String emoji) {
            return false;
        }

        /** Guarda a imagem do chat nas minhas figurinhas. */
        default void saveSticker(String assetId) {
        }

        /** Guarda o GIF do chat nos meus GIFs. */
        default void saveGif(String assetId) {
        }

        /** A imagem e um GIF? */
        default boolean isGif(String assetId) {
            return false;
        }

        /** Itens do botao direito pra esta mensagem (responder, editar, apagar, fixar). */
        default java.util.List<MenuItem> messageMenu(LogEntry entry) {
            return java.util.List.of();
        }

        /** As mensagens novas (que chegaram enquanto eu estava fora) comecam nesta linha? */
        default boolean unreadStartsAt(LogEntry entry) {
            return false;
        }

        /** Rola o chat ate a mensagem com esta id. */
        default void jumpTo(String chatId) {
        }
    }

    private final ChatActions actions;

    public ChatListCell() {
        this(null);
    }

    public ChatListCell(ChatActions actions) {
        this.actions = actions;
        // Sem isto a celula cresce ate o tamanho do texto numa linha so: o
        // texto nao quebra e aparece rolagem lateral cortando a mensagem.
        setPrefWidth(0);
    }

    private static String colorFor(LogEntry.Type type) {
        return switch (type) {
            case ROLL -> "#E8A23E";
            case CHAT -> "#5B8DEF";
            case DAMAGE -> "#D9544C";
            case HEAL -> "#3FBE6E";
            case ERROR -> "#D9544C";
            case SYSTEM -> "#7D6A58";
        };
    }

    private static String prefixFor(LogEntry.Type type) {
        return switch (type) {
            case ROLL -> "Rolagem";
            case CHAT -> "Chat";
            case DAMAGE -> "Dano";
            case HEAL -> "Cura";
            case ERROR -> "Erro";
            case SYSTEM -> "Sistema";
        };
    }

    @Override
    protected void updateItem(LogEntry entry, boolean empty) {
        super.updateItem(entry, empty);
        setPadding(Insets.EMPTY);
        setGraphic(null);
        setText(null);
        setContextMenu(null);
        if (empty || entry == null) {
            return;
        }

        String barColor = entry.isCriticalHit() ? "#3FBE6E" : entry.isCriticalFail() ? "#D9544C" : colorFor(entry.type());
        Region bar = new Region();
        bar.setPrefWidth(3);
        bar.setMaxWidth(3);
        bar.setStyle("-fx-background-color: " + barColor + "; -fx-background-radius: 2;");
        HBox.setHgrow(bar, Priority.NEVER);

        if (entry.isPrivate()) barColor = "#9B6BDF";
        bar.setStyle("-fx-background-color: " + barColor + "; -fx-background-radius: 2;");
        String who = entry.author() != null ? entry.author() : prefixFor(entry.type());
        Label meta = new Label(entry.isPrivate() ? who + "  •  " + entry.privacy() : who);
        meta.getStyleClass().add("chat-entry-meta");
        if (entry.isPrivate()) meta.setStyle("-fx-text-fill: #B79BEA; -fx-font-style: italic;");
        else if (entry.author() != null) {
            String nameColor = com.vttcaseiro.net.NetMessage.validColor(nameColors.apply(entry.author()));
            if (nameColor != null) meta.setStyle("-fx-text-fill: " + nameColor + "; -fx-font-weight: bold;");
        }

        String emote = entry.type() == LogEntry.Type.CHAT ? com.vttcaseiro.dice.InlineRolls.emote(entry.text()) : null;
        javafx.scene.Node text = richText(emote != null ? who + " " + emote : entry.text(), emote != null,
                entry.type() == LogEntry.Type.CHAT);
        if (text instanceof javafx.scene.text.TextFlow flow) {
            // TextFlow nao quebra linha sozinho dentro da lista: largura = a da celula
            flow.prefWidthProperty().bind(widthProperty().subtract(34));
        }

        VBox textBox = new VBox(1, meta, text);
        if (entry.isReply()) {
            Label quote = new Label("↪ " + entry.replyAuthor() + ": " + (entry.replyText() == null ? "" : entry.replyText()));
            quote.getStyleClass().addAll("chat-reply-quote", com.vttcaseiro.app.I18n.SKIP);
            quote.setWrapText(true);
            quote.setMaxWidth(Double.MAX_VALUE);
            quote.setCursor(javafx.scene.Cursor.HAND);
            quote.setTooltip(new javafx.scene.control.Tooltip("Clique pra ir até a mensagem respondida"));
            quote.setOnMouseClicked(e -> {
                if (actions != null) actions.jumpTo(entry.replyId());
            });
            textBox.getChildren().add(1, quote);
        }
        if (entry.edited()) {
            Label edited = new Label("(editada)");
            edited.getStyleClass().add("chat-edited");
            textBox.getChildren().add(edited);
        }
        // o que a pessoa escreveu (e o nome dela) nao passa pela traducao do programa
        if (entry.type() == LogEntry.Type.CHAT) text.getStyleClass().add(com.vttcaseiro.app.I18n.SKIP);
        if (entry.author() != null) meta.getStyleClass().add(com.vttcaseiro.app.I18n.SKIP);
        if (entry.hasImage()) {
            if (entry.text() == null || entry.text().isBlank()) {
                text.setVisible(false);
                text.setManaged(false);
            }
            textBox.getChildren().add(imageNode(entry.imageAssetId(), entry.sticker()));
        }
        if (emote != null) {
            // "/me saca a espada" -> "Ana saca a espada", sem cabecalho
            meta.setVisible(false);
            meta.setManaged(false);
        }
        if (entry.total() != null) {
            HBox totalRow = new HBox(8);
            Label total = new Label(String.valueOf(entry.total()));
            total.getStyleClass().add("roll-total");
            total.setStyle("-fx-text-fill: " + barColor + "; -fx-border-color: " + barColor + "88;");
            totalRow.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            totalRow.getChildren().add(total);
            if (entry.isCriticalHit()) totalRow.getChildren().add(badge("CRÍTICO!", "#3FBE6E"));
            if (entry.isCriticalFail()) totalRow.getChildren().add(badge("FALHA CRÍTICA", "#D9544C"));
            textBox.getChildren().add(totalRow);
            if (actions != null) {
                setContextMenu(buildMenu(entry.total(), entry.text()));
                String follow = actions.followUpButton(entry);
                if (follow != null) {
                    javafx.scene.control.Button dmg = chip(follow, "Rola o dano deste ataque" + (entry.isCriticalHit()
                            ? " com os dados dobrados (crítico)" : ""), () -> actions.followUp(entry));
                    dmg.getStyleClass().add("roll-chip-primary");
                    textBox.getChildren().add(new HBox(4, dmg));
                }
                if (entry.naturalD20() == null && entry.type() == LogEntry.Type.ROLL) {
                    // rolagem que nao e d20 (dano, cura): botoes rapidos a vista
                    int t = entry.total();
                    HBox quick = new HBox(4,
                            chip("Dano nos alvos", "Aplica " + t + " de dano nos tokens mirados",
                                    () -> actions.applyToTargets(t, 1, false, entry.text())),
                            chip("Metade", "Aplica " + (t / 2) + " (resistência / passou na salvaguarda)",
                                    () -> actions.applyToTargets(t, 0.5, false, entry.text())),
                            chip("Curar", "Cura " + t + " nos tokens mirados",
                                    () -> actions.applyToTargets(t, 1, true, entry.text())));
                    textBox.getChildren().add(quick);
                }
            }
        }
        PollView poll = actions == null ? null : actions.pollFor(entry);
        if (poll != null) {
            textBox.getChildren().removeIf(n -> n != meta);
            Label q = new Label(poll.question().isBlank() ? "Enquete" : poll.question());
            q.setWrapText(true);
            q.setStyle("-fx-font-weight: bold;");
            VBox opts = new VBox(4);
            int total = poll.counts().stream().mapToInt(Integer::intValue).sum();
            for (int i = 0; i < poll.options().size(); i++) {
                int idx = i;
                int n = i < poll.counts().size() ? poll.counts().get(i) : 0;
                boolean mine = poll.myVote() != null && poll.myVote() == i;
                javafx.scene.control.Button b = new javafx.scene.control.Button((mine ? "✓ " : "") + poll.options().get(i)
                        + "   " + n + (n == 1 ? " voto" : " votos"));
                b.setMaxWidth(Double.MAX_VALUE);
                b.getStyleClass().add("roll-chip");
                if (mine) b.getStyleClass().add("roll-chip-primary");
                double pct = total == 0 ? 0 : (double) n / total;
                b.setStyle("-fx-background-color: linear-gradient(to right, -c-accent-deep " + (pct * 100) + "%, -c-raised "
                        + (pct * 100) + "%);");
                b.setOnAction(e -> actions.vote(entry, idx));
                opts.getChildren().add(b);
            }
            Label hint = new Label(total + (total == 1 ? " voto" : " votos") + " · clique pra votar (dá pra trocar)");
            hint.getStyleClass().add("label-muted");
            textBox.getChildren().addAll(q, opts, hint);
        }
        Runnable undo = actions == null ? null : actions.undoFor(entry);
        if (undo != null) {
            javafx.scene.control.Button back = chip("Desfazer", "Volta os PV de antes nesses tokens", undo);
            textBox.getChildren().add(new HBox(4, back));
        }
        if (actions != null) {
            java.util.Map<String, java.util.Set<String>> reactions = actions.reactionsOf(entry);
            if (!reactions.isEmpty()) {
                HBox chips = new HBox(4);
                for (var r : reactions.entrySet()) {
                    if (r.getValue().isEmpty()) continue;
                    javafx.scene.control.Button b = chip(r.getKey() + " " + r.getValue().size(), String.join(", ", r.getValue()),
                            () -> actions.react(entry, r.getKey()));
                    b.getStyleClass().add("chat-reaction");
                    if (actions.reactedByMe(entry, r.getKey())) b.getStyleClass().add("roll-chip-primary");
                    chips.getChildren().add(b);
                }
                if (!chips.getChildren().isEmpty()) textBox.getChildren().add(chips);
            }
            java.util.List<MenuItem> own = actions.messageMenu(entry);
            if (!own.isEmpty()) {
                ContextMenu menu = getContextMenu() != null ? getContextMenu() : new ContextMenu();
                if (!menu.getItems().isEmpty()) menu.getItems().add(0, new SeparatorMenuItem());
                menu.getItems().addAll(0, own);
                setContextMenu(menu);
            }
            if (actions.canReact(entry)) {
                ContextMenu menu = getContextMenu() != null ? getContextMenu() : new ContextMenu();
                if (!menu.getItems().isEmpty()) menu.getItems().add(0, new SeparatorMenuItem());
                menu.getItems().add(0, reactionItem(entry));
                setContextMenu(menu);
            }
        }
        HBox.setHgrow(textBox, Priority.ALWAYS);

        HBox row = new HBox(8, bar, textBox);
        if (actions != null && entry.author() != null && entry.type() != LogEntry.Type.SYSTEM) {
            javafx.scene.image.Image portrait = actions.portraitFor(entry.author());
            if (portrait != null) {
                javafx.scene.image.ImageView face = new javafx.scene.image.ImageView(portrait);
                face.setFitWidth(28);
                face.setFitHeight(28);
                face.setPreserveRatio(false);
                face.setSmooth(true);
                face.setClip(new javafx.scene.shape.Circle(14, 14, 14));
                row.getChildren().add(1, face);
                if (text instanceof javafx.scene.text.TextFlow flow) flow.prefWidthProperty().bind(widthProperty().subtract(70));
            }
        }
        row.getStyleClass().add("chat-entry");
        if (entry.total() != null) row.getStyleClass().add("chat-roll-card");
        if (emote != null) row.getStyleClass().add("chat-entry-emote");
        if (entry.isPrivate()) row.getStyleClass().add("chat-entry-private");
        if (entry.type() == LogEntry.Type.SYSTEM && entry.total() == null) {
            // Avisos do sistema ("Turno de...", "Ficha salva") ficam discretos
            // pra nao competir com as rolagens.
            row.getStyleClass().add("chat-entry-system");
            meta.setVisible(false);
            meta.setManaged(false);
        }

        if (actions != null && actions.unreadStartsAt(entry)) {
            Label line = new Label("mensagens novas");
            line.getStyleClass().add("chat-unread-line");
            line.setMaxWidth(Double.MAX_VALUE);
            setGraphic(new VBox(2, line, row));
            return;
        }
        setGraphic(row);
    }

    /** Largura maxima da miniatura no chat. */
    static final double THUMB_WIDTH = 240;
    static final double THUMB_HEIGHT = 200;

    /** Linha de emojis no topo do menu de botao direito: um clique reage. */
    private javafx.scene.control.CustomMenuItem reactionItem(LogEntry entry) {
        HBox emojis = new HBox(2);
        javafx.scene.control.CustomMenuItem item = new javafx.scene.control.CustomMenuItem(emojis, true);
        for (String emoji : com.vttcaseiro.net.NetMessage.REACTIONS) {
            javafx.scene.control.Button b = new javafx.scene.control.Button(emoji);
            b.getStyleClass().add("chat-reaction-pick");
            b.setFocusTraversable(false);
            b.setOnAction(e -> {
                actions.react(entry, emoji);
                if (getContextMenu() != null) getContextMenu().hide();
            });
            emojis.getChildren().add(b);
        }
        return item;
    }

    /** Lado da figurinha no chat. */
    static final double STICKER_SIDE = 150;

    private javafx.scene.Node imageNode(String assetId, boolean sticker) {
        javafx.scene.image.Image img = actions == null ? null : actions.chatImage(assetId);
        if (img == null || img.isError()) {
            Label wait = new Label(img != null && img.isError() ? "(imagem não pôde ser aberta)" : "(recebendo imagem...)");
            wait.getStyleClass().add("label-muted");
            return wait;
        }
        javafx.scene.image.ImageView view = new javafx.scene.image.ImageView(img);
        view.setPreserveRatio(true);
        view.setSmooth(true);
        double w = img.getWidth() > 0 ? img.getWidth() : THUMB_WIDTH;
        double h = img.getHeight() > 0 ? img.getHeight() : THUMB_HEIGHT;
        double scale = sticker ? Math.min(STICKER_SIDE / w, STICKER_SIDE / h)
                : Math.min(1, Math.min(THUMB_WIDTH / w, THUMB_HEIGHT / h));
        view.setFitWidth(w * scale);
        view.setFitHeight(h * scale);
        view.setCursor(javafx.scene.Cursor.HAND);
        view.getStyleClass().add(sticker ? "chat-sticker" : "chat-image");
        javafx.scene.control.Tooltip.install(view, new javafx.scene.control.Tooltip("Clique para ver grande; botão direito para salvar"));
        view.setOnMouseClicked(e -> {
            if (e.getButton() == javafx.scene.input.MouseButton.PRIMARY) actions.openImage(assetId);
        });
        ContextMenu menu = new ContextMenu(item("Ver grande", () -> actions.openImage(assetId)),
                item("Salvar imagem...", () -> actions.saveImage(assetId)),
                item("Guardar nas minhas figurinhas", () -> actions.saveSticker(assetId)));
        if (actions.isGif(assetId)) menu.getItems().add(item("Guardar nos meus GIFs", () -> actions.saveGif(assetId)));
        view.setOnContextMenuRequested(e -> {
            menu.show(view, e.getScreenX(), e.getScreenY());
            e.consume();
        });
        return view;
    }

    public static void setTextLook(int size, String color) {
        ChatLook.set(size, color);
    }

    /** Cor do nome de quem escreveu (escolhida por cada jogador); null = a do tema. */
    private static volatile java.util.function.Function<String, String> nameColors = a -> null;

    public static void setNameColors(java.util.function.Function<String, String> lookup) {
        nameColors = lookup == null ? a -> null : lookup;
    }

    private static String textStyle(boolean label, boolean ownColor) {
        return ChatLook.textStyle(label, ownColor);
    }

    /** Nomes de magia e condicao que viram link no chat (null = sem links). */
    private static volatile ChatLinks links;

    public static void setLinks(ChatLinks l) {
        links = l;
    }

    /** Texto do chat com as rolagens [[...]] em destaque (total grande, conta no tooltip) e magias/condicoes clicaveis. */
    static javafx.scene.Node richText(String raw, boolean emote) {
        return richText(raw, emote, false);
    }

    /** Falas entre aspas / depois de travessao em outra cor (so mensagem de chat; opcao "chat.falas"). */
    private static volatile boolean speechOn = true;

    public static void setSpeechHighlight(boolean on) {
        speechOn = on;
    }

    static javafx.scene.Node richText(String raw, boolean emote, boolean chat) {
        java.util.List<com.vttcaseiro.dice.InlineRolls.Part> parts = com.vttcaseiro.dice.InlineRolls.split(raw);
        ChatLinks l = links;
        boolean anyLink = l != null && raw != null && l.hasLink(raw);
        boolean speech = chat && !emote && speechOn && SpeechSplit.hasSpeech(raw);
        if (!emote && !anyLink && !speech && parts.size() <= 1 && (parts.isEmpty() || !parts.get(0).isRoll())) {
            Label text = new Label(raw);
            text.getStyleClass().add("chat-entry-text");
            text.setStyle(textStyle(true, false));
            text.setWrapText(true);
            text.setMaxWidth(Double.MAX_VALUE);
            return text;
        }
        javafx.scene.text.TextFlow flow = new javafx.scene.text.TextFlow();
        flow.setMinWidth(0);
        for (com.vttcaseiro.dice.InlineRolls.Part p : parts) {
            if (p.isRoll()) {
                Label chipLabel = new Label(String.valueOf(p.total()));
                chipLabel.getStyleClass().add("inline-roll");
                javafx.scene.control.Tooltip.install(chipLabel, new javafx.scene.control.Tooltip(p.detail()));
                flow.getChildren().add(chipLabel);
                continue;
            }
            java.util.List<SpeechSplit.Piece> said = speech ? SpeechSplit.split(p.text())
                    : java.util.List.of(new SpeechSplit.Piece(p.text(), false));
            for (SpeechSplit.Piece sp : said) {
                java.util.List<ChatLinks.Piece> pieces = anyLink ? l.split(sp.text())
                        : java.util.List.of(new ChatLinks.Piece(sp.text(), null));
                for (ChatLinks.Piece piece : pieces) {
                    javafx.scene.text.Text t = new javafx.scene.text.Text(piece.text());
                    t.getStyleClass().add(emote ? "chat-emote-text" : "chat-flow-text");
                    if (sp.speech()) t.getStyleClass().add("chat-speech");
                    t.setStyle(textStyle(false, emote || piece.isLink() || sp.speech()));
                    if (piece.isLink()) {
                        t.getStyleClass().add("chat-link");
                        t.setUnderline(true);
                        t.setCursor(javafx.scene.Cursor.HAND);
                        javafx.scene.control.Tooltip.install(t, new javafx.scene.control.Tooltip(
                                com.vttcaseiro.app.I18n.tr("Clique pra ler") + ": " + piece.name()));
                        t.setOnMouseClicked(e -> {
                            if (e.getButton() == javafx.scene.input.MouseButton.PRIMARY) {
                                l.open(piece.name());
                                e.consume();
                            }
                        });
                    }
                    flow.getChildren().add(t);
                }
            }
        }
        return flow;
    }

    private static javafx.scene.control.Button chip(String text, String tip, Runnable action) {
        javafx.scene.control.Button b = new javafx.scene.control.Button(text);
        b.getStyleClass().add("roll-chip");
        b.setTooltip(new javafx.scene.control.Tooltip(tip));
        b.setOnAction(e -> action.run());
        b.setFocusTraversable(false);
        return b;
    }

    private static Label badge(String text, String color) {
        Label l = new Label(text);
        l.setStyle("-fx-background-color: " + color + "; -fx-text-fill: white; -fx-font-weight: bold;"
                + " -fx-font-size: 11px; -fx-padding: 1 6 1 6; -fx-background-radius: 8;");
        return l;
    }

    private ContextMenu buildMenu(int total, String text) {
        ContextMenu menu = new ContextMenu();
        menu.getItems().addAll(
                item("Aplicar " + total + " de dano nos ALVOS marcados", () -> actions.applyToTargets(total, 1, false, text)),
                item("Aplicar metade (" + (total / 2) + ") nos alvos", () -> actions.applyToTargets(total, 0.5, false, text)),
                item("Curar " + total + " nos alvos", () -> actions.applyToTargets(total, 1, true, text)),
                new SeparatorMenuItem(),
                item("Aplicar " + total + " de dano no token selecionado", () -> actions.applyToSelectedToken(total, 1, false)),
                item("Aplicar metade (" + (total / 2) + ") -- resistência / passou na salvaguarda",
                        () -> actions.applyToSelectedToken(total, 0.5, false)),
                item("Aplicar o dobro (" + (total * 2) + ") -- vulnerabilidade",
                        () -> actions.applyToSelectedToken(total, 2, false)),
                new SeparatorMenuItem(),
                item("Curar " + total + " no token selecionado", () -> actions.applyToSelectedToken(total, 1, true)));
        return menu;
    }

    private static MenuItem item(String text, Runnable action) {
        MenuItem item = new MenuItem(text);
        item.setOnAction(e -> action.run());
        return item;
    }
}
