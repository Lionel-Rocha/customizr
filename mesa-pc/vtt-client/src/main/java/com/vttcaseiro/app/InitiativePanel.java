package com.vttcaseiro.app;

import com.vttcaseiro.character.CharacterSheet;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.service.EncounterService;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Tooltip;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Combate na tela: fila de turnos sobre o mapa, relogio do turno, reacoes e a lista de iniciativa.
 * Separado do Main pra ele ficar menor; o resto da tela e acessado por {@code ui}.
 */
final class InitiativePanel {
    private final Main ui;

    InitiativePanel(Main ui) {
        this.ui = ui;
        super();
    }

    // ---------------- fila de turnos (cartoes sobre o mapa)

    final HBox turnQueue = new HBox(6);
    /** Quantos cartoes mostrar no maximo (o resto vira "+N"). */
    static final int TURN_QUEUE_MAX = 10;

    /**
     * A ordem do combate como fila de cartoes no alto do mapa: retrato, nome, PV (se pode ver) e condicoes; o da
     * vez maior. Clicar centraliza o token. "Proximo turno" fica no fim (mestre ou dono de quem esta na vez).
     */
    void refreshTurnQueue() {
        if (ui.sceneService == null) return;
        updateTurnClock();
        ui.refreshTabBadges();
        SceneModel sc = ui.sceneService.getScene();
        com.vttcaseiro.model.Encounter enc = sc.getEncounter();
        turnQueue.getChildren().clear();
        // um cartao por grupo (agrupar monstros iguais): o primeiro do grupo representa os outros
        List<TokenModel> order = EncounterService.groupedOrder(sc).stream().map(g -> g.get(0))
                .filter(t -> t.getInitiative() != null).toList();
        boolean show = enc.isActive() && !order.isEmpty();
        turnQueue.setVisible(show);
        turnQueue.setManaged(show);
        if (!show) return;
        Label round = new Label("Rodada " + enc.getRound());
        round.getStyleClass().add("turn-round");
        turnQueue.getChildren().add(round);
        if (turnTimer.running()) turnQueue.getChildren().add(turnClock);
        // comeca em quem esta na vez, e da a volta
        int cur = 0;
        for (int i = 0; i < order.size(); i++) if (order.get(i).getId().equals(enc.getCurrentTokenId())) cur = i;
        int shown = Math.min(order.size(), TURN_QUEUE_MAX);
        for (int k = 0; k < shown; k++) {
            TokenModel t = order.get((cur + k) % order.size());
            turnQueue.getChildren().add(turnCard(t, k == 0));
        }
        if (order.size() > shown) {
            Label more = new Label("+" + (order.size() - shown));
            more.getStyleClass().add("turn-more");
            turnQueue.getChildren().add(more);
        }
        TokenModel current = order.get(cur);
        com.vttcaseiro.model.Encounter encNow = ui.sceneService.getScene().getEncounter();
        if (ui.networkService.isGm() && (encNow.getRound() > 1 || cur > 0)) {
            Button back = new Button(null, com.vttcaseiro.view.Icons.icon("back", 14));
            back.getStyleClass().add("turn-next");
            back.setTooltip(new Tooltip("Voltar a vez"));
            back.setOnAction(e -> ui.table.previousTurn());
            turnQueue.getChildren().add(back);
        }
        if (ui.networkService.isGm() || ui.table.canControl(current)) {
            Button next = new Button(null, com.vttcaseiro.view.Icons.icon("next", 16));
            next.getStyleClass().addAll("button-primary", "turn-next");
            next.setTooltip(new Tooltip("Próximo turno"));
            next.setOnAction(e -> ui.table.nextTurn());
            turnQueue.getChildren().add(next);
        }
    }

    // ---------------- relogio do turno

    private final com.vttcaseiro.service.TurnTimer turnTimer = new com.vttcaseiro.service.TurnTimer();
    /** Relogio na fila de turnos (sobre o mapa) e no painel de combate. */
    private final Label turnClock = new Label();
    Label turnClockPanel;
    Button turnTimerButton;
    private javafx.animation.Timeline turnClockTick;

    /** Combate mudou: recomeca o relogio se a vez mudou e liga/desliga o tique. */
    void updateTurnClock() {
        com.vttcaseiro.model.Encounter enc = ui.sceneService.getScene().getEncounter();
        turnTimer.update(enc, System.currentTimeMillis());
        if (turnClock.getStyleClass().isEmpty() || !turnClock.getStyleClass().contains("turn-clock")) {
            turnClock.getStyleClass().add("turn-clock");
            turnClock.setOnMouseClicked(e -> {
                if (ui.networkService.isGm()) ui.table.setTurnTimerPaused(!ui.sceneService.getScene().getEncounter().isTimerPaused());
            });
        }
        turnClock.setTooltip(new Tooltip(ui.networkService.isGm() ? "Tempo do turno. Clique pausa/continua." : "Tempo do turno"));
        if (turnTimer.running() && turnClockTick == null) {
            turnClockTick = new javafx.animation.Timeline(new javafx.animation.KeyFrame(
                    javafx.util.Duration.millis(250), e -> tickTurnClock()));
            turnClockTick.setCycleCount(javafx.animation.Animation.INDEFINITE);
            turnClockTick.play();
        } else if (!turnTimer.running() && turnClockTick != null) {
            turnClockTick.stop();
            turnClockTick = null;
        }
        tickTurnClock();
    }

    void tickTurnClock() {
        long now = System.currentTimeMillis();
        boolean on = turnTimer.running();
        String text = on ? com.vttcaseiro.service.TurnTimer.format(turnTimer.leftMs(now)) + (turnTimer.paused() ? " (pausado)" : "") : "";
        String state = on ? turnTimer.state(now) : "ok";
        for (Label l : new Label[]{turnClock, turnClockPanel}) {
            if (l == null) continue;
            l.setText(text);
            l.getStyleClass().removeAll("turn-clock-warn", "turn-clock-over");
            if (!"ok".equals(state)) l.getStyleClass().add("turn-clock-" + state);
        }
        if (turnClockPanel != null) showNode(turnClockPanel, on);
        if (turnTimer.checkExpired(now)) {
            com.vttcaseiro.model.Encounter enc = ui.sceneService.getScene().getEncounter();
            TokenModel cur = ui.sceneService.getScene().findToken(enc.getCurrentTokenId()).orElse(null);
            if (cur != null && (ui.networkService.isGm() || ui.table.canControl(cur))) {
                ui.logEntries.add(LogEntry.system("Acabou o tempo do turno de " + cur.getName() + "."));
            }
        }
    }

    /** Menu do mestre: tempo por turno, pausar e reiniciar. */
    javafx.scene.control.ContextMenu turnTimerMenu() {
        javafx.scene.control.ContextMenu m = new javafx.scene.control.ContextMenu();
        com.vttcaseiro.model.Encounter enc = ui.sceneService.getScene().getEncounter();
        javafx.scene.control.ToggleGroup group = new javafx.scene.control.ToggleGroup();
        boolean known = false;
        for (int s : new int[]{0, 30, 60, 90, 120, 180, 300}) {
            javafx.scene.control.RadioMenuItem it = new javafx.scene.control.RadioMenuItem(com.vttcaseiro.service.TurnTimer.label(s));
            it.setToggleGroup(group);
            it.setSelected(enc.getTurnSeconds() == s);
            known |= enc.getTurnSeconds() == s;
            it.setOnAction(e -> ui.table.setTurnTimer(s));
            m.getItems().add(it);
        }
        javafx.scene.control.RadioMenuItem custom = new javafx.scene.control.RadioMenuItem(known ? "Outro tempo..."
                : "Outro tempo (" + com.vttcaseiro.service.TurnTimer.label(enc.getTurnSeconds()) + ")...");
        custom.setToggleGroup(group);
        custom.setSelected(!known);
        custom.setOnAction(e -> {
            javafx.scene.control.TextInputDialog d = new javafx.scene.control.TextInputDialog(String.valueOf(Math.max(10, enc.getTurnSeconds())));
            d.initOwner(ui.stage);
            d.setTitle("Relógio do turno");
            d.setHeaderText(null);
            d.setContentText("Segundos por turno:");
            d.showAndWait().ifPresent(v -> {
                try {
                    ui.table.setTurnTimer(Integer.parseInt(v.strip()));
                } catch (NumberFormatException ex) {
                    ui.showError("Use um número de segundos (ex.: 45).");
                }
            });
        });
        m.getItems().addAll(custom, new javafx.scene.control.SeparatorMenuItem());
        javafx.scene.control.MenuItem pause = new javafx.scene.control.MenuItem(enc.isTimerPaused() ? "Continuar o relógio" : "Pausar o relógio");
        pause.setDisable(enc.getTurnSeconds() <= 0);
        pause.setOnAction(e -> ui.table.setTurnTimerPaused(!enc.isTimerPaused()));
        javafx.scene.control.MenuItem restart = new javafx.scene.control.MenuItem("Reiniciar o tempo deste turno");
        restart.setDisable(enc.getTurnSeconds() <= 0 || !enc.isActive());
        restart.setOnAction(e -> ui.table.restartTurnTimer());
        m.getItems().addAll(pause, restart);
        return m;
    }

    /** "Goblin 3" -> "Goblin" (nome do grupo na iniciativa). */
    static String groupName(TokenModel t) {
        String n = t.getName() == null ? "" : t.getName();
        return n.replaceAll("\\s*#?\\d+$", "").strip();
    }

    /** "Reação livre/usada" no cartao do turno (grupo de monstros: quantas sobram). Quem controla o token clica e muda. */
    private Label reactionLabel(TokenModel first) {
        com.vttcaseiro.model.Encounter enc = ui.sceneService.getScene().getEncounter();
        List<TokenModel> group = EncounterService.turnGroup(ui.sceneService.getScene(), first);
        long free = group.stream().filter(t -> !enc.isReactionUsed(t.getId())).count();
        Label label = new Label(group.size() > 1 ? "Reações: " + free + "/" + group.size()
                : free > 0 ? "Reação livre" : "Reação usada");
        label.getStyleClass().addAll("turn-reaction", free > 0 ? "turn-reaction-free" : "turn-reaction-used");
        label.setMinWidth(Region.USE_PREF_SIZE);
        List<TokenModel> mine = group.stream().filter(ui.table::canControl).toList();
        if (mine.isEmpty()) return label;
        label.setTooltip(new Tooltip(group.size() > 1 ? "Clique pra marcar a reação de cada um."
                : "Clique pra marcar ou devolver. Volta sozinha no começo do turno."));
        label.setCursor(javafx.scene.Cursor.HAND);
        label.setOnMouseClicked(e -> {
            e.consume(); // o clique no cartao centraliza o token
            if (e.getButton() != javafx.scene.input.MouseButton.PRIMARY) return;
            if (group.size() == 1) ui.table.setReactionUsed(first, !enc.isReactionUsed(first.getId()));
            else reactionMenu(mine).show(label, e.getScreenX(), e.getScreenY());
        });
        return label;
    }

    private javafx.scene.control.ContextMenu reactionMenu(List<TokenModel> tokens) {
        javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu();
        for (TokenModel t : tokens) menu.getItems().add(reactionItem(t, t.getName() + ": reação usada"));
        return menu;
    }

    private javafx.scene.control.CheckMenuItem reactionItem(TokenModel t, String text) {
        javafx.scene.control.CheckMenuItem item = new javafx.scene.control.CheckMenuItem(text);
        item.setSelected(ui.sceneService.getScene().getEncounter().isReactionUsed(t.getId()));
        item.setOnAction(e -> ui.table.setReactionUsed(t, item.isSelected()));
        return item;
    }

    private javafx.scene.Node turnCard(TokenModel t, boolean current) {
        double size = current ? 46 : 34;
        StackPane face = new StackPane();
        face.setMinSize(size, size);
        face.setMaxSize(size, size);
        javafx.scene.shape.Circle bg = new javafx.scene.shape.Circle(size / 2);
        bg.getStyleClass().add("turn-face");
        face.getChildren().add(bg);
        javafx.scene.image.Image img = turnFaceImage(t);
        if (img != null) {
            javafx.scene.image.ImageView iv = new javafx.scene.image.ImageView(img);
            iv.setFitWidth(size);
            iv.setFitHeight(size);
            iv.setClip(new javafx.scene.shape.Circle(size / 2, size / 2, size / 2));
            face.getChildren().add(iv);
        } else {
            String n = t.getName() == null || t.getName().isBlank() ? "?" : t.getName().trim();
            Label initial = new Label(n.substring(0, 1).toUpperCase());
            initial.getStyleClass().add("turn-initial");
            face.getChildren().add(initial);
        }
        Label name = new Label(t.getName() + "  " + t.getInitiative());
        name.getStyleClass().add("turn-name");
        name.setMaxWidth(current ? 130 : 96);
        VBox info = new VBox(3, name);
        if (ui.table.canSeeHp(t) && t.getMaxHp() != null && t.getMaxHp() > 0) {
            int hp = t.getCurrentHp() == null ? t.getMaxHp() : t.getCurrentHp();
            double frac = Math.max(0, Math.min(1, hp / (double) t.getMaxHp()));
            javafx.scene.layout.StackPane bar = new javafx.scene.layout.StackPane();
            bar.getStyleClass().add("turn-hp");
            bar.setMinSize(current ? 110 : 80, 5);
            bar.setMaxSize(current ? 110 : 80, 5);
            Region fill = new Region();
            fill.getStyleClass().add(frac > 0.5 ? "turn-hp-ok" : frac > 0.25 ? "turn-hp-mid" : "turn-hp-low");
            fill.setMaxWidth((current ? 110 : 80) * frac);
            StackPane.setAlignment(fill, Pos.CENTER_LEFT);
            bar.getChildren().add(fill);
            info.getChildren().add(bar);
        }
        if (!t.getConditions().isEmpty() || !t.getEffects().isEmpty()) {
            Label cond = new Label(String.join(", ", conditionNames(t)));
            cond.getStyleClass().add("turn-cond");
            cond.setMaxWidth(current ? 130 : 96);
            info.getChildren().add(cond);
        }
        info.getChildren().add(reactionLabel(t));
        if (t.isHiddenFromPlayers()) face.setOpacity(0.55); // escondido: so o mestre ve, meio apagado
        HBox card = new HBox(6, face, info);
        card.setAlignment(Pos.CENTER_LEFT);
        card.getStyleClass().add(current ? "turn-card-current" : "turn-card");
        card.setUserData(t.getId());
        card.setCursor(javafx.scene.Cursor.HAND);
        Tooltip.install(card, new Tooltip(t.getName() + (current ? " — na vez" : "") + "\nClique pra ver no mapa"));
        card.setOnMouseClicked(e -> ui.mapView.centerOnToken(t));
        return card;
    }

    private List<String> conditionNames(TokenModel t) {
        List<String> out = new ArrayList<>();
        for (String c : t.getConditions()) {
            try {
                out.add(com.vttcaseiro.model.Condition.valueOf(c).label());
            } catch (IllegalArgumentException ex) {
                out.add(c);
            }
        }
        for (String e : t.getEffects()) out.add(com.vttcaseiro.character.EffectModifiers.nameOf(e));
        return out;
    }

    private final java.util.Map<String, javafx.scene.image.Image> turnFaces = new java.util.HashMap<>();

    private javafx.scene.image.Image turnFaceImage(TokenModel t) {
        String id = t.getImageAssetId();
        if (id == null || ui.imageAssetService == null || !ui.imageAssetService.exists(id)) return null;
        return turnFaces.computeIfAbsent(id, k -> {
            try {
                var l = com.vttcaseiro.view.SafeImage.read(ui.imageAssetService.readBytes(k), 128, 128L * 128L);
                return l == null ? null : l.image();
            } catch (IOException ex) {
                return null;
            }
        });
    }

    Button startCombatButton;
    Button nextTurnPanelButton;
    CheckBox groupMonstersBox;
    /** Linha da iniciativa -> quantos jogam junto (so os grupos com mais de 1). */
    private final java.util.Map<String, Integer> initiativeGroupSize = new java.util.HashMap<>();
    List<Button> combatIdleButtons = List.of();
    List<Button> combatActiveButtons = List.of();
    List<Button> combatToolButtons = List.of();
    Button gmCombatCard;

    static void showNode(javafx.scene.Node n, boolean show) {
        n.setVisible(show);
        n.setManaged(show);
    }

    void refreshInitiativeList() {
        refreshTurnQueue();
        ui.checkMyTurnAlert();
        ui.reminders.check();
        if (ui.initiativeListView == null) {
            return; // ainda construindo a aba na primeira chamada
        }
        // com "agrupar monstros", cada grupo vira uma linha (o primeiro do grupo, com "x4")
        initiativeGroupSize.clear();
        List<TokenModel> rows = new ArrayList<>();
        for (List<TokenModel> g : EncounterService.groupedOrder(ui.sceneService.getScene())) {
            rows.add(g.get(0));
            if (g.size() > 1) initiativeGroupSize.put(g.get(0).getId(), g.size());
        }
        ui.initiativeListView.getItems().setAll(rows);
        if (groupMonstersBox != null) groupMonstersBox.setSelected(ui.sceneService.getScene().getEncounter().isGroupMonsters());
        ui.initiativeListView.refresh();
        if (ui.roundLabel != null) {
            var e = ui.sceneService.getScene().getEncounter();
            ui.roundLabel.setText(e.isActive() ? "Rodada " + e.getRound() : "Sem combate");
            ui.roundLabel.getStyleClass().remove("combat-status-active");
            if (e.isActive()) ui.roundLabel.getStyleClass().add("combat-status-active");
            // um destaque por vez: sem combate, "comecar"; em combate, "proximo turno"
            if (startCombatButton != null && nextTurnPanelButton != null) {
                startCombatButton.getStyleClass().remove("button-primary");
                nextTurnPanelButton.getStyleClass().remove("button-primary");
                (e.isActive() ? nextTurnPanelButton : startCombatButton).getStyleClass().add("button-primary");
            }
        }
        boolean gm = ui.networkService.isGm();
        boolean active = ui.sceneService.getScene().getEncounter().isActive();
        // jogador nao ve os botoes do mestre (em vez de ve-los apagados); e o mestre so ve os da hora
        for (Button b : combatIdleButtons) showNode(b, gm && !active);
        for (Button b : combatActiveButtons) showNode(b, gm && active);
        for (Button b : combatToolButtons) showNode(b, gm);
        if (gmCombatCard != null) {
            javafx.scene.Node card = gmCombatCard.getParent();
            while (card != null && !card.getStyleClass().contains("panel-card")) card = card.getParent();
            if (card != null) showNode(card, gm); // cartao "Mestre: grupo inteiro" some todo pro jogador
        }
    }

    void onEditInitiative() {
        TokenModel selected = ui.initiativeListView.getSelectionModel().getSelectedItem();
        if (selected == null) {
            ui.showError("Selecione um token da lista primeiro.");
            return;
        }
        editTrackerEntry(selected);
    }

    static final String[] TRACKER_COLOR_NAMES = {"Cinza", "Verde", "Amarelo", "Vermelho"};
    static final String[] TRACKER_COLOR_KEYS = {null, "green", "yellow", "red"};

    static String trackerColorHex(String key) {
        if (key == null) return "#8A8A8A";
        return switch (key) {
            case "green" -> "#3FBE6E";
            case "yellow" -> "#E8C33E";
            case "red" -> "#D9544C";
            default -> "#8A8A8A";
        };
    }

    private static int colorIndex(String key) {
        for (int i = 0; i < TRACKER_COLOR_KEYS.length; i++) {
            if (java.util.Objects.equals(TRACKER_COLOR_KEYS[i], key)) return i;
        }
        return 0;
    }

    /** Linha do rastreador: bolinha da cor (clique troca), iniciativa, nome, modificador e efeitos. */
    HBox initiativeRow(TokenModel token) {
        javafx.scene.shape.Circle dot = new javafx.scene.shape.Circle(7, javafx.scene.paint.Color.web(trackerColorHex(token.getTrackerColor())));
        dot.setStroke(javafx.scene.paint.Color.web("#00000066"));
        dot.setCursor(javafx.scene.Cursor.HAND);
        Tooltip.install(dot, new Tooltip("Cor: " + TRACKER_COLOR_NAMES[colorIndex(token.getTrackerColor())]
                + " (clique troca: cinza, verde, amarelo, vermelho)"));
        dot.setOnMouseClicked(e -> {
            if (e.getButton() != javafx.scene.input.MouseButton.PRIMARY) return;
            String next = TRACKER_COLOR_KEYS[(colorIndex(token.getTrackerColor()) + 1) % TRACKER_COLOR_KEYS.length];
            ui.table.setTrackerColor(token, next);
            refreshInitiativeList();
            e.consume();
        });
        Label init = new Label(token.getInitiative() == null ? "--" : String.valueOf(token.getInitiative()));
        init.setMinWidth(30);
        init.setStyle("-fx-font-weight: bold;");
        Integer together = initiativeGroupSize.get(token.getId());
        Label name = new Label(together == null ? token.getName() : groupName(token) + "  ×" + together);
        if (together != null) Tooltip.install(name, new Tooltip(together + " monstros iguais jogando no mesmo turno"));
        name.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(name, Priority.ALWAYS);
        HBox row = new HBox(8, dot, init, name);
        row.setAlignment(Pos.CENTER_LEFT);
        int mod = token.getInitiativeModifier();
        if (mod != 0) {
            Label m = new Label((mod > 0 ? "+" : "") + mod);
            m.getStyleClass().add("label-muted");
            Tooltip.install(m, new Tooltip("Modificador do rastreador (já somado na iniciativa)"));
            row.getChildren().add(m);
        }
        StringBuilder fx = new StringBuilder();
        for (var effect : EncounterService.effectsOf(ui.sceneService.getScene(), token.getId())) {
            if (fx.length() > 0) fx.append("  ");
            fx.append("[").append(effect.getName()).append(": ").append(effect.getRemainingRounds()).append(" rd]");
        }
        if (fx.length() > 0) {
            Label effects = new Label(fx.toString());
            effects.getStyleClass().add("label-muted");
            row.getChildren().add(effects);
        }
        return row;
    }

    javafx.scene.control.ContextMenu initiativeMenu(TokenModel token) {
        javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu();
        if (ui.sceneService.getScene().getEncounter().isActive() && ui.table.canControl(token)) {
            menu.getItems().addAll(reactionItem(token, "Reação usada"), new javafx.scene.control.SeparatorMenuItem());
        }
        if (ui.sceneService.getScene().getEncounter().isActive() && ui.networkService.isGm()) {
            String mobId = token.getFormId() != null ? token.getFormId() : token.getMobSheetId();
            com.vttcaseiro.mob.MobSheet mob = mobId == null ? null : ui.mobService.findById(mobId).orElse(null);
            List<com.vttcaseiro.mob.MobRecharge.Ability> abilities = com.vttcaseiro.mob.MobRecharge.of(mob);
            for (com.vttcaseiro.mob.MobRecharge.Ability a : abilities) {
                javafx.scene.control.CheckMenuItem item = new javafx.scene.control.CheckMenuItem(a.label() + " gasta");
                item.setSelected(ui.sceneService.getScene().getEncounter().isRechargeUsed(token.getId(), a.name()));
                item.setOnAction(e -> ui.table.setRechargeUsed(token, a.name(), item.isSelected()));
                menu.getItems().add(item);
            }
            if (!abilities.isEmpty()) menu.getItems().add(new javafx.scene.control.SeparatorMenuItem());
        }
        javafx.scene.control.MenuItem edit = new javafx.scene.control.MenuItem("Editar...");
        edit.setOnAction(e -> editTrackerEntry(token));
        javafx.scene.control.MenuItem mod = new javafx.scene.control.MenuItem("Modificador...");
        mod.setOnAction(e -> {
            TextInputDialog d = new TextInputDialog(String.valueOf(token.getInitiativeModifier()));
            d.initOwner(ui.stage);
            d.setTitle("Modificador de iniciativa");
            d.setHeaderText(null);
            d.setContentText("Modificador só de " + token.getName() + " (ex.: 5 ou -2):");
            d.showAndWait().ifPresent(t -> {
                try {
                    ui.table.setInitiativeModifier(token, Integer.parseInt(t.trim().replace("+", "")));
                    refreshInitiativeList();
                } catch (NumberFormatException ex) {
                    ui.showError("Precisa ser um número inteiro: " + t);
                }
            });
        });
        Integer fromSheet = ui.table.linkedSheet(token).map(CharacterSheet::getLastInitiative).orElse(null);
        javafx.scene.control.MenuItem pull = new javafx.scene.control.MenuItem(fromSheet == null
                ? "Puxar da ficha (ainda não rolou)" : "Puxar da ficha (" + fromSheet + ")");
        pull.setDisable(fromSheet == null);
        pull.setOnAction(e -> {
            ui.table.pullInitiativeFromSheet(token);
            refreshInitiativeList();
        });
        javafx.scene.control.MenuItem roll = new javafx.scene.control.MenuItem("Rolar iniciativa");
        roll.setOnAction(e -> {
            ui.tokenActions.rollInitiative(token);
            refreshInitiativeList();
        });
        javafx.scene.control.Menu colors = new javafx.scene.control.Menu("Cor");
        for (int i = 0; i < TRACKER_COLOR_KEYS.length; i++) {
            String key = TRACKER_COLOR_KEYS[i];
            javafx.scene.control.MenuItem c = new javafx.scene.control.MenuItem(TRACKER_COLOR_NAMES[i],
                    new javafx.scene.shape.Circle(6, javafx.scene.paint.Color.web(trackerColorHex(key))));
            c.setOnAction(e -> {
                ui.table.setTrackerColor(token, key);
                refreshInitiativeList();
            });
            colors.getItems().add(c);
        }
        menu.getItems().addAll(edit, mod, pull, roll, colors);
        if (ui.networkService.isConnected() && ui.networkService.isGm()) { // o mesmo do botao direito no token
            javafx.scene.control.MenuItem control = new javafx.scene.control.MenuItem("Dar controle a... (agora: " + ownerLabel(token) + ")");
            control.setMnemonicParsing(false);
            control.setOnAction(e -> {
                ui.tokenActions.giveControl(token);
                refreshInitiativeList();
            });
            menu.getItems().addAll(new javafx.scene.control.SeparatorMenuItem(), control);
        }
        return menu;
    }

    /** "mestre", "todos" ou o nome do jogador dono do token. */
    private String ownerLabel(TokenModel token) {
        if (token.getOwnerId() == null) return "mestre";
        if (token.isForEveryone()) return "todos";
        return ui.networkService.getPlayerIdsByName().entrySet().stream().filter(e -> token.getOwnerId().equals(e.getValue()))
                .map(java.util.Map.Entry::getKey).findFirst().orElse("jogador desconectado");
    }

    /** Iniciativa, modificador do rastreador e cor de um combatente. */
    private void editTrackerEntry(TokenModel token) {
        if (!ui.table.canControl(token)) {
            ui.showError("Você não controla " + token.getName() + ".");
            return;
        }
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
        dialog.initOwner(ui.stage);
        dialog.setTitle("Rastreador: " + token.getName());
        dialog.setHeaderText(null);
        TextField init = new TextField(token.getInitiative() == null ? "" : String.valueOf(token.getInitiative()));
        init.setPromptText("vazio = sem iniciativa");
        javafx.scene.control.Spinner<Integer> mod = new javafx.scene.control.Spinner<>(-50, 50, token.getInitiativeModifier());
        mod.setEditable(true);
        ComboBox<String> color = new ComboBox<>();
        color.getItems().addAll(TRACKER_COLOR_NAMES);
        color.getSelectionModel().select(colorIndex(token.getTrackerColor()));
        Label modHint = new Label("O modificador soma na rolagem e muda a iniciativa já rolada junto.");
        modHint.getStyleClass().add("label-muted");
        modHint.setWrapText(true);
        javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        grid.addRow(0, new Label("Iniciativa"), init);
        grid.addRow(1, new Label("Modificador"), mod);
        grid.addRow(2, new Label("Cor"), color);
        grid.add(modHint, 0, 3, 2, 1);
        grid.setPrefWidth(330);
        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        if (dialog.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isEmpty()) return;
        mod.increment(0);
        Integer newInit;
        try {
            newInit = init.getText().isBlank() ? null : Integer.valueOf(init.getText().trim().replace("+", ""));
        } catch (NumberFormatException ex) {
            ui.showError("Iniciativa inválida (precisa ser um número inteiro): " + init.getText());
            return;
        }
        // a iniciativa digitada ja e a final: aplica o modificador antes pra ele nao deslocar o numero
        ui.table.setInitiativeModifier(token, mod.getValue());
        token.setInitiative(newInit);
        token.setTrackerColor(TRACKER_COLOR_KEYS[Math.max(0, color.getSelectionModel().getSelectedIndex())]);
        ui.table.publishTokenUpdate(token);
        refreshInitiativeList();
    }

}
