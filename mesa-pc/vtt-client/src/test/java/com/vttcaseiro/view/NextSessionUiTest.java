package com.vttcaseiro.view;

import com.vttcaseiro.model.Campaign;
import com.vttcaseiro.model.SessionPlan;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.image.WritableImage;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Aba "Próxima sessão": o mestre propoe, escolhe e registra; o jogador responde. */
class NextSessionUiTest {

    private static boolean fxReady;

    @BeforeAll
    static void startFx() {
        if (Boolean.getBoolean("vtt.skipUi") || java.awt.GraphicsEnvironment.isHeadless()) return;
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            fxReady = started.await(10, TimeUnit.SECONDS);
        } catch (IllegalStateException alreadyStarted) {
            fxReady = true;
        } catch (Throwable ex) {
            fxReady = false;
        }
        if (fxReady) Platform.setImplicitExit(false);
    }

    private static void onFx(Runnable r) throws Exception {
        AtomicReference<Throwable> err = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                r.run();
            } catch (Throwable t) {
                err.set(t);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(20, TimeUnit.SECONDS), "FX travou");
        if (err.get() != null) throw new AssertionError(err.get());
    }

    /** Guarda o que a aba pediu pro resto do programa. */
    static class Fake implements NextSessionPane.Actions {
        String me = "ana";
        boolean canAnswer;
        final List<String> sent = new ArrayList<>();
        final List<String> announced = new ArrayList<>();
        String copied;
        String calendar;

        @Override public String playerId() { return me; }
        @Override public String playerName() { return "Ana"; }
        @Override public boolean canAnswer() { return canAnswer; }
        @Override public void answer(String planId, String optionId, String answer) { sent.add(answer); }
        @Override public void announce(String text) { announced.add(text); }
        @Override public void copy(String text) { copied = text; }
        @Override public void saveCalendar(String text) { calendar = text; }
        @Override public String campaignName() { return "Fogo"; }
    }

    private CampaignView view;

    private void open(Campaign c, boolean gm, Fake actions, AtomicInteger saves) {
        view = new CampaignView(null, c, gm, x -> saves.incrementAndGet()).withPlanActions(actions);
        view.getStage().getScene().getStylesheets().add(CampaignView.class.getResource("/style.css").toExternalForm());
        view.show();
        view.showTab("Próxima sessão");
    }

    private Node lookup(String id) {
        view.getStage().getScene().getRoot().applyCss();
        view.getStage().getScene().getRoot().layout();
        return view.getStage().getScene().lookup("#" + id);
    }

    @SuppressWarnings("unchecked")
    private <T extends Node> T find(String id) {
        Node n = lookup(id);
        assertNotNull(n, id);
        return (T) n;
    }

    /** So pra olhar, com -Dvtt.fotos=true. */
    private void snap(String name) {
        if (!Boolean.getBoolean("vtt.fotos")) return;
        lookup("x");
        WritableImage shot = view.getStage().getScene().snapshot(null);
        BufferedImage o = new BufferedImage((int) shot.getWidth(), (int) shot.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < o.getHeight(); y++) {
            for (int x = 0; x < o.getWidth(); x++) o.setRGB(x, y, shot.getPixelReader().getArgb(x, y));
        }
        try {
            javax.imageio.ImageIO.write(o, "png", new java.io.File("target/sessao-" + name + ".png"));
        } catch (java.io.IOException ignored) {
            // a foto e so pra olhar
        }
    }

    private static Campaign campaign() {
        Campaign c = new Campaign();
        for (String name : List.of("Ana", "Beto")) {
            Campaign.PlayerRecord p = new Campaign.PlayerRecord();
            p.player = name;
            c.getPlayers().add(p);
        }
        return c;
    }

    @Test
    void masterProposesChoosesAndLogsTheSession() throws Exception {
        Assumptions.assumeTrue(fxReady, "sem tela");
        Campaign c = campaign();
        SessionPlan plan = c.getNextSession();
        Fake actions = new Fake();
        AtomicInteger saves = new AtomicInteger();
        onFx(() -> {
            open(c, true, actions, saves);
            assertNull(lookup("planCopy"), "sem datas, nada pra convidar");
            this.<TextField>find("planTime").setText("25:00");
            this.<Button>find("planAdd").fire();
            assertTrue(this.<Label>find("planMessage").getText().contains("20:00"));
            this.<DatePicker>find("planDay").setValue(LocalDate.now().minusDays(1));
            this.<TextField>find("planTime").setText("9:30");
            this.<Button>find("planAdd").fire();
            assertTrue(this.<Label>find("planMessage").getText().contains("já passou"));
            assertTrue(plan.isEmpty());

            this.<DatePicker>find("planDay").setValue(LocalDate.now().plusDays(3));
            this.<Button>find("planAdd").fire();
            this.<DatePicker>find("planDay").setValue(LocalDate.now().plusDays(4));
            this.<Button>find("planAdd").fire();
            assertEquals(2, plan.getOptions().size());
            this.<TextField>find("planPlace").setText("Casa da Ana");
            this.<TextArea>find("planNotes").setText("Levem dados");

            // Ana e Beto vieram da lista de jogadores; cada clique passa pra proxima resposta
            this.<Button>find("planAnswer0_0").fire();
            assertEquals("Vou", this.<Button>find("planAnswer0_0").getText());
            this.<Button>find("planAnswer1_0").fire();
            this.<Button>find("planAnswer1_0").fire();
            assertEquals("Talvez", this.<Button>find("planAnswer1_0").getText());
            this.<TextField>find("planPerson").setText("Caio");
            this.<Button>find("planAddPerson").fire();
            assertEquals(3, plan.rows(List.of("Ana", "Beto")).size());

            // chegou uma resposta pela rede: o texto que o mestre esta escrevendo continua
            String first = plan.getOptions().get(0).id;
            assertTrue(plan.answer(plan.getId(), first, "id-ana", "Ana", SessionPlan.NO));
            TextArea typing = find("planNotes");
            view.refreshNextSession();
            assertSame(typing, find("planNotes"), "o campo e o mesmo, com o cursor no lugar");
            assertEquals("Não posso", this.<Button>find("planAnswer0_0").getText());

            this.<Button>find("planCopy").fire();
            assertTrue(actions.copied.contains("Fogo") && actions.copied.contains("Casa da Ana") && actions.copied.contains("Levem dados"));
            this.<Button>find("planChoose").fire();
            assertEquals(first, plan.chosen().orElseThrow().id);
            assertTrue(actions.announced.get(0).contains("Próxima sessão marcada"));
            assertNull(lookup("planAnswer0_1"), "so a data marcada");
            this.<Button>find("planCalendar").fire();
            assertTrue(actions.calendar.contains("SUMMARY:RPG: Fogo"));
            assertTrue(saves.get() > 5, "cada mudanca e salva");
        });
        Thread.sleep(300); // deixa a tela se atualizar, como pra quem esta usando
        onFx(() -> {
            snap("mestre-marcada");
            assertEquals("Voltar às opções", this.<Button>find("planChoose").getText());

            this.<Button>find("planDone").fire();
            assertEquals(1, c.getSessions().size());
            assertFalse(c.getSessions().get(0).date.isBlank());
            assertTrue(plan.isEmpty());
            assertEquals("Sessões", view.tabs().getSelectionModel().getSelectedItem().getText(), "vai pra sessao registrada");
            view.showTab("Próxima sessão");
            assertEquals("", this.<TextArea>find("planNotes").getText(), "o recado era so daquela sessao");
            assertEquals("Casa da Ana", this.<TextField>find("planPlace").getText());
            view.getStage().close();
        });
    }

    @Test
    void playerAnswersOnlyTheirOwnRow() throws Exception {
        Assumptions.assumeTrue(fxReady, "sem tela");
        Campaign c = campaign();
        SessionPlan plan = c.getNextSession();
        SessionPlan.Option option = plan.addOption(System.currentTimeMillis() + 86_400_000L);
        plan.setPlace("Casa da Ana");
        plan.answer(plan.getId(), option.id, "beto", "Beto", SessionPlan.YES);
        Fake actions = new Fake();
        AtomicInteger saves = new AtomicInteger();
        onFx(() -> {
            open(c.publicCopy(), false, actions, saves);
            assertNull(lookup("planAnswer0_0"), "fora da mesa nao da pra responder");
            assertNull(lookup("planAdd"));
            assertNull(lookup("planChoose"));
            view.getStage().close();

            actions.canAnswer = true;
            open(c.publicCopy(), false, actions, saves);
            Button mine = find("planAnswer0_0");
            assertEquals("Sem resposta", mine.getText());
            assertNull(lookup("planAnswer1_0"), "a linha dos outros e so leitura");
            // so nesta aba ("Ana" tambem esta na aba Jogadores); lookupAll pode repetir o mesmo rotulo
            assertEquals(1, find("planSummary").getParent().lookupAll(".label").stream().distinct()
                    .filter(n -> List.of("Você", "Ana").contains(((Label) n).getText())).count(), "nao aparece duas vezes");
            snap("jogador");
            mine.fire();
            assertEquals(List.of(SessionPlan.YES), actions.sent);
            assertTrue(mine.isDisabled() && mine.getText().contains("Enviando"), "quem grava e o mestre");

            plan.answer(plan.getId(), option.id, "ana", "Ana", SessionPlan.YES);
            view.reload(c.publicCopy()); // o mestre gravou e mandou
            assertEquals("Vou", this.<Button>find("planAnswer0_0").getText());
            assertEquals(0, saves.get(), "jogador nunca salva a campanha");
            view.getStage().close();
        });
    }
}
