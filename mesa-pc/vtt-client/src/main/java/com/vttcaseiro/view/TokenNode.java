package com.vttcaseiro.view;

import com.vttcaseiro.model.Condition;
import com.vttcaseiro.model.GridSettings;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.net.ImageCodec;
import com.vttcaseiro.service.ImageAssetService;
import javafx.geometry.Point2D;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Rectangle;

import java.io.File;
import java.util.List;

/**
 * Representacao visual de um TokenModel: imagem (ou um circulo vermelho se
 * a imagem nao carregar), nome embaixo, arrastavel com o mouse e com
 * encaixe na grade ao soltar.
 * <p>
 * O arrasto usa Parent.sceneToLocal() pra converter a posicao do mouse pro
 * espaco do token-layer, assim funciona certo mesmo com o mapa com zoom
 * (Group.scaleX/Y) aplicado em cima -- sem isso o token "escorregaria" mais
 * rapido ou mais devagar que o mouse dependendo do zoom.
 */
public class TokenNode extends StackPane {
    private final TokenModel model;
    private final GridSettings grid;
    private final ImageAssetService imageAssetService;
    private boolean snapToGrid = true;
    private java.util.function.Consumer<TokenModel> onMoved;
    private javafx.scene.shape.Shape highlightRing;

    private double pressParentX;
    private double pressParentY;
    private double pressLayoutX;
    private double pressLayoutY;

    public TokenNode(TokenModel model, GridSettings grid) {
        this(model, grid, null);
    }

    /**
     * @param imageAssetService usado pra resolver model.getImageAssetId()
     *   pra bytes de verdade (ver tryLoadImage) -- pode ser null (mesa
     *   sem ImageAssetStore por tras, ou chamador que nao quer essa
     *   resolucao), nesse caso cai direto pro imageData/imagePath, igual
     *   sempre foi.
     */
    public TokenNode(TokenModel model, GridSettings grid, ImageAssetService imageAssetService) {
        this(model, grid, imageAssetService, true);
    }

    /** @param canSeeHp false = esconde os numeros/barra de PV (monstro visto
     *   por um jogador): so aparece um aviso "Sangrando" abaixo de metade. */
    public TokenNode(TokenModel model, GridSettings grid, ImageAssetService imageAssetService, boolean canSeeHp) {
        this(model, grid, imageAssetService, canSeeHp, canSeeHp);
    }

    /** @param seesPrivateBars true = mostra tambem as barras extras marcadas "so mestre e dono". */
    public TokenNode(TokenModel model, GridSettings grid, ImageAssetService imageAssetService, boolean canSeeHp,
                     boolean seesPrivateBars) {
        this.model = model;
        this.seesPrivateBars = seesPrivateBars;
        this.grid = grid;
        this.imageAssetService = imageAssetService;
        this.canSeeHp = canSeeHp;
        buildVisual();
        setLayoutX(model.getX());
        setLayoutY(model.getY());
        installDragHandlers();
        setOnMouseEntered(e -> highlightRing.setVisible(true));
        setOnMouseExited(e -> highlightRing.setVisible(selected));
        tip = new Tooltip(tooltipText());
        tip.setWrapText(true);
        tip.setMaxWidth(420);
        Tooltip.install(this, tip);
    }

    private Tooltip tip;
    /** Tela vista pelos jogadores (TV, "ver como jogador"): mostra o nome pros jogadores no lugar do verdadeiro. */
    private boolean publicView;

    public void usePublicName() {
        if (!model.hasPublicName()) return;
        publicView = true;
        if (nameLabel != null) nameLabel.setText(model.getPublicName());
        if (tip != null) tip.setText(tooltipText());
    }

    private final boolean canSeeHp;
    private final boolean seesPrivateBars;
    private boolean selected;
    private javafx.scene.Group targetMarker;

    /** Mira (alvo do proximo ataque): circulo vermelho com marcas nas 4 direcoes. */
    private javafx.scene.Node flickerGlow;

    /** Brilho da luz que tremula (null = sem luz tremulando); o mapa anima todos juntos. */
    public javafx.scene.Node getFlickerGlow() {
        return flickerGlow;
    }

    private void addFlickerGlow(double w, double h) {
        int feet = model.getLightFeet() > 0 ? model.getLightFeet() : model.lightReachFeet();
        double fpc = grid.getFeetPerCell() <= 0 ? 5 : grid.getFeetPerCell();
        double r = Math.min(4000, feet / fpc * grid.getCellSize());
        if (r <= 0) return;
        javafx.scene.shape.Circle glow = new javafx.scene.shape.Circle(r);
        glow.setFill(new javafx.scene.paint.RadialGradient(0, 0, 0.5, 0.5, 0.5, true, javafx.scene.paint.CycleMethod.NO_CYCLE,
                new javafx.scene.paint.Stop(0, Color.web("#FFB347", 0.45)), new javafx.scene.paint.Stop(1, Color.web("#FF8C1A", 0))));
        glow.setMouseTransparent(true);
        glow.setManaged(false);
        glow.setLayoutX(w / 2);
        glow.setLayoutY(h / 2);
        flickerGlow = glow;
        getChildren().add(0, glow);
    }

    private javafx.scene.Node turnMarker;
    private javafx.animation.Animation turnPulse;

    /** Anel dourado pulsando: e a vez deste token no combate. */
    public void setTurn(boolean turn) {
        if (turn == (turnMarker != null)) return;
        if (!turn) {
            if (turnPulse != null) turnPulse.stop();
            getChildren().remove(turnMarker);
            turnMarker = null;
            turnPulse = null;
            return;
        }
        double w = grid.getCellSize() * model.getWidthCells(), h = grid.getCellSize() * model.getHeightCells();
        javafx.scene.shape.Circle glow = new javafx.scene.shape.Circle(Math.max(w, h) / 2 + 7);
        glow.setFill(Color.TRANSPARENT);
        glow.setStroke(Color.web("#F2C14E"));
        glow.setStrokeWidth(4);
        glow.setEffect(new javafx.scene.effect.DropShadow(14, Color.web("#F2C14E")));
        glow.setMouseTransparent(true);
        glow.setManaged(false);
        glow.setLayoutX(w / 2);
        glow.setLayoutY(h / 2);
        glow.getStyleClass().add("token-turn-marker");
        turnMarker = glow;
        getChildren().add(0, glow); // atras da imagem
        javafx.animation.ScaleTransition pulse = new javafx.animation.ScaleTransition(javafx.util.Duration.millis(900), glow);
        pulse.setFromX(0.94);
        pulse.setFromY(0.94);
        pulse.setToX(1.06);
        pulse.setToY(1.06);
        pulse.setAutoReverse(true);
        pulse.setCycleCount(javafx.animation.Animation.INDEFINITE);
        pulse.play();
        turnPulse = pulse;
    }

    public boolean isTurn() {
        return turnMarker != null;
    }

    public void setTargeted(boolean targeted) {
        if (targetMarker != null) targetMarker.setVisible(targeted);
    }

    public boolean isTargeted() {
        return targetMarker != null && targetMarker.isVisible();
    }
    private boolean draggable = true;
    private boolean dragging;

    public void setSelected(boolean selected) {
        this.selected = selected;
        highlightRing.setVisible(selected);
        highlightRing.setStroke(Color.web(selected ? "#FFCF7F" : "#E8A23E"));
        highlightRing.setStrokeWidth(selected ? 3 : 2);
        refreshNameVisible();
    }

    /** Opcao "nome so ao passar o mouse": o nome aparece com o mouse em cima ou com o token selecionado. */
    private static volatile boolean namesOnHover;

    public static void setNamesOnHover(boolean on) {
        namesOnHover = on;
    }

    public static boolean isNamesOnHover() {
        return namesOnHover;
    }

    private Label nameLabel;

    private void refreshNameVisible() {
        if (nameLabel != null) nameLabel.setVisible(!namesOnHover || selected || isHover());
    }

    /** false = token de outro jogador: nao arrasta (o servidor recusaria e
     * o token ficaria fora do lugar so nesta tela). */
    public void setDraggable(boolean draggable) {
        this.draggable = draggable;
        setCursor(draggable ? Cursor.HAND : Cursor.DEFAULT);
    }

    private String tooltipText() {
        StringBuilder sb = new StringBuilder(publicView ? model.getPublicName() : model.getName() == null ? "" : model.getName());
        if (model.hasPublicName() && !publicView) sb.append(NL).append("Jogadores veem: ").append(model.getPublicName());
        if (canSeeHp && model.getCurrentHp() != null) {
            sb.append(NL).append("PV: ").append(model.getCurrentHp());
            if (model.getMaxHp() != null) sb.append(" / ").append(model.getMaxHp());
            if (model.getTempHp() != null && model.getTempHp() > 0) sb.append(" (+").append(model.getTempHp()).append(" temp)");
        }
        for (com.vttcaseiro.model.TokenBar b : model.getBars()) {
            if (b.isShared() || seesPrivateBars) sb.append(NL).append(b.getName().isBlank() ? "Barra" : b.getName())
                    .append(": ").append(b.getValue()).append(" / ").append(b.getMax());
        }
        if (!model.getConditions().isEmpty()) {
            sb.append(NL).append("Condições:");
            for (String c : model.getConditions()) {
                try {
                    Condition cond = Condition.valueOf(c);
                    sb.append(NL).append("• ").append(cond.title()).append(": ").append(cond.rules());
                } catch (IllegalArgumentException ex) {
                    sb.append(NL).append("• ").append(c);
                }
            }
        }
        if (!model.getEffects().isEmpty()) sb.append(NL).append("Efeitos: ").append(String.join(", ", model.getEffects()));
        if (model.getInitiative() != null) sb.append(NL).append("Iniciativa: ").append(model.getInitiative());
        if (model.getCharacterSheetId() != null) sb.append(NL).append("(clique duplo abre a ficha)");
        String note = gmNotes == null ? null : gmNotes.apply(model.getId());
        if (note != null && !note.isBlank()) sb.append(NL).append(NL).append("Nota do mestre: ").append(note);
        return sb.toString();
    }

    /** Nota do mestre por id do token (so o mestre: pros jogadores devolve null). Nao vai pela rede. */
    private static java.util.function.Function<String, String> gmNotes;

    public static void setGmNotes(java.util.function.Function<String, String> lookup) {
        gmNotes = lookup;
    }

    private static final String NL = System.lineSeparator();

    public TokenModel getModel() {
        return model;
    }

    public void setSnapToGrid(boolean snapToGrid) {
        this.snapToGrid = snapToGrid;
    }

    /** Chamado (com o TokenModel ja atualizado) quando o jogador solta o
     * token depois de arrastar. A Fase 2 usa isso pra avisar a rede --
     * sem rede conectada, ninguem registra esse callback e nada muda. */
    public void setOnMoved(java.util.function.Consumer<TokenModel> onMoved) {
        this.onMoved = onMoved;
    }

    /** Pode soltar o token em {x, y}? false = volta pro lugar (ex.: parede no caminho). */
    private java.util.function.BiPredicate<TokenModel, double[]> moveGuard;

    public void setMoveGuard(java.util.function.BiPredicate<TokenModel, double[]> guard) {
        this.moveGuard = guard;
    }

    /** Recebe o token ja movido + a posicao ANTIGA {x, y} (pro desfazer). */
    private java.util.function.BiConsumer<TokenModel, double[]> onMovedFrom;

    public void setOnMovedFrom(java.util.function.BiConsumer<TokenModel, double[]> onMovedFrom) {
        this.onMovedFrom = onMovedFrom;
    }

    /** O formato num retangulo w x h, maior {@code grow} pixels de cada lado (anel de selecao). */
    static javafx.scene.shape.Shape shapeOf(String shape, double w, double h, double grow) {
        double W = w + grow * 2, H = h + grow * 2;
        if (TokenModel.CIRCLE.equals(shape)) {
            javafx.scene.shape.Ellipse e = new javafx.scene.shape.Ellipse(w / 2, h / 2, W / 2, H / 2);
            e.setManaged(false);
            return e;
        }
        double[] pts = TokenModel.outline(shape, W, H);
        if (pts == null) return new Rectangle(-grow, -grow, W, H);
        for (int i = 0; i < pts.length; i++) pts[i] -= grow;
        javafx.scene.shape.Polygon p = new javafx.scene.shape.Polygon(pts);
        p.setManaged(false);
        return p;
    }

    private void buildVisual() {
        double size = grid.getCellSize();
        double w = size * model.getWidthCells();
        double h = size * model.getHeightCells();
        setPrefSize(w, h);
        setMinSize(w, h);
        setMaxSize(w, h);

        String shape = model.getShape();
        boolean square = TokenModel.SQUARE.equals(shape);
        Image image = tryLoadImage(w, h);
        if (image != null) {
            ImageView imageView = new ImageView(image);
            imageView.setFitWidth(w);
            imageView.setFitHeight(h);
            imageView.setPreserveRatio(false);
            imageView.setRotate(model.getRotation()); // so a imagem gira; nome e barras ficam retos
            if (square) {
                getChildren().add(imageView);
            } else {
                // recorta no formato (o formato fica parado; a imagem gira dentro dele)
                javafx.scene.layout.Pane holder = new javafx.scene.layout.Pane(imageView);
                holder.setPrefSize(w, h);
                holder.setMinSize(w, h);
                holder.setMaxSize(w, h);
                holder.setClip(shapeOf(shape, w, h, 0));
                holder.setMouseTransparent(true);
                getChildren().add(holder);
            }
        } else {
            javafx.scene.Node silhouette = SilhouetteIcon.create(Math.min(w, h));
            silhouette.setRotate(model.getRotation());
            if (square) {
                getChildren().add(silhouette);
            } else {
                // sem imagem: o fundo da silhueta tambem fica no formato
                StackPane holder = new StackPane(silhouette);
                holder.setStyle("-fx-background-color: #45342A;"); // o formato todo com o fundo da silhueta
                holder.setPrefSize(w, h);
                holder.setMinSize(w, h);
                holder.setMaxSize(w, h);
                holder.setClip(shapeOf(shape, w, h, 0));
                holder.setMouseTransparent(true);
                getChildren().add(holder);
            }
        }
        if (!square) {
            // contorno fino: mostra o formato mesmo com imagem clara ou transparente
            javafx.scene.shape.Shape border = shapeOf(shape, w, h, 0);
            border.setFill(Color.TRANSPARENT);
            border.setStroke(Color.web("#000000", 0.55));
            border.setStrokeWidth(1.5);
            border.setMouseTransparent(true);
            getChildren().add(border);
        }

        // anel de destaque ao passar o mouse -- comeca invisivel, so aparece
        // via setOnMouseEntered/Exited (ver construtor). E um retangulo sem
        // preenchimento (so borda) do tamanho do token, levemente maior.
        if (square) {
            Rectangle ring = new Rectangle(w + 4, h + 4);
            ring.setArcWidth(6);
            ring.setArcHeight(6);
            highlightRing = ring;
        } else {
            highlightRing = shapeOf(shape, w, h, 2); // o anel segue o formato
        }
        highlightRing.setFill(Color.TRANSPARENT);
        highlightRing.setStroke(Color.web("#E8A23E"));
        highlightRing.setStrokeWidth(2);
        highlightRing.setVisible(false);
        highlightRing.setMouseTransparent(true);
        getChildren().add(highlightRing);

        targetMarker = new javafx.scene.Group();
        double r = Math.min(w, h) / 2 + 3;
        javafx.scene.shape.Circle ring = new javafx.scene.shape.Circle(0, 0, r);
        ring.setFill(Color.TRANSPARENT);
        ring.setStroke(Color.web("#E2483F"));
        ring.setStrokeWidth(2.5);
        ring.getStrokeDashArray().addAll(10.0, 5.0);
        targetMarker.getChildren().add(ring);
        for (int i = 0; i < 4; i++) {
            javafx.scene.shape.Line tick = new javafx.scene.shape.Line(0, -r - 6, 0, -r + 6);
            tick.setStroke(Color.web("#E2483F"));
            tick.setStrokeWidth(3);
            tick.setRotate(0);
            tick.getTransforms().add(new javafx.scene.transform.Rotate(90 * i, 0, 0));
            targetMarker.getChildren().add(tick);
        }
        targetMarker.setMouseTransparent(true);
        targetMarker.setManaged(false);
        targetMarker.setLayoutX(w / 2);
        targetMarker.setLayoutY(h / 2);
        targetMarker.setVisible(false);
        getChildren().add(targetMarker);

        if (model.isLightFlicker() && model.lightReachFeet() > 0) addFlickerGlow(w, h);

        Label label = new Label(model.getName());
        label.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE); // token pequeno (Miudo): o nome passa da borda em vez de cortar
        label.setTextFill(Color.WHITE);
        label.setStyle("-fx-background-color: rgba(0,0,0,0.65); -fx-padding: 1 4 1 4; -fx-background-radius: 4;");
        StackPane.setAlignment(label, Pos.BOTTOM_CENTER);
        label.setTranslateY(14);
        label.setMouseTransparent(true);
        getChildren().add(label);
        nameLabel = label;
        hoverProperty().addListener((o, a, b) -> refreshNameVisible());
        refreshNameVisible();

        javafx.scene.Node hpBar = canSeeHp ? buildHpBar(w) : buildBloodiedMarker();
        if (hpBar != null) {
            getChildren().add(hpBar);
        }
        javafx.scene.Node extraBars = buildExtraBars(w);
        if (extraBars != null) {
            getChildren().add(extraBars);
        }

        javafx.scene.Node effectsMarker = buildEffectsMarker();
        if (effectsMarker != null) {
            getChildren().add(effectsMarker);
        }

        if (model.hasCondition(Condition.UNCONSCIOUS)) {
            // Token caido fica apagado -- da pra ver de longe quem esta no chao.
            setOpacity(0.55);
        }
        if (model.hasCondition(Condition.INVISIBLE)) {
            // invisivel: so o mestre e o dono recebem o token; pra eles aparece meio transparente
            setOpacity(Math.min(getOpacity(), 0.45));
        }
        if (model.isHiddenFromPlayers()) {
            // So o mestre chega a ver este token (o servidor nem manda pros jogadores).
            setOpacity(0.45);
            Label hiddenBadge = new Label("OCULTO");
            hiddenBadge.setStyle("-fx-background-color: #000000CC; -fx-text-fill: -c-accent-text; -fx-font-size: 8px;"
                    + " -fx-font-weight: bold; -fx-padding: 0 3 0 3; -fx-background-radius: 3;");
            StackPane.setAlignment(hiddenBadge, Pos.CENTER);
            hiddenBadge.setMouseTransparent(true);
            getChildren().add(hiddenBadge);
        }

        javafx.scene.Node badges = buildConditionBadges();
        if (badges != null) {
            getChildren().add(badges);
        }

        // para onde olha: setinha na borda, na direcao marcada
        if (model.getFacingDegrees() != null) {
            double rr = Math.min(w, h) / 2;
            javafx.scene.shape.Polygon arrow = new javafx.scene.shape.Polygon(rr + 9, 0, rr - 1, -7, rr - 1, 7);
            arrow.setFill(Color.web("#FFCF7F"));
            arrow.setStroke(Color.web("#1B1411"));
            arrow.setStrokeWidth(1.2);
            javafx.scene.Group facing = new javafx.scene.Group(arrow);
            facing.setManaged(false);
            facing.setMouseTransparent(true);
            facing.setLayoutX(w / 2);
            facing.setLayoutY(h / 2);
            facing.getTransforms().add(new javafx.scene.transform.Rotate(model.getFacingDegrees(), 0, 0));
            getChildren().add(facing);
        }

        // altura: selo no canto de cima ("▲ 30 ft" voando, "▼ 10 ft" abaixo do chao)
        if (model.getElevationFeet() != 0) {
            int e = model.getElevationFeet();
            Label elevation = new Label((e > 0 ? "▲ " : "▼ ") + Distances.feetAndMeters(Math.abs(e)));
            elevation.setStyle("-fx-background-color: " + (e > 0 ? "#1F4E79E6" : "#5A3A1AE6") + "; -fx-text-fill: white;"
                    + " -fx-font-size: 9px; -fx-font-weight: bold; -fx-padding: 0 3 0 3; -fx-background-radius: 3;");
            StackPane.setAlignment(elevation, Pos.TOP_LEFT);
            elevation.setTranslateY(-10);
            elevation.setMouseTransparent(true);
            getChildren().add(elevation);
        }
        baseOpacity = getOpacity();
    }

    /** Opacidade de quando o token foi montado (caido, oculto). */
    private double baseOpacity = 1;

    /** Sentido sem enxergar (sentido sismico, tocha ao longe): aparece meio apagado. */
    public void setSensedOnly(boolean sensedOnly) {
        setOpacity(baseOpacity * (sensedOnly ? 0.6 : 1));
    }

    private static javafx.scene.Node statusIcon(javafx.scene.image.Image image) {
        javafx.scene.image.ImageView view = new javafx.scene.image.ImageView(image);
        view.setFitWidth(21);
        view.setFitHeight(21);
        view.setPreserveRatio(true);
        view.setSmooth(true);
        return view;
    }

    /** Selinhos coloridos (um circulo + 2 letras cada) pras condicoes
     * marcadas neste token (ver Condition e MapView.editConditions) --
     * mesma ideia do Roll20/Foundry, so que sem precisar de nenhum
     * icone/imagem externa. Fica no canto superior esquerdo, pra nao
     * disputar espaco com a barra de PV (centro) nem o nome (embaixo).
     * Devolve null se o token nao tiver nenhuma condicao marcada. */
    private javafx.scene.Node buildConditionBadges() {
        List<String> names = model.getConditions();
        List<String> markers = model.getMarkers();
        if ((names == null || names.isEmpty()) && markers.isEmpty()) {
            return null;
        }
        // quebra linha: varias condicoes num token pequeno nao viram uma fila que atravessa o mapa
        javafx.scene.layout.FlowPane row = new javafx.scene.layout.FlowPane(2, 2);
        row.setPrefWrapLength(92);
        row.setMaxSize(javafx.scene.layout.Region.USE_PREF_SIZE, javafx.scene.layout.Region.USE_PREF_SIZE);
        for (String name : names == null ? List.<String>of() : names) {
            Condition condition;
            try {
                condition = Condition.valueOf(name);
            } catch (IllegalArgumentException ex) {
                continue; // nome desconhecido (save de uma versao futura?) -- ignora
            }
            javafx.scene.image.Image icon = StatusIcons.get(StatusIcons.nameFor(condition));
            if (icon != null) {
                row.getChildren().add(statusIcon(icon));
                continue;
            }
            StackPane badge = new StackPane();
            Circle circle = new Circle(8, Color.web(condition.colorHex()));
            circle.setStroke(Color.web("#000000", 0.6));
            circle.setStrokeWidth(1);
            Label letters = new Label(condition.abbreviation());
            letters.setTextFill(Color.WHITE);
            letters.setStyle("-fx-font-size: 8px; -fx-font-weight: bold;");
            badge.getChildren().addAll(circle, letters);
            row.getChildren().add(badge);
        }
        for (String name : markers) {
            javafx.scene.image.Image icon = StatusIcons.get(name);
            if (icon != null) {
                row.getChildren().add(statusIcon(icon));
            } else {
                Label text = new Label(StatusIcons.label(name)); // sem a imagem: pelo menos o nome
                text.setStyle("-fx-font-size: 8px; -fx-background-color: rgba(0,0,0,0.75); -fx-text-fill: white;"
                        + " -fx-background-radius: 6; -fx-padding: 1 4 1 4;");
                row.getChildren().add(text);
            }
        }
        if (row.getChildren().isEmpty()) {
            return null;
        }
        StackPane.setAlignment(row, Pos.TOP_LEFT);
        row.setTranslateX(-4);
        row.setTranslateY(-10);
        row.setMouseTransparent(true);
        return row;
    }

    /** Barrinha de PV acima do token (so aparece se currentHp/maxHp
     * estiverem preenchidos) -- verde/laranja/vermelho pela porcentagem,
     * mesma convencao que Roll20/Foundry usam. */
    /** Pra quem nao ve o PV: so avisa quando esta abaixo da metade. */
    private javafx.scene.Node buildBloodiedMarker() {
        Integer current = model.getCurrentHp();
        Integer max = model.getMaxHp();
        if (current == null || max == null || max <= 0 || current * 2 > max) return null;
        Label label = new Label(current == 0 ? "Caído" : "Sangrando");
        label.setStyle("-fx-background-color: #D9544CDD; -fx-text-fill: white; -fx-font-size: 9px;"
                + " -fx-padding: 0 4 0 4; -fx-background-radius: 3;");
        StackPane.setAlignment(label, Pos.TOP_CENTER);
        label.setTranslateY(-10);
        label.setMouseTransparent(true);
        return label;
    }

    /** Efeitos livres (concentracao, exaustao, "Abencoado"...): um selo no
     * canto, com a lista no tooltip -- o texto inteiro nao cabe no token. */
    private javafx.scene.Node buildEffectsMarker() {
        java.util.List<String> effects = model.getEffects();
        if (effects.isEmpty()) return null;
        boolean concentrating = effects.stream().anyMatch(e -> e.startsWith("Concentrando"));
        Label label = new Label(concentrating ? "C" : "E" + (effects.size() > 1 ? effects.size() : ""));
        label.setStyle("-fx-background-color: " + (concentrating ? "#4F8FA8" : "#7A5CC9")
                + "; -fx-text-fill: white; -fx-font-size: 9px; -fx-font-weight: bold;"
                + " -fx-padding: 0 4 0 4; -fx-background-radius: 8;");
        StackPane.setAlignment(label, Pos.TOP_RIGHT);
        label.setTranslateX(6);
        label.setTranslateY(-10);
        label.setMouseTransparent(true);
        return label;
    }

    private javafx.scene.Node buildHpBar(double tokenWidth) {
        Integer current = model.getCurrentHp();
        Integer max = model.getMaxHp();
        if (current == null || max == null || max <= 0) {
            return null;
        }
        double pct = Math.max(0, Math.min(1.0, current / (double) max));
        double barWidth = Math.max(20, tokenWidth * 0.85);

        Rectangle background = new Rectangle(barWidth, 5, Color.web("#000000", 0.55));
        background.setArcWidth(3);
        background.setArcHeight(3);

        String fillColor = pct > 0.66 ? "#3FBE6E" : (pct > 0.33 ? "#E0963C" : "#D9544C");
        Rectangle fill = new Rectangle(barWidth * pct, 5, Color.web(fillColor));
        fill.setArcWidth(3);
        fill.setArcHeight(3);

        javafx.scene.layout.StackPane barStack = new javafx.scene.layout.StackPane(background, fill);
        StackPane.setAlignment(fill, Pos.CENTER_LEFT);
        if (model.getTempHp() != null && model.getTempHp() > 0) {
            double tempPct = Math.min(1.0, model.getTempHp() / (double) max);
            Rectangle temp = new Rectangle(barWidth * tempPct, 2, Color.web("#5B8DEF"));
            barStack.getChildren().add(temp);
            StackPane.setAlignment(temp, Pos.TOP_LEFT);
        }
        StackPane.setAlignment(barStack, Pos.TOP_CENTER);
        barStack.setTranslateY(-8);
        barStack.setMouseTransparent(true);
        return barStack;
    }

    /** Barras extras (ki, furia...), empilhadas logo abaixo da de PV, cada uma na sua cor. */
    private javafx.scene.Node buildExtraBars(double tokenWidth) {
        java.util.List<com.vttcaseiro.model.TokenBar> shown = new java.util.ArrayList<>();
        for (com.vttcaseiro.model.TokenBar b : model.getBars()) if (b.isShared() || seesPrivateBars) shown.add(b);
        if (shown.isEmpty()) return null;
        double barWidth = Math.max(20, tokenWidth * 0.85);
        javafx.scene.layout.VBox box = new javafx.scene.layout.VBox(1);
        box.setMaxWidth(barWidth);
        box.setMaxHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
        for (com.vttcaseiro.model.TokenBar b : shown) {
            double pct = b.getValue() / (double) b.getMax();
            Rectangle background = new Rectangle(barWidth, 4, Color.web("#000000", 0.55));
            Rectangle fill = new Rectangle(barWidth * pct, 4, Color.web(b.getColor()));
            StackPane one = new StackPane(background, fill);
            StackPane.setAlignment(fill, Pos.CENTER_LEFT);
            box.getChildren().add(one);
        }
        StackPane.setAlignment(box, Pos.TOP_CENTER);
        box.setTranslateY(-2);
        box.setMouseTransparent(true);
        return box;
    }

    /** Tenta abrir a imagem do token, na ordem: (1) imageAssetId resolvido
     * pelo ImageAssetStore da mesa (unica copia no disco, dedup por hash
     * -- ver ImageAssetService/ImageGalleryView); (2) os bytes embutidos
     * (model.getImageData(), ver com.vttcaseiro.net.ImageCodec) -- e o
     * que faz a imagem aparecer pra quem NAO e o dono do arquivo (outro
     * jogador conectado pela rede, ou um asset que chegou pela rede mas
     * ainda nao foi gravado localmente); (3) o caminho de arquivo local,
     * ultimo recurso pra token/mesa salvos antes do asset store existir.
     * Devolve null (sem lancar excecao) se nenhum dos tres der certo --
     * quem chama decide o que mostrar no lugar (a silhueta padrao). */
    private Image tryLoadImage(double w, double h) {
        // a imagem so precisa da resolucao da tela; token enorme (casa grande x muitas casas) nao vira textura gigante
        double big = Math.max(w, h);
        if (!Double.isFinite(big) || big <= 0) {
            w = 64;
            h = 64;
        } else if (big > 1024) {
            w = w * 1024 / big;
            h = h * 1024 / big;
        }
        if (imageAssetService != null && model.getImageAssetId() != null) {
            try {
                byte[] bytes = imageAssetService.readBytes(model.getImageAssetId());
                Image fromAsset = new Image(new java.io.ByteArrayInputStream(bytes), w, h, false, true);
                if (!fromAsset.isError()) {
                    return fromAsset;
                }
            } catch (java.io.IOException ignored) {
                // asset ainda nao chegou/nao existe localmente -- cai pros
                // outros dois jeitos abaixo, igual sempre foi antes disto existir.
            }
        }
        Image fromData = ImageCodec.decode(model.getImageData(), w, h);
        if (fromData != null) {
            return fromData;
        }
        String path = model.getImagePath();
        if (path == null || path.isBlank()) {
            return null;
        }
        try {
            Image candidate = new Image(new File(path).toURI().toString(), w, h, false, true);
            return candidate.isError() ? null : candidate;
        } catch (Exception ex) {
            return null;
        }
    }

    /** Avisado durante o arraste: {xInicial, yInicial, xAtual, yAtual}; null quando solta. */
    private java.util.function.BiConsumer<TokenModel, double[]> dragProgress;

    public void setDragProgress(java.util.function.BiConsumer<TokenModel, double[]> listener) {
        this.dragProgress = listener;
    }

    private void installDragHandlers() {
        setCursor(Cursor.HAND);
        setOnMousePressed(this::onPressed);
        setOnMouseDragged(this::onDragged);
        setOnMouseReleased(this::onReleased);
    }

    private void onPressed(MouseEvent e) {
        dragging = draggable && e.getButton() == javafx.scene.input.MouseButton.PRIMARY;
        if (!dragging) {
            e.consume();
            return;
        }
        Point2D p = getParent().sceneToLocal(e.getSceneX(), e.getSceneY());
        pressParentX = p.getX();
        pressParentY = p.getY();
        pressLayoutX = getLayoutX();
        pressLayoutY = getLayoutY();
        toFront();
        e.consume();
    }

    private void onDragged(MouseEvent e) {
        if (!dragging) {
            e.consume();
            return;
        }
        Point2D p = getParent().sceneToLocal(e.getSceneX(), e.getSceneY());
        double dx = p.getX() - pressParentX;
        double dy = p.getY() - pressParentY;
        setLayoutX(pressLayoutX + dx);
        setLayoutY(pressLayoutY + dy);
        if (dragProgress != null) {
            dragProgress.accept(model, new double[]{pressLayoutX, pressLayoutY, getLayoutX(), getLayoutY()});
        }
        e.consume();
    }

    private void onReleased(MouseEvent e) {
        if (!dragging) {
            e.consume();
            return;
        }
        dragging = false;
        if (dragProgress != null) dragProgress.accept(model, null);
        if (getLayoutX() == pressLayoutX && getLayoutY() == pressLayoutY) {
            e.consume();
            return; // so um clique: nao manda "mover" pela rede a toa
        }
        double finalX = getLayoutX();
        double finalY = getLayoutY();
        if (snapToGrid && grid.getCellSize() > 0) {
            double[] snapped = grid.snapTopLeft(finalX, finalY, model.getWidthCells());
            finalX = snapped[0];
            finalY = snapped[1];
            setLayoutX(finalX);
            setLayoutY(finalY);
        }
        if (moveGuard != null && !moveGuard.test(model, new double[]{finalX, finalY})) {
            setLayoutX(pressLayoutX);
            setLayoutY(pressLayoutY);
            e.consume();
            return;
        }
        double oldX = model.getX();
        double oldY = model.getY();
        model.setX(finalX);
        model.setY(finalY);
        if (onMovedFrom != null && (oldX != finalX || oldY != finalY)) {
            onMovedFrom.accept(model, new double[]{oldX, oldY});
        }
        if (onMoved != null) {
            onMoved.accept(model);
        }
        e.consume();
    }
}
