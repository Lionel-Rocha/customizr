package com.vttcaseiro.view;

import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.net.ImageCodec;
import com.vttcaseiro.service.ImageAssetService;
import javafx.geometry.Point2D;
import javafx.scene.Cursor;
import javafx.scene.Group;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.DragEvent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.Polygon;
import javafx.scene.shape.Rectangle;

import java.io.File;
import java.util.Optional;

/**
 * Mostra um SceneModel inteiro: imagem de fundo, grade por cima e os
 * tokens, com zoom (roda do mouse) e navegacao (arrastar com o botao
 * direito). Cada chamada a rebuildTokens() redesenha a lista de tokens do
 * zero a partir do modelo -- simples de entender, trocar por atualizacao
 * incremental depois se a performance pedir (nao deve pedir, pra poucos
 * tokens de uma mesa de RPG).
 */
public class MapView extends Pane {
    private static final double MIN_ZOOM = 0.04; // mapas-mundo grandes (Azgaar) cabem inteiros na tela
    private static final double MAX_ZOOM = 4.0;

    private final SceneModel scene;
    private final ImageAssetService imageAssetService;
    private final Group content = new Group();
    private final ImageView backgroundView = new ImageView();
    private final Canvas gridCanvas = new Canvas();
    private final Pane tokenLayer = new Pane();
    /** Neblina de guerra: preta pro jogador, meio transparente pro mestre. */
    private final Canvas fogCanvas = new Canvas();
    /** Tamanho do mapa em pixels "de mapa" (coordenadas dos tokens). Os Canvas podem ser menores (ver canvasScale). */
    private double mapW;
    private double mapH;
    /** Escala dos Canvas de grade/neblina: 1 ate CANVAS_MAX_SIDE; acima disso desenha reduzido e estica na tela. */
    private double canvasScale = 1.0;
    /** Lado maximo de um Canvas: cada um vira uma textura na placa de video (4096 x 4096 = 64 MB). */
    public static final double CANVAS_MAX_SIDE = 4096;
    /** Lado maximo do mapa em pixels (500 casas de 120 px). Acima disso ninguem joga e a visao fica pesada. */
    public static final double MAP_MAX_SIDE = 60000;
    /** Ultima imagem de fundo lida (por asset): trocar/ressincronizar a mesma cena nao decodifica de novo. */
    private static String lastBackgroundAsset;
    private static SafeImage.Loaded lastBackground;

    /**
     * Solta as texturas deste mapa (imagem de fundo, Canvas, imagens de objetos) na hora, sem esperar o coletor de
     * lixo: chame ao trocar de cena. Sem isso, o mapa velho e o novo ocupavam a memoria de video juntos e a placa
     * ficava sem espaco ("Texture ... is null").
     */
    public void release() {
        stopWeather();
        backgroundView.setImage(null);
        gridCanvas.setWidth(1);
        gridCanvas.setHeight(1);
        fogCanvas.setWidth(1);
        fogCanvas.setHeight(1);
        objectImageCache.clear();
        objectLayer.getChildren().clear();
        tokenLayer.getChildren().clear();
    }

    // ---------------- andares: so aparece (e so da pra mexer em) o que e do andar mostrado

    private int viewFloor;
    private String lastFloorAsset;
    private SafeImage.Loaded lastFloorImage;

    public int getViewFloor() {
        return viewFloor;
    }

    /** Mostra outro andar da cena. */
    public void setViewFloor(int floor) {
        int f = scene.knownFloor(floor);
        if (f == viewFloor) return;
        exploredByFloor.put(viewFloor, exploredCells);
        exploredCells = exploredByFloor.computeIfAbsent(f, k -> new java.util.HashSet<>());
        viewFloor = f;
        selectedToken = null;
        selectedIds.clear();
        loadBackgroundImage();
        redrawWalls();
        redrawZones();
        redrawObjects();
        redrawPins();
        redrawDrawings();
        rebuildTokens(); // (tambem a neblina, as auras e a visao)
        refreshSelection();
    }

    private <T extends com.vttcaseiro.model.OnFloor> java.util.List<T> here(java.util.List<T> all) {
        return scene.onFloor(all, viewFloor);
    }

    /** Imagem do andar mostrado ({@code base} = a da cena); null = sem imagem. */
    private SafeImage.Loaded floorImage(SafeImage.Loaded base) {
        if (viewFloor == 0) return base;
        String id = scene.findFloor(viewFloor).map(f -> f.imageAssetId).orElse(null);
        if (id == null || imageAssetService == null) return null;
        if (id.equals(lastFloorAsset) && lastFloorImage != null) return lastFloorImage;
        try {
            lastFloorImage = SafeImage.read(imageAssetService.readBytes(id));
            lastFloorAsset = id;
            return lastFloorImage;
        } catch (java.io.IOException | RuntimeException ex) {
            return null; // ainda chegando pela rede
        }
    }

    /** A imagem de fundo desta cena acabou de chegar pela rede (ou mudou): redesenha o mapa com ela. */
    public void backgroundArrived(String assetId) {
        if (assetId != null && viewFloor != 0
                && scene.findFloor(viewFloor).map(f -> assetId.equals(f.imageAssetId)).orElse(false)) {
            lastFloorAsset = null;
            loadBackgroundImage();
            redrawFog();
            return;
        }
        if (assetId == null || !assetId.equals(scene.getBackgroundImageAssetId())) return;
        if (assetId.equals(lastBackgroundAsset)) {
            lastBackgroundAsset = null; // a versao em cache pode ser de antes do arquivo existir
            lastBackground = null;
        }
        loadBackgroundImage();
        redrawFog();
    }

    /** Tamanho original da imagem de fundo (ela pode ter sido carregada reduzida, ver SafeImage). */
    private double bgNativeW;
    private double bgNativeH;
    /** null = ferramenta desligada; true = revelar; false = cobrir. */
    private Boolean fogTool;
    private double fogStartX;
    private double fogStartY;
    private final Rectangle fogPreview = new Rectangle();

    /** Quem recebe o retangulo de casas da ferramenta de neblina. */
    public interface FogEditHandler {
        void edit(int c0, int r0, int c1, int r1, boolean reveal);
    }

    private FogEditHandler fogEditHandler;

    private double zoom = 1.0;
    private double panStartSceneX;
    private double panStartSceneY;
    private double panStartTranslateX;
    private double panStartTranslateY;
    private java.util.function.Consumer<TokenModel> tokenMoveListener;
    private CharacterDropHandler characterDropHandler;

    /** Regua de medicao (Fase 3): clique-e-arraste no mapa vazio (com
     * {@link #setMeasuring} ativado) desenha uma linha e mostra a
     * distancia em pes, usando GridSettings.feetPerCell -- so uma
     * ferramenta visual local desta janela, nao sincroniza pela rede
     * (ver HANDOFF.md). */
    private boolean measuring;
    private double measureStartX;
    private double measureStartY;
    private final Line measureLine = new Line();
    private final Label measureLabel = new Label();
    /** Regua com paradas (Espaco durante a medicao): trechos ja medidos e quantas casas somam. */
    private final java.util.List<double[]> measureWaypoints = new java.util.ArrayList<>();
    private final javafx.scene.shape.Polyline measurePath = new javafx.scene.shape.Polyline();
    private long measureWaypointCells;
    /** Casas a mais (terreno dificil) nos trechos ja fechados da regua. */
    private long measureWaypointExtra;
    /** Comprimento dos trechos ja fechados em pixels (mapa de mundo: viagem em linha reta, nao casas). */
    private double measureWaypointPx;
    private double[] measureEnd;
    /** Paradas do token sendo arrastado (centros) e o ultimo ponto do arrasto. */
    private final java.util.List<double[]> dragWaypoints = new java.util.ArrayList<>();
    private double[] lastDragProgress;
    private javafx.scene.shape.Polyline dragPath;

    /**
     * Espaco durante a medicao ou o arrasto de um token: marca uma parada e a regua passa a somar o caminho (contornar
     * parede, dobrar esquina). Devolve true se tinha medicao/arrasto acontecendo.
     */
    public boolean addRulerWaypoint() {
        if (lastDragProgress != null && moveRulerLine != null) {
            dragWaypoints.add(new double[]{moveRulerLine.getEndX(), moveRulerLine.getEndY()});
            return true;
        }
        if (measuring && measureLine.isVisible() && measureEnd != null) {
            long seg = scene.getGrid().cellsBetween(measureStartX, measureStartY, measureEnd[0], measureEnd[1]);
            measureWaypointCells += seg;
            measureWaypointExtra += com.vttcaseiro.service.ZoneRules.terrainExtra(scene, viewFloor,
                    measureStartX, measureStartY, measureEnd[0], measureEnd[1], seg);
            measureWaypointPx += Math.hypot(measureEnd[0] - measureStartX, measureEnd[1] - measureStartY);
            if (measurePath.getPoints().isEmpty()) measurePath.getPoints().addAll(measureStartX, measureStartY);
            measurePath.getPoints().addAll(measureEnd[0], measureEnd[1]);
            measureWaypoints.add(measureEnd.clone());
            measureStartX = measureEnd[0];
            measureStartY = measureEnd[1];
            measureLine.setStartX(measureStartX);
            measureLine.setStartY(measureStartY);
            return true;
        }
        return false;
    }

    /** Templates de area de efeito (Fase 3): clique-e-arraste no mapa
     * vazio (com {@link #setTemplating} ativado) desenha um circulo, cone,
     * linha ou cubo -- a mesma ideia visual do Roll20/Foundry pra
     * posicionar a area de uma magia antes de conjurar. Fica desenhado no
     * mapa depois de soltar o mouse (de proposito, pra servir de
     * referencia durante o resto da acao) ate o proximo clique-e-arraste
     * ou {@link #clearTemplate()}. So local desta janela -- nao
     * sincroniza pela rede (ver HANDOFF.md). */
    private boolean templating;
    private String templateShapeType = "Circulo";
    private double templateStartX;
    private double templateStartY;
    private final Group templateGroup = new Group();
    private final Label emptyStateLabel = new Label(
            "Tabuleiro em branco. Use \"+ Nova cena...\" (aba Mapa) pra carregar uma imagem de mapa,\n"
                    + "ou já coloque tokens: \"+ Token\", arrastar o retrato de uma ficha, ou um monstro da aba Fichas.");

    /** Chamado quando uma ficha e largada em cima do mapa. x/y ja vem
     * convertido pro espaco "nativo" do mapa (descontando zoom/pan) --
     * quem recebe nao precisa se preocupar com isso. */
    public interface CharacterDropHandler {
        void handle(String characterId, double mapX, double mapY);
    }

    public MapView(SceneModel scene) {
        this(scene, null);
    }

    /** @param imageAssetService usado pra resolver TokenModel.imageAssetId
     *   (ver TokenNode) -- pode ser null, nesse caso os tokens caem direto
     *   pro imageData/imagePath, igual sempre foi. */
    public MapView(SceneModel scene, ImageAssetService imageAssetService) {
        this.scene = scene;
        this.imageAssetService = imageAssetService;
        measureLine.setStroke(Color.web("#E8A23E"));
        measureLine.setStrokeWidth(2);
        measureLine.setVisible(false);
        measureLabel.setStyle("-fx-background-color: rgba(0,0,0,0.75); -fx-text-fill: -c-text;"
                + " -fx-padding: 2 6 2 6; -fx-background-radius: 4;");
        measureLabel.setVisible(false);
        measureLabel.setMouseTransparent(true);
        measurePath.setStroke(Color.web("#E8A23E"));
        measurePath.setStrokeWidth(2);
        measurePath.getStrokeDashArray().addAll(6.0, 4.0);
        measurePath.setMouseTransparent(true);
        measurePath.visibleProperty().bind(measureLine.visibleProperty());
        templateGroup.setMouseTransparent(true);
        fogCanvas.setMouseTransparent(true);
        fogPreview.setFill(Color.web("#FFCF7F", 0.15));
        fogPreview.setStroke(Color.web("#FFCF7F"));
        fogPreview.getStrokeDashArray().addAll(6.0, 4.0);
        fogPreview.setVisible(false);
        fogPreview.setMouseTransparent(true);
        drawingLayer.setMouseTransparent(true);
        visionLayer.setMouseTransparent(true);
        // Desenhos ficam embaixo dos tokens e da neblina (nao revelam area escondida).
        // A mascara de visao fica por cima dos tokens (esconde o que o jogador nao ve).
        content.getChildren().addAll(backgroundView, gridCanvas, objectLayer, drawingLayer, zoneLayer, wallLayer, flickerLayer, lightLayer, auraLayer, tokenLayer, coverLayer, fxLayer, visionLayer,
                fogCanvas, pinLayer, markLayer, fogPreview, measurePath, measureLine, measureLabel, templateGroup, cursorLayer);
        cursorLayer.setMouseTransparent(true);
        addEventFilter(MouseEvent.MOUSE_MOVED, this::reportCursor);
        addEventFilter(MouseEvent.MOUSE_DRAGGED, this::reportCursor);
        addEventHandler(MouseEvent.MOUSE_EXITED, e -> cursorLeft());
        getChildren().add(content);
        setStyle("-fx-background-color: -c-bg;");
        // trocou o tema: a cor de fundo muda e o tabuleiro e a grade acompanham
        backgroundProperty().addListener((o, a, b) -> redrawGrid());

        emptyStateLabel.setStyle("-fx-text-fill: -c-muted-4; -fx-font-size: 14px; -fx-text-alignment: center;");
        emptyStateLabel.setMouseTransparent(true);
        getChildren().add(emptyStateLabel);
        widthProperty().addListener((obs, oldV, newV) -> centerEmptyState());
        heightProperty().addListener((obs, oldV, newV) -> centerEmptyState());
        emptyStateLabel.widthProperty().addListener((obs, oldV, newV) -> centerEmptyState());
        emptyStateLabel.heightProperty().addListener((obs, oldV, newV) -> centerEmptyState());

        loadBackgroundImage();
        redrawGrid();
        redrawDrawings();
        redrawWalls();
        redrawPins();
        redrawObjects();
        rebuildTokens();
        updateEmptyStateVisibility();

        setOnScroll(this::onScroll);
        // Alt+clique em qualquer lugar (ate em cima de token) = ping.
        getChildren().add(weatherCanvas);
        weatherCanvas.setManaged(false);
        weatherCanvas.setMouseTransparent(true);
        weatherCanvas.widthProperty().bind(widthProperty());
        weatherCanvas.heightProperty().bind(heightProperty());
        setWeather(scene.getWeather());
        getChildren().add(ringLayer);
        ringLayer.setManaged(false);
        addEventFilter(MouseEvent.MOUSE_PRESSED, e -> {
            if (ringToken != null && !(e.getTarget() instanceof javafx.scene.Node t && isInRing(t))) closeActionRing();
        });
        addEventFilter(ScrollEvent.SCROLL, e -> closeActionRing());
        // area de magia presa no cursor tem prioridade sobre o resto
        for (javafx.event.EventType<MouseEvent> type : java.util.List.of(MouseEvent.MOUSE_MOVED, MouseEvent.MOUSE_DRAGGED,
                MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)) {
            addEventFilter(type, e -> {
                if (armedShape != null) onArmedEvent(e);
            });
        }
        addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, this::onArmedEvent);
        // carimbo de conjunto: um retangulo tracejado do tamanho dele segue o mouse (ja encaixado na grade)
        addEventFilter(MouseEvent.MOUSE_MOVED, e -> {
            if (!TOOL_STAMP.equals(wallTool) || stampW <= 0) return;
            Point2D p = content.sceneToLocal(e.getSceneX(), e.getSceneY());
            double[] at = stampCorner(p.getX(), p.getY());
            if (stampPreview == null) {
                stampPreview = new javafx.scene.shape.Rectangle(0, 0, stampW, stampH);
                stampPreview.setFill(Color.web("#E8A23E", 0.12));
                stampPreview.setStroke(Color.web("#E8A23E"));
                stampPreview.setStrokeWidth(2);
                stampPreview.getStrokeDashArray().addAll(8.0, 5.0);
                stampPreview.setMouseTransparent(true);
                content.getChildren().add(stampPreview);
            }
            stampPreview.setX(at[0]);
            stampPreview.setY(at[1]);
        });
        addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == javafx.scene.input.KeyCode.ESCAPE && ringToken != null) {
                closeActionRing();
                e.consume();
            }
        });
        addEventFilter(MouseEvent.MOUSE_PRESSED, e -> {
            if (e.isAltDown() && e.getButton() == MouseButton.PRIMARY) {
                Point2D p = content.sceneToLocal(e.getSceneX(), e.getSceneY());
                if (e.isShiftDown() && pullHandler != null && pullHandler.test(p)) {
                    // Shift+Alt+clique (mestre): "olhem aqui" -- a tela de todos vem pra ca
                    showPing(p.getX(), p.getY(), null);
                    e.consume();
                    return;
                }
                showPing(p.getX(), p.getY(), null);
                if (pingHandler != null) pingHandler.accept(p);
                e.consume();
            }
        });
        setOnMousePressed(this::onMapPressed);
        setOnMouseDragged(this::onMapDragged);
        setOnMouseReleased(this::onMapReleased);
        setOnDragOver(this::onDragOver);
        setOnDragDropped(this::onDragDropped);
    }

    // ------------------------------------------------------------------
    // Desenho livre e texto
    // ------------------------------------------------------------------

    /** O que o mapa pede quando alguem desenha ou apaga (o Main passa pela mesa/rede). */
    public interface DrawHandler {
        void add(com.vttcaseiro.model.Drawing drawing);

        void remove(com.vttcaseiro.model.Drawing drawing);
    }

    public static final String TOOL_PEN = "pen";
    public static final String TOOL_TEXT = "text";
    public static final String TOOL_ERASER = "eraser";
    public static final String TOOL_RECT = "rect";
    public static final String TOOL_CIRCLE = "circle";
    public static final String TOOL_ARROW = "arrow";
    private double[] shapeStart;
    private javafx.scene.Node shapePreview;

    private static String shapeKind(String tool) {
        return switch (tool) {
            case TOOL_RECT -> com.vttcaseiro.model.Drawing.RECT;
            case TOOL_CIRCLE -> com.vttcaseiro.model.Drawing.CIRCLE;
            default -> com.vttcaseiro.model.Drawing.ARROW;
        };
    }

    private final javafx.scene.Group drawingLayer = new javafx.scene.Group();
    private String drawTool;
    private DrawHandler drawHandler;
    private String drawColor = "#E2483F";
    private double drawWidth = 3;
    private java.util.List<Double> drawingPoints;
    private javafx.scene.shape.Polyline drawingPreview;

    /** tool: TOOL_PEN, TOOL_TEXT, TOOL_ERASER ou null (desliga). */
    public void setDrawTool(String tool, DrawHandler handler) {
        this.drawTool = tool;
        this.drawHandler = handler;
        setCursor(tool == null ? Cursor.DEFAULT : TOOL_TEXT.equals(tool) ? Cursor.TEXT : Cursor.CROSSHAIR);
    }

    public void setDrawColor(String hex) {
        if (hex != null && hex.matches("#[0-9a-fA-F]{6}")) this.drawColor = hex;
    }

    public void setDrawWidth(double width) {
        this.drawWidth = width;
    }

    public void redrawDrawings() {
        drawingLayer.getChildren().clear();
        for (com.vttcaseiro.model.Drawing d : here(scene.getDrawings())) {
            javafx.scene.Node node = nodeFor(d);
            if (node != null) drawingLayer.getChildren().add(node);
        }
    }

    private static javafx.scene.Node nodeFor(com.vttcaseiro.model.Drawing d) {
        java.util.List<Double> p = d.getPoints();
        if (p.size() < 2) return null;
        if (d.isShape()) return shapeNode(d.getKind(), p.get(0), p.get(1), p.get(2), p.get(3), d.getColor(), d.getWidth());
        if (com.vttcaseiro.model.Drawing.TEXT.equals(d.getKind())) {
            Label text = new Label(d.getText());
            text.setStyle("-fx-text-fill: " + d.getColor() + "; -fx-font-size: 16px; -fx-font-weight: bold;"
                    + " -fx-effect: dropshadow(gaussian, #000000, 3, 0.7, 0, 0);");
            text.setLayoutX(p.get(0));
            text.setLayoutY(p.get(1) - 20);
            return text;
        }
        javafx.scene.shape.Polyline line = new javafx.scene.shape.Polyline();
        line.getPoints().addAll(p);
        if (p.size() == 2) line.getPoints().addAll(p.get(0) + 0.1, p.get(1) + 0.1); // um ponto so: um pingo
        line.setStroke(Color.web(d.getColor()));
        line.setStrokeWidth(d.getWidth());
        line.setStrokeLineCap(javafx.scene.shape.StrokeLineCap.ROUND);
        line.setStrokeLineJoin(javafx.scene.shape.StrokeLineJoin.ROUND);
        line.setFill(null);
        return line;
    }

    /** Retangulo, circulo ou seta (com ponta) do desenho. */
    static javafx.scene.Node shapeNode(String kind, double x1, double y1, double x2, double y2, String color, double width) {
        Color c = Color.web(color);
        javafx.scene.shape.Shape main;
        javafx.scene.Group g = new javafx.scene.Group();
        switch (kind) {
            case com.vttcaseiro.model.Drawing.RECT -> {
                main = new javafx.scene.shape.Rectangle(Math.min(x1, x2), Math.min(y1, y2), Math.abs(x2 - x1), Math.abs(y2 - y1));
                main.setFill(Color.color(c.getRed(), c.getGreen(), c.getBlue(), 0.12));
            }
            case com.vttcaseiro.model.Drawing.CIRCLE -> {
                main = new javafx.scene.shape.Circle(x1, y1, Math.hypot(x2 - x1, y2 - y1));
                main.setFill(Color.color(c.getRed(), c.getGreen(), c.getBlue(), 0.12));
            }
            default -> {
                main = new Line(x1, y1, x2, y2);
                double ang = Math.atan2(y2 - y1, x2 - x1), head = Math.max(12, width * 4);
                javafx.scene.shape.Polygon tip = new javafx.scene.shape.Polygon(x2, y2,
                        x2 - head * Math.cos(ang - 0.45), y2 - head * Math.sin(ang - 0.45),
                        x2 - head * Math.cos(ang + 0.45), y2 - head * Math.sin(ang + 0.45));
                tip.setFill(c);
                g.getChildren().add(tip);
            }
        }
        main.setStroke(c);
        main.setStrokeWidth(width);
        main.setStrokeLineCap(javafx.scene.shape.StrokeLineCap.ROUND);
        g.getChildren().add(0, main);
        g.setMouseTransparent(true);
        return g;
    }

    /** Desenho mais perto do ponto (ate {@code max} px), pra borracha. */
    public java.util.Optional<com.vttcaseiro.model.Drawing> drawingNear(double x, double y, double max) {
        com.vttcaseiro.model.Drawing best = null;
        double bestDist = max;
        for (com.vttcaseiro.model.Drawing d : here(scene.getDrawings())) {
            double dist = d.distanceTo(x, y);
            if (dist <= bestDist) {
                bestDist = dist;
                best = d;
            }
        }
        return java.util.Optional.ofNullable(best);
    }

    private void startDrawing(Point2D p) {
        switch (drawTool) {
            case TOOL_PEN -> {
                drawingPoints = new java.util.ArrayList<>(java.util.List.of(p.getX(), p.getY()));
                drawingPreview = new javafx.scene.shape.Polyline(p.getX(), p.getY(), p.getX() + 0.1, p.getY() + 0.1);
                drawingPreview.setStroke(Color.web(drawColor));
                drawingPreview.setStrokeWidth(drawWidth);
                drawingPreview.setStrokeLineCap(javafx.scene.shape.StrokeLineCap.ROUND);
                drawingPreview.setStrokeLineJoin(javafx.scene.shape.StrokeLineJoin.ROUND);
                drawingPreview.setMouseTransparent(true);
                content.getChildren().add(drawingPreview);
            }
            case TOOL_TEXT -> {
                TextInputDialog dialog = new TextInputDialog();
                dialog.setTitle("Texto no mapa");
                dialog.setHeaderText(null);
                dialog.setContentText("Texto:");
                dialog.showAndWait().filter(t -> !t.isBlank()).ifPresent(t -> {
                    if (drawHandler != null) drawHandler.add(com.vttcaseiro.model.Drawing.text(p.getX(), p.getY(), t, drawColor));
                });
            }
            case TOOL_ERASER -> drawingNear(p.getX(), p.getY(), 12).ifPresent(d -> {
                if (drawHandler != null) drawHandler.remove(d);
            });
            case TOOL_RECT, TOOL_CIRCLE, TOOL_ARROW -> {
                shapeStart = new double[]{p.getX(), p.getY()};
                shapePreview = shapeNode(shapeKind(drawTool), p.getX(), p.getY(), p.getX(), p.getY(), drawColor, drawWidth);
                content.getChildren().add(shapePreview);
            }
            default -> { }
        }
    }

    private void continueDrawing(Point2D p) {
        if (shapeStart != null) {
            content.getChildren().remove(shapePreview);
            shapePreview = shapeNode(shapeKind(drawTool), shapeStart[0], shapeStart[1], p.getX(), p.getY(), drawColor, drawWidth);
            content.getChildren().add(shapePreview);
            lastShapeEnd = new double[]{p.getX(), p.getY()};
            return;
        }
        if (drawingPoints == null) return;
        int n = drawingPoints.size();
        // Pula pontos muito proximos: traco leve, mensagem pequena.
        if (Math.hypot(p.getX() - drawingPoints.get(n - 2), p.getY() - drawingPoints.get(n - 1)) < 3) return;
        if (n >= com.vttcaseiro.model.Drawing.MAX_POINTS * 2) return;
        drawingPoints.add(p.getX());
        drawingPoints.add(p.getY());
        drawingPreview.getPoints().addAll(p.getX(), p.getY());
    }

    private double[] lastShapeEnd;

    private void finishDrawing() {
        if (shapeStart != null) {
            content.getChildren().remove(shapePreview);
            double[] a = shapeStart, b = lastShapeEnd;
            shapeStart = null;
            shapePreview = null;
            lastShapeEnd = null;
            if (b != null && Math.hypot(b[0] - a[0], b[1] - a[1]) >= 6 && drawHandler != null) {
                drawHandler.add(com.vttcaseiro.model.Drawing.shape(shapeKind(drawTool), a[0], a[1], b[0], b[1], drawColor, drawWidth));
            }
            return;
        }
        if (drawingPoints == null) return;
        content.getChildren().remove(drawingPreview);
        java.util.List<Double> pts = drawingPoints;
        drawingPoints = null;
        drawingPreview = null;
        if (drawHandler != null) drawHandler.add(com.vttcaseiro.model.Drawing.path(pts, drawColor, drawWidth));
    }

    // ------------------------------------------------------------------
    // Paredes, portas e visao dinamica
    // ------------------------------------------------------------------

    public interface WallHandler {
        void add(com.vttcaseiro.model.Wall wall);

        void remove(com.vttcaseiro.model.Wall wall);

        void toggleDoor(com.vttcaseiro.model.Wall wall);

        /** Mestre muda tipo/estado (trancar, tornar secreta, virar janela...). */
        default void editWall(com.vttcaseiro.model.Wall wall, String label, java.util.function.Consumer<com.vttcaseiro.model.Wall> change) {
        }

        /** Clique com a ferramenta Luz: por uma luz fixa ali. */
        default void placeLight(double x, double y) {
        }

        default void editLight(com.vttcaseiro.model.MapLight light, String label,
                               java.util.function.Consumer<com.vttcaseiro.model.MapLight> change) {
        }

        /** Abre o dialogo da luz (nome, luz plena, penumbra). */
        default void editLightDialog(com.vttcaseiro.model.MapLight light) {
        }

        default void removeLight(com.vttcaseiro.model.MapLight light) {
        }

        /** Clique com a ferramenta Som: por um som preso ali (fogueira, cachoeira...). */
        default void placeSound(double x, double y) {
        }

        default void editSound(com.vttcaseiro.model.MapSound sound, String label,
                               java.util.function.Consumer<com.vttcaseiro.model.MapSound> change) {
        }

        /** Abre o dialogo do som (nome, som da biblioteca, raio, volume). */
        default void editSoundDialog(com.vttcaseiro.model.MapSound sound) {
        }

        default void removeSound(com.vttcaseiro.model.MapSound sound) {
        }

        /** Retangulo arrastado com TOOL_GRID_ALIGN por cima da grade desenhada na imagem (sem encaixe). */
        default void gridArea(double x, double y, double w, double h) {
        }

        /** Retangulo arrastado com a ferramenta Zona. */
        /** Retangulo arrastado com TOOL_PREFAB: guardar o que esta dentro como conjunto. */
        default void prefabArea(double x, double y, double w, double h) {
        }

        default void addZone(double x, double y, double w, double h) {
        }

        /** Clique numa zona com a ferramenta Zona (ou botao direito nela). */
        default void editZone(com.vttcaseiro.model.MapZone zone) {
        }

        default void removeZone(com.vttcaseiro.model.MapZone zone) {
        }
    }

    public static final String TOOL_WALL = "wall";
    public static final String TOOL_DOOR = "door";
    public static final String TOOL_WINDOW = "window";
    /** Cortina/nevoa: tapa a vista, deixa passar. */
    public static final String TOOL_VEIL = "veil";
    public static final String TOOL_LIGHT = "light";
    /** Som preso no mapa: cada clique poe um. */
    public static final String TOOL_SOUND = "sound";
    /** Alinhar a grade: arrastar um retangulo por cima de casas da grade desenhada na imagem. */
    public static final String TOOL_GRID_ALIGN = "grid-align";
    public static final String TOOL_WALL_ERASE = "wall-erase";
    public static final String TOOL_ZONE = "zone";
    /** Conjunto pronto: arrastar um retangulo guarda o que esta dentro. */
    public static final String TOOL_PREFAB = "prefab";
    /** Conjunto pronto: cada clique carimba o conjunto escolhido ali. */
    public static final String TOOL_STAMP = "stamp";
    private java.util.function.BiConsumer<Double, Double> stampHandler;
    private double stampW;
    private double stampH;
    private javafx.scene.shape.Rectangle stampPreview;

    /** O que fazer a cada clique com TOOL_STAMP (o canto de cima do conjunto, ja encaixado na grade). */
    public void setStampHandler(java.util.function.BiConsumer<Double, Double> handler) {
        setStampHandler(handler, 0, 0);
    }

    /** Igual, com o tamanho do conjunto pra prévia que segue o mouse. */
    public void setStampHandler(java.util.function.BiConsumer<Double, Double> handler, double width, double height) {
        this.stampHandler = handler;
        this.stampW = Math.max(0, width);
        this.stampH = Math.max(0, height);
    }

    /** Canto de cima do conjunto pra este ponto: encaixado na casa (grade quadrada). */
    private double[] stampCorner(double x, double y) {
        com.vttcaseiro.model.GridSettings g = scene.getGrid();
        double cell = g.getCellSize();
        if (!g.isHex() && !g.isGridless() && cell > 1) {
            x = Math.floor((x - g.getOffsetX()) / cell) * cell + g.getOffsetX();
            y = Math.floor((y - g.getOffsetY()) / cell) * cell + g.getOffsetY();
        }
        return new double[]{x, y};
    }

    /** Zonas (armadilha, portal, dano, terreno, aviso): o mestre ve todas; o jogador so as visiveis. */
    private final javafx.scene.Group zoneLayer = new javafx.scene.Group();
    private javafx.scene.shape.Rectangle zonePreview;

    static String zoneColor(String kind) {
        return switch (kind) {
            case com.vttcaseiro.model.MapZone.PORTAL -> "#5B9BEF";
            case com.vttcaseiro.model.MapZone.DAMAGE -> "#E5534B";
            case com.vttcaseiro.model.MapZone.TERRAIN -> "#B08850";
            case com.vttcaseiro.model.MapZone.NOTE -> "#3FB968";
            case com.vttcaseiro.model.MapZone.SOUND -> "#B07CE8";
            default -> "#E8A23E";
        };
    }

    /** Desenha as zonas (chamado junto com as paredes). */
    public void redrawZones() {
        zoneLayer.getChildren().clear();
        boolean gm = isGmView();
        boolean editing = TOOL_ZONE.equals(wallTool);
        for (com.vttcaseiro.model.MapZone z : here(scene.getZones())) {
            if (!gm && !z.isVisibleToPlayers()) continue;
            Color c = Color.web(zoneColor(z.getKind()));
            javafx.scene.shape.Rectangle r = new javafx.scene.shape.Rectangle(z.getX(), z.getY(), z.getWidth(), z.getHeight());
            boolean spent = z.isOnce() && z.isTriggered();
            r.setFill(Color.color(c.getRed(), c.getGreen(), c.getBlue(), spent ? 0.06 : 0.16));
            r.setStroke(c);
            r.setStrokeWidth(2);
            r.getStrokeDashArray().addAll(com.vttcaseiro.model.MapZone.TERRAIN.equals(z.getKind())
                    ? java.util.List.of(2.0, 5.0) : java.util.List.of(8.0, 5.0));
            javafx.scene.Group g = new javafx.scene.Group(r);
            if (gm) {
                Label name = new Label(z.label() + (spent ? " (desarmada)" : ""));
                name.setStyle("-fx-background-color: " + zoneColor(z.getKind()) + "CC; -fx-text-fill: white; "
                        + "-fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 1 6 1 6; -fx-background-radius: 4;");
                name.setLayoutX(z.getX() + 4);
                name.setLayoutY(z.getY() + 4);
                name.setMouseTransparent(true);
                g.getChildren().add(name);
            }
            if (gm && editing && wallHandler != null) {
                r.setCursor(Cursor.HAND);
                javafx.scene.control.Tooltip.install(r, new javafx.scene.control.Tooltip(
                        z.label() + " -- clique: editar · botão direito: apagar"));
                r.setOnMousePressed(e -> {
                    if (e.getButton() == MouseButton.PRIMARY) {
                        wallHandler.editZone(z);
                        e.consume();
                    }
                });
                r.setOnContextMenuRequested(e -> {
                    javafx.scene.control.ContextMenu m = new javafx.scene.control.ContextMenu();
                    javafx.scene.control.MenuItem ed = new javafx.scene.control.MenuItem("Editar zona...");
                    ed.setOnAction(a -> wallHandler.editZone(z));
                    javafx.scene.control.MenuItem rm = new javafx.scene.control.MenuItem("Apagar zona");
                    rm.setOnAction(a -> wallHandler.removeZone(z));
                    m.getItems().addAll(ed, rm);
                    m.show(r, e.getScreenX(), e.getScreenY());
                    e.consume();
                });
            } else {
                g.setMouseTransparent(true); // fora da ferramenta Zona, nao atrapalha clicar nos tokens
            }
            zoneLayer.getChildren().add(g);
        }
    }

    /** Icones das luzes fixas (so o mestre ve; o jogador ve a luz). */
    private final javafx.scene.Group lightLayer = new javafx.scene.Group();

    private final javafx.scene.Group wallLayer = new javafx.scene.Group();
    private final javafx.scene.Group visionLayer = new javafx.scene.Group();
    private String wallTool;
    private WallHandler wallHandler;
    private double[] wallStart;
    private javafx.scene.shape.Line wallPreview;
    private boolean gmPreview;
    /** Area que ESTA tela enxerga (null = sem restricao de visao). */
    private javafx.scene.shape.Shape visibleArea;
    /** Casas da grade que este jogador ja viu nesta cena (ficam em penumbra, sem tokens). */
    private java.util.Set<Long> exploredCells = new java.util.HashSet<>();
    private final java.util.Map<Integer, java.util.Set<Long>> exploredByFloor = new java.util.HashMap<>();

    public int exploredCount() {
        return exploredCells.size();
    }

    /** Retangulos das casas exploradas, juntando as vizinhas da mesma linha. */
    private static long hexKey(int q, int r) {
        return ((long) q << 32) ^ (r & 0xffffffffL);
    }

    private javafx.scene.shape.Path exploredPath(double cell, int cols, int rows) {
        javafx.scene.shape.Path path = new javafx.scene.shape.Path();
        if (scene.getGrid().isHex()) {
            // grade hexagonal: o explorado tambem e por hexagono
            com.vttcaseiro.model.GridSettings g = scene.getGrid();
            double s = g.hexRadius() + 0.5;
            for (int[] h : g.hexesCovering(mapW, mapH)) {
                if (!exploredCells.contains(hexKey(h[0], h[1]))) continue;
                double[] c = g.hexCenter(h[0], h[1]);
                for (int i = 0; i < 6; i++) {
                    double ang = Math.toRadians(60 * i - 30);
                    double x = c[0] + s * Math.cos(ang), y = c[1] + s * Math.sin(ang);
                    path.getElements().add(i == 0 ? new javafx.scene.shape.MoveTo(x, y) : new javafx.scene.shape.LineTo(x, y));
                }
                path.getElements().add(new javafx.scene.shape.ClosePath());
            }
            return path;
        }
        for (int r = 0; r < rows; r++) {
            int c = 0;
            while (c < cols) {
                if (!exploredCells.contains(((long) c << 32) | r)) { c++; continue; }
                int start = c;
                while (c < cols && exploredCells.contains(((long) c << 32) | r)) c++;
                double x0 = start * cell, x1 = c * cell, y0 = r * cell, y1 = (r + 1) * cell;
                path.getElements().addAll(new javafx.scene.shape.MoveTo(x0, y0), new javafx.scene.shape.LineTo(x1, y0),
                        new javafx.scene.shape.LineTo(x1, y1), new javafx.scene.shape.LineTo(x0, y1),
                        new javafx.scene.shape.ClosePath());
            }
        }
        return path;
    }

    public void setWallHandler(WallHandler handler) {
        this.wallHandler = handler;
    }

    /** TOOL_WALL, TOOL_DOOR, TOOL_WALL_ERASE ou null. */
    public void setWallTool(String tool) {
        boolean zoneChanged = TOOL_ZONE.equals(tool) != TOOL_ZONE.equals(wallTool);
        this.wallTool = tool;
        if (zoneChanged) redrawZones();
        if (zonePreview != null && !TOOL_ZONE.equals(tool) && !TOOL_PREFAB.equals(tool) && !TOOL_GRID_ALIGN.equals(tool)) {
            content.getChildren().remove(zonePreview);
            zonePreview = null;
            wallStart = null;
        }
        if (stampPreview != null && !TOOL_STAMP.equals(tool)) {
            content.getChildren().remove(stampPreview);
            stampPreview = null;
        }
        if (tool == null && wallPreview != null) {
            content.getChildren().remove(wallPreview);
            wallPreview = null;
            wallStart = null;
        }
        if (tool != null) setCursor(Cursor.CROSSHAIR);
        else if (drawTool == null) setCursor(Cursor.DEFAULT);
    }

    // ---------------- tela dos jogadores (TV)

    /** Tela da TV / segundo monitor: mostra o que os jogadores veem, nunca a visao do mestre, e nao mexe em nada. */
    private boolean playerScreen;

    public void setPlayerScreen(boolean on) {
        this.playerScreen = on;
        rebuildTokens();
        redrawWalls();
        redrawZones();
        redrawPins();
        redrawObjects();
        redrawFog();
        updateVision();
    }

    /** Desenho do mestre (tudo visivel, ocultos com selo)? Tela da TV: nunca. */
    boolean isGmView() {
        return !playerScreen && (tokenActions == null || tokenActions.isGm());
    }

    // ---------------- clima animado por cima do mapa

    private final Canvas weatherCanvas = new Canvas();
    private javafx.animation.AnimationTimer weatherTimer;
    private String weather = "";
    private double[][] particles = new double[0][];
    private final java.util.Random weatherRandom = new java.util.Random();
    private long lastFlash;

    public String getWeather() {
        return weather;
    }

    /** Modo leve (PC mais fraco): sem clima animado e sem luz tremulando. */
    private boolean lightMode;

    public void setLightMode(boolean on) {
        if (on == lightMode) return;
        lightMode = on;
        String w = weather;
        weather = "";
        setWeather(w);
        refreshFlicker();
    }

    public boolean isLightMode() {
        return lightMode;
    }

    /** Liga o clima ("" desliga): chuva, tempestade, neve, neblina ou cinzas. */
    public void setWeather(String kind) {
        String k = kind == null ? "" : kind;
        if (k.equals(weather) && (k.isEmpty() || weatherTimer != null || lightMode)) return;
        weather = k;
        stopWeather();
        if (k.isEmpty() || lightMode) return;
        int n = switch (k) {
            case "tempestade" -> 420;
            case "chuva" -> 260;
            case "neve" -> 180;
            case "neblina" -> 9;
            default -> 120;
        };
        particles = new double[n][];
        for (int i = 0; i < n; i++) particles[i] = newParticle(true);
        weatherTimer = new javafx.animation.AnimationTimer() {
            private long last;

            @Override
            public void handle(long now) {
                double dt = last == 0 ? 0.016 : Math.min(0.05, (now - last) / 1e9);
                last = now;
                stepWeather(dt, now);
            }
        };
        weatherTimer.start();
    }

    private void stopWeather() {
        if (weatherTimer != null) weatherTimer.stop();
        weatherTimer = null;
        GraphicsContext g = weatherCanvas.getGraphicsContext2D();
        g.clearRect(0, 0, weatherCanvas.getWidth(), weatherCanvas.getHeight());
    }

    /** {x, y, velocidade, tamanho, fase} em fracoes da tela (0..1), pra nao depender do tamanho da janela. */
    private double[] newParticle(boolean anywhere) {
        double y = anywhere ? weatherRandom.nextDouble() : -0.05;
        if ("cinzas".equals(weather) && !anywhere) y = 1.05;
        return new double[]{weatherRandom.nextDouble() * 1.1 - 0.05, y, 0.6 + weatherRandom.nextDouble() * 0.8,
                weatherRandom.nextDouble(), weatherRandom.nextDouble() * Math.PI * 2};
    }

    private void stepWeather(double dt, long now) {
        double w = weatherCanvas.getWidth(), h = weatherCanvas.getHeight();
        GraphicsContext g = weatherCanvas.getGraphicsContext2D();
        g.clearRect(0, 0, w, h);
        if (w <= 0 || h <= 0) return;
        switch (weather) {
            case "chuva", "tempestade" -> {
                boolean storm = "tempestade".equals(weather);
                g.setStroke(Color.rgb(175, 195, 225, storm ? 0.5 : 0.4));
                g.setLineWidth(storm ? 1.6 : 1.2);
                for (int i = 0; i < particles.length; i++) {
                    double[] p = particles[i];
                    p[1] += dt * p[2] * (storm ? 1.9 : 1.4);
                    p[0] += dt * p[2] * (storm ? 0.45 : 0.15);
                    if (p[1] > 1.05) particles[i] = newParticle(false);
                    double len = (storm ? 26 : 18) * p[2];
                    double x = p[0] * w, y = p[1] * h;
                    g.strokeLine(x, y, x - len * (storm ? 0.25 : 0.1), y - len);
                }
                if (storm) {
                    if (now - lastFlash > 4_000_000_000L && weatherRandom.nextDouble() < dt * 0.25) lastFlash = now;
                    double since = (now - lastFlash) / 1e9;
                    if (since < 0.35) {
                        g.setFill(Color.rgb(255, 255, 255, 0.35 * (1 - since / 0.35)));
                        g.fillRect(0, 0, w, h);
                    }
                }
            }
            case "neve" -> {
                g.setFill(Color.rgb(250, 250, 255, 0.85));
                for (int i = 0; i < particles.length; i++) {
                    double[] p = particles[i];
                    p[4] += dt * 1.5;
                    p[1] += dt * p[2] * 0.12;
                    p[0] += dt * Math.sin(p[4]) * 0.03;
                    if (p[1] > 1.05) particles[i] = newParticle(false);
                    double r = 1.2 + p[3] * 2.6;
                    g.fillOval(p[0] * w - r, p[1] * h - r, r * 2, r * 2);
                }
            }
            case "neblina" -> {
                for (double[] p : particles) {
                    p[0] += dt * 0.012 * p[2];
                    if (p[0] > 1.3) p[0] = -0.3;
                    double r = Math.max(w, h) * (0.25 + p[3] * 0.25);
                    javafx.scene.paint.RadialGradient fog = new javafx.scene.paint.RadialGradient(0, 0, p[0] * w, p[1] * h, r,
                            false, javafx.scene.paint.CycleMethod.NO_CYCLE,
                            new javafx.scene.paint.Stop(0, Color.rgb(205, 210, 215, 0.22)),
                            new javafx.scene.paint.Stop(1, Color.rgb(205, 210, 215, 0)));
                    g.setFill(fog);
                    g.fillRect(0, 0, w, h);
                }
            }
            default -> { // cinzas: sobem devagar, cinza com brasa
                for (int i = 0; i < particles.length; i++) {
                    double[] p = particles[i];
                    p[4] += dt;
                    p[1] -= dt * p[2] * 0.06;
                    p[0] += dt * Math.sin(p[4]) * 0.02;
                    if (p[1] < -0.05) particles[i] = newParticle(false);
                    boolean ember = p[3] > 0.8;
                    g.setFill(ember ? Color.rgb(255, 140, 60, 0.8) : Color.rgb(150, 145, 140, 0.6));
                    double r = 1 + p[3] * 2;
                    g.fillOval(p[0] * w - r, p[1] * h - r, r * 2, r * 2);
                }
            }
        }
    }

    /** Tokens cuja visao o mestre esta usando ("ver como"); null = visao normal do mestre. */
    private java.util.Set<String> perspectiveIds;

    /** Mestre ve o mapa como quem controla esses tokens (null volta ao normal). */
    public void setPerspective(java.util.Set<String> tokenIds) {
        this.perspectiveIds = tokenIds == null ? null : new java.util.HashSet<>(tokenIds);
        redrawFog();
        updateVision();
    }

    public boolean hasPerspective() {
        return perspectiveIds != null;
    }

    /** Mestre: ver a mascara dos jogadores por cima do mapa. */
    public void setGmPreview(boolean preview) {
        this.gmPreview = preview;
        updateVision();
    }

    /** Este ponto esta na area que eu enxergo? (sem visao dinamica: sempre). */
    public boolean isVisibleToMe(double x, double y) {
        return visibleArea == null || visibleArea.contains(x, y);
    }

    public void redrawWalls() {
        wallLayer.getChildren().clear();
        boolean gm = isGmView();
        for (com.vttcaseiro.model.Wall w : here(scene.getWalls())) {
            // jogador nao ve paredes nem janelas (so a escuridao atras), e a porta secreta so quando aberta
            if (!gm && (!w.isDoor() || (w.isSecret() && !w.isOpen()))) continue;
            javafx.scene.shape.Line line = new javafx.scene.shape.Line(w.getX1(), w.getY1(), w.getX2(), w.getY2());
            line.setStrokeLineCap(javafx.scene.shape.StrokeLineCap.ROUND);
            if (w.isDoor()) {
                String color = w.isOpen() ? "#3FBE6E" : w.isLocked() ? "#D9544C" : w.isSecret() ? "#A070E0" : "#E0A040";
                line.setStroke(Color.web(color));
                line.setStrokeWidth(6);
                if (w.isOpen()) line.getStrokeDashArray().addAll(8.0, 8.0);
                else if (w.isSecret() && gm) line.getStrokeDashArray().addAll(3.0, 6.0);
                line.setCursor(Cursor.HAND);
                String state = (w.isSecret() ? "Porta secreta" : "Porta") + (w.isOpen() ? " aberta" : w.isLocked() ? " trancada" : " fechada");
                javafx.scene.control.Tooltip.install(line, new javafx.scene.control.Tooltip(state
                        + (w.gmOnly() && !gm ? "" : " -- clique para " + (w.isOpen() ? "fechar" : "abrir"))
                        + (gm ? " · botão direito: trancar, secreta, tipo" : "")));
                line.setOnMouseClicked(e -> {
                    if (e.getButton() == MouseButton.PRIMARY && wallTool == null && drawTool == null && wallHandler != null) {
                        wallHandler.toggleDoor(w);
                        e.consume();
                    }
                });
            } else if (w.isWindow()) {
                line.setStroke(Color.web("#7FC8F0"));
                line.setStrokeWidth(4);
                line.getStrokeDashArray().addAll(2.0, 6.0);
                javafx.scene.control.Tooltip.install(line, new javafx.scene.control.Tooltip(
                        "Janela: deixa ver, não deixa passar · botão direito: tipo"));
            } else if (w.isVeil()) {
                line.setStroke(Color.web("#B58BD8"));
                line.setStrokeWidth(5);
                line.setOpacity(0.75);
                line.getStrokeDashArray().addAll(10.0, 5.0);
                javafx.scene.control.Tooltip.install(line, new javafx.scene.control.Tooltip(
                        "Cortina: tapa a vista, deixa passar · botão direito: tipo"));
            } else {
                line.setStroke(Color.web("#E2D3BC"));
                line.setStrokeWidth(3);
            }
            if (gm && wallHandler != null) {
                line.setOnContextMenuRequested(e -> {
                    wallMenu(w).show(line, e.getScreenX(), e.getScreenY());
                    e.consume();
                });
            } else if (!w.isDoor()) {
                line.setMouseTransparent(true);
            }
            wallLayer.getChildren().add(line);
        }
        redrawLights(gm);
        redrawZones();
        updateVision();
    }

    /** Menu do mestre numa parede/porta/janela. */
    private javafx.scene.control.ContextMenu wallMenu(com.vttcaseiro.model.Wall w) {
        javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu();
        if (w.isDoor()) {
            menu.getItems().add(menuItem(w.isOpen() ? "Fechar" : "Abrir", () -> wallHandler.toggleDoor(w)));
            menu.getItems().add(menuItem(w.isLocked() ? "Destrancar" : "Trancar (só o mestre abre)",
                    () -> wallHandler.editWall(w, "Tranca", x -> x.setLocked(!x.isLocked()))));
            menu.getItems().add(menuItem(w.isSecret() ? "Revelar (vira porta comum)" : "Tornar secreta (jogador vê parede)",
                    () -> wallHandler.editWall(w, "Porta secreta", x -> x.setSecret(!x.isSecret()))));
            menu.getItems().add(new javafx.scene.control.SeparatorMenuItem());
        }
        javafx.scene.control.Menu kind = new javafx.scene.control.Menu("Tipo");
        kind.getItems().addAll(
                menuItem("Parede", () -> wallHandler.editWall(w, "Tipo", x -> x.setKind(false, false))),
                menuItem("Porta", () -> wallHandler.editWall(w, "Tipo", x -> x.setKind(true, false))),
                menuItem("Janela / grade / rio (deixa ver, não passa)", () -> wallHandler.editWall(w, "Tipo", x -> x.setKind(false, true))),
                menuItem("Cortina / névoa (passa, não deixa ver)", () -> wallHandler.editWall(w, "Tipo", x -> x.setKind(false, false, true))));
        menu.getItems().addAll(kind, menuItem("Apagar", () -> wallHandler.remove(w)));
        return menu;
    }

    /** Brilhos que tremulam (luzes do mapa e tochas dos tokens): um relogio so pra todos. */
    private final java.util.List<javafx.scene.Node> flickerNodes = new java.util.ArrayList<>();
    private final javafx.scene.Group flickerLayer = new javafx.scene.Group();
    private javafx.animation.AnimationTimer flickerTimer;
    private long flickerLast;
    private final java.util.Random flickerRandom = new java.util.Random();

    private void refreshFlicker() {
        if (flickerNodes.isEmpty() || lightMode) {
            if (flickerTimer != null) flickerTimer.stop();
            for (javafx.scene.Node n : flickerNodes) { // modo leve: o brilho fica parado
                n.setOpacity(0.8);
                n.setScaleX(1);
                n.setScaleY(1);
            }
            return;
        }
        if (flickerTimer == null) {
            flickerTimer = new javafx.animation.AnimationTimer() {
                @Override public void handle(long now) {
                    if (now - flickerLast < 90_000_000L) return; // ~11 vezes por segundo
                    flickerLast = now;
                    for (javafx.scene.Node n : flickerNodes) {
                        n.setOpacity(0.6 + flickerRandom.nextDouble() * 0.4);
                        double s = 0.96 + flickerRandom.nextDouble() * 0.08;
                        n.setScaleX(s);
                        n.setScaleY(s);
                    }
                }
            };
        }
        flickerTimer.start();
    }

    /** Luzes fixas que tremulam: o brilho aparece pra todos (o icone, so pro mestre). */
    private void redrawFlickerLights() {
        flickerNodes.removeIf(n -> n.getParent() == flickerLayer);
        flickerLayer.getChildren().clear();
        for (com.vttcaseiro.model.MapLight l : here(scene.getLights())) {
            if (!l.isOn() || !l.isFlicker() || l.reachFeet() <= 0) continue;
            double r = feetToPx(l.getBrightFeet() > 0 ? l.getBrightFeet() : l.reachFeet());
            javafx.scene.shape.Circle glow = new javafx.scene.shape.Circle(l.getX(), l.getY(), Math.min(4000, r));
            glow.setFill(new javafx.scene.paint.RadialGradient(0, 0, 0.5, 0.5, 0.5, true, javafx.scene.paint.CycleMethod.NO_CYCLE,
                    new javafx.scene.paint.Stop(0, Color.web("#FFB347", 0.45)), new javafx.scene.paint.Stop(1, Color.web("#FF8C1A", 0))));
            glow.setMouseTransparent(true);
            flickerLayer.getChildren().add(glow);
            flickerNodes.add(glow);
        }
        refreshFlicker();
    }

    /** Luzes fixas: so o mestre ve o icone (arrasta pra mover; botao direito: acender, editar, tirar). */
    private void redrawLights(boolean gm) {
        lightLayer.getChildren().clear();
        redrawFlickerLights();
        if (!gm) return;
        for (com.vttcaseiro.model.MapLight l : here(scene.getLights())) {
            javafx.scene.shape.Circle glow = new javafx.scene.shape.Circle(l.getX(), l.getY(), 13,
                    Color.web(l.isOn() ? "#FFCF7F" : "#8C7B6B", 0.35));
            javafx.scene.shape.Circle dot = new javafx.scene.shape.Circle(l.getX(), l.getY(), 7,
                    Color.web(l.isOn() ? "#FFCF7F" : "#5A4A3E"));
            dot.setStroke(Color.web("#1B1411"));
            dot.setStrokeWidth(1.5);
            javafx.scene.Group icon = new javafx.scene.Group(glow, dot);
            icon.setCursor(Cursor.HAND);
            javafx.scene.control.Tooltip.install(icon, new javafx.scene.control.Tooltip(l.getName() + " · "
                    + (l.isOn() ? "acesa" : "apagada") + " · plena " + Distances.feetAndMeters(l.getBrightFeet())
                    + ", penumbra +" + Distances.feetAndMeters(l.getDimFeet()) + " · arraste pra mover, botão direito pra mais"));
            double[] drag = new double[4];
            icon.setOnMousePressed(e -> {
                if (e.getButton() != MouseButton.PRIMARY) return;
                Point2D p = content.sceneToLocal(e.getSceneX(), e.getSceneY());
                drag[0] = p.getX();
                drag[1] = p.getY();
                drag[2] = 0;
                e.consume();
            });
            icon.setOnMouseDragged(e -> {
                if (e.getButton() != MouseButton.PRIMARY) return;
                Point2D p = content.sceneToLocal(e.getSceneX(), e.getSceneY());
                icon.setTranslateX(p.getX() - drag[0]);
                icon.setTranslateY(p.getY() - drag[1]);
                drag[2] = 1;
                e.consume();
            });
            icon.setOnMouseReleased(e -> {
                if (e.getButton() != MouseButton.PRIMARY) return;
                if (drag[2] == 1 && wallHandler != null) {
                    double nx = l.getX() + icon.getTranslateX(), ny = l.getY() + icon.getTranslateY();
                    wallHandler.editLight(l, "Mover luz", x -> x.setPosition(nx, ny));
                }
                e.consume();
            });
            icon.setOnContextMenuRequested(e -> {
                javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu();
                menu.getItems().addAll(
                        menuItem(l.isOn() ? "Apagar" : "Acender", () -> wallHandler.editLight(l, "Luz", x -> x.setOn(!x.isOn()))),
                        menuItem(l.isFlicker() ? "Parar de tremular" : "Tremular (tocha, fogueira)",
                                () -> wallHandler.editLight(l, "Luz", x -> x.setFlicker(!x.isFlicker()))),
                        menuItem("Editar...", () -> wallHandler.editLightDialog(l)),
                        menuItem("Tirar do mapa", () -> wallHandler.removeLight(l)));
                menu.show(icon, e.getScreenX(), e.getScreenY());
                e.consume();
            });
            lightLayer.getChildren().add(icon);
        }
        for (com.vttcaseiro.model.MapSound snd : here(scene.getSounds())) lightLayer.getChildren().add(soundIcon(snd));
    }

    /** Som preso no mapa, so pro mestre: o raio tracejado e um alto-falante (arrasta; botao direito: mais). */
    private javafx.scene.Node soundIcon(com.vttcaseiro.model.MapSound snd) {
        Color c = Color.web(snd.isOn() ? "#4FD1C5" : "#6B7A78");
        javafx.scene.shape.Circle reach = new javafx.scene.shape.Circle(snd.getX(), snd.getY(),
                Math.min(4000, feetToPx(snd.getRadiusFeet())), Color.TRANSPARENT);
        reach.setStroke(Color.web(snd.isOn() ? "#4FD1C5" : "#6B7A78", 0.55));
        reach.setStrokeWidth(1.5);
        reach.getStrokeDashArray().addAll(6.0, 6.0);
        reach.setMouseTransparent(true);
        javafx.scene.shape.Circle dot = new javafx.scene.shape.Circle(snd.getX(), snd.getY(), 9, c);
        dot.setStroke(Color.web("#1B1411"));
        dot.setStrokeWidth(1.5);
        // alto-falante: caixinha + cone
        javafx.scene.shape.Polygon speaker = new javafx.scene.shape.Polygon(
                snd.getX() - 5, snd.getY() - 2, snd.getX() - 2, snd.getY() - 2, snd.getX() + 2, snd.getY() - 5,
                snd.getX() + 2, snd.getY() + 5, snd.getX() - 2, snd.getY() + 2, snd.getX() - 5, snd.getY() + 2);
        speaker.setFill(Color.web("#1B1411"));
        speaker.setMouseTransparent(true);
        javafx.scene.Group handle = new javafx.scene.Group(dot, speaker);
        handle.setCursor(Cursor.HAND);
        javafx.scene.control.Tooltip.install(handle, new javafx.scene.control.Tooltip(snd.getName()
                + (snd.getSoundName().isBlank() ? " · sem som escolhido" : " · " + snd.getSoundName())
                + " · " + (snd.isOn() ? "tocando" : "desligado") + " · raio " + Distances.feetAndMeters(snd.getRadiusFeet())
                + (snd.isMuffled() ? " · parede abafa" : "") + " · arraste pra mover, botão direito pra mais"));
        double[] drag = new double[3];
        handle.setOnMousePressed(e -> {
            if (e.getButton() != MouseButton.PRIMARY) return;
            Point2D p = content.sceneToLocal(e.getSceneX(), e.getSceneY());
            drag[0] = p.getX();
            drag[1] = p.getY();
            drag[2] = 0;
            e.consume();
        });
        handle.setOnMouseDragged(e -> {
            if (e.getButton() != MouseButton.PRIMARY) return;
            Point2D p = content.sceneToLocal(e.getSceneX(), e.getSceneY());
            handle.setTranslateX(p.getX() - drag[0]);
            handle.setTranslateY(p.getY() - drag[1]);
            reach.setTranslateX(handle.getTranslateX());
            reach.setTranslateY(handle.getTranslateY());
            drag[2] = 1;
            e.consume();
        });
        handle.setOnMouseReleased(e -> {
            if (e.getButton() != MouseButton.PRIMARY) return;
            if (drag[2] == 1 && wallHandler != null) {
                double nx = snd.getX() + handle.getTranslateX(), ny = snd.getY() + handle.getTranslateY();
                wallHandler.editSound(snd, "Mover som", x -> x.setPosition(nx, ny));
            } else if (e.getClickCount() == 2 && wallHandler != null) {
                wallHandler.editSoundDialog(snd);
            }
            e.consume();
        });
        handle.setOnContextMenuRequested(e -> {
            if (wallHandler == null) return;
            javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu();
            menu.getItems().addAll(
                    menuItem(snd.isOn() ? "Desligar" : "Ligar", () -> wallHandler.editSound(snd, "Som", x -> x.setOn(!x.isOn()))),
                    menuItem(snd.isMuffled() ? "Atravessar paredes (sino, trovão)" : "Parede abafa",
                            () -> wallHandler.editSound(snd, "Som", x -> x.setMuffled(!x.isMuffled()))),
                    menuItem("Editar...", () -> wallHandler.editSoundDialog(snd)),
                    menuItem("Tirar do mapa", () -> wallHandler.removeSound(snd)));
            menu.show(handle, e.getScreenX(), e.getScreenY());
            e.consume();
        });
        return new javafx.scene.Group(reach, handle);
    }

    // ---------------- de onde cada um ouve os sons do mapa

    /** Pixels do mapa por pe (pra o raio dos sons). */
    public double pxPerFoot() {
        double feet = scene.getGrid().getFeetPerCell();
        return feet > 0 ? scene.getGrid().getCellSize() / feet : 0;
    }

    /** Sons do andar que esta na tela. */
    public java.util.List<com.vttcaseiro.model.MapSound> soundsHere() {
        return here(scene.getSounds());
    }

    /** Paredes do andar que esta na tela. */
    public java.util.List<com.vttcaseiro.model.Wall> wallsHere() {
        return here(scene.getWalls());
    }

    /**
     * De onde esta pessoa ouve: o centro de cada token dela (jogador) ou dos selecionados (mestre); sem nenhum, o meio
     * da tela. A TV ouve pelos tokens dos jogadores.
     */
    public java.util.List<double[]> listenerPoints() {
        java.util.List<double[]> out = new java.util.ArrayList<>();
        boolean gm = isGmView();
        if (gm) {
            for (TokenModel t : getSelectedTokens()) if (t.getFloor() == viewFloor) out.add(centerOf(t));
        } else {
            for (TokenModel t : here(scene.getTokens())) {
                boolean owned = t.getCharacterSheetId() != null || (t.getOwnerId() != null && !t.isForEveryone());
                boolean mine = playerScreen ? owned : tokenActions != null && tokenActions.canControl(t) && !t.isForEveryone();
                if (mine) out.add(centerOf(t));
            }
        }
        if (out.isEmpty()) out.add(viewTarget());
        return out;
    }

    // ---------------- mouse dos outros ao vivo

    private final javafx.scene.Group cursorLayer = new javafx.scene.Group();
    private final java.util.Map<String, javafx.scene.Group> cursors = new java.util.HashMap<>();
    private final java.util.Map<String, javafx.animation.PauseTransition> cursorTimers = new java.util.HashMap<>();
    private java.util.function.BiConsumer<Double, Double> cursorHandler;
    private long lastCursorSent;
    private boolean cursorOnMap;

    /** Avisado (no maximo ~12 vezes por segundo) de onde o mouse esta no mapa; (null, null) = saiu do mapa. */
    public void setCursorHandler(java.util.function.BiConsumer<Double, Double> handler) {
        this.cursorHandler = handler;
    }

    private void reportCursor(MouseEvent e) {
        if (cursorHandler == null) return;
        long now = System.currentTimeMillis();
        if (now - lastCursorSent < 80) return;
        lastCursorSent = now;
        Point2D p = content.sceneToLocal(e.getSceneX(), e.getSceneY());
        boolean inside = p.getX() >= 0 && p.getY() >= 0 && p.getX() <= mapW && p.getY() <= mapH;
        if (inside) {
            cursorOnMap = true;
            cursorHandler.accept(p.getX(), p.getY());
        } else if (cursorOnMap) {
            cursorOnMap = false;
            cursorHandler.accept(null, null);
        }
    }

    private void cursorLeft() {
        if (cursorHandler != null && cursorOnMap) cursorHandler.accept(null, null);
        cursorOnMap = false;
    }

    /** Mouse de outra pessoa: setinha com o nome, do mesmo tamanho em qualquer zoom; some parado ou fora do mapa. */
    public void showCursor(String who, Double x, Double y) {
        if (who == null || who.isBlank()) return;
        javafx.scene.Group g = cursors.get(who);
        if (x == null || y == null || !Double.isFinite(x) || !Double.isFinite(y)) {
            if (g != null) g.setVisible(false);
            return;
        }
        if (g == null) {
            Color c = cursorColor(who);
            javafx.scene.shape.Polygon arrow = new javafx.scene.shape.Polygon(0, 0, 0, 17, 4.5, 13, 8, 20, 10.5, 19, 7, 12, 12.5, 12);
            arrow.setFill(c);
            arrow.setStroke(Color.web("#1B1411"));
            arrow.setStrokeWidth(1.2);
            Label name = new Label(who);
            name.setStyle("-fx-background-color: " + toWeb(c) + "; -fx-text-fill: #1B1411; -fx-font-size: 11px;"
                    + " -fx-font-weight: bold; -fx-padding: 1 5 1 5; -fx-background-radius: 4;");
            name.setLayoutX(13);
            name.setLayoutY(16);
            g = new javafx.scene.Group(arrow, name);
            g.setMouseTransparent(true);
            cursors.put(who, g);
            cursorLayer.getChildren().add(g);
            javafx.animation.PauseTransition idle = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(4));
            javafx.scene.Group gg = g;
            idle.setOnFinished(ev -> gg.setVisible(false));
            cursorTimers.put(who, idle);
        }
        g.setLayoutX(x);
        g.setLayoutY(y);
        double k = 1 / Math.max(0.05, zoom);
        g.getTransforms().setAll(new javafx.scene.transform.Scale(k, k, 0, 0));
        g.setVisible(true);
        g.toFront();
        cursorTimers.get(who).playFromStart();
    }

    /** Some com o mouse de alguem (saiu da mesa). */
    public void clearCursors() {
        cursorTimers.values().forEach(javafx.animation.PauseTransition::stop);
        cursorTimers.clear();
        cursors.clear();
        remoteMeasureTimers.values().forEach(javafx.animation.PauseTransition::stop);
        remoteMeasureTimers.clear();
        remoteMeasures.clear();
        cursorLayer.getChildren().clear();
    }

    private static Color cursorColor(String who) {
        String[] colors = {"#8FB3FF", "#6FBF73", "#C792EA", "#E07A5F", "#4FD1C5", "#F2C14E", "#F78FB3"};
        int h = 0;
        for (char ch : who.toCharArray()) h = h * 31 + ch;
        return Color.web(colors[Math.floorMod(h, colors.length)]);
    }

    private static String toWeb(Color c) {
        return String.format("#%02X%02X%02X", (int) Math.round(c.getRed() * 255), (int) Math.round(c.getGreen() * 255),
                (int) Math.round(c.getBlue() * 255));
    }

    /** Ponta de parede existente ou cruzamento da grade perto (10 px): junta as paredes certinho. */
    private double[] snapWallPoint(double x, double y) {
        double best = 10;
        double[] snapped = null;
        for (com.vttcaseiro.model.Wall w : here(scene.getWalls())) {
            for (double[] p : new double[][]{{w.getX1(), w.getY1()}, {w.getX2(), w.getY2()}}) {
                double d = Math.hypot(p[0] - x, p[1] - y);
                if (d < best) {
                    best = d;
                    snapped = p;
                }
            }
        }
        if (snapped != null) return snapped.clone();
        double cell = scene.getGrid().getCellSize();
        if (cell > 1) {
            double ox = scene.getGrid().getOffsetX();
            double oy = scene.getGrid().getOffsetY();
            double gx = Math.round((x - ox) / cell) * cell + ox;
            double gy = Math.round((y - oy) / cell) * cell + oy;
            if (Math.hypot(gx - x, gy - y) < 10) return new double[]{gx, gy};
        }
        return new double[]{x, y};
    }

    private void startWall(Point2D p) {
        if (TOOL_STAMP.equals(wallTool)) {
            if (stampHandler == null) return;
            double[] at = stampCorner(p.getX(), p.getY());
            stampHandler.accept(at[0], at[1]);
            return;
        }
        if (TOOL_ZONE.equals(wallTool) || TOOL_PREFAB.equals(wallTool) || TOOL_GRID_ALIGN.equals(wallTool)) {
            boolean align = TOOL_GRID_ALIGN.equals(wallTool);
            // alinhar a grade: o ponto exato (encaixar na grade atual estragaria a medida)
            wallStart = align ? new double[]{p.getX(), p.getY()} : snapWallPoint(p.getX(), p.getY());
            zonePreview = new javafx.scene.shape.Rectangle(wallStart[0], wallStart[1], 0, 0);
            zonePreview.setFill(Color.web(align ? "#4FD1C5" : "#E8A23E", 0.15));
            zonePreview.setStroke(Color.web(align ? "#4FD1C5" : "#E8A23E"));
            zonePreview.setStrokeWidth(2);
            zonePreview.getStrokeDashArray().addAll(8.0, 5.0);
            zonePreview.setMouseTransparent(true);
            content.getChildren().add(zonePreview);
            return;
        }
        if (TOOL_LIGHT.equals(wallTool)) {
            if (wallHandler != null) wallHandler.placeLight(p.getX(), p.getY());
            return;
        }
        if (TOOL_SOUND.equals(wallTool)) {
            if (wallHandler != null) wallHandler.placeSound(p.getX(), p.getY());
            return;
        }
        if (TOOL_WALL_ERASE.equals(wallTool)) {
            com.vttcaseiro.model.Wall nearest = null;
            double best = 10;
            for (com.vttcaseiro.model.Wall w : here(scene.getWalls())) {
                double d = w.distanceTo(p.getX(), p.getY());
                if (d < best) {
                    best = d;
                    nearest = w;
                }
            }
            if (nearest != null && wallHandler != null) wallHandler.remove(nearest);
            return;
        }
        wallStart = snapWallPoint(p.getX(), p.getY());
        wallPreview = new javafx.scene.shape.Line(wallStart[0], wallStart[1], wallStart[0], wallStart[1]);
        wallPreview.setStroke(Color.web(TOOL_DOOR.equals(wallTool) ? "#E0A040" : TOOL_WINDOW.equals(wallTool) ? "#7FC8F0"
                : TOOL_VEIL.equals(wallTool) ? "#B58BD8" : "#E2D3BC"));
        wallPreview.setStrokeWidth(TOOL_DOOR.equals(wallTool) ? 6 : 3);
        wallPreview.getStrokeDashArray().addAll(6.0, 4.0);
        wallPreview.setMouseTransparent(true);
        content.getChildren().add(wallPreview);
    }

    private void finishWall(Point2D p) {
        if (wallStart == null) return;
        if (zonePreview != null) {
            boolean align = TOOL_GRID_ALIGN.equals(wallTool);
            double[] end = align ? new double[]{p.getX(), p.getY()} : snapWallPoint(p.getX(), p.getY());
            content.getChildren().remove(zonePreview);
            zonePreview = null;
            double[] start = wallStart;
            wallStart = null;
            double w = end[0] - start[0];
            double h = end[1] - start[1];
            if (Math.abs(w) < 10 || Math.abs(h) < 10 || wallHandler == null) return;
            if (align) wallHandler.gridArea(Math.min(start[0], end[0]), Math.min(start[1], end[1]), Math.abs(w), Math.abs(h));
            else if (TOOL_PREFAB.equals(wallTool)) wallHandler.prefabArea(start[0], start[1], w, h);
            else wallHandler.addZone(start[0], start[1], w, h);
            return;
        }
        double[] end = snapWallPoint(p.getX(), p.getY());
        content.getChildren().remove(wallPreview);
        wallPreview = null;
        double[] start = wallStart;
        wallStart = null;
        if (Math.hypot(end[0] - start[0], end[1] - start[1]) < 5 || wallHandler == null) return;
        com.vttcaseiro.model.Wall wall = new com.vttcaseiro.model.Wall(start[0], start[1], end[0], end[1], TOOL_DOOR.equals(wallTool));
        if (TOOL_WINDOW.equals(wallTool)) wall.setKind(false, true);
        if (TOOL_VEIL.equals(wallTool)) wall.setKind(false, false, true);
        wallHandler.add(wall);
    }

    private double[] centerOf(TokenModel t) {
        double cell = Math.max(10, scene.getGrid().getCellSize());
        return new double[]{t.getX() + cell * t.getWidthCells() / 2.0, t.getY() + cell * t.getHeightCells() / 2.0};
    }

    /** Cone de visao do token (abertura centrada na direcao) mais o pedaco encostado nele. */
    private javafx.scene.shape.Shape visionCone(TokenModel t, double[] c) {
        double r = Math.max(mapW, mapH) * 2 + 1000;
        double a = t.getVisionAngle();
        // Arc do JavaFX conta graus no sentido anti-horario com y pra cima; na tela (y pra baixo) inverte o sinal
        javafx.scene.shape.Arc cone = new javafx.scene.shape.Arc(c[0], c[1], r, r, -t.coneFacing() - a / 2, a);
        cone.setType(javafx.scene.shape.ArcType.ROUND);
        double cell = Math.max(10, scene.getGrid().getCellSize());
        double near = cell * (Math.max(t.getWidthCells(), t.getHeightCells()) / 2.0 + 1);
        return javafx.scene.shape.Shape.union(cone, new javafx.scene.shape.Circle(c[0], c[1], near));
    }

    private static javafx.scene.shape.Shape union(javafx.scene.shape.Shape a, javafx.scene.shape.Shape b) {
        if (a == null) return b;
        if (b == null) return a;
        return javafx.scene.shape.Shape.union(a, b);
    }

    private double feetToPx(int feet) {
        return com.vttcaseiro.vision.Visibility.feetToPx(feet, scene.getGrid().getCellSize(), scene.getGrid().getFeetPerCell());
    }

    /**
     * Mascara de visao: o jogador ve o que os tokens DELE enxergam (paredes
     * bloqueiam). Cena escura: so ate a visao no escuro / luz do token, mais
     * a luz de outros tokens que ele consiga ver. Tokens fora da visao somem.
     * O mestre ve tudo (ou a mascara translucida na "Previa").
     */
    public void updateVision() {
        boolean asPlayer = (perspectiveIds != null && isGmView()) || playerScreen;
        // "ver como": o mestre ve exatamente o que aquele jogador ve (escuro de verdade, sem os ocultos);
        // a tela da TV ve como o grupo todo (os tokens dos jogadores)
        boolean gm = isGmView() && !asPlayer;
        if (asPlayer && !scene.isVisionEnabled()) {
            clearVisionMask();
            for (javafx.scene.Node n : tokenLayer.getChildren()) {
                if (n instanceof TokenNode tn) tn.setVisible(!tn.getModel().isHiddenFromPlayers());
            }
            return;
        }
        if (!scene.isVisionEnabled() || (gm && !gmPreview)) {
            clearVisionMask();
            for (javafx.scene.Node n : tokenLayer.getChildren()) n.setVisible(true);
            return;
        }
        java.util.List<TokenModel> viewers = new java.util.ArrayList<>();
        for (TokenModel t : here(scene.getTokens())) {
            // token de todos: qualquer um move, mas ninguem enxerga pelos olhos dele
            boolean owned = t.getCharacterSheetId() != null || (t.getOwnerId() != null && !t.isForEveryone());
            boolean mine = playerScreen ? owned
                    : asPlayer ? perspectiveIds.contains(t.getId())
                    : gm ? owned : tokenActions.canControl(t) && (!t.isForEveryone() || t.getCharacterSheetId() != null);
            if (mine) viewers.add(t);
        }
        // Nada que muda a mascara mudou (so outro token andou, ou chamaram de novo no mesmo quadro): mantem a
        // mascara e so confere quem aparece. Num mapa com muitas paredes e luzes a conta inteira leva centenas de ms.
        String key = visionKey(viewers, gm, asPlayer);
        if (key.equals(visionKey) && lastEyes != null) {
            showTokensSeenBy(lastEyes, viewers, gm, asPlayer);
            return;
        }
        visionLayer.getChildren().clear();
        visibleArea = null;
        visionKey = null;
        // Luz e visao do 5.5e (ver vision.Perception): o que tem luz plena, o que tem penumbra, e o que cada token
        // enxerga com visao no escuro / as cegas / verdadeira. Penumbra aparece mais escura; escuridao some.
        com.vttcaseiro.vision.Perception.Light ambient = com.vttcaseiro.vision.Perception.ambient(scene);
        boolean dark = ambient == com.vttcaseiro.vision.Perception.Light.DARK;
        javafx.scene.shape.Rectangle all = new javafx.scene.shape.Rectangle(0, 0, mapW, mapH);
        javafx.scene.shape.Shape brightLit = ambient == com.vttcaseiro.vision.Perception.Light.BRIGHT ? all : null;
        javafx.scene.shape.Shape dimLit = dark ? null : all;   // penumbra ou melhor
        String lightKey = lightingKey(ambient);
        if (ambient != com.vttcaseiro.vision.Perception.Light.BRIGHT && lightKey.equals(litKey)) {
            brightLit = litBright; // luzes e paredes iguais: a area iluminada e a mesma de antes
            dimLit = litDim;
        } else if (ambient != com.vttcaseiro.vision.Perception.Light.BRIGHT) {
            // luz de qualquer token (a tocha do aliado) ilumina pra quem estiver vendo aquele lugar
            for (TokenModel l : here(scene.getTokens())) {
                if (l.lightReachFeet() <= 0) continue;
                double[] c = centerOf(l);
                javafx.scene.shape.Shape[] lit = litBy(c[0], c[1], l.getLightFeet(), l.lightReachFeet());
                brightLit = union(brightLit, lit[0]);
                dimLit = union(dimLit, lit[1]);
            }
            // luzes fixas do mapa acesas
            for (com.vttcaseiro.model.MapLight l : here(scene.getLights())) {
                if (!l.isOn() || l.reachFeet() <= 0) continue;
                javafx.scene.shape.Shape[] lit = litBy(l.getX(), l.getY(), l.getBrightFeet(), l.reachFeet());
                brightLit = union(brightLit, lit[0]);
                dimLit = union(dimLit, lit[1]);
            }
            litKey = lightKey;
            litBright = brightLit;
            litDim = dimLit;
        }
        javafx.scene.shape.Shape visible = null;
        javafx.scene.shape.Shape bright = null;
        for (TokenModel t : viewers) {
            double[] c = centerOf(t);
            // token fora do mapa (ele foi diminuido, ou o token foi arrastado pra fora): ve a partir da beira.
            // De fora, o calculo nao acha area nenhuma e a tela do jogador ficava toda preta.
            c = new double[]{Math.max(1, Math.min(mapW - 1, c[0])), Math.max(1, Math.min(mapH - 1, c[1]))};
            javafx.scene.shape.Shape around = new javafx.scene.shape.Polygon(cachedPolygon(
                    c[0], c[1], here(scene.getWalls()), mapW, mapH));
            // visao em cone: so o que esta na frente (e o que encosta no token); as cegas continua em volta
            javafx.scene.shape.Shape sightPoly = t.hasVisionCone() ? javafx.scene.shape.Shape.intersect(around, visionCone(t, c)) : around;
            javafx.scene.shape.Shape darkvision = t.getVisionFeet() > 0
                    ? new javafx.scene.shape.Circle(c[0], c[1], feetToPx(t.getVisionFeet())) : null;
            int senseFeet = Math.max(t.getTruesightFeet(), t.getBlindsightFeet());
            javafx.scene.shape.Shape sense = senseFeet > 0 ? new javafx.scene.shape.Circle(c[0], c[1], feetToPx(senseFeet)) : null;
            if (t.hasVisionCone() && t.getBlindsightFeet() > 0) {
                javafx.scene.shape.Shape blind = javafx.scene.shape.Shape.intersect(around,
                        new javafx.scene.shape.Circle(c[0], c[1], feetToPx(t.getBlindsightFeet())));
                bright = union(bright, blind);
                visible = union(visible, blind);
            }
            // luz plena: lugar com luz plena, penumbra dentro da visao no escuro, ou o alcance das cegas/verdadeira
            javafx.scene.shape.Shape b = union(brightLit, union(intersectOrNull(dimLit, darkvision), sense));
            // visivel: penumbra ou melhor, ou dentro da visao no escuro (escuridao vira penumbra)
            javafx.scene.shape.Shape a = union(dimLit, union(darkvision, sense));
            if (b != null) bright = union(bright, javafx.scene.shape.Shape.intersect(sightPoly, b));
            if (a != null) visible = union(visible, javafx.scene.shape.Shape.intersect(sightPoly, a));
        }
        visibleArea = visible == null ? new javafx.scene.shape.Rectangle(0, 0, 0, 0) : visible;
        // Memoria do explorado (so jogador): casa cujo centro ja foi visto fica em penumbra.
        double cellSize = Math.max(10, scene.getGrid().getCellSize());
        int cols = gridCols();
        int rows = gridRows();
        if (asPlayer) {
            // nao grava "explorado" na tela do mestre
        } else if (!gm && scene.getGrid().isHex()) {
            com.vttcaseiro.model.GridSettings g = scene.getGrid();
            for (int[] h : g.hexesCovering(mapW, mapH)) {
                double[] c = g.hexCenter(h[0], h[1]);
                if (visibleArea.contains(c[0], c[1])) exploredCells.add(hexKey(h[0], h[1]));
            }
        } else if (!gm) {
            // so as casas dentro do que esta visivel (mapa grande: nao percorre milhoes de casas a cada redesenho)
            javafx.geometry.Bounds vb = visibleArea.getBoundsInLocal();
            int c0 = Math.max(0, (int) Math.floor(vb.getMinX() / cellSize));
            int c1 = Math.min(cols, (int) Math.ceil(vb.getMaxX() / cellSize) + 1);
            int r0 = Math.max(0, (int) Math.floor(vb.getMinY() / cellSize));
            int r1 = Math.min(rows, (int) Math.ceil(vb.getMaxY() / cellSize) + 1);
            for (int c = c0; c < c1; c++) {
                for (int r = r0; r < r1; r++) {
                    if (visibleArea.contains((c + 0.5) * cellSize, (r + 0.5) * cellSize)) exploredCells.add(((long) c << 32) | r);
                }
            }
        }
        // "Neblina pela visao" guarda na cena o que o grupo ja viu: volta como explorado ao reabrir a mesa
        if (!gm && !asPlayer && scene.isFogByVision() && scene.fogAt(viewFloor).isEnabled()) {
            for (String cellKey : scene.fogAt(viewFloor).revealedCells()) {
                int comma = cellKey.indexOf(',');
                if (comma < 0) continue;
                try {
                    int a = Integer.parseInt(cellKey.substring(0, comma).strip());
                    int b = Integer.parseInt(cellKey.substring(comma + 1).strip());
                    exploredCells.add(scene.getGrid().isHex() ? hexKey(a, b) : ((long) a << 32) | b);
                } catch (NumberFormatException ignored) {
                    // casa estragada no arquivo: so pula
                }
            }
        }
        javafx.scene.shape.Shape seen = gm || asPlayer || exploredCells.isEmpty() ? visible
                : union(visible, exploredPath(cellSize, cols, rows));
        javafx.scene.shape.Shape mask = seen == null ? all : javafx.scene.shape.Shape.subtract(all, seen);
        mask.setFill(gm ? Color.rgb(0, 0, 0, 0.55) : Color.web("#050608"));
        mask.setStroke(null);
        mask.setMouseTransparent(true);
        visionLayer.getChildren().add(mask);
        // penumbra: o que se ve, mas sem luz plena, fica mais escuro (Percepcao com desvantagem)
        if (visible != null && ambient != com.vttcaseiro.vision.Perception.Light.BRIGHT) {
            javafx.scene.shape.Shape dimOnly = bright == null ? visible : javafx.scene.shape.Shape.subtract(visible, bright);
            dimOnly.setFill(Color.rgb(0, 0, 0, 0.4));
            dimOnly.setStroke(null);
            dimOnly.setMouseTransparent(true);
            visionLayer.getChildren().add(dimOnly);
        }
        if (!gm && !asPlayer && !exploredCells.isEmpty()) {
            javafx.scene.shape.Shape dim = visible == null ? exploredPath(cellSize, cols, rows)
                    : javafx.scene.shape.Shape.subtract(exploredPath(cellSize, cols, rows), visible);
            dim.setFill(Color.rgb(5, 6, 8, 0.6));
            dim.setStroke(null);
            dim.setMouseTransparent(true);
            visionLayer.getChildren().add(dim);
        }
        // tokens: a mesma regra do servidor (altura nas distancias, sentido sismico, tocha vista de longe no escuro)
        com.vttcaseiro.vision.VisionCheck eyes = com.vttcaseiro.vision.VisionCheck.of(scene, viewers, this::cachedPolygon);
        lastEyes = eyes;
        visionKey = visionKey(viewers, gm, asPlayer); // depois de marcar o explorado (senao a proxima chamada refazia tudo)
        showTokensSeenBy(eyes, viewers, gm, asPlayer);
    }

    /** Quais tokens aparecem (a mesma regra do servidor); roda sempre, mesmo quando a mascara nao mudou. */
    private void showTokensSeenBy(com.vttcaseiro.vision.VisionCheck eyes, java.util.List<TokenModel> viewers, boolean gm, boolean asPlayer) {
        for (javafx.scene.Node n : tokenLayer.getChildren()) {
            if (!(n instanceof TokenNode tn)) continue;
            TokenModel t = tn.getModel();
            double[] c = centerOf(t);
            boolean seenNow = eyes.canSee(t) && !(asPlayer && t.isHiddenFromPlayers());
            if (playerScreen && t.isHiddenFromPlayers()) seenNow = false;
            tn.setVisible(gm || viewers.contains(t) || seenNow);
            // sentido (sismico, tocha ao longe) sem enxergar o lugar: aparece meio apagado
            tn.setSensedOnly(!(gm || viewers.contains(t) || visibleArea.contains(c[0], c[1])));
        }
    }

    // ---------------- token deslizando ----------------
    /** Desligado = o token pula direto pra casa nova (como antes). */
    private boolean slideTokens = true;

    public void setSlideTokens(boolean on) {
        slideTokens = on;
    }

    /**
     * O token andou (pela rede, pelo mestre, seguindo outro): desliza de onde estava na tela ate a casa nova. So o
     * desenho anda (translate); o lugar de verdade (clique, visao, regua) ja e o novo. Pulo grande (portal, outra
     * ponta do mapa) nao desliza.
     */
    private void slideFrom(TokenNode node, double[] from) {
        if (!slideTokens || from == null) return;
        double dx = from[0] - node.getLayoutX(), dy = from[1] - node.getLayoutY(), dist = Math.hypot(dx, dy);
        double cell = Math.max(10, scene.getGrid().getCellSize());
        if (dist < 1 || dist > cell * 30) return;
        node.setTranslateX(dx);
        node.setTranslateY(dy);
        double ms = Math.min(450, 120 + dist / cell * 45); // uma casa ~165 ms, longe no maximo meio segundo
        javafx.animation.Timeline slide = new javafx.animation.Timeline(new javafx.animation.KeyFrame(javafx.util.Duration.millis(ms),
                new javafx.animation.KeyValue(node.translateXProperty(), 0, javafx.animation.Interpolator.EASE_BOTH),
                new javafx.animation.KeyValue(node.translateYProperty(), 0, javafx.animation.Interpolator.EASE_BOTH)));
        slide.play();
    }

    // ---------------- guarda do que a visao ja calculou ----------------
    /** Poligonos de visao ja calculados (mesmo ponto, mesmas paredes, mesmo tamanho): os mais usados ficam. */
    private final java.util.Map<String, double[]> polygonCache = new java.util.LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(java.util.Map.Entry<String, double[]> eldest) {
            return size() > 256;
        }
    };
    private String visionKey;
    private com.vttcaseiro.vision.VisionCheck lastEyes;
    private String litKey;
    private javafx.scene.shape.Shape litBright;
    private javafx.scene.shape.Shape litDim;

    /** O que cada luz ilumina (plena, penumbra), guardado: so a luz que andou e refeita. */
    private final java.util.Map<String, javafx.scene.shape.Shape[]> litCache = new java.util.LinkedHashMap<>(32, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(java.util.Map.Entry<String, javafx.scene.shape.Shape[]> eldest) {
            return size() > 128;
        }
    };

    private javafx.scene.shape.Shape[] litBy(double x, double y, int brightFeet, int reachFeet) {
        java.util.List<com.vttcaseiro.model.Wall> walls = here(scene.getWalls());
        double reach = feetToPx(reachFeet);
        String key = wallsHash(walls) + "|" + x + "," + y + "|" + brightFeet + "/" + reachFeet + "|" + mapW + "x" + mapH
                + "|" + scene.getGrid().getCellSize() + "/" + scene.getGrid().getFeetPerCell();
        javafx.scene.shape.Shape[] got = litCache.get(key);
        if (got != null) return got;
        // so as paredes ao alcance da luz contam (as de longe ficam fora do circulo de qualquer jeito): poligono bem
        // menor, e a conta de juntar as areas fica rapida mesmo num mapa com centenas de paredes
        java.util.List<com.vttcaseiro.model.Wall> near = new java.util.ArrayList<>();
        for (com.vttcaseiro.model.Wall w : walls) {
            if (segmentDistance(x, y, w) <= reach + 1) near.add(w);
        }
        javafx.scene.shape.Shape poly = new javafx.scene.shape.Polygon(cachedPolygon(x, y, near, mapW, mapH));
        javafx.scene.shape.Shape bright = brightFeet > 0
                ? javafx.scene.shape.Shape.intersect(poly, new javafx.scene.shape.Circle(x, y, feetToPx(brightFeet))) : null;
        javafx.scene.shape.Shape dim = javafx.scene.shape.Shape.intersect(poly, new javafx.scene.shape.Circle(x, y, reach));
        got = new javafx.scene.shape.Shape[]{bright, dim};
        litCache.put(key, got);
        return got;
    }

    private static double segmentDistance(double px, double py, com.vttcaseiro.model.Wall w) {
        double dx = w.getX2() - w.getX1(), dy = w.getY2() - w.getY1(), len = dx * dx + dy * dy;
        double t = len == 0 ? 0 : Math.max(0, Math.min(1, ((px - w.getX1()) * dx + (py - w.getY1()) * dy) / len));
        return Math.hypot(px - (w.getX1() + t * dx), py - (w.getY1() + t * dy));
    }

    private void clearVisionMask() {
        visionLayer.getChildren().clear();
        visibleArea = null;
        visionKey = null;
        lastEyes = null;
    }

    /** Impressao digital das paredes (posicao, e se tapa agora: porta aberta muda). */
    private static long wallsHash(java.util.List<com.vttcaseiro.model.Wall> walls) {
        long h = 1125899906842597L;
        for (com.vttcaseiro.model.Wall w : walls) {
            h = 31 * h + Double.doubleToLongBits(w.getX1());
            h = 31 * h + Double.doubleToLongBits(w.getY1());
            h = 31 * h + Double.doubleToLongBits(w.getX2());
            h = 31 * h + Double.doubleToLongBits(w.getY2());
            h = 31 * h + (w.blocksSight() ? 1 : 0) + (w.blocks() ? 2 : 0) + (w.isWindow() ? 4 : 0) + (w.isVeil() ? 8 : 0);
        }
        return h * 31 + walls.size();
    }

    private double[] cachedPolygon(double x, double y, java.util.List<com.vttcaseiro.model.Wall> walls, double w, double h) {
        String key = wallsHash(walls) + "|" + x + "," + y + "|" + w + "x" + h;
        double[] got = polygonCache.get(key);
        if (got == null) {
            got = com.vttcaseiro.vision.Visibility.polygon(x, y, walls, w, h);
            polygonCache.put(key, got);
        }
        return got;
    }

    /** Tudo que entra na area iluminada: paredes, luzes dos tokens e do mapa, luz da cena, andar e tamanho. */
    private String lightingKey(com.vttcaseiro.vision.Perception.Light ambient) {
        StringBuilder b = new StringBuilder().append(ambient).append('|').append(viewFloor).append('|').append(mapW).append('x')
                .append(mapH).append('|').append(scene.getGrid().getCellSize()).append('/').append(scene.getGrid().getFeetPerCell())
                .append(scene.getGrid().isHex() ? 'h' : 'q').append('|').append(wallsHash(here(scene.getWalls())));
        for (TokenModel l : here(scene.getTokens())) {
            if (l.lightReachFeet() <= 0) continue;
            double[] c = centerOf(l);
            b.append(";t").append(c[0]).append(',').append(c[1]).append(',').append(l.getLightFeet()).append(',').append(l.lightReachFeet());
        }
        for (com.vttcaseiro.model.MapLight l : here(scene.getLights())) {
            if (!l.isOn() || l.reachFeet() <= 0) continue;
            b.append(";l").append(l.getX()).append(',').append(l.getY()).append(',').append(l.getBrightFeet()).append(',').append(l.reachFeet());
        }
        return b.toString();
    }

    /** Tudo que muda a mascara: a luz, quem olha (posicao, sentidos, cone), o modo da tela e o explorado. */
    private String visionKey(java.util.List<TokenModel> viewers, boolean gm, boolean asPlayer) {
        StringBuilder b = new StringBuilder(lightingKey(com.vttcaseiro.vision.Perception.ambient(scene)))
                .append("|gm").append(gm).append(asPlayer).append(playerScreen).append(gmPreview);
        for (TokenModel t : viewers) {
            double[] c = centerOf(t);
            b.append(";v").append(t.getId()).append(',').append(c[0]).append(',').append(c[1]).append(',')
                    .append(t.getVisionFeet()).append(',').append(t.getTruesightFeet()).append(',').append(t.getBlindsightFeet())
                    .append(',').append(t.getVisionAngle()).append(',').append(t.coneFacing()).append(',')
                    .append(t.getWidthCells()).append('x').append(t.getHeightCells());
        }
        com.vttcaseiro.model.Fog fog = scene.fogAt(viewFloor);
        b.append("|e").append(exploredCells.size()).append(scene.isFogByVision()).append(fog.isEnabled())
                .append(fog.revealedCells().size());
        return b.toString();
    }

    private static javafx.scene.shape.Shape intersectOrNull(javafx.scene.shape.Shape a, javafx.scene.shape.Shape b) {
        return a == null || b == null ? null : javafx.scene.shape.Shape.intersect(a, b);
    }

    /** Jogador soltando o token: o caminho reto nao pode atravessar parede/porta fechada. */
    private boolean allowMove(TokenModel t, double[] xy) {
        if (tokenActions == null || tokenActions.isGm() || here(scene.getWalls()).isEmpty()) return true;
        double[] from = centerOf(t);
        double cell = Math.max(10, scene.getGrid().getCellSize());
        double tx = xy[0] + cell * t.getWidthCells() / 2.0;
        double ty = xy[1] + cell * t.getHeightCells() / 2.0;
        if (com.vttcaseiro.vision.Visibility.blocked(from[0], from[1], tx, ty, here(scene.getWalls()))) {
            tokenActions.notice("Uma parede (ou porta fechada) bloqueia o caminho de " + t.getName() + ".");
            return false;
        }
        return true;
    }

    private java.util.function.Consumer<Point2D> pingHandler;
    private java.util.function.Predicate<Point2D> pullHandler;
    private Runnable viewListener;
    private boolean cameraLocked;
    private javafx.animation.Timeline panAnimation;
    /** Pra onde a tela esta deslizando. */
    private double panToX;
    private double panToY;

    /** Shift+Alt+clique: devolve true se puxou a tela de todos (so o mestre online). */
    public void setPullHandler(java.util.function.Predicate<Point2D> handler) {
        this.pullHandler = handler;
    }

    /** Avisado quando a vista muda (zoom, arrastar, centralizar): a TV ligada neste computador acompanha. */
    public void setViewListener(Runnable listener) {
        this.viewListener = listener;
    }

    private void viewChanged() {
        if (viewListener != null) viewListener.run();
    }

    /** So a tela da TV usa: ela segue o mestre, entao o mouse nao mexe nela. */
    public void setCameraLocked(boolean locked) {
        this.cameraLocked = locked;
    }

    public boolean isCameraLocked() {
        return cameraLocked;
    }

    public double getZoom() {
        return zoom;
    }

    /** O grupo com o mapa todo (fundo, tokens, neblina), com o zoom e o deslocamento da tela (pro minimapa). */
    public javafx.scene.Node contentNode() {
        return content;
    }

    /** Ponto do mapa no meio da tela. */
    public double[] viewCenter() {
        Point2D p = content.parentToLocal(getWidth() / 2, getHeight() / 2);
        return new double[]{p.getX(), p.getY()};
    }

    /** Igual, mas se a tela ainda esta deslizando, o ponto pra onde ela vai. */
    public double[] viewTarget() {
        if (panAnimation == null || panAnimation.getStatus() != javafx.animation.Animation.Status.RUNNING) return viewCenter();
        Point2D p = content.parentToLocal(getWidth() / 2 - (panToX - content.getTranslateX()),
                getHeight() / 2 - (panToY - content.getTranslateY()));
        return new double[]{p.getX(), p.getY()};
    }

    /** Leva a vista pra deixar (x, y) do mapa no meio da tela (deslizando, se {@code animate}). */
    public void centerOn(double x, double y, boolean animate) {
        Point2D p = content.localToParent(x, y);
        double tx = content.getTranslateX() + getWidth() / 2 - p.getX();
        double ty = content.getTranslateY() + getHeight() / 2 - p.getY();
        if (panAnimation != null) panAnimation.stop();
        if (!animate || getWidth() <= 0) {
            content.setTranslateX(tx);
            content.setTranslateY(ty);
            viewChanged();
            return;
        }
        panToX = tx;
        panToY = ty;
        panAnimation = new javafx.animation.Timeline(new javafx.animation.KeyFrame(javafx.util.Duration.millis(380),
                new javafx.animation.KeyValue(content.translateXProperty(), tx, javafx.animation.Interpolator.EASE_BOTH),
                new javafx.animation.KeyValue(content.translateYProperty(), ty, javafx.animation.Interpolator.EASE_BOTH)));
        panAnimation.setOnFinished(e -> viewChanged());
        panAnimation.play();
    }

    /** Anda a vista deste computador (pixels de tela; x positivo = olha mais pra direita). */
    public void panBy(double dx, double dy) {
        if (cameraLocked) return;
        if (panAnimation != null) panAnimation.stop();
        content.setTranslateX(content.getTranslateX() - dx);
        content.setTranslateY(content.getTranslateY() - dy);
        viewChanged();
    }

    /** Aproxima (> 1) ou afasta (< 1) sem tirar do lugar o ponto que esta no meio da tela. */
    public void zoomBy(double factor) {
        if (cameraLocked) return;
        double[] c = viewCenter();
        applyView(c[0], c[1], zoom * factor, false);
    }

    /** Mesma vista do mestre: o zoom dele e o centro dele. */
    public void applyView(double x, double y, double newZoom) {
        applyView(x, y, newZoom, true);
    }

    /** Sem {@code animate}, na hora (pra devolver a vista de antes). */
    public void applyView(double x, double y, double newZoom, boolean animate) {
        double z = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, newZoom));
        if (z != zoom) {
            zoom = z;
            content.setScaleX(zoom);
            content.setScaleY(zoom);
            updatePinScale();
        }
        centerOn(x, y, animate);
    }

    /** Quem e avisado do ping local (o Main manda pela rede). */
    public void setPingHandler(java.util.function.Consumer<Point2D> handler) {
        this.pingHandler = handler;
    }

    /**
     * "Olha aqui!": tres aneis dourados que crescem e somem em ~2,5 s, com o
     * nome de quem pingou. Puramente visual, nao muda a cena.
     */
    public void showPing(double x, double y, String who) {
        javafx.scene.Group ping = new javafx.scene.Group();
        ping.setMouseTransparent(true);
        double cell = Math.max(30, scene.getGrid().getCellSize());
        javafx.animation.ParallelTransition all = new javafx.animation.ParallelTransition();
        for (int i = 0; i < 3; i++) {
            javafx.scene.shape.Circle ring = new javafx.scene.shape.Circle(x, y, cell * 0.25);
            ring.setFill(Color.TRANSPARENT);
            ring.setStroke(Color.web("#FFCF7F"));
            ring.setStrokeWidth(3);
            ping.getChildren().add(ring);
            javafx.animation.ScaleTransition grow = new javafx.animation.ScaleTransition(javafx.util.Duration.millis(900), ring);
            grow.setFromX(1);
            grow.setFromY(1);
            grow.setToX(4);
            grow.setToY(4);
            javafx.animation.FadeTransition fade = new javafx.animation.FadeTransition(javafx.util.Duration.millis(900), ring);
            fade.setFromValue(1);
            fade.setToValue(0);
            javafx.animation.ParallelTransition one = new javafx.animation.ParallelTransition(grow, fade);
            one.setDelay(javafx.util.Duration.millis(i * 450));
            ring.setOpacity(0);
            all.getChildren().add(one);
        }
        javafx.scene.shape.Circle dot = new javafx.scene.shape.Circle(x, y, 5, Color.web("#FFCF7F"));
        ping.getChildren().add(dot);
        if (who != null && !who.isBlank()) {
            Label name = new Label(who);
            name.setStyle("-fx-background-color: rgba(0,0,0,0.75); -fx-text-fill: -c-accent-text; -fx-font-weight: bold;"
                    + " -fx-padding: 2 6 2 6; -fx-background-radius: 4;");
            name.setLayoutX(x + 10);
            name.setLayoutY(y - 28);
            ping.getChildren().add(name);
        }
        content.getChildren().add(ping);
        javafx.animation.FadeTransition out = new javafx.animation.FadeTransition(javafx.util.Duration.millis(500), ping);
        out.setDelay(javafx.util.Duration.millis(2000));
        out.setFromValue(1);
        out.setToValue(0);
        out.setOnFinished(ev -> content.getChildren().remove(ping));
        all.play();
        out.play();
    }

    private void centerEmptyState() {
        emptyStateLabel.setLayoutX((getWidth() - emptyStateLabel.getWidth()) / 2);
        emptyStateLabel.setLayoutY((getHeight() - emptyStateLabel.getHeight()) / 2);
    }

    /** Ferramenta de neblina do mestre: arrastar no mapa vazio revela
     * (reveal=true) ou cobre (false) as casas do retangulo. null desliga. */
    public void setFogTool(Boolean reveal, FogEditHandler handler) {
        this.fogTool = reveal;
        this.fogEditHandler = handler;
        if (reveal == null) fogPreview.setVisible(false);
    }

    public int gridCols() {
        double cell = Math.max(10, scene.getGrid().getCellSize());
        return (int) Math.ceil(mapW / cell);
    }

    public int gridRows() {
        double cell = Math.max(10, scene.getGrid().getCellSize());
        return (int) Math.ceil(mapH / cell);
    }

    /** Pinta a neblina por cima dos tokens (casa nao revelada = coberta). */
    private java.util.function.BiConsumer<java.util.List<int[]>, Boolean> fogCellsHandler;

    /** Neblina na grade hexagonal: recebe os hexagonos marcados pela ferramenta. */
    public void setFogCellsHandler(java.util.function.BiConsumer<java.util.List<int[]>, Boolean> handler) {
        this.fogCellsHandler = handler;
    }

    /** Todos os hexagonos do mapa (pra "Revelar tudo"). */
    public java.util.List<int[]> allHexCells() {
        return scene.getGrid().hexesCovering(mapW, mapH);
    }

    public void redrawFog() {
        com.vttcaseiro.model.Fog fog = scene.fogAt(viewFloor);
        if (!fog.isEnabled()) {
            shrinkCanvas(fogCanvas); // sem neblina: nao segura memoria de video a toa
            return;
        }
        sizeCanvas(fogCanvas);
        GraphicsContext gc = fogCanvas.getGraphicsContext2D();
        gc.setTransform(canvasScale, 0, 0, canvasScale, 0, 0);
        gc.clearRect(0, 0, mapW, mapH);
        boolean gm = isGmView() && perspectiveIds == null;
        gc.setFill(gm ? Color.rgb(0, 0, 0, 0.55) : Color.web("#0B0C0E"));
        double cell = Math.max(10, scene.getGrid().getCellSize());
        if (scene.getGrid().isHex()) {
            com.vttcaseiro.model.GridSettings g = scene.getGrid();
            double s = g.hexRadius() + 0.6; // um tiquinho maior: sem frestas entre os hexagonos
            double[] xs = new double[6];
            double[] ys = new double[6];
            for (int[] h : g.hexesCovering(mapW, mapH)) {
                if (fog.isRevealed(h[0], h[1])) continue;
                double[] c = g.hexCenter(h[0], h[1]);
                for (int i = 0; i < 6; i++) {
                    double ang = Math.toRadians(60 * i - 30);
                    xs[i] = c[0] + s * Math.cos(ang);
                    ys[i] = c[1] + s * Math.sin(ang);
                }
                gc.fillPolygon(xs, ys, 6);
            }
            return;
        }
        int cols = gridCols();
        int rows = gridRows();
        for (int c = 0; c < cols; c++) {
            for (int r = 0; r < rows; r++) {
                if (!fog.isRevealed(c, r)) gc.fillRect(c * cell, r * cell, cell + 0.5, cell + 0.5);
            }
        }
    }

    private static final int BLANK_COLS = 30;
    private static final int BLANK_ROWS = 20;

    private void updateEmptyStateVisibility() {
        // o cartao "Comece aqui" da tela principal faz o papel de tabuleiro vazio; aqui so fica o aviso da
        // cena escondida (jogador: o mestre esta preparando, o servidor nem mandou o que tem nela)
        boolean gm = isGmView();
        boolean curtain = scene.isHiddenFromPlayers() && !gm;
        if (curtain) {
            emptyStateLabel.setText("O mestre está preparando a cena...\nEla aparece aqui assim que ele mostrar.");
            emptyStateLabel.setStyle("-fx-text-fill: -c-text; -fx-font-size: 18px; -fx-text-alignment: center;"
                    + " -fx-background-color: -c-surface; -fx-padding: 18 26 18 26; -fx-background-radius: 10;");
            emptyStateLabel.toFront();
        }
        emptyStateLabel.setVisible(curtain);
        centerEmptyState();
    }

    /** Reaplica o aviso de cena escondida (chame depois de trocar quem e mestre ou a cena). */
    public void refreshCurtain() {
        updateEmptyStateVisibility();
    }

    /**
     * Onde colocar um token novo: no centro do que esta visivel agora
     * (descontando zoom/pan), alinhado na grade, deslocado {@code index}
     * casas pra direita pra varios tokens seguidos nao se empilharem.
     */
    public javafx.geometry.Point2D suggestTokenPosition(int index) {
        double cell = Math.max(10, scene.getGrid().getCellSize());
        javafx.geometry.Point2D center = content.parentToLocal(getWidth() / 2, getHeight() / 2);
        double x = Math.max(0, Math.floor(center.getX() / cell) * cell + (index % 6) * cell);
        double y = Math.max(0, Math.floor(center.getY() / cell) * cell + (index / 6) * cell);
        double[] snapped = scene.getGrid().snapTopLeft(x, y, 1);
        return new javafx.geometry.Point2D(snapped[0], snapped[1]);
    }

    /** Volta o zoom pra 1x e centraliza a navegacao -- o botao "Centralizar"
     * da barra de ferramentas flutuante usa isso. */
    public void resetView() {
        zoom = 1.0;
        content.setScaleX(1.0);
        content.setScaleY(1.0);
        content.setTranslateX(0);
        content.setTranslateY(0);
        updatePinScale();
    }

    public javafx.scene.image.Image backgroundImage() {
        return backgroundView.getImage();
    }

    /** Mostra o mapa inteiro na tela (bom pra mapa-mundo grande). */
    public void fitToView() {
        if (backgroundView.getImage() == null || getWidth() <= 0 || getHeight() <= 0) {
            resetView();
            return;
        }
        double z = Math.max(MIN_ZOOM, Math.min(1.0, Math.min(getWidth() / mapWidth(), getHeight() / mapHeight())));
        zoom = z;
        content.setScaleX(z);
        content.setScaleY(z);
        updatePinScale();
        content.applyCss();
        content.layout();
        javafx.geometry.Bounds b = content.getBoundsInParent();
        content.setTranslateX(content.getTranslateX() - b.getMinX() + (getWidth() - b.getWidth()) / 2);
        content.setTranslateY(content.getTranslateY() - b.getMinY() + (getHeight() - b.getHeight()) / 2);
    }

    // ------------------------------------------------------------------
    // Pins (pontos de informacao / atalhos pra outras cenas)
    // ------------------------------------------------------------------

    // ------------------------------------------------------------------
    // Objetos soltos no mapa (moveis, arvores, baus...)
    // ------------------------------------------------------------------

    /** O que o mapa pede quando o mestre mexe num objeto (o Main passa pela mesa/rede). */
    public interface ObjectHandler {
        /** Mudou posicao/tamanho/giro/oculto/travado. */
        void changed(com.vttcaseiro.model.MapObject o);

        void remove(com.vttcaseiro.model.MapObject o);

        void reorder(com.vttcaseiro.model.MapObject o, boolean toFront);

        void duplicate(com.vttcaseiro.model.MapObject o);

        /** Trocar a imagem (o lugar, o tamanho e o giro continuam). */
        default void changeImage(com.vttcaseiro.model.MapObject o) {
        }
    }

    private final Group objectLayer = new Group();
    /** Telhados e copas: por cima dos tokens, reagem a quem esta embaixo. */
    private final Group coverLayer = new Group();
    private final java.util.Map<javafx.scene.Node, com.vttcaseiro.model.MapObject> coverNodes = new java.util.LinkedHashMap<>();
    private ObjectHandler objectHandler;
    private boolean objectEditing;
    private String selectedObjectId;
    private final java.util.Map<String, Image> objectImageCache = new java.util.HashMap<>();

    public void setObjectHandler(ObjectHandler handler) {
        this.objectHandler = handler;
    }

    /** Modo "editar objetos" (mestre): objetos recebem clique/arraste; fora dele sao so cenario. */
    public void setObjectEditing(boolean on) {
        this.objectEditing = on;
        if (!on) selectedObjectId = null;
        redrawObjects();
    }

    public boolean isObjectEditing() {
        return objectEditing;
    }

    private Image objectImage(String assetId) {
        if (assetId == null || imageAssetService == null) return null;
        Image cached = objectImageCache.get(assetId);
        if (cached != null) return cached;
        try {
            SafeImage.Loaded l = SafeImage.read(imageAssetService.readBytes(assetId), 2048, 2048L * 2048L);
            if (l == null) return null;
            Image img = l.image();
            objectImageCache.put(assetId, img);
            return img;
        } catch (java.io.IOException ex) {
            return null; // imagem ainda chegando pela rede
        }
    }

    public void redrawObjects() {
        objectLayer.getChildren().clear();
        coverLayer.getChildren().clear();
        coverNodes.clear();
        boolean gm = isGmView();
        objectLayer.setMouseTransparent(!(objectEditing && gm));
        coverLayer.setMouseTransparent(!(objectEditing && gm));
        java.util.List<com.vttcaseiro.model.MapObject> ordered = new java.util.ArrayList<>(here(scene.getObjects()));
        ordered.sort(java.util.Comparator.comparing(o -> !o.isScar())); // cicatrizes ficam no chao, embaixo do resto
        for (com.vttcaseiro.model.MapObject o : ordered) {
            if (o.isHidden() && !gm) continue;
            javafx.scene.Node n = objectNode(o, gm);
            if (o.isCover()) {
                coverLayer.getChildren().add(n);
                coverNodes.put(n, o);
            } else {
                objectLayer.getChildren().add(n);
            }
        }
        if (gm && !playerScreen && perspectiveIds == null && scene.hasEntry() && scene.getEntryFloor() == viewFloor) {
            objectLayer.getChildren().add(entryMarker());
        }
        refreshCovers(null, null);
    }

    /** Marca da entrada do grupo (so o mestre ve). */
    private javafx.scene.Node entryMarker() {
        double cell = Math.max(10, scene.getGrid().getCellSize());
        double x = scene.getEntryX(), y = scene.getEntryY();
        javafx.scene.shape.Circle ring = new javafx.scene.shape.Circle(x, y, cell * 0.9);
        ring.setFill(Color.web("#3fa7ff", 0.12));
        ring.setStroke(Color.web("#3fa7ff", 0.85));
        ring.setStrokeWidth(2);
        ring.getStrokeDashArray().setAll(8.0, 6.0);
        javafx.scene.text.Text label = new javafx.scene.text.Text(com.vttcaseiro.app.I18n.tr("Entrada do grupo"));
        label.setFill(Color.web("#bfe2ff"));
        label.setStroke(Color.web("#0b2236"));
        label.setStrokeWidth(0.5);
        label.setStyle("-fx-font-size: " + Math.max(10, cell * 0.28) + "px; -fx-font-weight: bold;");
        label.setX(x - label.getLayoutBounds().getWidth() / 2);
        label.setY(y + cell * 0.9 + Math.max(12, cell * 0.3));
        javafx.scene.Group g = new javafx.scene.Group(ring, label);
        g.setMouseTransparent(true);
        return g;
    }

    /**
     * Telhado some pra quem tem token dentro; copa fica transparente com alguem embaixo. {@code moving}/{@code at}:
     * token sendo arrastado e o canto dele agora (o telhado reage durante o arraste).
     */
    private void refreshCovers(TokenModel moving, double[] at) {
        if (coverNodes.isEmpty()) return;
        boolean gm = isGmView();
        boolean asPlayer = (perspectiveIds != null && gm) || playerScreen;
        boolean gmView = gm && !asPlayer && !objectEditing;
        double cell = Math.max(10, scene.getGrid().getCellSize());
        java.util.List<double[]> all = new java.util.ArrayList<>();
        java.util.List<double[]> mine = new java.util.ArrayList<>();
        for (TokenModel t : here(scene.getTokens())) {
            if (!gm && t.isHiddenFromPlayers() || playerScreen && t.isHiddenFromPlayers()) continue;
            double x = t.getX(), y = t.getY();
            if (moving != null && at != null && moving.getId() != null && moving.getId().equals(t.getId())) {
                x = at[0];
                y = at[1];
            }
            double[] c = {x + cell * t.getWidthCells() / 2, y + cell * t.getHeightCells() / 2};
            all.add(c);
            boolean owned = t.getCharacterSheetId() != null || (t.getOwnerId() != null && !t.isForEveryone());
            boolean isMine = playerScreen ? owned
                    : asPlayer ? perspectiveIds.contains(t.getId())
                    : gm ? owned : tokenActions != null && tokenActions.canControl(t) && (!t.isForEveryone() || t.getCharacterSheetId() != null);
            if (isMine) mine.add(c);
        }
        for (var e : coverNodes.entrySet()) {
            com.vttcaseiro.model.MapObject o = e.getValue();
            boolean anyUnder = all.stream().anyMatch(c -> com.vttcaseiro.service.CoverRules.contains(o, c[0], c[1]));
            boolean mineUnder = mine.stream().anyMatch(c -> com.vttcaseiro.service.CoverRules.contains(o, c[0], c[1]));
            double op = objectEditing && gm ? 0.6 : com.vttcaseiro.service.CoverRules.opacity(o.getCover(), gmView, anyUnder, mineUnder);
            if (o.isHidden()) op = Math.min(op, 0.5);
            e.getKey().setOpacity(op);
        }
    }

    private javafx.scene.Node objectNode(com.vttcaseiro.model.MapObject o, boolean gm) {
        javafx.scene.Group node = new javafx.scene.Group();
        Image img = o.isScar() ? null : objectImage(o.getAssetId());
        javafx.scene.Node visual;
        if (o.isScar()) {
            visual = ScarArt.node(o.getScar(), o.getWidth(), o.getHeight(), o.getId().hashCode());
        } else if (img != null) {
            ImageView iv = new ImageView(img);
            iv.setPreserveRatio(false);
            stretchImage(iv, o.getWidth(), o.getHeight());
            iv.setSmooth(true);
            visual = iv;
        } else {
            Rectangle ph = new Rectangle(o.getWidth(), o.getHeight(), Color.web("#45342A", 0.5));
            ph.setStroke(Color.web("#B09A82"));
            ph.getStrokeDashArray().addAll(6.0, 4.0);
            visual = ph;
        }
        node.getChildren().add(visual);
        boolean selected = objectEditing && o.getId().equals(selectedObjectId);
        if (selected || (objectEditing && o.isLocked())) {
            Rectangle outline = new Rectangle(-2, -2, o.getWidth() + 4, o.getHeight() + 4);
            outline.setFill(Color.TRANSPARENT);
            outline.setStroke(Color.web(o.isLocked() ? "#B09A82" : "#FFCF7F"));
            outline.setStrokeWidth(2 / zoom);
            outline.getStrokeDashArray().addAll(8.0, 5.0);
            outline.setMouseTransparent(true);
            node.getChildren().add(outline);
        }
        if (o.isHidden()) node.setOpacity(0.5);
        node.setLayoutX(o.getX());
        node.setLayoutY(o.getY());
        // giro em volta do centro do objeto
        node.getTransforms().add(new javafx.scene.transform.Rotate(o.getRotation(), o.getWidth() / 2, o.getHeight() / 2));
        if (!(objectEditing && gm)) return node;

        node.setCursor(o.isLocked() ? Cursor.DEFAULT : Cursor.MOVE);
        if (!o.getName().isBlank()) javafx.scene.control.Tooltip.install(node, new javafx.scene.control.Tooltip(o.getName()));
        double[] press = new double[4];
        boolean[] moved = {false};
        node.setOnMousePressed(e -> {
            if (e.getButton() == MouseButton.PRIMARY) {
                Point2D p = content.sceneToLocal(e.getSceneX(), e.getSceneY());
                press[0] = p.getX();
                press[1] = p.getY();
                press[2] = o.getX();
                press[3] = o.getY();
                moved[0] = false;
                if (!o.getId().equals(selectedObjectId)) {
                    selectedObjectId = o.getId();
                    javafx.application.Platform.runLater(this::redrawObjects);
                }
                e.consume();
            } else if (e.getButton() == MouseButton.SECONDARY && objectHandler != null) {
                selectedObjectId = o.getId();
                objectMenu(o).show(node, e.getScreenX(), e.getScreenY());
                e.consume();
            }
        });
        node.setOnMouseDragged(e -> {
            if (e.getButton() != MouseButton.PRIMARY || o.isLocked()) return;
            Point2D p = content.sceneToLocal(e.getSceneX(), e.getSceneY());
            double dx = p.getX() - press[0], dy = p.getY() - press[1];
            if (!moved[0] && Math.hypot(dx, dy) * zoom < 3) return;
            moved[0] = true;
            node.setLayoutX(press[2] + dx);
            node.setLayoutY(press[3] + dy);
            e.consume();
        });
        node.setOnMouseReleased(e -> {
            if (e.getButton() != MouseButton.PRIMARY) return;
            if (moved[0] && objectHandler != null) {
                double nx = node.getLayoutX(), ny = node.getLayoutY();
                if (e.isAltDown() || scene.getGrid().isGridless()) {
                    o.setPosition(nx, ny);
                } else {
                    // encaixa o canto na grade (Alt solta livre)
                    double c = scene.getGrid().getCellSize();
                    o.setPosition(Math.round(nx / (c / 2)) * (c / 2), Math.round(ny / (c / 2)) * (c / 2));
                }
                objectHandler.changed(o);
            }
            moved[0] = false;
            e.consume();
        });
        node.setOnScroll(e -> {
            // Ctrl+roda = tamanho; Shift+roda = gira (sem Ctrl/Shift a roda continua dando zoom no mapa)
            if (objectHandler == null || o.isLocked()) return;
            if (e.isControlDown()) {
                o.scaleBy(e.getDeltaY() > 0 ? 1.1 : 1 / 1.1);
            } else if (e.isShiftDown()) {
                o.setRotation(o.getRotation() + ((e.getDeltaY() != 0 ? e.getDeltaY() : e.getDeltaX()) > 0 ? 15 : -15));
            } else {
                return;
            }
            objectHandler.changed(o);
            e.consume();
        });
        return node;
    }

    private javafx.scene.control.ContextMenu objectMenu(com.vttcaseiro.model.MapObject o) {
        javafx.scene.control.ContextMenu m = new javafx.scene.control.ContextMenu();
        Runnable apply = () -> objectHandler.changed(o);
        javafx.scene.control.Menu size = new javafx.scene.control.Menu("Tamanho");
        size.getItems().addAll(
                menuItem("Maior (+25%)   Ctrl+roda", () -> { o.scaleBy(1.25); apply.run(); }),
                menuItem("Menor (-20%)", () -> { o.scaleBy(0.8); apply.run(); }),
                menuItem("1 casa", () -> { fitCells(o, 1); apply.run(); }),
                menuItem("2 casas", () -> { fitCells(o, 2); apply.run(); }),
                menuItem("3 casas", () -> { fitCells(o, 3); apply.run(); }));
        javafx.scene.control.Menu rot = new javafx.scene.control.Menu("Girar");
        rot.getItems().addAll(
                menuItem("45\u00b0 hor\u00e1rio   Shift+roda", () -> { o.setRotation(o.getRotation() + 45); apply.run(); }),
                menuItem("90\u00b0 hor\u00e1rio", () -> { o.setRotation(o.getRotation() + 90); apply.run(); }),
                menuItem("90\u00b0 anti-hor\u00e1rio", () -> { o.setRotation(o.getRotation() - 90); apply.run(); }),
                menuItem("Voltar ao normal", () -> { o.setRotation(0); apply.run(); }));
        javafx.scene.control.Menu cover = new javafx.scene.control.Menu("Por cima dos tokens");
        String now = o.getCover();
        cover.getItems().addAll(
                menuItem((com.vttcaseiro.model.MapObject.COVER_ROOF.equals(now) ? "\u2713 " : "")
                        + "Telhado: esconde o interior e some pra quem tiver um token dentro",
                        () -> { o.setCover(com.vttcaseiro.model.MapObject.COVER_ROOF); apply.run(); }),
                menuItem((com.vttcaseiro.model.MapObject.COVER_CANOPY.equals(now) ? "\u2713 " : "")
                        + "Copa, ponte ou toldo: fica transparente quando alguém passa embaixo",
                        () -> { o.setCover(com.vttcaseiro.model.MapObject.COVER_CANOPY); apply.run(); }),
                menuItem((now == null ? "\u2713 " : "") + "Objeto comum (embaixo dos tokens)",
                        () -> { o.setCover(null); apply.run(); }));
        m.getItems().addAll(size, rot, cover,
                menuItem("Trazer para a frente", () -> objectHandler.reorder(o, true)),
                menuItem("Mandar para o fundo", () -> objectHandler.reorder(o, false)),
                new javafx.scene.control.SeparatorMenuItem(),
                menuItem(o.isHidden() ? "Mostrar aos jogadores" : "Esconder dos jogadores", () -> { o.setHidden(!o.isHidden()); apply.run(); }),
                menuItem(o.isLocked() ? "Destravar" : "Travar (n\u00e3o arrasta sem querer)", () -> { o.setLocked(!o.isLocked()); apply.run(); }),
                menuItem("Trocar imagem...", () -> objectHandler.changeImage(o)),
                menuItem("Duplicar", () -> objectHandler.duplicate(o)),
                new javafx.scene.control.SeparatorMenuItem(),
                menuItem("Apagar objeto", () -> objectHandler.remove(o)));
        return m;
    }

    /** Ajusta o lado maior pra N casas, mantendo a proporcao e o centro. */
    private void fitCells(com.vttcaseiro.model.MapObject o, int cells) {
        double target = cells * Math.max(10, scene.getGrid().getCellSize());
        double factor = target / Math.max(o.getWidth(), o.getHeight());
        o.scaleBy(factor);
    }

    /** O que o mapa pede quando mexem num pin (o Main mostra cartao, dialogo, troca de cena). */
    public interface PinHandler {
        /** Clique com a ferramenta de pin num lugar vazio. */
        void create(double x, double y);

        /** Clique no pin: abre o cartao de informacao. */
        void open(com.vttcaseiro.model.MapPin pin);

        /** Mestre arrastou o pin. */
        void moved(com.vttcaseiro.model.MapPin pin, double x, double y);

        /** Botao direito (mestre): editar. */
        void edit(com.vttcaseiro.model.MapPin pin);

        /** Travar ou destravar. */
        default void lock(com.vttcaseiro.model.MapPin pin, boolean locked) {
        }

        /** Botao direito (mestre): apagar. */
        void remove(com.vttcaseiro.model.MapPin pin);
    }

    private final Group pinLayer = new Group();
    private PinHandler pinHandler;
    private boolean pinTool;

    public void setPinHandler(PinHandler handler) {
        this.pinHandler = handler;
    }

    /** Ferramenta "Pin": clicar no mapa cria um pin ali. */
    public void setPinTool(boolean on) {
        this.pinTool = on;
        setCursor(on ? Cursor.CROSSHAIR : Cursor.DEFAULT);
    }

    // ---------------- Marcas particulares (so de quem marcou, nunca vao pela rede) ----------------

    /** Quem fornece e mexe nas marcas deste mapa (null = esta tela nao mostra marcas, ex.: TV). */
    public interface MarkHandler {
        java.util.List<com.vttcaseiro.library.PrivateMarks.Mark> marks();

        void create(double x, double y);

        void open(com.vttcaseiro.library.PrivateMarks.Mark mark);

        void moved(com.vttcaseiro.library.PrivateMarks.Mark mark, double x, double y);
    }

    private final Group markLayer = new Group();
    private MarkHandler markHandler;
    private boolean markTool;

    public void setMarkHandler(MarkHandler handler) {
        this.markHandler = handler;
        redrawMarks();
    }

    /** Ferramenta "Minha marca": clicar no mapa marca ali. */
    public void setMarkTool(boolean on) {
        this.markTool = on;
        if (on) setCursor(Cursor.CROSSHAIR);
        else if (!pinTool) setCursor(Cursor.DEFAULT);
    }

    public void redrawMarks() {
        markLayer.getChildren().clear();
        if (markHandler == null) return;
        for (com.vttcaseiro.library.PrivateMarks.Mark m : markHandler.marks()) markLayer.getChildren().add(markNode(m));
        updatePinScale();
    }

    private javafx.scene.Node markNode(com.vttcaseiro.library.PrivateMarks.Mark m) {
        javafx.scene.shape.SVGPath flag = new javafx.scene.shape.SVGPath();
        flag.setContent("M-1 -26 L-1 0 L1 0 L1 -14 L14 -19 L1 -26 Z");
        flag.setFill(Color.web("#B48CFF"));
        flag.setStroke(Color.web("#1B1411"));
        flag.setStrokeWidth(1.2);
        flag.setEffect(new javafx.scene.effect.DropShadow(5, Color.rgb(0, 0, 0, 0.6)));
        javafx.scene.shape.Circle foot = new javafx.scene.shape.Circle(0, 0, 3, Color.web("#1B1411"));
        Group node = new Group(foot, flag);
        if (!m.getText().isBlank()) {
            Label label = new Label(m.getText().length() > 40 ? m.getText().substring(0, 39) + "\u2026" : m.getText());
            label.getStyleClass().add("no-translate");
            label.setStyle("-fx-background-color: #2A2140E6; -fx-background-radius: 6; -fx-text-fill: #EDE4FF;"
                    + " -fx-font-size: 11px; -fx-padding: 1 6 1 6;");
            label.setMouseTransparent(true);
            label.layoutBoundsProperty().addListener((o, a, b) -> {
                label.setLayoutX(-b.getWidth() / 2);
                label.setLayoutY(6);
            });
            node.getChildren().add(label);
        }
        node.setLayoutX(m.getX());
        node.setLayoutY(m.getY());
        node.setCursor(Cursor.HAND);
        javafx.scene.control.Tooltip tip = new javafx.scene.control.Tooltip((m.getText().isBlank() ? "(marca sem texto)" : m.getText())
                + "\n(só você vê; clique pra editar, arraste pra mover)");
        javafx.scene.control.Tooltip.install(flag, tip);
        double[] press = new double[4];
        boolean[] dragging = {false};
        node.setOnMousePressed(e -> {
            if (e.getButton() != MouseButton.PRIMARY) return;
            Point2D p = content.sceneToLocal(e.getSceneX(), e.getSceneY());
            press[0] = p.getX();
            press[1] = p.getY();
            press[2] = m.getX();
            press[3] = m.getY();
            dragging[0] = false;
            e.consume();
        });
        node.setOnMouseDragged(e -> {
            if (e.getButton() != MouseButton.PRIMARY) return;
            Point2D p = content.sceneToLocal(e.getSceneX(), e.getSceneY());
            double dx = p.getX() - press[0], dy = p.getY() - press[1];
            if (!dragging[0] && Math.hypot(dx, dy) * zoom < 5) return;
            dragging[0] = true;
            node.setLayoutX(press[2] + dx);
            node.setLayoutY(press[3] + dy);
            e.consume();
        });
        node.setOnMouseReleased(e -> {
            if (e.getButton() != MouseButton.PRIMARY || markHandler == null) return;
            if (dragging[0]) markHandler.moved(m, node.getLayoutX(), node.getLayoutY());
            else markHandler.open(m);
            dragging[0] = false;
            e.consume();
        });
        node.setOnMouseClicked(javafx.scene.input.MouseEvent::consume);
        return node;
    }

    public void redrawPins() {
        redrawMarks();
        pinLayer.getChildren().clear();
        boolean gm = isGmView();
        for (com.vttcaseiro.model.MapPin pin : here(scene.getPins())) {
            if (pin.isHidden() && !gm || !PinView.shows(pin.getKind())) continue;
            javafx.scene.Node node = pinNode(pin, gm);
            node.getProperties().put("pin", pin);
            pinLayer.getChildren().add(node);
        }
        updatePinScale();
    }

    /** Circulos das auras (por baixo dos tokens), so pra quem ve o token. */
    private void drawAuras() {
        auraLayer.getChildren().clear();
        double cell = Math.max(1, scene.getGrid().getCellSize());
        double fpc = scene.getGrid().getFeetPerCell() > 0 ? scene.getGrid().getFeetPerCell() : 5;
        for (TokenModel t : here(scene.getTokens())) {
            for (com.vttcaseiro.model.Aura a : t.getAuras()) {
                if (a.getRadiusFeet() <= 0) continue;
                double r = a.getRadiusFeet() / fpc * cell + cell * Math.max(t.getWidthCells(), t.getHeightCells()) / 2.0;
                javafx.scene.shape.Circle c = new javafx.scene.shape.Circle(t.getX() + cell * t.getWidthCells() / 2.0,
                        t.getY() + cell * t.getHeightCells() / 2.0, r);
                Color tint = com.vttcaseiro.model.Aura.ENEMIES.equals(a.getTarget()) ? Color.web("#D9544C")
                        : Color.web("#E8A23E");
                c.setFill(tint.deriveColor(0, 1, 1, 0.06));
                c.setStroke(tint.deriveColor(0, 1, 1, 0.55));
                c.getStrokeDashArray().setAll(8.0, 6.0);
                c.setStrokeWidth(2);
                c.setMouseTransparent(true);
                auraLayer.getChildren().add(c);
            }
        }
    }

    private final Group auraLayer = new Group();

    private boolean isInRing(javafx.scene.Node n) {
        for (javafx.scene.Node p = n; p != null; p = p.getParent()) if (p == ringLayer) return true;
        return false;
    }

    /**
     * Rotulo: so o texto (nome de reino, cidade, rio), centrado no ponto e no tamanho do mapa: cresce com o zoom
     * como se estivesse desenhado. Contorno claro pra ler em cima do desenho; oculto fica meio apagado.
     */
    static Group labelNode(com.vttcaseiro.model.MapPin pin) {
        boolean title = com.vttcaseiro.model.MapPin.STYLE_TITLE.equals(pin.getLabelStyle());
        javafx.scene.text.Font font = title
                ? javafx.scene.text.Font.font("Georgia", javafx.scene.text.FontWeight.BOLD, javafx.scene.text.FontPosture.ITALIC, pin.getLabelSize())
                : javafx.scene.text.Font.font("Segoe UI", javafx.scene.text.FontWeight.SEMI_BOLD, pin.getLabelSize());
        String text = pin.getTitle().isEmpty() ? "(rótulo)" : pin.getTitle();
        javafx.scene.text.Text halo = new javafx.scene.text.Text(text);
        halo.setFont(font);
        halo.setFill(null);
        halo.setStroke(title ? Color.rgb(255, 250, 235, 0.45) : Color.rgb(255, 250, 240, 0.8));
        halo.setStrokeWidth(Math.max(2, pin.getLabelSize() / 5));
        halo.setStrokeLineJoin(javafx.scene.shape.StrokeLineJoin.ROUND);
        javafx.scene.text.Text fill = new javafx.scene.text.Text(text);
        fill.setFont(font);
        fill.setFill(title ? Color.rgb(70, 35, 30, 0.8) : Color.rgb(0x1e, 0x18, 0x14));
        for (javafx.scene.text.Text t : java.util.List.of(halo, fill)) {
            t.setTextOrigin(javafx.geometry.VPos.CENTER);
            t.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
        }
        double w = fill.getLayoutBounds().getWidth();
        halo.setLayoutX(-w / 2);
        fill.setLayoutX(-w / 2);
        Group g = new Group(halo, fill);
        g.setUserData("rotulo");
        if (pin.isHidden()) g.setOpacity(0.5);
        return g;
    }

    /**
     * Pins ficam do mesmo tamanho na tela com qualquer zoom (senao somem no mapa-mundo), vezes o tamanho escolhido
     * (PinView) e o do proprio pin. Rotulo e do tamanho do mapa. A escala gira em torno do ponto marcado (0, 0): com
     * setScaleX ela girava no meio do desenho + nome, e o pin saia do lugar com zoom grande.
     */
    public void updatePinScale() {
        double markScale = PinView.pinScale() / zoom;
        for (javafx.scene.Node n : markLayer.getChildren()) n.getTransforms().setAll(new javafx.scene.transform.Scale(markScale, markScale, 0, 0));
        for (javafx.scene.Node n : pinLayer.getChildren()) {
            boolean label = "rotulo".equals(n.getUserData());
            double own = n.getProperties().get("pin") instanceof com.vttcaseiro.model.MapPin p ? p.getScale() : 1;
            double s = label ? PinView.labelScale() : PinView.pinScale() * own / zoom;
            n.getTransforms().setAll(new javafx.scene.transform.Scale(s, s, 0, 0));
        }
    }

    private javafx.scene.Node pinNode(com.vttcaseiro.model.MapPin pin, boolean gm) {
        Group node;
        javafx.scene.Node tipTarget;
        if (pin.isLabel()) {
            node = labelNode(pin);
            tipTarget = node;
        } else {
        Color color = Color.web(Icons.pinColor(pin.getKind()));
        javafx.scene.shape.Circle disc = new javafx.scene.shape.Circle(0, 0, 16, color);
        disc.setStroke(Color.web("#1B1411"));
        disc.setStrokeWidth(2.5);
        disc.setEffect(new javafx.scene.effect.DropShadow(8, Color.rgb(0, 0, 0, 0.6)));
        javafx.scene.shape.SVGPath glyph = Icons.pinPath(pin.getKind());
        glyph.setFill(Color.web("#FFF8EC"));
        glyph.setScaleX(0.75);
        glyph.setScaleY(0.75);
        glyph.setLayoutX(-12);
        glyph.setLayoutY(-12);
        Group marker = new Group(disc, glyph);
        if (pin.getLinkedScene() != null) {
            // selinho: este pin abre outro mapa
            javafx.scene.shape.Circle badge = new javafx.scene.shape.Circle(12, -12, 7, Color.web("#1B1411"));
            badge.setStroke(Color.web("#FFCF7F"));
            badge.setStrokeWidth(1.5);
            javafx.scene.shape.SVGPath arrow = new javafx.scene.shape.SVGPath();
            arrow.setContent("M9 -15 h6 v6 M15 -15 l-6 6");
            arrow.setStroke(Color.web("#FFCF7F"));
            arrow.setStrokeWidth(1.6);
            arrow.setFill(null);
            marker.getChildren().addAll(badge, arrow);
        }
        if (pin.isHidden()) {
            disc.getStrokeDashArray().addAll(4.0, 3.0);
            disc.setStroke(Color.web("#F6E9D3"));
            marker.setOpacity(0.6);
        }
        Label label = new Label(pin.getTitle().isEmpty() ? "(sem nome)" : pin.getTitle());
        label.setStyle("-fx-background-color: #1B1411D9; -fx-background-radius: 6; -fx-text-fill: -c-text;"
                + " -fx-font-size: 12px; -fx-font-weight: bold; -fx-padding: 2 7 2 7;");
        label.setMouseTransparent(true);
        label.layoutBoundsProperty().addListener((o, a, b) -> {
            label.setLayoutX(-b.getWidth() / 2);
            label.setLayoutY(20);
        });
        node = PinView.names() ? new Group(marker, label) : new Group(marker);
        tipTarget = marker;
        }
        node.setLayoutX(pin.getX());
        node.setLayoutY(pin.getY());
        node.setCursor(Cursor.HAND);
        String tip = pin.getTitle() + (pin.getLinkedScene() != null ? "\nAbre: " + pin.getLinkedScene() : "")
                + (pin.isHidden() ? "\n(oculto: só você vê)" : "") + (gm && pin.isLocked() ? "\n(travado)" : "");
        javafx.scene.control.Tooltip.install(tipTarget, new javafx.scene.control.Tooltip(tip));

        double[] press = new double[4];
        boolean[] dragging = {false};
        node.setFocusTraversable(false);
        node.setOnMousePressed(e -> {
            // botao direito (menu do pin) funciona com qualquer ferramenta; o esquerdo so quando ela deixa
            if (e.getButton() != MouseButton.SECONDARY && !pinDraggable()) return;
            if (e.getButton() == MouseButton.PRIMARY) {
                if (isGmView()) node.requestFocus(); // Delete apaga o pin em foco
                Point2D p = content.sceneToLocal(e.getSceneX(), e.getSceneY());
                press[0] = p.getX();
                press[1] = p.getY();
                press[2] = pin.getX();
                press[3] = pin.getY();
                dragging[0] = false;
                e.consume();
            } else if (e.getButton() == MouseButton.SECONDARY && isGmView() && pinHandler != null) {
                javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu();
                javafx.scene.control.MenuItem open = new javafx.scene.control.MenuItem("Abrir cartão");
                open.setOnAction(a -> pinHandler.open(pin));
                javafx.scene.control.MenuItem ed = new javafx.scene.control.MenuItem("Editar pin...");
                ed.setOnAction(a -> pinHandler.edit(pin));
                javafx.scene.control.MenuItem lock = new javafx.scene.control.MenuItem(
                        pin.isLocked() ? "Destravar pin" : "Travar pin (não arrasta nem apaga sem querer)");
                lock.setOnAction(a -> pinHandler.lock(pin, !pin.isLocked()));
                javafx.scene.control.MenuItem rm = new javafx.scene.control.MenuItem("Apagar pin (Delete)");
                rm.setOnAction(a -> pinHandler.remove(pin));
                rm.setDisable(pin.isLocked());
                menu.getItems().addAll(open, ed, lock, rm);
                menu.show(node, e.getScreenX(), e.getScreenY());
                e.consume();
            }
        });
        node.setOnMouseDragged(e -> {
            // confere agora (nao na hora em que o pin foi desenhado): quem nao e mestre nao arrasta
            if (e.getButton() != MouseButton.PRIMARY || !isGmView() || !pinDraggable()) return;
            if (pin.isLocked()) {
                e.consume(); // travado: nem o pin nem o mapa se mexem
                return;
            }
            Point2D p = content.sceneToLocal(e.getSceneX(), e.getSceneY());
            double dx = p.getX() - press[0], dy = p.getY() - press[1];
            if (!dragging[0] && Math.hypot(dx, dy) * zoom < 5) return;
            dragging[0] = true;
            node.setLayoutX(press[2] + dx);
            node.setLayoutY(press[3] + dy);
            e.consume();
        });
        node.setOnMouseReleased(e -> {
            if (e.getButton() != MouseButton.PRIMARY || !pinDraggable() || pinHandler == null) return;
            if (dragging[0] && !isGmView()) {
                node.setLayoutX(pin.getX()); // virou jogador no meio do arraste: o pin volta
                node.setLayoutY(pin.getY());
            } else if (dragging[0]) {
                pinHandler.moved(pin, node.getLayoutX(), node.getLayoutY());
            } else if (pinTool && isGmView()) {
                pinHandler.edit(pin);
            } else {
                pinHandler.open(pin);
            }
            dragging[0] = false;
            e.consume();
        });
        node.setOnKeyPressed(e -> {
            if (!isGmView() || pinHandler == null) return;
            if (e.getCode() == javafx.scene.input.KeyCode.DELETE || e.getCode() == javafx.scene.input.KeyCode.BACK_SPACE) {
                if (!pin.isLocked()) pinHandler.remove(pin);
                e.consume();
            }
        });
        node.focusedProperty().addListener((o, was, now) -> node.setStyle(now
                ? "-fx-effect: dropshadow(gaussian, #FFCF7F, 10, 0.5, 0, 0);" : ""));
        return node;
    }

    /** Pin aceita clique/arraste com o esquerdo: sem ferramenta, com a de pin ou com a regua (que so mede). */
    private boolean pinDraggable() {
        return noToolActive() || pinTool || (measuring && wallTool == null && drawTool == null && !templating && fogTool == null);
    }

    /** Define quem e avisado quando uma ficha e arrastada pro mapa (ver
     * CharacterSheetView, que e quem inicia o arrasto). */
    public void setCharacterDropHandler(CharacterDropHandler handler) {
        this.characterDropHandler = handler;
    }

    /** Liga/desliga o modo "medir" -- enquanto ligado, clicar-e-arrastar
     * com o botao ESQUERDO numa area vazia do mapa desenha a regua (ver
     * onMapPressed/onMapDragged). Desligar esconde a regua se estivesse
     * visivel (nao faz sentido deixar uma medicao antiga na tela depois
     * de sair do modo). */
    public void setMeasuring(boolean measuring) {
        this.measuring = measuring;
        if (!measuring) {
            if (measureLine.isVisible() && measureHandler != null) measureHandler.measured(java.util.List.of(), "", true);
            measureLine.setVisible(false);
            measureLabel.setVisible(false);
        }
    }

    /** Liga/desliga o modo "template de área" (ver campo templating acima).
     * shapeType e um dos textos do ComboBox da barra flutuante ("Circulo",
     * "Cone", "Linha" ou "Cubo") -- quem decide o que cada um significa e
     * {@link #finishTemplate}. Desligar NAO apaga o template desenhado
     * (diferente do measuring) -- a ideia e deixar a area visivel enquanto
     * o jogador resolve a acao; use {@link #clearTemplate()} pra isso. */
    public void setTemplating(boolean templating, String shapeType) {
        this.templating = templating;
        this.templateShapeType = shapeType;
    }

    public void setTemplateShapeType(String shapeType) {
        this.templateShapeType = shapeType;
    }

    // ---------------- area de magia presa no cursor

    private String armedShape;
    private double armedSizePx;
    private double[] armedOrigin;
    private java.util.function.Consumer<java.util.List<TokenModel>> armedDone;
    private Runnable armedCancel;

    /**
     * Area de magia presa no cursor: circulo e cubo seguem o mouse; cone e linha saem de {@code origin} (o
     * conjurador; null = do ponto do mouse, apontando pra direita) na direcao do mouse. Clique marca e devolve os
     * tokens dentro; Esc ou botao direito cancela.
     */
    public void armArea(String shape, double sizePx, double[] origin,
                        java.util.function.Consumer<java.util.List<TokenModel>> done, Runnable cancel) {
        disarmArea();
        armedShape = shape;
        armedSizePx = Math.max(5, sizePx);
        armedOrigin = origin;
        armedDone = done;
        armedCancel = cancel;
        setCursor(Cursor.CROSSHAIR);
        requestFocus();
    }

    private double[] lastArmedPoint;

    /** Onde a ultima area de magia foi solta (pro efeito visual), e de onde ela saiu (cone/linha). */
    public double[] lastArmedPoint() {
        return lastArmedPoint;
    }

    public double[] lastArmedOrigin() {
        return armedOrigin;
    }

    // ---------------- efeitos visuais de magia (abaixo da escuridao: quem nao ve o lugar nao ve o efeito)

    private final javafx.scene.Group fxLayer = new javafx.scene.Group();

    public void playEffect(com.vttcaseiro.model.MapEffect e) {
        if (e == null || !e.valid() || scene.knownFloor(e.floor) != viewFloor) return;
        Color c = Color.web(com.vttcaseiro.model.MapEffect.colorOf(e.damageType));
        javafx.scene.Group g = new javafx.scene.Group();
        g.setMouseTransparent(true);
        fxLayer.getChildren().add(g);
        javafx.animation.Animation anim;
        if (com.vttcaseiro.model.MapEffect.BOLT.equals(e.kind)) {
            javafx.scene.shape.Line beam = new javafx.scene.shape.Line(e.fromX, e.fromY, e.fromX, e.fromY);
            beam.setStroke(c);
            beam.setStrokeWidth(5);
            beam.setStrokeLineCap(javafx.scene.shape.StrokeLineCap.ROUND);
            beam.setEffect(new javafx.scene.effect.DropShadow(16, c));
            javafx.scene.shape.Circle hit = burstCircle(e.x, e.y, Math.max(20, e.radius), c);
            hit.setScaleX(0.1);
            hit.setScaleY(0.1);
            g.getChildren().addAll(beam, hit);
            javafx.animation.Timeline travel = new javafx.animation.Timeline(
                    new javafx.animation.KeyFrame(javafx.util.Duration.millis(260),
                            new javafx.animation.KeyValue(beam.endXProperty(), e.x),
                            new javafx.animation.KeyValue(beam.endYProperty(), e.y)));
            javafx.animation.ParallelTransition boom = burstAnimation(hit, 0.1);
            javafx.animation.FadeTransition fadeBeam = new javafx.animation.FadeTransition(javafx.util.Duration.millis(450), beam);
            fadeBeam.setToValue(0);
            anim = new javafx.animation.SequentialTransition(travel, new javafx.animation.ParallelTransition(boom, fadeBeam));
        } else if (com.vttcaseiro.model.MapEffect.GLOW.equals(e.kind)) {
            javafx.scene.shape.Circle glow = burstCircle(e.x, e.y, e.radius, c);
            glow.setOpacity(0);
            g.getChildren().add(glow);
            javafx.animation.FadeTransition in = new javafx.animation.FadeTransition(javafx.util.Duration.millis(300), glow);
            in.setToValue(1);
            javafx.animation.FadeTransition out = new javafx.animation.FadeTransition(javafx.util.Duration.millis(700), glow);
            out.setToValue(0);
            javafx.animation.ScaleTransition grow = new javafx.animation.ScaleTransition(javafx.util.Duration.millis(1000), glow);
            grow.setFromX(0.7);
            grow.setFromY(0.7);
            grow.setToX(1.15);
            grow.setToY(1.15);
            anim = new javafx.animation.ParallelTransition(grow, new javafx.animation.SequentialTransition(in, out));
        } else {
            javafx.scene.shape.Circle ball = burstCircle(e.x, e.y, e.radius, c);
            javafx.scene.shape.Circle ring = new javafx.scene.shape.Circle(e.x, e.y, e.radius);
            ring.setFill(Color.TRANSPARENT);
            ring.setStroke(c);
            ring.setStrokeWidth(4);
            g.getChildren().addAll(ball, ring);
            anim = new javafx.animation.ParallelTransition(burstAnimation(ball, 0.15), burstAnimation(ring, 0.3));
        }
        anim.setOnFinished(ev -> fxLayer.getChildren().remove(g));
        anim.play();
    }

    private static javafx.scene.shape.Circle burstCircle(double x, double y, double r, Color c) {
        javafx.scene.shape.Circle ball = new javafx.scene.shape.Circle(x, y, r);
        ball.setFill(new javafx.scene.paint.RadialGradient(0, 0, 0.5, 0.5, 0.5, true, javafx.scene.paint.CycleMethod.NO_CYCLE,
                new javafx.scene.paint.Stop(0, Color.WHITE.interpolate(c, 0.4)),
                new javafx.scene.paint.Stop(0.55, Color.color(c.getRed(), c.getGreen(), c.getBlue(), 0.75)),
                new javafx.scene.paint.Stop(1, Color.color(c.getRed(), c.getGreen(), c.getBlue(), 0))));
        ball.setMouseTransparent(true);
        return ball;
    }

    /** Cresce depressa e some. */
    private static javafx.animation.ParallelTransition burstAnimation(javafx.scene.Node n, double from) {
        javafx.animation.ScaleTransition grow = new javafx.animation.ScaleTransition(javafx.util.Duration.millis(380), n);
        grow.setFromX(from);
        grow.setFromY(from);
        grow.setToX(1);
        grow.setToY(1);
        javafx.animation.FadeTransition fade = new javafx.animation.FadeTransition(javafx.util.Duration.millis(520), n);
        fade.setDelay(javafx.util.Duration.millis(300));
        fade.setFromValue(1);
        fade.setToValue(0);
        return new javafx.animation.ParallelTransition(grow, fade);
    }

    public boolean isAreaArmed() {
        return armedShape != null;
    }

    private void disarmArea() {
        armedShape = null;
        armedDone = null;
        armedCancel = null;
        setCursor(Cursor.DEFAULT);
    }

    private void drawArmed(double px, double py) {
        String keep = templateShapeType;
        templateShapeType = armedShape;
        double s = armedSizePx;
        switch (armedShape) {
            case "Cubo" -> drawTemplate(px - s / 2, py - s / 2, px + s / 2, py + s / 2);
            case "Cone", "Linha" -> {
                double ox = armedOrigin != null ? armedOrigin[0] : px;
                double oy = armedOrigin != null ? armedOrigin[1] : py;
                double dx = px - ox, dy = py - oy, len = Math.hypot(dx, dy);
                if (len < 1) {
                    dx = 1;
                    dy = 0;
                    len = 1;
                }
                drawTemplate(ox, oy, ox + dx / len * s, oy + dy / len * s);
            }
            default -> drawTemplate(px, py, px + s, py);
        }
        templateShapeType = keep;
    }

    /** Tokens com o centro dentro da area desenhada agora. */
    public java.util.List<TokenModel> tokensInTemplate() {
        java.util.List<TokenModel> out = new java.util.ArrayList<>();
        if (templateGroup.getChildren().isEmpty() || !(templateGroup.getChildren().get(0) instanceof javafx.scene.shape.Shape shape)) return out;
        for (TokenModel t : here(scene.getTokens())) {
            double[] c = centerOf(t);
            if (shape.contains(shape.parentToLocal(c[0], c[1]))) out.add(t);
        }
        return out;
    }

    /** Troca os alvos marcados por estes. */
    public void setTargets(java.util.Collection<TokenModel> tokens) {
        targetIds.clear();
        for (TokenModel t : tokens) targetIds.add(t.getId());
        refreshTargetMarkers();
    }

    private void onArmedEvent(javafx.event.Event ev) {
        if (armedShape == null) return;
        if (ev instanceof MouseEvent e) {
            Point2D p = content.sceneToLocal(e.getSceneX(), e.getSceneY());
            if (e.getEventType() == MouseEvent.MOUSE_MOVED || e.getEventType() == MouseEvent.MOUSE_DRAGGED) {
                drawArmed(p.getX(), p.getY());
            } else if (e.getEventType() == MouseEvent.MOUSE_PRESSED) {
                if (e.getButton() == MouseButton.PRIMARY) {
                    drawArmed(p.getX(), p.getY());
                    java.util.List<TokenModel> inside = tokensInTemplate();
                    lastArmedPoint = new double[]{p.getX(), p.getY()};
                    var done = armedDone;
                    disarmArea();
                    if (done != null) done.accept(inside);
                } else {
                    var cancel = armedCancel;
                    disarmArea();
                    clearTemplate();
                    if (cancel != null) cancel.run();
                }
            }
            e.consume();
        } else if (ev instanceof javafx.scene.input.KeyEvent k && k.getCode() == javafx.scene.input.KeyCode.ESCAPE) {
            var cancel = armedCancel;
            disarmArea();
            clearTemplate();
            if (cancel != null) cancel.run();
            k.consume();
        }
    }

    /** Apaga o template desenhado agora (se tiver algum). */
    public void clearTemplate() {
        templateGroup.getChildren().clear();
        lastTemplate = null;
    }

    /** Ultima area desenhada: forma + origem e ponta do arrasto (null = nenhuma). */
    private String lastTemplateShape;
    private double[] lastTemplate;

    /**
     * Onde por uma imagem que cobre a area desenhada: {x, y, largura, altura, giro em graus} no formato do objeto do
     * mapa (canto de cima a esquerda antes de girar; giro em volta do centro). Vazio sem area desenhada.
     */
    public java.util.Optional<double[]> effectPlacement() {
        if (lastTemplate == null) return java.util.Optional.empty();
        return java.util.Optional.of(effectBox(lastTemplateShape, lastTemplate[0], lastTemplate[1], lastTemplate[2],
                lastTemplate[3], scene.getGrid().getCellSize()));
    }

    public String lastTemplateShape() {
        return lastTemplate == null ? null : lastTemplateShape;
    }

    /**
     * Caixa da imagem do efeito pra cada forma (mesma geometria do drawTemplate):
     * <ul>
     * <li>Circulo: quadrado em volta do circulo (centro na origem).</li>
     * <li>Cubo: o proprio quadrado.</li>
     * <li>Cone: quadrado do comprimento, centrado no meio do cone e girado pra direcao dele -- a imagem deve
     *     apontar pra DIREITA (a base do cone na borda esquerda).</li>
     * <li>Linha: comprimento x 1 casa, girada pra direcao (imagem deitada, da esquerda pra direita).</li>
     * </ul>
     */
    public static double[] effectBox(String shape, double x1, double y1, double x2, double y2, double cellSize) {
        double dx = x2 - x1, dy = y2 - y1;
        double length = Math.max(1, Math.hypot(dx, dy));
        double angle = Math.toDegrees(Math.atan2(dy, dx));
        double cx = x1 + dx / 2, cy = y1 + dy / 2;
        return switch (shape == null ? "" : shape) {
            case "Cubo" -> {
                double side = Math.max(1, Math.max(Math.abs(dx), Math.abs(dy)));
                yield new double[]{dx >= 0 ? x1 : x1 - side, dy >= 0 ? y1 : y1 - side, side, side, 0};
            }
            case "Cone" -> new double[]{cx - length / 2, cy - length / 2, length, length, angle};
            case "Linha" -> {
                double w = Math.max(4, cellSize);
                yield new double[]{cx - length / 2, cy - w / 2, length, w, angle};
            }
            default -> new double[]{x1 - length, y1 - length, 2 * length, 2 * length, 0};
        };
    }

    private void onDragOver(DragEvent event) {
        if (event.getGestureSource() != this && event.getDragboard().hasString()) {
            event.acceptTransferModes(TransferMode.COPY);
        }
        event.consume();
    }

    private void onDragDropped(DragEvent event) {
        Dragboard db = event.getDragboard();
        boolean success = false;
        if (db.hasString() && characterDropHandler != null) {
            String characterId = db.getString();
            // mesma tecnica do arrasto de token (Parent.sceneToLocal): converte
            // a posicao da SCENE pro espaco de "content", que tem o zoom/pan
            // aplicado -- sem isso o token apareceria no lugar errado com zoom != 1.
            Point2D local = content.sceneToLocal(event.getSceneX(), event.getSceneY());
            characterDropHandler.handle(characterId, local.getX(), local.getY());
            success = true;
        }
        event.setDropCompleted(success);
        event.consume();
    }

    public SceneModel getSceneModel() {
        return scene;
    }

    /** Recarrega a imagem de fundo. Prefere scene.getBackgroundImageData()
     * (bytes embutidos, ver com.vttcaseiro.net.ImageCodec) a
     * scene.getBackgroundImagePath() -- e o que faz o mapa aparecer de
     * verdade pra quem recebeu a cena pela rede, nao so pra quem criou o
     * arquivo. Chame depois de trocar a cena no modelo. */
    public void loadBackgroundImage() {
        SafeImage.Loaded loaded = null;
        String bgAsset = scene.getBackgroundImageAssetId();
        if (bgAsset != null && bgAsset.equals(lastBackgroundAsset) && lastBackground != null) {
            loaded = lastBackground; // mesma cena de novo (troca/resync): reaproveita a imagem e a textura
        }
        // 1) asset por hash (formato atual), 2) base64 embutido (antigo), 3) caminho local.
        if (loaded == null && imageAssetService != null && bgAsset != null) {
            try {
                SafeImage.Loaded fromAsset = SafeImage.read(imageAssetService.readBytes(bgAsset));
                if (fromAsset != null) {
                    loaded = fromAsset;
                    lastBackgroundAsset = bgAsset;
                    lastBackground = fromAsset;
                }
            } catch (java.io.IOException ignored) {
                // asset ainda nao chegou pela rede -- tenta os outros jeitos
            }
        }
        if (loaded == null && scene.getBackgroundImageData() != null && !scene.getBackgroundImageData().isBlank()) {
            try {
                loaded = SafeImage.read(java.util.Base64.getDecoder().decode(scene.getBackgroundImageData()));
            } catch (IllegalArgumentException ignored) {
                // base64 quebrado: tenta o caminho
            }
        }
        if (loaded == null) {
            String path = scene.getBackgroundImagePath();
            if (path != null && !path.isBlank()) {
                // sem imagem valida -- fica so o tabuleiro, sem travar o programa
                loaded = SafeImage.read(new File(path));
            }
        }
        // Sem imagem: um "tabuleiro em branco" com grade, pra ja dar pra jogar sem mapa.
        SafeImage.Loaded shown = floorImage(loaded);
        backgroundView.setImage(shown == null ? null : shown.image());
        // o tamanho do mapa e sempre o da base: os andares ficam alinhados
        bgNativeW = loaded == null ? 0 : loaded.width();
        bgNativeH = loaded == null ? 0 : loaded.height();
        applyMapSize();
        redrawGrid();
        updateEmptyStateVisibility();
    }

    /** Redesenha as linhas da grade (chame depois de mudar tamanho/offset). */
    /** Grade de hexagonos "em pe" cobrindo a area do mapa. */
    private void drawHexGrid(GraphicsContext gc, double w, double h) {
        com.vttcaseiro.model.GridSettings g = scene.getGrid();
        double s = g.hexRadius();
        int rows = (int) Math.ceil(h / (1.5 * s)) + 2;
        int cols = (int) Math.ceil(w / g.getCellSize()) + 2;
        double[] xs = new double[6];
        double[] ys = new double[6];
        for (int r = -1; r < rows; r++) {
            int qStart = -(r / 2) - 2;
            for (int q = qStart; q < qStart + cols + 2; q++) {
                double[] c = g.hexCenter(q, r);
                if (c[0] < -g.getCellSize() || c[0] > w + g.getCellSize()) continue;
                for (int i = 0; i < 6; i++) {
                    double ang = Math.toRadians(60 * i - 30);
                    xs[i] = c[0] + s * Math.cos(ang);
                    ys[i] = c[1] + s * Math.sin(ang);
                }
                gc.strokePolygon(xs, ys, 6);
            }
        }
    }

    /**
     * Tamanho do mapa: o que o mestre escolheu em casas (a imagem estica pra caber), ou o tamanho da imagem, ou o
     * tabuleiro em branco de 30 x 20 casas.
     */
    private void applyMapSize() {
        com.vttcaseiro.model.GridSettings g = scene.getGrid();
        double cell = Math.max(10, g.getCellSize());
        Image img = backgroundView.getImage();
        double w;
        double h;
        if (g.hasCustomMapSize()) {
            w = g.getMapWidthCells() * cell;
            h = g.getMapHeightCells() * cell;
        } else if (bgNativeW > 0 && bgNativeH > 0) {
            w = bgNativeW;
            h = bgNativeH;
        } else if (img != null && viewFloor == 0) {
            w = img.getWidth();
            h = img.getHeight();
        } else {
            w = cell * BLANK_COLS;
            h = cell * BLANK_ROWS;
        }
        // valores absurdos (NaN, infinito, gigantes) nao podem chegar na placa de video
        if (!Double.isFinite(w) || w < 1) w = cell * BLANK_COLS;
        if (!Double.isFinite(h) || h < 1) h = cell * BLANK_ROWS;
        w = Math.min(w, MAP_MAX_SIDE);
        h = Math.min(h, MAP_MAX_SIDE);
        boolean stretch = img != null && (viewFloor != 0 || g.hasCustomMapSize() || img.getWidth() < w - 0.5 || img.getHeight() < h - 0.5);
        backgroundView.setPreserveRatio(false);
        if (stretch) {
            stretchImage(backgroundView, w, h);
        } else {
            backgroundView.setFitWidth(0);
            backgroundView.setFitHeight(0);
            backgroundView.getTransforms().clear();
        }
        mapW = w;
        mapH = h;
        canvasScale = Math.min(1.0, CANVAS_MAX_SIDE / Math.max(w, h));
        sizeCanvas(gridCanvas);
    }

    /** Maior lado que uma imagem esticada ocupa "de verdade" antes da ampliacao (ver stretchImage). */
    public static final double STRETCH_MAX_SIDE = 8192;

    /**
     * Estica a imagem pra w x h (pixels de mapa). Acima de STRETCH_MAX_SIDE o ImageView fica desse tamanho e uma
     * ampliacao leva ao tamanho certo: no ImageView de dezenas de milhares de pixels (cena com o tamanho do mapa
     * aumentado) a placa de video podia desistir de desenhar e a imagem sumia. Mesmo lugar, mesmo tamanho na tela.
     */
    static void stretchImage(ImageView iv, double w, double h) {
        double side = Math.max(w, h);
        if (!(side > STRETCH_MAX_SIDE)) {
            iv.setFitWidth(w);
            iv.setFitHeight(h);
            iv.getTransforms().clear();
            return;
        }
        double k = STRETCH_MAX_SIDE / side;
        iv.setFitWidth(Math.max(1, w * k));
        iv.setFitHeight(Math.max(1, h * k));
        iv.getTransforms().setAll(new javafx.scene.transform.Scale(w / iv.getFitWidth(), h / iv.getFitHeight(), 0, 0));
    }

    /** Ajusta o Canvas pro mapa: no maximo CANVAS_MAX_SIDE de lado, esticado na tela pra cobrir o mapa todo. */
    private void sizeCanvas(Canvas c) {
        double cw = Math.max(1, Math.ceil(mapW * canvasScale));
        double ch = Math.max(1, Math.ceil(mapH * canvasScale));
        if (c.getWidth() != cw) c.setWidth(cw);
        if (c.getHeight() != ch) c.setHeight(ch);
        if (canvasScale >= 1.0) {
            c.getTransforms().clear();
        } else {
            c.getTransforms().setAll(new javafx.scene.transform.Scale(1 / canvasScale, 1 / canvasScale, 0, 0));
        }
    }

    /** Canvas sem uso: 1 x 1 (cada Canvas do tamanho maximo segura 64 MB de memoria de video). */
    private static void shrinkCanvas(Canvas c) {
        c.getTransforms().clear();
        if (c.getWidth() != 1) c.setWidth(1);
        if (c.getHeight() != 1) c.setHeight(1);
        c.getGraphicsContext2D().clearRect(0, 0, 1, 1);
    }

    /** Escala atual dos Canvas (1 = tamanho real; menor = mapa grande desenhado reduzido). */
    public double canvasScale() {
        return canvasScale;
    }

    /** Maior lado (em pixels) do Canvas da grade: nunca passa de CANVAS_MAX_SIDE. */
    public double gridCanvasSide() {
        return Math.max(gridCanvas.getWidth(), gridCanvas.getHeight());
    }

    /** Largura/altura do mapa em pixels (o tamanho escolhido ou o da imagem). */
    public double mapWidth() {
        return mapW;
    }

    public double mapHeight() {
        return mapH;
    }

    /** Cor de fundo do tema atual (o -c-bg ja resolvido no proprio MapView). */
    private Color themeBackground() {
        javafx.scene.layout.Background b = getBackground();
        if (b != null && !b.getFills().isEmpty() && b.getFills().get(0).getFill() instanceof Color c) return c;
        return Color.web("#1B1411");
    }

    public void redrawGrid() {
        applyMapSize();
        com.vttcaseiro.model.GridSettings gs = scene.getGrid();
        if (backgroundView.getImage() != null && (!gs.isVisible() || gs.isGridless() || gs.getCellSize() <= 1)) {
            shrinkCanvas(gridCanvas); // imagem sem grade: o Canvas nao desenha nada, nao precisa ocupar a placa
            return;
        }
        GraphicsContext gc = gridCanvas.getGraphicsContext2D();
        gc.setTransform(canvasScale, 0, 0, canvasScale, 0, 0);
        gc.clearRect(0, 0, mapW, mapH);
        Color themeBg = themeBackground();
        boolean lightTheme = themeBg.getBrightness() > 0.6;
        if (backgroundView.getImage() == null) {
            // tabuleiro vazio: um tom acima do fundo do tema (no tema padrao da o mesmo #261D18 de antes)
            gc.setFill(lightTheme ? themeBg.deriveColor(0, 1, 0.97, 1) : themeBg.deriveColor(0, 1, 1.4, 1));
            gc.fillRect(0, 0, mapW, mapH);
        }
        if (!scene.getGrid().isVisible()) {
            return;
        }
        double size = scene.getGrid().getCellSize();
        if (size <= 1) {
            return;
        }
        double w = mapW;
        double h = mapH;
        // grade clara no tema escuro, escura no tema claro (sobre imagem de mapa continua clara)
        gc.setStroke(lightTheme && backgroundView.getImage() == null ? Color.rgb(0, 0, 0, 0.22) : Color.rgb(255, 255, 255, 0.35));
        gc.setLineWidth(1 / canvasScale); // 1 pixel do Canvas, mesmo reduzido
        if (scene.getGrid().isGridless()) return;
        if (scene.getGrid().isHex()) {
            drawHexGrid(gc, w, h);
            return;
        }
        for (double x = scene.getGrid().getOffsetX() % size; x < w; x += size) {
            gc.strokeLine(x, 0, x, h);
        }
        for (double y = scene.getGrid().getOffsetY() % size; y < h; y += size) {
            gc.strokeLine(0, y, w, y);
        }
    }

    /** Define quem e avisado quando um token termina de ser arrastado
     * (a Fase 2 usa isso pra mandar o movimento pela rede). Chame antes
     * de rebuildTokens() surtir efeito nos tokens ja existentes -- ou
     * chame rebuildTokens() de novo depois de setar. */
    public void setTokenMoveListener(java.util.function.Consumer<TokenModel> listener) {
        this.tokenMoveListener = listener;
    }

    private java.util.function.BiConsumer<TokenModel, double[]> tokenMovedFromListener;

    /** Token movido + posicao antiga (o Main usa pro desfazer). */
    public void setTokenMovedFromListener(java.util.function.BiConsumer<TokenModel, double[]> listener) {
        this.tokenMovedFromListener = listener;
    }

    /**
     * O que o mapa pede pro resto do programa quando o jogador mexe num
     * token (menu do botao direito, clique duplo). Sem isso o MapView
     * mudaria o modelo direto e nada chegaria na ficha ligada nem na rede
     * -- era exatamente o bug do "editar PV" antigo.
     */
    public interface TokenActions {
        /** Token ligado a ficha: abrir a janela dela. */
        void openSheet(TokenModel token);

        /** Mestre: criar criaturas do lado do token, ligadas a ele. */
        default void summon(TokenModel token) {
        }

        /** Mestre: quantas criaturas invocadas por ele estao na cena. */
        default int summons(TokenModel token) {
            return 0;
        }

        default void dismissSummons(TokenModel token) {
        }

        /** Mestre: assumir a forma de um monstro, ou voltar. */
        default void transform(TokenModel token) {
        }

        default void revertForm(TokenModel token) {
        }

        default void openForm(TokenModel token) {
        }

        /** Mestre: leva o token (ou os escolhidos junto com ele) pra outro andar. */
        default void moveToFloor(TokenModel token, int floor) {
        }

        /** Escolher quem este token segue (anda junto quando ele anda). */
        default void chooseLeader(TokenModel token) {
        }

        /** Passa a seguir {@code leaderId} (null = para de seguir). */
        default void follow(TokenModel token, String leaderId) {
        }

        /** Mestre: ver o mapa com a visao deste token (escuro, neblina, sem os ocultos). */
        default void viewAs(TokenModel token) {
        }

        /** Mestre: nota so dele neste token (aparece ao passar o mouse). */
        /** Mestre: as mudancas de PV do token. */
        default void showHpHistory(TokenModel token) {
        }

        /** O token caiu: rola o dano de queda e deixa Caído. */
        default void fall(TokenModel token, int feet) {
        }

        default void editGmNote(TokenModel token) {
        }

        void damage(TokenModel token, int amount);

        void heal(TokenModel token, int amount);

        void setHp(TokenModel token, Integer current, Integer max, Integer temp);

        void setConditions(TokenModel token, java.util.List<String> conditions);

        void setEffects(TokenModel token, java.util.List<String> effects);

        /** Mestre: editar as auras do token. */
        default void editAuras(TokenModel token) {
        }

        /** Dono ou mestre: barras extras do token (ki, furia, municao...). */
        default void editBars(TokenModel token) {
        }

        void rollInitiative(TokenModel token);

        void remove(TokenModel token);

        /** Pode mover/editar este token (dono ou mestre)? */
        boolean canControl(TokenModel token);

        /** Pode ver os NUMEROS de PV deste token? (monstro: so o mestre) */
        boolean canSeeHp(TokenModel token);

        default boolean isGm() {
            return true;
        }

        /** Efeito que some sozinho depois de N rodadas de combate. */
        default void addTimedEffect(TokenModel token, String name, int rounds) {
        }

        /** Troca a imagem do token (arquivo ou galeria). Token de personagem troca o retrato da ficha junto. */
        default void changeImage(TokenModel token) {
        }

        /** So mestre: escolher qual jogador controla o token (e a ficha). */
        default void giveControl(TokenModel token) {
        }

        /** So mestre: camada do mestre (esconder/revelar pros jogadores). */
        default void setHidden(TokenModel token, boolean hidden) {
        }

        /** Lado do token em casas (Grande = 2, Enorme = 3, Imenso = 4). */
        /** Gira o token (graus; 0 = volta pro normal). */
        default void rotate(TokenModel token, double degrees, boolean reset) {
        }

        /** Largura x altura em casas, de meia em meia (0,5 = Miudo). */
        default void setSize(TokenModel token, double width, double height) {
        }

        /** Quadrado de {@code cells} casas de lado. */
        default void setSize(TokenModel token, double cells) {
            setSize(token, cells, cells);
        }

        /** Visao no escuro e luz do token, em pes. */
        /** Muda campos do token (altura, direcao, sentidos...) com desfazer e envio pela rede. */
        default void editToken(TokenModel token, String label, java.util.function.Consumer<TokenModel> change) {
            change.accept(token);
        }

        default void setVision(TokenModel token, int visionFeet, int lightFeet) {
        }

        /** Marcadores so visuais (voando, em chamas...). */
        default void setMarkers(TokenModel token, java.util.List<String> markers) {
        }

        /** Aviso curto pro usuario (ex.: parede no caminho). */
        default void notice(String text) {
        }
    }

    private TokenActions tokenActions;
    private TokenModel selectedToken;
    /** Alvos marcados NESTA tela (cada jogador mira os seus). */
    private final java.util.LinkedHashSet<String> targetIds = new java.util.LinkedHashSet<>();
    private Runnable targetListener = () -> { };

    public void setTargetListener(Runnable listener) {
        this.targetListener = listener == null ? () -> { } : listener;
    }

    /** Tokens mirados que ainda estao na cena, na ordem em que foram marcados. */
    public java.util.List<TokenModel> getTargets() {
        java.util.List<TokenModel> out = new java.util.ArrayList<>();
        for (String id : targetIds) scene.findToken(id).ifPresent(out::add);
        return out;
    }

    // ------------------------------------------------------------------
    // Anel de acoes em volta do token (botao direito)
    // ------------------------------------------------------------------

    private final Group ringLayer = new Group();
    private TokenModel ringToken;

    /** O anel aberto agora (pros testes): null se nenhum. */
    public TokenModel ringToken() {
        return ringToken;
    }

    /** Botoes do anel aberto, em ordem (pros testes). */
    public java.util.List<String> ringActions() {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (javafx.scene.Node n : ringLayer.getChildren()) {
            if (n.getUserData() instanceof String s) out.add(s);
        }
        return out;
    }

    /** Aperta um botao do anel pelo nome (pros testes). */
    public void pressRing(String action) {
        for (javafx.scene.Node n : new java.util.ArrayList<>(ringLayer.getChildren())) {
            if (action.equals(n.getUserData()) && n instanceof javafx.scene.control.Button b) b.fire();
        }
    }

    public void closeActionRing() {
        ringLayer.getChildren().clear();
        ringToken = null;
    }

    /**
     * Botoes redondos em volta do token: o que mais se usa na mesa a um clique (dano, cura, condicoes, mirar,
     * ficha, esconder). "..." abre o menu completo de antes.
     */
    void showActionRing(TokenModel token, javafx.scene.Node node, boolean canControl) {
        closeActionRing();
        if (tokenActions == null) return;
        ringToken = token;
        java.util.List<Object[]> items = new java.util.ArrayList<>();
        if (canControl) {
            items.add(new Object[]{"damage", "Dano", (Runnable) () -> askAmount(token, true)});
            items.add(new Object[]{"heal", "Cura", (Runnable) () -> askAmount(token, false)});
            items.add(new Object[]{"spark", "Condições", (Runnable) () -> new ConditionsPickerView(token,
                    selected -> tokenActions.setConditions(token, selected))
                    .withMarkers(m -> tokenActions.setMarkers(token, m)).show()});
        }
        items.add(new Object[]{"target", isTargeted(token) ? "Tirar a mira" : "Mirar", (Runnable) () -> toggleTarget(token)});
        if (token.getCharacterSheetId() != null || (token.getMobSheetId() != null && tokenActions.isGm())) {
            items.add(new Object[]{"sheet", "Ficha", (Runnable) () -> tokenActions.openSheet(token)});
        }
        if (canControl) {
            items.add(new Object[]{"combat", "Iniciativa", (Runnable) () -> tokenActions.rollInitiative(token)});
        }
        if (tokenActions.isGm()) {
            boolean hidden = token.isHiddenFromPlayers();
            items.add(new Object[]{hidden ? "eye" : "hidden", hidden ? "Revelar aos jogadores" : "Esconder dos jogadores",
                    (Runnable) () -> tokenActions.setHidden(token, !hidden)});
        }
        javafx.geometry.Bounds b = node.localToScene(node.getBoundsInLocal());
        javafx.geometry.Point2D c = sceneToLocal((b.getMinX() + b.getMaxX()) / 2, (b.getMinY() + b.getMaxY()) / 2);
        double radius = Math.max(66, Math.max(b.getWidth(), b.getHeight()) / 2 + 40);
        items.add(new Object[]{"more", "Mais opções", null});
        int n = items.size();
        for (int i = 0; i < n; i++) {
            Object[] it = items.get(i);
            double ang = Math.toRadians(-90 + 360.0 * i / n);
            javafx.scene.control.Button btn = new javafx.scene.control.Button(null, Icons.icon((String) it[0], 16));
            btn.getStyleClass().add("ring-button");
            btn.setUserData(it[1]);
            btn.setTooltip(new javafx.scene.control.Tooltip((String) it[1]));
            Runnable action = (Runnable) it[2];
            double bx = c.getX() + radius * Math.cos(ang) - 17;
            double by = c.getY() + radius * Math.sin(ang) - 17;
            btn.setLayoutX(bx);
            btn.setLayoutY(by);
            btn.setOnAction(ev -> {
                closeActionRing();
                if (action != null) {
                    action.run();
                } else {
                    javafx.scene.control.ContextMenu menu = buildTokenMenu(token, canControl);
                    javafx.geometry.Point2D s = localToScreen(c.getX(), c.getY());
                    // dono = a janela: com o mapa como dono, o JavaFX nao fecha o menu quando se clica no mapa
                    if (s != null && getScene() != null) menu.show(getScene().getWindow(), s.getX(), s.getY());
                }
            });
            ringLayer.getChildren().add(btn);
        }
        javafx.scene.control.Label name = new javafx.scene.control.Label(token.getName());
        name.getStyleClass().add("ring-name");
        name.setMouseTransparent(true);
        name.applyCss();
        name.setLayoutX(c.getX() - name.prefWidth(-1) / 2);
        name.setLayoutY(c.getY() + radius + 20);
        ringLayer.getChildren().add(name);
        ringLayer.toFront();
    }

    /** Centraliza a vista no token (fila de turnos: clicar no cartao). */
    public void centerOnToken(TokenModel token) {
        double cell = Math.max(10, scene.getGrid().getCellSize());
        double x = token.getX() + cell * token.getWidthCells() / 2.0;
        double y = token.getY() + cell * token.getHeightCells() / 2.0;
        javafx.geometry.Point2D p = content.localToParent(x, y);
        content.setTranslateX(content.getTranslateX() + getWidth() / 2 - p.getX());
        content.setTranslateY(content.getTranslateY() + getHeight() / 2 - p.getY());
        selectTokens(java.util.List.of(token));
    }

    public boolean isTargeted(TokenModel token) {
        return token != null && targetIds.contains(token.getId());
    }

    /** Mira neste token (o alvo anterior sai); de novo no mesmo, tira a mira. */
    public void toggleTarget(TokenModel token) {
        if (token == null) return;
        boolean was = targetIds.contains(token.getId());
        targetIds.clear();
        if (!was) targetIds.add(token.getId());
        refreshTargetMarkers();
    }

    /** Poe ou tira mais um alvo, mantendo os outros (Ctrl+Shift+clique). */
    public void toggleExtraTarget(TokenModel token) {
        if (token == null) return;
        if (!targetIds.remove(token.getId())) targetIds.add(token.getId());
        refreshTargetMarkers();
    }

    public void clearTargets() {
        if (targetIds.isEmpty()) return;
        targetIds.clear();
        refreshTargetMarkers();
    }

    private void refreshTargetMarkers() {
        targetIds.removeIf(id -> scene.findToken(id).isEmpty());
        for (javafx.scene.Node n : tokenLayer.getChildren()) {
            if (n instanceof TokenNode tn) tn.setTargeted(targetIds.contains(tn.getModel().getId()));
        }
        targetListener.run();
    }

    public void setTokenActions(TokenActions actions) {
        this.tokenActions = actions;
        redrawWalls();
        rebuildTokens();
        updateEmptyStateVisibility();
    }

    /** Ultimo token clicado (pra "aplicar dano no token selecionado" do chat). */
    public TokenModel getSelectedToken() {
        if (selectedToken != null && !scene.getTokens().contains(selectedToken)) selectedToken = null;
        return selectedToken;
    }

    /** Reconstroi a camada de tokens do zero a partir de scene.getTokens(). */
    public void rebuildTokens() {
        closeActionRing(); // o token pode ter mudado de lugar
        // onde cada token esta NA TELA agora (no meio de um deslize conta o ponto do deslize): o novo sai dali
        java.util.Map<String, double[]> shown = new java.util.HashMap<>();
        for (javafx.scene.Node n : tokenLayer.getChildren()) {
            if (n instanceof TokenNode tn && tn.getModel().getId() != null) {
                shown.put(tn.getModel().getId(), new double[]{tn.getLayoutX() + tn.getTranslateX(), tn.getLayoutY() + tn.getTranslateY()});
            }
        }
        tokenLayer.getChildren().clear();
        refreshCovers(null, null);
        flickerNodes.removeIf(n -> n.getParent() != flickerLayer); // as tochas dos tokens voltam com eles
        drawAuras();
        updateEmptyStateVisibility();
        redrawFog();
        java.util.List<TokenModel> stacked = new java.util.ArrayList<>(here(scene.getTokens()));
        stacked.sort(java.util.Comparator.comparingInt(TokenModel::getLayer)); // estavel: empate fica na ordem da cena
        for (TokenModel token : stacked) {
            if (playerScreen && token.isHiddenFromPlayers()) continue; // tela da TV: o oculto nem aparece
            boolean canControl = !playerScreen && (tokenActions == null || tokenActions.canControl(token));
            boolean canSeeHp = playerScreen ? (token.isHpVisibleToAll() || token.getCharacterSheetId() != null)
                    : tokenActions == null || tokenActions.canSeeHp(token);
            TokenNode node = new TokenNode(token, scene.getGrid(), imageAssetService, canSeeHp, canControl);
            if (!isGmView()) node.usePublicName();
            node.setDraggable(canControl);
            node.setSelected(token == selectedToken || selectedIds.contains(token.getId()));
            node.setTargeted(targetIds.contains(token.getId()));
            if (node.getFlickerGlow() != null) {
                flickerNodes.add(node.getFlickerGlow());
                refreshFlicker();
            }
            com.vttcaseiro.model.Encounter fight = scene.getEncounter();
            node.setTurn(fight != null && fight.isActive() && token.getId() != null && token.getId().equals(fight.getCurrentTokenId()));
            node.setMoveGuard(this::allowMove);
            node.setDragProgress(this::onTokenDragProgress);
            node.setOnMoved(tokenMoveListener);
            node.setOnMovedFrom((moved, old) -> {
                if (tokenMovedFromListener != null) tokenMovedFromListener.accept(moved, old);
                moveRestOfSelection(moved, old); // arrastar um da selecao leva o grupo junto
            });
            node.setOnMouseClicked(e -> {
                if (e.getButton() == MouseButton.PRIMARY && e.isStillSincePress() && e.isControlDown()) {
                    if (e.isShiftDown()) toggleExtraTarget(token); // mais de um alvo
                    else toggleTarget(token); // Ctrl+clique = mirar / tirar a mira
                    return;
                }
                if (e.getButton() == MouseButton.PRIMARY && e.isStillSincePress()) {
                    selectedToken = token;
                    if (e.isShiftDown()) {
                        // Shift+clique: poe/tira da selecao (varios tokens).
                        if (!selectedIds.remove(token.getId())) selectedIds.add(token.getId());
                    } else {
                        selectedIds.clear();
                        selectedIds.add(token.getId());
                    }
                    refreshSelection();
                    if (e.getClickCount() == 2 && tokenActions != null) {
                        if (token.getCharacterSheetId() != null || token.getMobSheetId() != null) {
                            tokenActions.openSheet(token);
                        } else if (canControl) {
                            askAmount(token, true);
                        }
                    }
                }
            });
            node.setOnContextMenuRequested(e -> {
                java.util.List<TokenModel> group = getSelectedTokens();
                if (group.size() > 1 && group.contains(token)) {
                    // varios selecionados: direto o menu completo (com as acoes em grupo)
                    javafx.scene.control.ContextMenu menu = buildTokenMenu(token, canControl);
                    if (group.size() > 1 && group.contains(token)) menu.getItems().add(0, groupMenu(group));
                    menu.show(node, e.getScreenX(), e.getScreenY());
                } else {
                    showActionRing(token, node, canControl);
                }
                e.consume();
            });
            tokenLayer.getChildren().add(node);
            slideFrom(node, shown.get(token.getId()));
        }
        // Token que saiu do mapa sai dos alvos tambem.
        if (targetIds.removeIf(id -> scene.findToken(id).isEmpty())) targetListener.run();
        updateVision();
    }

    private javafx.scene.control.ContextMenu buildTokenMenu(TokenModel token, boolean canControl) {
        javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu();
        if (tokenActions == null) return menu;
        if (token.getCharacterSheetId() != null || (token.getMobSheetId() != null && tokenActions.isGm())) {
            menu.getItems().add(menuItem("Abrir ficha", () -> tokenActions.openSheet(token)));
        }
        if (token.getFormId() != null && canControl) {
            menu.getItems().add(menuItem("Abrir ficha da forma", () -> tokenActions.openForm(token)));
        }
        menu.getItems().add(menuItem(isTargeted(token) ? "Tirar a mira" : "Mirar (alvo do ataque)  Ctrl+clique (com Shift: mais um)",
                () -> toggleTarget(token)));
        java.util.List<TokenModel> same = sameKind(token);
        if (same.size() > 1) {
            menu.getItems().add(menuItem("Selecionar todos iguais (" + same.size() + ")", () -> selectTokens(same)));
        }
        if (canControl) {
            menu.getItems().addAll(
                    menuItem("Dano...", () -> askAmount(token, true)),
                    menuItem("Cura...", () -> askAmount(token, false)),
                    menuItem("Definir PV...", () -> askHp(token)),
                    new javafx.scene.control.SeparatorMenuItem(),
                    menuItem("Condições...", () -> new ConditionsPickerView(token,
                            selected -> tokenActions.setConditions(token, selected))
                            .withMarkers(m -> tokenActions.setMarkers(token, m)).show()),
                    menuItem("Efeitos (Abençoado, Fúria...)...", () -> askEffects(token)),
                    menuItem("Auras (efeito pra quem estiver perto)...", () -> tokenActions.editAuras(token)),
                    menuItem("Barras extras (ki, fúria, munição...)...", () -> tokenActions.editBars(token)),
                    menuItem("Efeito com duração (rodadas)...", () -> askTimedEffect(token)),
                    menuItem("Rolar iniciativa", () -> tokenActions.rollInitiative(token)),
                    sizeMenu(token),
                    rotateMenu(token),
                    shapeMenu(token),
                    orderMenu(token),
                    menuItem("Visão e luz...", () -> askVision(token)),
                    menuItem("Altura...", () -> askElevation(token)),
                    facingMenu(token),
                    menuItem("Trocar imagem...", () -> tokenActions.changeImage(token)),
                    followMenuItem(token));
            if (tokenActions.isGm() || !token.isForEveryone()) { // token de todos: so o mestre tira do mapa
                menu.getItems().addAll(new javafx.scene.control.SeparatorMenuItem(),
                        menuItem("Remover do mapa", () -> tokenActions.remove(token)));
            }
            if (tokenActions.isGm()) {
                menu.getItems().add(new javafx.scene.control.SeparatorMenuItem());
                if (scene.hasFloors()) {
                    javafx.scene.control.Menu floors = new javafx.scene.control.Menu("Levar pro andar");
                    java.util.List<com.vttcaseiro.model.SceneModel.Floor> all = scene.getFloors();
                    java.util.Collections.reverse(all); // o de cima em cima
                    for (com.vttcaseiro.model.SceneModel.Floor f : all) {
                        javafx.scene.control.MenuItem item = menuItem(f.name.isBlank() ? "Andar " + f.id : f.name,
                                () -> tokenActions.moveToFloor(token, f.id));
                        item.setMnemonicParsing(false);
                        item.setDisable(f.id == scene.floorOf(token));
                        floors.getItems().add(item);
                    }
                    menu.getItems().add(floors);
                }
                menu.getItems().add(menuItem("Invocar criaturas...", () -> tokenActions.summon(token)));
                int summons = tokenActions.summons(token);
                if (summons > 0) {
                    menu.getItems().add(menuItem("Dispensar invocações (" + summons + ")", () -> tokenActions.dismissSummons(token)));
                }
                menu.getItems().add(token.getFormId() == null
                        ? menuItem("Transformar em...", () -> tokenActions.transform(token))
                        : menuItem("Voltar à forma original", () -> tokenActions.revertForm(token)));
                menu.getItems().add(new javafx.scene.control.SeparatorMenuItem());
                menu.getItems().add(menuItem("Dar controle a...", () -> tokenActions.giveControl(token)));
                menu.getItems().add(menuItem("Ver o mapa como " + token.getName(), () -> tokenActions.viewAs(token)));
                menu.getItems().add(menuItem("Nota do mestre...", () -> tokenActions.editGmNote(token)));
                menu.getItems().add(menuItem("Histórico de PV...", () -> tokenActions.showHpHistory(token)));
                menu.getItems().add(menuItem(token.hasPublicName() ? "Nome pros jogadores: " + token.getPublicName() + "..."
                        : "Nome pros jogadores...", () -> askPublicName(token)));
                boolean ally = token.isAlly();
                menu.getItems().add(menuItem(ally ? "Tirar dos aliados do grupo" : "Aliado do grupo (aparece na aba Grupo com a vida)",
                        () -> tokenActions.editToken(token, (ally ? "Tirar dos aliados: " : "Aliado do grupo: ") + token.getName(),
                                t -> t.setAlly(!ally))));
                menu.getItems().add(token.isHiddenFromPlayers()
                        ? menuItem("Revelar aos jogadores", () -> tokenActions.setHidden(token, false))
                        : menuItem("Esconder dos jogadores (camada do mestre)", () -> tokenActions.setHidden(token, true)));
            }
        } else {
            javafx.scene.control.MenuItem info = new javafx.scene.control.MenuItem("(token de outro jogador)");
            info.setDisable(true);
            menu.getItems().add(info);
        }
        return menu;
    }

    /** Visao no escuro + luz que o token carrega (com atalhos de tocha/lanterna). */
    /** Fontes de luz do Livro do Jogador 2024: {nome, luz plena, penumbra alem dela}. */
    static final Object[][] LIGHT_PRESETS = {
            {"Sem luz", 0, 0}, {"Vela", 5, 5}, {"Tocha", 20, 20}, {"Lâmpada", 15, 30}, {"Lanterna coberta", 30, 30},
            {"Lanterna de foco (cone)", 60, 60}, {"Luz (truque)", 20, 20}, {"Chama Contínua", 20, 20},
            {"Luz do Dia (magia)", 60, 60}};

    /**
     * Visao e luz no modelo do 5.5e: visao no escuro, as cegas, sentido sismico, verdadeira; luz plena e penumbra.
     */
    private void askVision(TokenModel token) {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
        dialog.setTitle("Visão e luz: " + token.getName());
        dialog.setHeaderText("Regras do 5.5e. Valem com a visão dinâmica ligada (cena clara, em penumbra ou escura).");
        java.util.function.IntFunction<javafx.scene.control.Spinner<Integer>> spin = v -> {
            javafx.scene.control.Spinner<Integer> s = new javafx.scene.control.Spinner<>(0, 1000, v, 5);
            s.setEditable(true);
            s.setPrefWidth(90);
            return s;
        };
        var darkvision = spin.apply(token.getVisionFeet());
        var blindsight = spin.apply(token.getBlindsightFeet());
        var tremorsense = spin.apply(token.getTremorsenseFeet());
        var truesight = spin.apply(token.getTruesightFeet());
        var bright = spin.apply(token.getLightFeet());
        var dim = spin.apply(token.getDimLightFeet());
        javafx.scene.control.ComboBox<String> preset = new javafx.scene.control.ComboBox<>();
        preset.getItems().add("(fonte de luz)");
        for (Object[] p : LIGHT_PRESETS) preset.getItems().add(p[0] + ((int) p[1] > 0 ? " (" + p[1] + "/" + p[2] + ")" : ""));
        preset.setValue("(fonte de luz)");
        preset.setOnAction(e -> {
            int i = preset.getSelectionModel().getSelectedIndex() - 1;
            if (i < 0) return;
            bright.getValueFactory().setValue((Integer) LIGHT_PRESETS[i][1]);
            dim.getValueFactory().setValue((Integer) LIGHT_PRESETS[i][2]);
        });
        javafx.scene.control.Button dv60 = new javafx.scene.control.Button("60");
        dv60.setOnAction(e -> darkvision.getValueFactory().setValue(60));
        javafx.scene.control.Button dv120 = new javafx.scene.control.Button("120");
        dv120.setOnAction(e -> darkvision.getValueFactory().setValue(120));
        javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        int row = 0;
        grid.addRow(row++, new Label("Visão no escuro (pés)"), darkvision, new javafx.scene.layout.HBox(4, dv60, dv120));
        grid.addRow(row++, new Label("Visão às cegas (pés)"), blindsight);
        grid.addRow(row++, new Label("Sentido sísmico (pés)"), tremorsense);
        grid.addRow(row++, new Label("Visão verdadeira (pés)"), truesight);
        grid.addRow(row++, new Label("Luz plena que carrega (pés)"), bright, preset);
        grid.addRow(row++, new Label("Penumbra além dela (pés)"), dim);
        javafx.scene.control.CheckBox flicker = new javafx.scene.control.CheckBox("A luz tremula (tocha, vela)");
        flicker.setSelected(token.isLightFlicker());
        grid.add(flicker, 1, row++, 2, 1);
        javafx.scene.control.Spinner<Integer> cone = new javafx.scene.control.Spinner<>(10, 360, token.getVisionAngle(), 15);
        cone.setEditable(true);
        cone.setPrefWidth(90);
        javafx.scene.control.ComboBox<String> facing = new javafx.scene.control.ComboBox<>();
        String[][] dirs = {{"Norte ↑", "270"}, {"Nordeste ↗", "315"}, {"Leste →", "0"}, {"Sudeste ↘", "45"},
                {"Sul ↓", "90"}, {"Sudoeste ↙", "135"}, {"Oeste ←", "180"}, {"Noroeste ↖", "225"}};
        int facingSel = 0;
        for (int i = 0; i < dirs.length; i++) {
            facing.getItems().add(dirs[i][0]);
            if (Math.abs(Double.parseDouble(dirs[i][1]) - token.coneFacing()) < 1) facingSel = i;
        }
        facing.getSelectionModel().select(facingSel);
        if (token.getFacingDegrees() != null && facing.getSelectionModel().getSelectedIndex() == 0
                && Math.abs(token.coneFacing() - 270) >= 1) {
            facing.getItems().add(Math.round(token.coneFacing()) + "°");
            facing.getSelectionModel().selectLast();
        }
        javafx.scene.control.Button full = new javafx.scene.control.Button("360");
        full.setOnAction(e -> cone.getValueFactory().setValue(360));
        javafx.scene.control.Button c120 = new javafx.scene.control.Button("120");
        c120.setOnAction(e -> cone.getValueFactory().setValue(120));
        javafx.scene.control.Button c90 = new javafx.scene.control.Button("90");
        c90.setOnAction(e -> cone.getValueFactory().setValue(90));
        grid.addRow(row++, new Label("Abertura da visão (graus)"), cone, new javafx.scene.layout.HBox(4, full, c120, c90));
        grid.addRow(row++, new Label("Olhando para"), facing);
        Label help = new Label("Visão no escuro: na penumbra vê como luz plena; na escuridão, como penumbra. "
                + "Às cegas e verdadeira: vê no alcance mesmo no escuro (parede bloqueia). "
                + "Sísmico: sente quem está no chão (altura 0), até atrás de parede. "
                + "Abertura menor que 360: só vê o que está na frente, pra onde olha (a setinha; muda em Olhando para). "
                + "Às cegas e sísmico continuam em volta.");
        help.setWrapText(true);
        help.setMaxWidth(430);
        help.setStyle("-fx-font-size: 12px; -fx-opacity: 0.8;");
        grid.add(help, 0, row, 3, 1);
        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK,
                javafx.scene.control.ButtonType.CANCEL);
        dialog.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK)
                .ifPresent(b -> tokenActions.editToken(token, "Visão de " + token.getName(), t -> {
                    t.setVisionFeet(darkvision.getValue());
                    t.setBlindsightFeet(blindsight.getValue());
                    t.setTremorsenseFeet(tremorsense.getValue());
                    t.setTruesightFeet(truesight.getValue());
                    t.setLightFeet(bright.getValue());
                    t.setDimLightFeet(dim.getValue());
                    t.setLightFlicker(flicker.isSelected());
                    cone.increment(0);
                    t.setVisionAngle(cone.getValue());
                    int fi = facing.getSelectionModel().getSelectedIndex();
                    if (fi >= 0 && fi < dirs.length) {
                        boolean changed = Math.abs(Double.parseDouble(dirs[fi][1]) - t.coneFacing()) >= 1;
                        if (changed || (t.hasVisionCone() && t.getFacingDegrees() == null)) {
                            t.setFacingDegrees(Double.parseDouble(dirs[fi][1]));
                        }
                    }
                }));
    }

    /** Altura em pes (voando, escalando; negativo = abaixo do chao). Passos de 5. */
    private void askElevation(TokenModel token) {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
        dialog.setTitle("Altura: " + token.getName());
        dialog.setHeaderText("Em pés. 0 = no chão; negativo = abaixo (cavando).");
        javafx.scene.control.Spinner<Integer> feet = new javafx.scene.control.Spinner<>(-1000, 10000, token.getElevationFeet(), 5);
        feet.setEditable(true);
        int before = token.getElevationFeet();
        // baixou 10 pés ou mais: sugere o dano de queda (quem pousa voando desmarca)
        javafx.scene.control.CheckBox fell = new javafx.scene.control.CheckBox();
        fell.setVisible(false);
        fell.setManaged(false);
        feet.valueProperty().addListener((o, a, v) -> {
            int dice = com.vttcaseiro.service.TableService.fallDice(before - (v == null ? before : v));
            fell.setVisible(dice > 0);
            fell.setManaged(dice > 0);
            fell.setText("Foi uma queda: " + dice + "d6 de dano e fica Caído (Prone)");
        });
        dialog.getDialogPane().setContent(new javafx.scene.layout.VBox(8,
                new javafx.scene.layout.HBox(8, new Label("Altura (pés)"), feet), fell));
        dialog.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK,
                javafx.scene.control.ButtonType.CANCEL);
        dialog.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK)
                .ifPresent(b -> {
                    int after = feet.getValue();
                    tokenActions.editToken(token, "Altura de " + token.getName(), t -> t.setElevationFeet(after));
                    if (fell.isVisible() && fell.isSelected()) tokenActions.fall(token, before - after);
                });
    }

    /** Submenu "Olhando para": 8 direcoes ou nenhuma (a setinha na borda do token). */
    private javafx.scene.control.Menu facingMenu(TokenModel token) {
        javafx.scene.control.Menu menu = new javafx.scene.control.Menu("Olhando para");
        String[][] dirs = {{"Norte \u2191", "270"}, {"Nordeste \u2197", "315"}, {"Leste \u2192", "0"}, {"Sudeste \u2198", "45"},
                {"Sul \u2193", "90"}, {"Sudoeste \u2199", "135"}, {"Oeste \u2190", "180"}, {"Noroeste \u2196", "225"}};
        for (String[] d : dirs) {
            menu.getItems().add(menuItem(d[0], () -> tokenActions.editToken(token, "Direção de " + token.getName(),
                    t -> t.setFacingDegrees(Double.parseDouble(d[1])))));
        }
        menu.getItems().add(new javafx.scene.control.SeparatorMenuItem());
        menu.getItems().add(menuItem("Sem direção", () -> tokenActions.editToken(token, "Direção de " + token.getName(),
                t -> t.setFacingDegrees(null))));
        return menu;
    }

    /** Submenu "Girar" (tambem: tecla R / Shift+R com o token selecionado). */
    /** Submenu "Ordem": quem fica por cima quando um token esta em cima do outro. */
    private javafx.scene.control.Menu orderMenu(TokenModel token) {
        javafx.scene.control.Menu menu = new javafx.scene.control.Menu("Ordem (por cima / por baixo)");
        menu.getItems().addAll(
                menuItem("Trazer pra frente (fica por cima)", () -> {
                    int top = scene.getTokens().stream().mapToInt(TokenModel::getLayer).max().orElse(0);
                    tokenActions.editToken(token, "Trazer pra frente", t -> t.setLayer(top + 1));
                }),
                menuItem("Mandar pra trás (fica por baixo)", () -> {
                    int bottom = scene.getTokens().stream().mapToInt(TokenModel::getLayer).min().orElse(0);
                    tokenActions.editToken(token, "Mandar pra trás", t -> t.setLayer(bottom - 1));
                }));
        return menu;
    }

    /** Submenu "Formato": quadrado, redondo, hexagono ou octogono (o atual vem marcado). */
    private javafx.scene.control.Menu shapeMenu(TokenModel token) {
        javafx.scene.control.Menu menu = new javafx.scene.control.Menu("Formato");
        String[][] options = {{TokenModel.SQUARE, "Quadrado"}, {TokenModel.CIRCLE, "Redondo"},
                {TokenModel.HEX, "Hexágono"}, {TokenModel.OCTAGON, "Octógono"}};
        javafx.scene.control.ToggleGroup group = new javafx.scene.control.ToggleGroup();
        for (String[] o : options) {
            javafx.scene.control.RadioMenuItem item = new javafx.scene.control.RadioMenuItem(o[1]);
            item.setToggleGroup(group);
            item.setSelected(o[0].equals(token.getShape()));
            item.setOnAction(e -> tokenActions.editToken(token, "Formato de " + token.getName(), t -> t.setShape(o[0])));
            menu.getItems().add(item);
        }
        return menu;
    }

    private javafx.scene.control.Menu rotateMenu(TokenModel token) {
        javafx.scene.control.Menu menu = new javafx.scene.control.Menu("Girar");
        menu.getItems().addAll(
                menuItem("45\u00b0 horário  (R)", () -> tokenActions.rotate(token, 45, false)),
                menuItem("45\u00b0 anti-horário  (Shift+R)", () -> tokenActions.rotate(token, -45, false)),
                menuItem("90\u00b0 horário", () -> tokenActions.rotate(token, 90, false)),
                menuItem("Virar 180\u00b0", () -> tokenActions.rotate(token, 180, false)),
                menuItem("Voltar ao normal", () -> tokenActions.rotate(token, 0, true)));
        return menu;
    }

    // ------------------------------------------------------------------
    // Regua de movimento: arrastando um token mostra a distancia e o deslocamento dele
    // ------------------------------------------------------------------

    private java.util.function.ToIntFunction<TokenModel> speedProvider;
    private Line moveRulerLine;
    private Label moveRulerLabel;

    /** Deslocamento do token em pes (0 = nao sabe). */
    public void setSpeedProvider(java.util.function.ToIntFunction<TokenModel> provider) {
        this.speedProvider = provider;
    }

    /** Distancia em casas (regra de 5e: diagonal conta 1) entre dois cantos de token. */
    /** Distancia em casas entre dois cantos de token, conforme a grade da cena. */
    private long cellsBetween(double x1, double y1, double x2, double y2) {
        return scene.getGrid().cellsBetween(x1, y1, x2, y2);
    }

    public static long cellsBetween(double x1, double y1, double x2, double y2, double cellSize) {
        if (cellSize <= 0) return 0;
        return Math.round(Math.max(Math.abs(x2 - x1), Math.abs(y2 - y1)) / cellSize);
    }

    private void onTokenDragProgress(TokenModel token, double[] p) {
        if (p == null) {
            content.getChildren().removeAll(moveRulerLine, moveRulerLabel, dragPath);
            moveRulerLine = null;
            moveRulerLabel = null;
            dragPath = null;
            dragWaypoints.clear();
            lastDragProgress = null;
            return;
        }
        lastDragProgress = p;
        refreshCovers(token, p);
        double cell = scene.getGrid().getCellSize();
        double half = cell * token.getWidthCells() / 2;
        if (moveRulerLine == null) {
            moveRulerLine = new Line();
            moveRulerLine.setStrokeWidth(3);
            moveRulerLine.getStrokeDashArray().addAll(10.0, 6.0);
            moveRulerLine.setMouseTransparent(true);
            moveRulerLabel = new Label();
            moveRulerLabel.setMouseTransparent(true);
            content.getChildren().addAll(moveRulerLine, moveRulerLabel);
        }
        // com paradas (Espaco): soma os trechos desde o comeco, passando por cada parada
        java.util.List<double[]> path = new java.util.ArrayList<>();
        path.add(new double[]{p[0] + half, p[1] + half});
        path.addAll(dragWaypoints);
        double[] from = path.get(path.size() - 1);
        moveRulerLine.setStartX(from[0]);
        moveRulerLine.setStartY(from[1]);
        moveRulerLine.setEndX(p[2] + half);
        moveRulerLine.setEndY(p[3] + half);
        path.add(new double[]{p[2] + half, p[3] + half});
        long straight = 0;
        long extra = 0;
        for (int i = 0; i + 1 < path.size(); i++) {
            double[] a = path.get(i), b = path.get(i + 1);
            long seg = cellsBetween(a[0], a[1], b[0], b[1]);
            straight += seg;
            extra += com.vttcaseiro.service.ZoneRules.terrainExtra(scene, viewFloor, a[0], a[1], b[0], b[1], seg);
        }
        if (dragWaypoints.isEmpty()) {
            if (dragPath != null) dragPath.setVisible(false);
        } else {
            if (dragPath == null) {
                dragPath = new javafx.scene.shape.Polyline();
                dragPath.setStrokeWidth(3);
                dragPath.getStrokeDashArray().addAll(10.0, 6.0);
                dragPath.setMouseTransparent(true);
                content.getChildren().add(content.getChildren().indexOf(moveRulerLine), dragPath);
            }
            dragPath.setVisible(true);
            dragPath.getPoints().clear();
            for (int i = 0; i < path.size() - 1; i++) dragPath.getPoints().addAll(path.get(i)[0], path.get(i)[1]);
        }
        long cells = straight + extra;
        long feet = Math.round(cells * scene.getGrid().getFeetPerCell());
        int speed = speedProvider == null ? 0 : speedProvider.applyAsInt(token);
        boolean over = speed > 0 && feet > speed;
        boolean dash = speed > 0 && feet > speed && feet <= speed * 2L;
        String color = !over ? "#3FBE6E" : dash ? "#E8A23E" : "#D9544C";
        moveRulerLine.setStroke(Color.web(color));
        if (dragPath != null) dragPath.setStroke(Color.web(color));
        moveRulerLabel.setText(Distances.feetAndMeters(feet) + " · " + cells + " casa" + (cells == 1 ? "" : "s")
                + (extra > 0 ? " (terreno difícil)" : "")
                + (speed > 0 ? "  /  " + Distances.feetAndMeters(speed) + (over ? (dash ? "  - precisa de Disparada" : "  - longe demais") : "") : ""));
        moveRulerLabel.setStyle("-fx-background-color: #1B1411E6; -fx-background-radius: 6; -fx-padding: 2 8 2 8;"
                + " -fx-font-weight: bold; -fx-font-size: 13px; -fx-text-fill: " + color + ";");
        moveRulerLabel.setScaleX(1 / zoom);
        moveRulerLabel.setScaleY(1 / zoom);
        moveRulerLabel.setLayoutX(p[2] + half * 2 + 6);
        moveRulerLabel.setLayoutY(p[3] - 4);
    }

    /** Submenu "Tamanho": o atual vem marcado. */
    private javafx.scene.control.Menu sizeMenu(TokenModel token) {
        javafx.scene.control.Menu menu = new javafx.scene.control.Menu("Tamanho");
        String[][] options = {{"0.5", "Miúdo (½ casa)"}, {"1", "Pequeno / Médio (1x1)"}, {"2", "Grande (2x2)"},
                {"3", "Enorme (3x3)"}, {"4", "Imenso (4x4)"}};
        javafx.scene.control.ToggleGroup group = new javafx.scene.control.ToggleGroup();
        boolean standard = false;
        for (String[] o : options) {
            double cells = Double.parseDouble(o[0]);
            javafx.scene.control.RadioMenuItem item = new javafx.scene.control.RadioMenuItem(o[1]);
            item.setToggleGroup(group);
            boolean here = token.getWidthCells() == cells && token.getHeightCells() == cells;
            standard |= here;
            item.setSelected(here);
            item.setOnAction(e -> tokenActions.setSize(token, cells, cells));
            menu.getItems().add(item);
        }
        javafx.scene.control.RadioMenuItem custom = new javafx.scene.control.RadioMenuItem("Personalizado..."
                + (standard ? "" : "  (" + cellsText(token.getWidthCells()) + " x " + cellsText(token.getHeightCells()) + ")"));
        custom.setToggleGroup(group);
        custom.setSelected(!standard);
        custom.setOnAction(e -> askCustomSize(token));
        menu.getItems().addAll(new javafx.scene.control.SeparatorMenuItem(), custom);
        return menu;
    }

    static String cellsText(double c) {
        return c == Math.rint(c) ? String.valueOf((long) c) : String.valueOf(c).replace('.', ',');
    }

    /** Largura e altura livres, de meia em meia casa (0,5 a 20): criatura colossal, carroca 2 x 3, enxame. */
    private void askCustomSize(TokenModel token) {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> d = new javafx.scene.control.Dialog<>();
        d.setTitle("Tamanho de " + token.getName());
        d.setHeaderText("Em casas da grade, de meia em meia (0,5 = Miúdo).");
        javafx.scene.control.Spinner<Double> w = new javafx.scene.control.Spinner<>(TokenModel.MIN_CELLS, TokenModel.MAX_CELLS,
                token.getWidthCells(), 0.5);
        javafx.scene.control.Spinner<Double> h = new javafx.scene.control.Spinner<>(TokenModel.MIN_CELLS, TokenModel.MAX_CELLS,
                token.getHeightCells(), 0.5);
        for (javafx.scene.control.Spinner<Double> s : java.util.List.of(w, h)) {
            s.setEditable(true);
            s.setPrefWidth(90);
        }
        javafx.scene.control.CheckBox same = new javafx.scene.control.CheckBox("Quadrado (altura igual à largura)");
        same.setSelected(token.getWidthCells() == token.getHeightCells());
        h.disableProperty().bind(same.selectedProperty());
        w.valueProperty().addListener((o, a, v) -> { if (same.isSelected()) h.getValueFactory().setValue(v); });
        javafx.scene.layout.GridPane g = new javafx.scene.layout.GridPane();
        g.setHgap(8);
        g.setVgap(8);
        g.addRow(0, new Label("Largura"), w);
        g.addRow(1, new Label("Altura"), h);
        g.add(same, 1, 2);
        d.getDialogPane().setContent(g);
        d.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        if (getScene() != null) d.initOwner(getScene().getWindow());
        d.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).ifPresent(b -> {
            double ww = w.getValue() == null ? 1 : w.getValue();
            double hh = same.isSelected() ? ww : (h.getValue() == null ? 1 : h.getValue());
            tokenActions.setSize(token, ww, hh);
        });
    }

    private static javafx.scene.control.MenuItem menuItem(String text, Runnable action) {
        javafx.scene.control.MenuItem item = new javafx.scene.control.MenuItem(text);
        item.setOnAction(e -> action.run());
        return item;
    }

    /** Dano ou cura: aceita numero ("7") ou expressao de dados ("2d6+3"). */
    private void askAmount(TokenModel token, boolean damage) {
        TextInputDialog dialog = new TextInputDialog();
        dialog.setTitle((damage ? "Dano em " : "Cura em ") + token.getName());
        dialog.setHeaderText(null);
        dialog.setContentText((damage ? "Dano" : "Cura") + " (número ou dados, ex.: 2d6+3):");
        dialog.showAndWait().ifPresent(text -> {
            Integer amount = parseAmount(text);
            if (amount == null || amount <= 0) return;
            if (damage) tokenActions.damage(token, amount); else tokenActions.heal(token, amount);
        });
    }

    static Integer parseAmount(String text) {
        if (text == null || text.isBlank()) return null;
        String t = text.trim();
        try {
            return Integer.parseInt(t);
        } catch (NumberFormatException ignored) {
            // pode ser uma expressao de dados
        }
        try {
            return com.vttcaseiro.dice.DiceRoller.roll(t).total();
        } catch (com.vttcaseiro.dice.DiceException ex) {
            return null;
        }
    }

    private void askHp(TokenModel token) {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
        dialog.setTitle("PV de " + token.getName());
        javafx.scene.control.TextField current = new javafx.scene.control.TextField(
                token.getCurrentHp() == null ? "" : String.valueOf(token.getCurrentHp()));
        javafx.scene.control.TextField max = new javafx.scene.control.TextField(
                token.getMaxHp() == null ? "" : String.valueOf(token.getMaxHp()));
        javafx.scene.control.TextField temp = new javafx.scene.control.TextField(
                token.getTempHp() == null ? "" : String.valueOf(token.getTempHp()));
        javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
        grid.setHgap(8);
        grid.setVgap(6);
        grid.addRow(0, new Label("Atual"), current);
        grid.addRow(1, new Label("Máximo"), max);
        grid.addRow(2, new Label("Temporário"), temp);
        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK,
                javafx.scene.control.ButtonType.CANCEL);
        dialog.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).ifPresent(b ->
                tokenActions.setHp(token, parseOrNull(current.getText()), parseOrNull(max.getText()),
                        parseOrNull(temp.getText())));
    }

    private static Integer parseOrNull(String text) {
        try {
            return text == null || text.isBlank() ? null : Integer.parseInt(text.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private void askTimedEffect(TokenModel token) {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
        dialog.setTitle("Efeito com duração em " + token.getName());
        javafx.scene.control.TextField name = new javafx.scene.control.TextField();
        name.setPromptText("Bless, Rage, Shield of Faith...");
        javafx.scene.control.Spinner<Integer> rounds = new javafx.scene.control.Spinner<>(1, 600, 10);
        rounds.setEditable(true);
        javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
        grid.setHgap(8);
        grid.setVgap(6);
        grid.addRow(0, new Label("Efeito"), name);
        grid.addRow(1, new Label("Rodadas (1 min = 10)"), rounds);
        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK,
                javafx.scene.control.ButtonType.CANCEL);
        dialog.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).ifPresent(b -> {
            if (!name.getText().isBlank()) tokenActions.addTimedEffect(token, name.getText().trim(), rounds.getValue());
        });
    }

    private void askEffects(TokenModel token) {
        TextInputDialog dialog = new TextInputDialog(String.join(", ", token.getEffects()));
        dialog.setTitle("Efeitos de " + token.getName());
        dialog.setHeaderText("Efeitos livres separados por vírgula (ex.: Bless, Rage, Shield of Faith).");
        dialog.setContentText("Efeitos:");
        dialog.showAndWait().ifPresent(text -> {
            // Virgula dentro de [ ] e termo do efeito ("Anel [ca+1, salv+1]").
            java.util.List<String> list = com.vttcaseiro.character.EffectModifiers.splitList(text);
            tokenActions.setEffects(token, list);
        });
    }

    /** Zoom centrado no cursor: sem isso, dar zoom com a roda sempre
     * "empurra" o mapa em volta do centro do conteudo (0,0 do Group),
     * nao de onde o mouse esta -- cada roda de mouse muda o ponto que
     * voce estava olhando. A conta: acha o ponto do mapa que esta sob o
     * cursor ANTES de mudar o zoom (sceneToLocal, no espaco "nativo" do
     * content, que nao muda com zoom/pan), troca o zoom, e ajusta o
     * translateX/Y pra esse MESMO ponto continuar sob o cursor depois.
     * O pivot do scale no JavaFX e sempre o centro do getLayoutBounds()
     * do node (fixo, nao muda com zoom/pan), entao a correcao e so
     * "(zoomAntigo - zoomNovo) * (pontoSobCursor - pivot)". */
    private void onScroll(ScrollEvent e) {
        if (cameraLocked) {
            e.consume();
            return;
        }
        double oldZoom = zoom;
        double factor = e.getDeltaY() > 0 ? 1.1 : 1 / 1.1;
        double newZoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoom * factor));
        if (newZoom == oldZoom) {
            e.consume();
            return;
        }
        Point2D mouseInContent = content.sceneToLocal(e.getSceneX(), e.getSceneY());
        javafx.geometry.Bounds bounds = content.getLayoutBounds();
        double pivotX = bounds.getMinX() + bounds.getWidth() / 2;
        double pivotY = bounds.getMinY() + bounds.getHeight() / 2;
        double oldTranslateX = content.getTranslateX();
        double oldTranslateY = content.getTranslateY();

        zoom = newZoom;
        content.setScaleX(zoom);
        content.setScaleY(zoom);
        updatePinScale();
        content.setTranslateX(oldTranslateX + (oldZoom - zoom) * (mouseInContent.getX() - pivotX));
        content.setTranslateY(oldTranslateY + (oldZoom - zoom) * (mouseInContent.getY() - pivotY));
        e.consume();
        viewChanged();
    }

    // ------------------------------------------------------------------
    // Selecao de varios tokens
    // ------------------------------------------------------------------

    private final java.util.LinkedHashSet<String> selectedIds = new java.util.LinkedHashSet<>();
    private javafx.scene.shape.Rectangle selectionBox;
    private double selStartX;
    private double selStartY;

    public java.util.List<TokenModel> getSelectedTokens() {
        java.util.List<TokenModel> out = new java.util.ArrayList<>();
        for (String id : selectedIds) scene.findToken(id).ifPresent(out::add);
        return out;
    }

    /**
     * Os tokens "iguais" a este na cena e no andar visto: do mesmo monstro (todos os goblins, mesmo com nomes
     * sortidos) ou, sem ficha de monstro, com o mesmo nome tirando o numero do fim ("Lobo 2"). Os escondidos so
     * entram pro mestre.
     */
    java.util.List<TokenModel> sameKind(TokenModel token) {
        java.util.List<TokenModel> out = new java.util.ArrayList<>();
        if (token.getCharacterSheetId() != null) return out;
        String mob = token.getMobSheetId();
        String base = baseName(token.getName());
        boolean gm = isGmView();
        for (TokenModel t : scene.onFloor(scene.getTokens(), viewFloor)) {
            if (t.getCharacterSheetId() != null || (t.isHiddenFromPlayers() && !gm)) continue;
            boolean match = mob != null ? mob.equals(t.getMobSheetId()) : t.getMobSheetId() == null && base.equals(baseName(t.getName()));
            if (match) out.add(t);
        }
        return out;
    }

    /** Mestre: nome falso que os jogadores veem ("Figura encapuzada"); vazio = mostra o nome de verdade. */
    private void askPublicName(TokenModel token) {
        javafx.scene.control.TextInputDialog d = new javafx.scene.control.TextInputDialog(
                token.getPublicName() == null ? "" : token.getPublicName());
        if (getScene() != null) d.initOwner(getScene().getWindow());
        d.setTitle("Nome pros jogadores");
        d.setHeaderText("Como os jogadores veem " + token.getName() + " (no mapa, na iniciativa e no chat).\n"
                + "Deixe vazio pra mostrar o nome de verdade.");
        d.setContentText("Nome:");
        d.showAndWait().ifPresent(text -> tokenActions.editToken(token, "Nome pros jogadores de " + token.getName(),
                t -> t.setPublicName(text.length() > 60 ? text.substring(0, 60) : text)));
    }

    private static String baseName(String name) {
        return name == null ? "" : name.replaceAll("\\s*#?\\d+$", "").strip().toLowerCase(java.util.Locale.ROOT);
    }

    public void selectTokens(java.util.Collection<TokenModel> tokens) {
        selectedIds.clear();
        for (TokenModel t : tokens) selectedIds.add(t.getId());
        selectedToken = tokens.isEmpty() ? null : tokens.iterator().next();
        refreshSelection();
    }

    public void clearSelection() {
        selectedIds.clear();
        selectedToken = null;
        refreshSelection();
    }

    private void refreshSelection() {
        selectedIds.removeIf(id -> scene.findToken(id).isEmpty());
        for (javafx.scene.Node n : tokenLayer.getChildren()) {
            if (n instanceof TokenNode tn) tn.setSelected(selectedIds.contains(tn.getModel().getId()));
        }
        if (selectionListener != null) selectionListener.run();
    }

    private Runnable selectionListener;

    /** Avisado quando a selecao de tokens muda (barra de acoes do token). */
    public void setSelectionListener(Runnable listener) {
        this.selectionListener = listener;
    }

    private boolean noToolActive() {
        return wallTool == null && drawTool == null && !measuring && !templating && fogTool == null && !pinTool && !markTool;
    }

    /** "Seguir outro token..." ou "Parar de seguir Fulano". */
    private javafx.scene.control.MenuItem followMenuItem(TokenModel token) {
        java.util.Optional<TokenModel> leader = com.vttcaseiro.service.FollowRules.leaderOf(scene, token);
        if (token.getFollowingId() != null) {
            javafx.scene.control.MenuItem stop = menuItem("Parar de seguir " + leader.map(TokenModel::getName).orElse("(saiu da cena)"),
                    () -> tokenActions.follow(token, null));
            stop.setMnemonicParsing(false);
            return stop;
        }
        return menuItem("Seguir outro token...", () -> tokenActions.chooseLeader(token));
    }

    /** Mesmo deslocamento pros outros selecionados que eu controlo (e sem atravessar parede). */
    private void moveRestOfSelection(TokenModel moved, double[] old) {
        if (!selectedIds.contains(moved.getId()) || selectedIds.size() < 2) return;
        double dx = moved.getX() - old[0];
        double dy = moved.getY() - old[1];
        double fx = moved.getX(), fy = moved.getY();
        // quem segue alguem da selecao vai junto com ele (mover os dois daria o dobro)
        java.util.Set<String> ids = new java.util.HashSet<>(selectedIds);
        for (TokenModel o : getSelectedTokens()) {
            if (o == moved || com.vttcaseiro.service.FollowRules.followsAny(scene, o, ids)) continue;
            moveToken(o, o.getX() + dx, o.getY() + dy);
        }
        // arrastei quem segue: ele fica onde eu soltei, mesmo que o da frente o tenha levado junto
        if (com.vttcaseiro.service.FollowRules.followsAny(scene, moved, ids)) moveToken(moved, fx, fy);
    }

    private boolean moveToken(TokenModel t, double x, double y) {
        if (tokenActions != null && !tokenActions.canControl(t)) return false;
        if (!allowMove(t, new double[]{x, y})) return false;
        double[] before = {t.getX(), t.getY()};
        t.setX(x);
        t.setY(y);
        if (tokenMovedFromListener != null) tokenMovedFromListener.accept(t, before);
        if (tokenMoveListener != null) tokenMoveListener.accept(t);
        return true;
    }

    /** Setas do teclado: anda a selecao {dc, dr} casas. */
    public int nudgeSelection(int dc, int dr) {
        double cell = Math.max(10, scene.getGrid().getCellSize());
        int moved = 0;
        com.vttcaseiro.model.GridSettings g = scene.getGrid();
        double stepY = g.isHex() ? 1.5 * g.hexRadius() : cell;
        for (TokenModel t : getSelectedTokens()) {
            double[] to = g.isHex()
                    ? g.snapTopLeft(t.getX() + dc * cell + (dr != 0 && dc == 0 ? cell / 2 : 0), t.getY() + dr * stepY, t.getWidthCells())
                    : new double[]{t.getX() + dc * cell, t.getY() + dr * cell};
            if (moveToken(t, to[0], to[1])) moved++;
        }
        if (moved > 0) rebuildTokens();
        return moved;
    }

    /** Submenu "Selecao (N)": a mesma acao em todos de uma vez. */
    private javafx.scene.control.Menu groupMenu(java.util.List<TokenModel> group) {
        javafx.scene.control.Menu m = new javafx.scene.control.Menu("Seleção (" + group.size() + " tokens)");
        m.getItems().add(menuItem("Dano em todos...", () -> askAmountGroup(group, true)));
        m.getItems().add(menuItem("Cura em todos...", () -> askAmountGroup(group, false)));
        m.getItems().add(menuItem("Mirar todos", () -> {
            setTargets(group);
        }));
        if (tokenActions.isGm()) {
            m.getItems().add(menuItem("Esconder todos dos jogadores", () -> group.forEach(t -> tokenActions.setHidden(t, true))));
            m.getItems().add(menuItem("Revelar todos", () -> group.forEach(t -> tokenActions.setHidden(t, false))));
        }
        m.getItems().add(menuItem("Remover todos do mapa", () -> {
            javafx.scene.control.Alert confirm = new javafx.scene.control.Alert(
                    javafx.scene.control.Alert.AlertType.CONFIRMATION, "Remover " + group.size() + " tokens do mapa?");
            confirm.setHeaderText(null);
            confirm.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).ifPresent(b -> {
                for (TokenModel t : group) if (tokenActions.canControl(t)) tokenActions.remove(t);
                clearSelection();
            });
        }));
        return m;
    }

    private void askAmountGroup(java.util.List<TokenModel> group, boolean damage) {
        TextInputDialog dialog = new TextInputDialog();
        dialog.setTitle((damage ? "Dano em " : "Cura em ") + group.size() + " tokens");
        dialog.setHeaderText(null);
        dialog.setContentText((damage ? "Dano" : "Cura") + " (número ou dados -- rola uma vez pra todos):");
        dialog.showAndWait().ifPresent(text -> {
            Integer amount = parseAmount(text);
            if (amount == null || amount <= 0) return;
            for (TokenModel t : group) {
                if (!tokenActions.canControl(t)) continue;
                if (damage) tokenActions.damage(t, amount); else tokenActions.heal(t, amount);
            }
        });
    }

    private void onMapPressed(MouseEvent e) {
        if (e.getButton() == MouseButton.PRIMARY && noToolActive() && !e.isAltDown()) {
            if (e.isShiftDown()) {
                // Shift+arrastar no mapa vazio: caixa de selecao.
                Point2D p = content.sceneToLocal(e.getSceneX(), e.getSceneY());
                selStartX = p.getX();
                selStartY = p.getY();
                selectionBox = new javafx.scene.shape.Rectangle(selStartX, selStartY, 0, 0);
                selectionBox.setFill(Color.web("#FFCF7F", 0.12));
                selectionBox.setStroke(Color.web("#FFCF7F"));
                selectionBox.getStrokeDashArray().addAll(6.0, 4.0);
                selectionBox.setMouseTransparent(true);
                content.getChildren().add(selectionBox);
                e.consume();
                return;
            }
            clearSelection();
        }
        if (pinTool && e.getButton() == MouseButton.PRIMARY) {
            Point2D p = content.sceneToLocal(e.getSceneX(), e.getSceneY());
            if (pinHandler != null) pinHandler.create(p.getX(), p.getY());
            e.consume();
            return;
        }
        if (markTool && e.getButton() == MouseButton.PRIMARY) {
            Point2D p = content.sceneToLocal(e.getSceneX(), e.getSceneY());
            if (markHandler != null) markHandler.create(p.getX(), p.getY());
            e.consume();
            return;
        }
        if (wallTool != null && e.getButton() == MouseButton.PRIMARY) {
            startWall(content.sceneToLocal(e.getSceneX(), e.getSceneY()));
            e.consume();
            return;
        }
        if (drawTool != null && e.getButton() == MouseButton.PRIMARY) {
            startDrawing(content.sceneToLocal(e.getSceneX(), e.getSceneY()));
            e.consume();
            return;
        }
        if (e.getButton() == MouseButton.SECONDARY && cameraLocked) {
            e.consume(); // TV: segue o mestre
        } else if (e.getButton() == MouseButton.SECONDARY) {
            panStartSceneX = e.getSceneX();
            panStartSceneY = e.getSceneY();
            panStartTranslateX = content.getTranslateX();
            panStartTranslateY = content.getTranslateY();
            setCursor(Cursor.CLOSED_HAND);
            e.consume();
        } else if (measuring && e.getButton() == MouseButton.PRIMARY) {
            Point2D p = content.sceneToLocal(e.getSceneX(), e.getSceneY());
            measureWaypoints.clear();
            measurePath.getPoints().clear();
            measureWaypointCells = 0;
            measureWaypointExtra = 0;
            measureWaypointPx = 0;
            measureEnd = null;
            measureStartX = p.getX();
            measureStartY = p.getY();
            measureLine.setStartX(measureStartX);
            measureLine.setStartY(measureStartY);
            measureLine.setEndX(measureStartX);
            measureLine.setEndY(measureStartY);
            measureLine.setVisible(true);
            measureLabel.setVisible(true);
            updateMeasureLabel(measureStartX, measureStartY, measureStartX, measureStartY);
            e.consume();
        } else if (fogTool != null && e.getButton() == MouseButton.PRIMARY && fogPreview.isVisible()) {
            Point2D p = content.sceneToLocal(e.getSceneX(), e.getSceneY());
            updateFogPreview(p.getX(), p.getY());
            e.consume();
        } else if (templating && e.getButton() == MouseButton.PRIMARY) {
            Point2D p = content.sceneToLocal(e.getSceneX(), e.getSceneY());
            templateStartX = p.getX();
            templateStartY = p.getY();
            drawTemplate(templateStartX, templateStartY, templateStartX, templateStartY);
            e.consume();
        } else if (fogTool != null && e.getButton() == MouseButton.PRIMARY) {
            Point2D p = content.sceneToLocal(e.getSceneX(), e.getSceneY());
            fogStartX = p.getX();
            fogStartY = p.getY();
            updateFogPreview(fogStartX, fogStartY);
            fogPreview.setVisible(true);
            e.consume();
        }
    }

    private void updateFogPreview(double x2, double y2) {
        double cell = Math.max(10, scene.getGrid().getCellSize());
        boolean hex = scene.getGrid().isHex();
        // hex: o retangulo e livre (entram os hexagonos com o centro dentro dele)
        double x0 = hex ? Math.min(fogStartX, x2) : Math.floor(Math.min(fogStartX, x2) / cell) * cell;
        double y0 = hex ? Math.min(fogStartY, y2) : Math.floor(Math.min(fogStartY, y2) / cell) * cell;
        double x1 = hex ? Math.max(fogStartX, x2) : (Math.floor(Math.max(fogStartX, x2) / cell) + 1) * cell;
        double y1 = hex ? Math.max(fogStartY, y2) : (Math.floor(Math.max(fogStartY, y2) / cell) + 1) * cell;
        fogPreview.setX(x0);
        fogPreview.setY(y0);
        fogPreview.setWidth(x1 - x0);
        fogPreview.setHeight(y1 - y0);
    }

    private void onMapDragged(MouseEvent e) {
        if (selectionBox != null) {
            Point2D p = content.sceneToLocal(e.getSceneX(), e.getSceneY());
            selectionBox.setX(Math.min(selStartX, p.getX()));
            selectionBox.setY(Math.min(selStartY, p.getY()));
            selectionBox.setWidth(Math.abs(p.getX() - selStartX));
            selectionBox.setHeight(Math.abs(p.getY() - selStartY));
            e.consume();
            return;
        }
        if (wallStart != null && zonePreview != null) {
            Point2D p = content.sceneToLocal(e.getSceneX(), e.getSceneY());
            zonePreview.setX(Math.min(wallStart[0], p.getX()));
            zonePreview.setY(Math.min(wallStart[1], p.getY()));
            zonePreview.setWidth(Math.abs(p.getX() - wallStart[0]));
            zonePreview.setHeight(Math.abs(p.getY() - wallStart[1]));
            e.consume();
            return;
        }
        if (wallStart != null && wallPreview != null) {
            Point2D p = content.sceneToLocal(e.getSceneX(), e.getSceneY());
            wallPreview.setEndX(p.getX());
            wallPreview.setEndY(p.getY());
            e.consume();
            return;
        }
        if (drawingPoints != null) {
            continueDrawing(content.sceneToLocal(e.getSceneX(), e.getSceneY()));
            e.consume();
            return;
        }
        if (e.getButton() == MouseButton.SECONDARY && cameraLocked) {
            e.consume();
        } else if (e.getButton() == MouseButton.SECONDARY) {
            content.setTranslateX(panStartTranslateX + (e.getSceneX() - panStartSceneX));
            content.setTranslateY(panStartTranslateY + (e.getSceneY() - panStartSceneY));
            e.consume();
            viewChanged();
        } else if (measuring && e.getButton() == MouseButton.PRIMARY) {
            Point2D p = content.sceneToLocal(e.getSceneX(), e.getSceneY());
            measureLine.setEndX(p.getX());
            measureLine.setEndY(p.getY());
            measureEnd = new double[]{p.getX(), p.getY()};
            updateMeasureLabel(measureStartX, measureStartY, p.getX(), p.getY());
            e.consume();
        } else if (templating && e.getButton() == MouseButton.PRIMARY) {
            Point2D p = content.sceneToLocal(e.getSceneX(), e.getSceneY());
            drawTemplate(templateStartX, templateStartY, p.getX(), p.getY());
            e.consume();
        }
    }

    private void onMapReleased(MouseEvent e) {
        if (selectionBox != null) {
            javafx.geometry.Bounds box = selectionBox.getBoundsInParent();
            content.getChildren().remove(selectionBox);
            selectionBox = null;
            java.util.List<TokenModel> inside = new java.util.ArrayList<>();
            for (javafx.scene.Node n : tokenLayer.getChildren()) {
                if (!(n instanceof TokenNode tn) || !tn.isVisible()) continue;
                double[] c = centerOf(tn.getModel());
                if (box.contains(c[0], c[1])) inside.add(tn.getModel());
            }
            selectTokens(inside);
            e.consume();
            return;
        }
        if (wallStart != null) {
            finishWall(content.sceneToLocal(e.getSceneX(), e.getSceneY()));
            e.consume();
            return;
        }
        if (drawingPoints != null) {
            finishDrawing();
            e.consume();
            return;
        }
        if (e.getButton() == MouseButton.SECONDARY) {
            setCursor(Cursor.DEFAULT);
            e.consume();
        }
        if (measuring && e.getButton() == MouseButton.PRIMARY && measureLine.isVisible()) shareMeasure(true);
        if (fogTool != null && e.getButton() == MouseButton.PRIMARY && fogPreview.isVisible()) {
            Point2D p = content.sceneToLocal(e.getSceneX(), e.getSceneY());
            double cell = Math.max(10, scene.getGrid().getCellSize());
            fogPreview.setVisible(false);
            if (scene.getGrid().isHex()) {
                if (fogCellsHandler != null) {
                    fogCellsHandler.accept(scene.getGrid().hexesInRect(fogStartX, fogStartY, p.getX(), p.getY()), fogTool);
                }
            } else if (fogEditHandler != null) {
                fogEditHandler.edit((int) Math.floor(fogStartX / cell), (int) Math.floor(fogStartY / cell),
                        (int) Math.floor(p.getX() / cell), (int) Math.floor(p.getY() / cell), fogTool);
            }
            e.consume();
        }
        // Medicao fica visivel depois de soltar (de proposito -- da tempo
        // de ler o resultado), some so no proximo clique-e-arraste ou
        // quando setMeasuring(false) e chamado.
    }

    /** Redesenha o template do zero com a forma atual (templateShapeType)
     * a partir de x1,y1 (origem, fixa durante o arrasto) at x2,y2 (ponto
     * atual do mouse) -- chamado a cada movimento do mouse durante o
     * arrasto, igual a regua de medicao. As 4 formas usam o mesmo par de
     * pontos, so interpretado diferente:
     * <ul>
     * <li>Circulo: x1,y1 e o centro; a distancia at x2,y2 e o raio.</li>
     * <li>Cone: x1,y1 e a origem (de onde o efeito parte, ex.: o
     * conjurador); x2,y2 define a direcao e o comprimento. A largura da
     * ponta do cone e igual ao comprimento (aproximacao padrao de
     * VTT pro cone "realista" de 53 graus do 5e -- ver XPHB pg. 395).</li>
     * <li>Linha: um retangulo fino (1 casa de largura) de x1,y1 at
     * x2,y2.</li>
     * <li>Cubo: um quadrado alinhado aos eixos, com um canto em x1,y1 e o
     * lado igual ao maior dos dois deltas (fica do mesmo tamanho pra
     * qualquer direcao que arrastar).</li>
     * </ul>
     */
    private void drawTemplate(double x1, double y1, double x2, double y2) {
        templateGroup.getChildren().clear();
        lastTemplateShape = templateShapeType;
        lastTemplate = new double[]{x1, y1, x2, y2};
        double dx = x2 - x1;
        double dy = y2 - y1;
        double dragDistance = Math.hypot(dx, dy);
        Color fill = Color.web("#E8A23E", 0.28);
        Color stroke = Color.web("#E8A23E");

        javafx.scene.shape.Shape shape;
        switch (templateShapeType) {
            case "Cone" -> {
                double angle = Math.atan2(dy, dx);
                double halfWidth = dragDistance / 2;
                double perpX = Math.cos(angle + Math.PI / 2) * halfWidth;
                double perpY = Math.sin(angle + Math.PI / 2) * halfWidth;
                Polygon cone = new Polygon(
                        x1, y1,
                        x2 + perpX, y2 + perpY,
                        x2 - perpX, y2 - perpY);
                shape = cone;
            }
            case "Linha" -> {
                // Nao usa Rectangle+setRotate: o pivot de rotacao do JavaFX e
                // o CENTRO do shape (mesma pegadinha do zoom centrado no
                // cursor, ver onScroll), nao o ponto x1,y1 -- girar assim
                // faria a linha "escorregar" do ponto clicado pra qualquer
                // angulo que nao fosse puramente horizontal. Em vez disso,
                // calcula os 4 cantos na mao (mesma tecnica do cone acima),
                // que fica ancorado em x1,y1 de verdade nao importa o angulo.
                double lineHalfWidth = Math.max(4, scene.getGrid().getCellSize()) / 2;
                double angle = Math.atan2(dy, dx);
                double perpX = Math.cos(angle + Math.PI / 2) * lineHalfWidth;
                double perpY = Math.sin(angle + Math.PI / 2) * lineHalfWidth;
                Polygon line = new Polygon(
                        x1 + perpX, y1 + perpY,
                        x2 + perpX, y2 + perpY,
                        x2 - perpX, y2 - perpY,
                        x1 - perpX, y1 - perpY);
                shape = line;
            }
            case "Cubo" -> {
                double side = Math.max(Math.abs(dx), Math.abs(dy));
                Rectangle cube = new Rectangle(side, side);
                cube.setLayoutX(dx >= 0 ? x1 : x1 - side);
                cube.setLayoutY(dy >= 0 ? y1 : y1 - side);
                shape = cube;
            }
            default -> {
                Circle circle = new Circle(dragDistance);
                circle.setLayoutX(x1);
                circle.setLayoutY(y1);
                shape = circle;
            }
        }
        shape.setFill(fill);
        shape.setStroke(stroke);
        shape.setStrokeWidth(2);
        shape.setMouseTransparent(true);

        Label sizeLabel = new Label(feetLabelFor(templateShapeType, dragDistance, dx, dy));
        sizeLabel.setStyle("-fx-background-color: rgba(0,0,0,0.75); -fx-text-fill: -c-text;"
                + " -fx-padding: 2 6 2 6; -fx-background-radius: 4;");
        sizeLabel.setLayoutX(x2);
        sizeLabel.setLayoutY(y2 - 10);

        templateGroup.getChildren().addAll(shape, sizeLabel);
    }

    /** Mesma regra de pes-por-casa que a regua de medicao usa (ver
     * updateMeasureLabel) -- cubo usa o lado, os outros usam a distancia
     * do arrasto (raio pro circulo, comprimento pro cone/linha). */
    private String feetLabelFor(String shapeType, double dragDistance, double dx, double dy) {
        double cellSize = scene.getGrid().getCellSize();
        double feetPerCell = scene.getGrid().getFeetPerCell();
        double sizePixels = "Cubo".equals(shapeType) ? Math.max(Math.abs(dx), Math.abs(dy)) : dragDistance;
        long cells = cellSize > 0 ? Math.round(sizePixels / cellSize) : 0;
        long feet = Math.round(cells * feetPerCell);
        String noun = switch (shapeType) {
            case "Cone" -> "cone";
            case "Linha" -> "linha";
            case "Cubo" -> "cubo";
            default -> "raio";
        };
        return Distances.feetAndMeters(feet) + " (" + noun + ")";
    }

    /** Distancia em casas pela regra de movimento do D&D 5e (PHB/XPHB):
     * diagonal custa o MESMO que ortogonal, nao a hipotenusa de
     * Pitagoras -- e o maior dos dois deltas em casas (distancia de
     * Chebyshev), nao Math.hypot. Ex.: andar 3 casas na diagonal custa
     * 3 casas (15 pes com o padrao de 5 pes/casa), nao "4,24 casas". */
    private void updateMeasureLabel(double x1, double y1, double x2, double y2) {
        double cellSize = scene.getGrid().getCellSize();
        double feetPerCell = scene.getGrid().getFeetPerCell();
        long seg = scene.getGrid().cellsBetween(x1, y1, x2, y2);
        long extra = measureWaypointExtra + com.vttcaseiro.service.ZoneRules.terrainExtra(scene, viewFloor, x1, y1, x2, y2, seg);
        long cells = seg + measureWaypointCells + extra;
        long feet = Math.round(cells * feetPerCell);
        if (Distances.isWorldScale(feetPerCell) && cellSize > 0) {
            // mapa de mundo: distancia de viagem em linha reta e quanto tempo leva
            double px = measureWaypointPx + Math.hypot(x2 - x1, y2 - y1);
            measureLabel.setText(Distances.travel(px / cellSize * feetPerCell));
        } else {
            measureLabel.setText(Distances.feetAndMeters(feet) + " · " + cells + " casa" + (cells == 1 ? "" : "s")
                    + (extra > 0 ? " (terreno difícil)" : ""));
        }
        measureLabel.setLayoutX((x1 + x2) / 2);
        measureLabel.setLayoutY((y1 + y2) / 2 - 10);
        shareMeasure(false);
    }

    // ---------------- regua compartilhada

    /** Recebe a regua deste computador pra mandar aos outros: pontos (x1,y1,x2,y2...), texto, soltou o mouse. */
    public interface MeasureHandler {
        void measured(java.util.List<Double> path, String text, boolean done);
    }

    private MeasureHandler measureHandler;
    private long lastMeasureSent;

    public void setMeasureHandler(MeasureHandler handler) {
        this.measureHandler = handler;
    }

    /** Manda a regua atual (no maximo ~12 vezes por segundo; a final sempre vai). */
    private void shareMeasure(boolean done) {
        if (measureHandler == null || !measureLine.isVisible()) return;
        long now = System.currentTimeMillis();
        if (!done && now - lastMeasureSent < 80) return;
        lastMeasureSent = now;
        java.util.List<Double> pts = new java.util.ArrayList<>(measurePath.getPoints().isEmpty()
                ? java.util.List.of(measureLine.getStartX(), measureLine.getStartY()) : measurePath.getPoints());
        pts.add(measureLine.getEndX());
        pts.add(measureLine.getEndY());
        if (pts.size() > com.vttcaseiro.net.NetMessage.MEASURE_MAX_POINTS * 2) return;
        measureHandler.measured(pts, measureLabel.getText(), done);
    }

    private final java.util.Map<String, javafx.scene.Group> remoteMeasures = new java.util.HashMap<>();
    private final java.util.Map<String, javafx.animation.PauseTransition> remoteMeasureTimers = new java.util.HashMap<>();

    /** A regua de outra pessoa: linha na cor dela com a distancia; some 4 s depois de soltar (ou parada). */
    public void showRemoteMeasure(String who, java.util.List<Double> path, String text, boolean done) {
        if (who == null || who.isBlank()) return;
        javafx.scene.Group g = remoteMeasures.get(who);
        if (path == null || path.size() < 4 || path.size() % 2 != 0) {
            if (g != null) g.setVisible(false);
            return;
        }
        if (g == null) {
            Color c = cursorColor(who);
            javafx.scene.shape.Polyline line = new javafx.scene.shape.Polyline();
            line.setStroke(c);
            line.getStrokeDashArray().addAll(8.0, 5.0);
            Label label = new Label();
            label.setStyle("-fx-background-color: rgba(0,0,0,0.75); -fx-text-fill: " + toWeb(c) + ";"
                    + " -fx-padding: 2 6 2 6; -fx-background-radius: 4; -fx-font-size: 12px;");
            label.getStyleClass().add(com.vttcaseiro.app.I18n.SKIP);
            g = new javafx.scene.Group(line, label);
            g.setMouseTransparent(true);
            remoteMeasures.put(who, g);
            cursorLayer.getChildren().add(g);
            javafx.animation.PauseTransition idle = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(4));
            javafx.scene.Group gg = g;
            idle.setOnFinished(ev -> gg.setVisible(false));
            remoteMeasureTimers.put(who, idle);
        }
        javafx.scene.shape.Polyline line = (javafx.scene.shape.Polyline) g.getChildren().get(0);
        Label label = (Label) g.getChildren().get(1);
        line.getPoints().setAll(path);
        double k = 1 / Math.max(0.05, zoom);
        line.setStrokeWidth(2.5 * k);
        int n = path.size();
        label.setText(who + ": " + (text == null ? "" : text));
        label.setLayoutX(path.get(n - 2) + 10 * k);
        label.setLayoutY(path.get(n - 1) + 10 * k);
        label.getTransforms().setAll(new javafx.scene.transform.Scale(k, k, 0, 0));
        g.setVisible(true);
        g.toFront();
        remoteMeasureTimers.get(who).playFromStart();
    }
}
