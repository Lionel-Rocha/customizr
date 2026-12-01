package com.vttcaseiro.view;

import com.vttcaseiro.model.Campaign;
import com.vttcaseiro.model.SessionPlan;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Spinner;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Aba "Próxima sessão": o mestre propoe e escolhe a data; cada um diz se pode. As regras estao no {@link SessionPlan}. */
public final class NextSessionPane extends VBox {

    /** O que a aba pede pro resto do programa. */
    public interface Actions {
        /** Id desta pessoa na mesa. */
        String playerId();

        String playerName();

        /** Da pra responder agora? (so conectado na mesa de outra pessoa) */
        boolean canAnswer();

        /** Manda a minha resposta pro mestre ({@code answer} null = tirar). */
        void answer(String planId, String optionId, String answer);

        void announce(String text);

        void copy(String text);

        void saveCalendar(String text);

        String campaignName();
    }

    private final boolean gm;
    private final Actions actions;
    private final Runnable changed;
    /** O mestre registrou a sessao que aconteceu. */
    private final Runnable logged;
    private final Campaign data;
    private final ZoneId zone = ZoneId.systemDefault();
    private final VBox dates = new VBox(8);
    private final Label message = new Label();
    private final Label summary = new Label();
    private final FlowPane share = new FlowPane(8, 6);

    NextSessionPane(Campaign data, boolean gm, Actions actions, Runnable changed, Runnable logged) {
        super(10);
        this.data = data;
        this.gm = gm;
        this.actions = actions;
        this.changed = changed;
        this.logged = logged;
        setPadding(new Insets(14));
        message.setWrapText(true);
        message.setId("planMessage");
        summary.setWrapText(true);
        summary.setId("planSummary");
        summary.getStyleClass().add("label-section");
        getChildren().addAll(summary, dates);
        if (gm) getChildren().addAll(addDate(), details());
        getChildren().addAll(message, share);
        refresh();
    }

    /** Rolagem da aba inteira (muita gente ou janela baixa). */
    static Node scroll(NextSessionPane pane) {
        ScrollPane s = new ScrollPane(pane);
        s.setFitToWidth(true);
        s.getStyleClass().add("edge-to-edge");
        return s;
    }

    private boolean canAnswer() {
        return !gm && actions != null && actions.canAnswer();
    }

    private SessionPlan plan() {
        return data.getNextSession();
    }

    /** Redesenha as datas e respostas sem mexer no que o mestre esta digitando embaixo. */
    void refresh() {
        SessionPlan plan = plan();
        Optional<SessionPlan.Option> chosen = plan.chosen();
        if (plan.isEmpty()) {
            summary.setText(gm ? "Proponha uma ou mais datas pra próxima sessão." : "O mestre ainda não propôs datas.");
        } else if (chosen.isPresent()) {
            boolean past = chosen.get().startsAt + plan.getHours() * 3_600_000L < System.currentTimeMillis();
            summary.setText((past ? "Essa sessão já passou: " : "Marcada pra ") + SessionPlan.dateText(chosen.get().startsAt, zone));
        } else {
            summary.setText(gm ? "Datas propostas (esperando as respostas)" : "Quais datas dão pra você?");
        }
        dates.getChildren().clear();
        if (!gm) {
            // o mestre edita estes campos embaixo
            for (String t : List.of(plan.getPlace().isBlank() ? "" : "Onde: " + plan.getPlace(), plan.getNotes())) {
                if (t.isBlank()) continue;
                Label l = new Label(t);
                l.setWrapText(true);
                dates.getChildren().add(l);
            }
        }
        if (!plan.isEmpty()) {
            ScrollPane wide = new ScrollPane(table(plan)); // muitas datas: rola pro lado
            wide.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
            wide.getStyleClass().add("edge-to-edge");
            wide.setMinHeight(Region.USE_PREF_SIZE);
            Label hint = new Label("Horários no fuso deste computador (" + zone.getId() + "). "
                    + (gm ? "Clique numa resposta pra marcar por alguém."
                    : canAnswer() ? "Clique na sua linha pra responder: Vou, Talvez ou Não posso."
                    : "Entre na mesa do mestre pra responder."));
            hint.setWrapText(true);
            hint.getStyleClass().add("label-muted");
            dates.getChildren().addAll(wide, hint);
        }
        fillShare(plan, chosen.isPresent());
    }

    private GridPane table(SessionPlan plan) {
        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(6);
        List<SessionPlan.Option> options = plan.openOptions();
        for (int c = 0; c < options.size(); c++) {
            SessionPlan.Option o = options.get(c);
            Label date = new Label(SessionPlan.dateText(o.startsAt, zone));
            date.setMinWidth(Region.USE_PREF_SIZE);
            Label counts = new Label(plan.count(o.id, SessionPlan.YES) + " vão  ·  " + plan.count(o.id, SessionPlan.MAYBE)
                    + " talvez  ·  " + plan.count(o.id, SessionPlan.NO) + " não");
            counts.getStyleClass().add("label-muted");
            counts.setMinWidth(Region.USE_PREF_SIZE);
            VBox head = new VBox(3, date, counts);
            if (gm) head.getChildren().add(optionButtons(plan, o));
            grid.add(head, c + 1, 0);
        }
        List<SessionPlan.Row> rows = new ArrayList<>(plan.rows(data.getPlayers().stream().map(p -> p.player).toList()));
        String me = actions == null ? null : actions.playerId();
        boolean answering = canAnswer();
        if (answering) {
            SessionPlan.Row mine = rows.stream().filter(r -> Objects.equals(r.key(), me)).findFirst()
                    .orElse(new SessionPlan.Row(me, "", java.util.Map.of()));
            rows.remove(mine);
            // sem resposta ainda: eu tambem apareceria pelo nome, na lista de jogadores da campanha
            rows.removeIf(r -> r.key() == null && r.name().equalsIgnoreCase(actions.playerName()));
            rows.add(0, mine);
        }
        for (int r = 0; r < rows.size(); r++) {
            SessionPlan.Row row = rows.get(r);
            boolean mine = answering && r == 0;
            Label name = new Label(mine ? "Você" : row.name());
            name.setMaxWidth(160);
            name.setTooltip(new Tooltip(row.name()));
            grid.add(name, 0, r + 1);
            for (int c = 0; c < options.size(); c++) {
                SessionPlan.Option o = options.get(c);
                String now = row.answers().get(o.id);
                if (!gm && !mine) {
                    grid.add(new Label(answerText(now)), c + 1, r + 1);
                    continue;
                }
                Button b = new Button(answerText(now));
                b.setId("planAnswer" + r + "_" + c);
                b.setPrefWidth(120);
                b.setOnAction(e -> {
                    if (gm) {
                        if (plan.answerFor(row.key(), row.name(), o.id, after(now))) saved();
                    } else {
                        actions.answer(plan.getId(), o.id, after(now));
                        b.setDisable(true); // volta quando o mestre gravar (ou sozinho, se a resposta nao chegar nele)
                        b.setText("Enviando...");
                        javafx.animation.PauseTransition wait = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(5));
                        wait.setOnFinished(x -> refresh());
                        wait.play();
                    }
                });
                grid.add(b, c + 1, r + 1);
            }
            if (gm && row.key() != null) {
                Button remove = new Button(null, Icons.icon("trash", 13));
                remove.getStyleClass().add("button-flat");
                remove.setTooltip(new Tooltip("Tirar as respostas de " + row.name()));
                remove.setOnAction(e -> {
                    plan.removePerson(row.key());
                    saved();
                });
                grid.add(remove, options.size() + 1, r + 1);
            }
        }
        if (gm) {
            TextField other = new TextField();
            other.setId("planPerson");
            other.setPromptText("Outra pessoa");
            other.setPrefWidth(150);
            Button add = new Button("Marcar que vai");
            add.setId("planAddPerson");
            add.setOnAction(e -> {
                String who = other.getText().strip();
                boolean any = false;
                for (SessionPlan.Option o : options) any |= !who.isEmpty() && plan.answerFor(null, who, o.id, SessionPlan.YES);
                if (any) saved();
            });
            grid.add(other, 0, rows.size() + 1);
            grid.add(add, 1, rows.size() + 1);
        }
        return grid;
    }

    private Node optionButtons(SessionPlan plan, SessionPlan.Option o) {
        boolean chosen = plan.chosen().isPresent();
        Button pick = new Button(chosen ? "Voltar às opções" : "Escolher");
        pick.setId("planChoose");
        pick.setOnAction(e -> {
            plan.choose(chosen ? null : o.id);
            saved();
            if (!chosen && actions != null) {
                actions.announce("Próxima sessão marcada: " + SessionPlan.dateText(o.startsAt, zone)
                        + " (horário do mestre). Confirme em Campanha > Próxima sessão.");
            }
        });
        Button remove = new Button(null, Icons.icon("trash", 13));
        remove.getStyleClass().add("button-flat");
        remove.setTooltip(new Tooltip("Tirar esta data"));
        remove.setOnAction(e -> {
            plan.removeOption(o.id);
            saved();
        });
        for (Button b : List.of(pick, remove)) b.setMinWidth(Region.USE_PREF_SIZE);
        return new HBox(6, pick, remove);
    }

    static String answerText(String answer) {
        return answer == null ? "Sem resposta" : switch (answer) {
            case SessionPlan.YES -> "Vou";
            case SessionPlan.MAYBE -> "Talvez";
            default -> "Não posso";
        };
    }

    /** Cada clique passa pra proxima resposta. */
    static String after(String answer) {
        return answer == null ? SessionPlan.YES : switch (answer) {
            case SessionPlan.YES -> SessionPlan.MAYBE;
            case SessionPlan.MAYBE -> SessionPlan.NO;
            default -> null;
        };
    }

    private Node addDate() {
        DatePicker day = new DatePicker(LocalDate.now().plusWeeks(1));
        day.setId("planDay");
        day.setPrefWidth(140);
        TextField time = new TextField("20:00");
        time.setId("planTime");
        time.setPrefWidth(80);
        Button add = new Button("Propor data");
        add.setId("planAdd");
        add.getStyleClass().add("button-primary");
        add.setOnAction(e -> {
            message.setText("");
            try {
                LocalTime t = LocalTime.parse(time.getText().strip(), DateTimeFormatter.ofPattern("H:mm"));
                if (day.getValue() == null) throw new IllegalArgumentException("Escolha o dia.");
                long at = SessionPlan.toMillis(day.getValue().atTime(t), zone)
                        .orElseThrow(() -> new IllegalArgumentException("Esse horário não existe nesse dia (mudança de horário)."));
                if (at < System.currentTimeMillis()) throw new IllegalArgumentException("Essa data já passou.");
                plan().addOption(at);
                plan().choose(null); // data nova: pergunta de novo sobre todas
                saved();
            } catch (DateTimeException ex) {
                message.setText("Escreva a hora assim: 20:00.");
            } catch (IllegalArgumentException ex) {
                message.setText(ex.getMessage());
            }
        });
        FlowPane row = new FlowPane(8, 6, new Label("Dia"), day, new Label("Hora"), time, add);
        row.setRowValignment(javafx.geometry.VPos.CENTER);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private Node details() {
        TextField place = new TextField(plan().getPlace());
        place.setId("planPlace");
        place.setPromptText("Endereço, link da chamada... (todos veem)");
        place.textProperty().addListener((o, a, b) -> {
            plan().setPlace(b);
            changed.run();
        });
        TextArea notes = new TextArea(plan().getNotes());
        notes.setId("planNotes");
        notes.setPromptText("Recado pra todo mundo (opcional)");
        notes.setPrefRowCount(2);
        notes.setWrapText(true);
        notes.textProperty().addListener((o, a, b) -> {
            plan().setNotes(b);
            changed.run();
        });
        Spinner<Integer> hours = new Spinner<>(1, 24, plan().getHours());
        hours.setPrefWidth(80);
        hours.valueProperty().addListener((o, a, b) -> {
            plan().setHours(b);
            changed.run();
        });
        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(6);
        grid.addRow(0, new Label("Onde"), place);
        grid.addRow(1, new Label("Recado"), notes);
        grid.addRow(2, new Label("Duração (h)"), hours);
        for (Node n : List.of(place, notes)) GridPane.setHgrow(n, Priority.ALWAYS);
        return grid;
    }

    private void fillShare(SessionPlan plan, boolean chosen) {
        share.getChildren().clear();
        if (plan.isEmpty()) return;
        if (actions != null) {
            String name = actions.campaignName();
            Button copy = new Button("Copiar convite", Icons.icon("copy", 13));
            copy.setId("planCopy");
            copy.setTooltip(new Tooltip("Texto pra colar no WhatsApp, Discord..."));
            copy.setOnAction(e -> {
                actions.copy(plan().invite(name, zone));
                message.setText("Convite copiado. É só colar.");
            });
            share.getChildren().add(copy);
            if (chosen) {
                Button calendar = new Button("Salvar no calendário (.ics)...", Icons.icon("save", 13));
                calendar.setId("planCalendar");
                calendar.setOnAction(e -> plan().calendarFile(name, Instant.now()).ifPresent(actions::saveCalendar));
                share.getChildren().add(calendar);
            }
        }
        if (!gm) return;
        if (chosen) {
            Button done = new Button("Já aconteceu: registrar a sessão");
            done.setId("planDone");
            done.setTooltip(new Tooltip("Cria a sessão na aba Sessões, com essa data, e limpa o planejamento."));
            done.setOnAction(e -> {
                Campaign.SessionLog s = new Campaign.SessionLog();
                s.number = data.nextSessionNumber();
                s.date = DateTimeFormatter.ofPattern("dd/MM/yyyy")
                        .format(Instant.ofEpochMilli(plan().chosen().orElseThrow().startsAt).atZone(zone));
                data.getSessions().add(s);
                plan().clear();
                saved();
                logged.run();
            });
            share.getChildren().add(done);
        }
        Button clear = new Button("Recomeçar");
        clear.setId("planClear");
        clear.getStyleClass().add("button-flat");
        clear.setTooltip(new Tooltip("Apaga as datas e as respostas."));
        clear.setOnAction(e -> {
            javafx.scene.control.Alert a = new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.CONFIRMATION,
                    "Apagar as datas, as respostas e o recado?");
            if (getScene() != null) a.initOwner(getScene().getWindow());
            a.setHeaderText(null);
            if (a.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).isEmpty()) return;
            plan().clear();
            saved();
        });
        share.getChildren().add(clear);
    }

    private void saved() {
        changed.run();
        refresh();
        // "Recomecar" e "registrar" apagam o recado: o campo acompanha
        if (lookup("#planNotes") instanceof TextArea notes && !notes.getText().equals(plan().getNotes())) {
            notes.setText(plan().getNotes());
        }
    }
}
