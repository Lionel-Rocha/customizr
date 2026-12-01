package com.vttcaseiro.view;

import com.vttcaseiro.model.Campaign;
import com.vttcaseiro.model.DowntimeActivity;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Aba "Entre aventuras": passar os dias, andar o calendario e lancar o custo. */
class DowntimeUiTest {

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

    private interface Step {
        void run() throws Exception;
    }

    private static void onFx(Step r) throws Exception {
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

    private CampaignView view;

    @SuppressWarnings("unchecked")
    private <T extends Node> T find(String id) {
        Scene scene = view.getStage().getScene();
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        Node n = scene.lookup("#" + id);
        assertNotNull(n, id);
        return (T) n;
    }

    @Test
    void daysPassTheCalendarMovesAndTheCostIsPaidOnce() throws Exception {
        Assumptions.assumeTrue(fxReady, "sem tela");
        Campaign c = new Campaign();
        Campaign.PlayerRecord ana = new Campaign.PlayerRecord();
        ana.player = "Ana";
        ana.character = "Lyra";
        c.getPlayers().add(ana);
        DowntimeActivity scroll = new DowntimeActivity();
        scroll.character = "Lyra";
        scroll.kind = "Fabricação";
        scroll.title = "Spell Scroll: Fireball";
        scroll.setDays(5);
        scroll.setCost(150);
        DowntimeActivity secret = new DowntimeActivity();
        secret.title = "Plano escondido";
        secret.setDays(2);
        secret.visible = false;
        c.getDowntime().addAll(List.of(scroll, secret));
        long day = c.getCalendar().day;
        List<String> chat = new ArrayList<>();
        AtomicInteger moved = new AtomicInteger();
        AtomicInteger saves = new AtomicInteger();
        onFx(() -> {
            view = new CampaignView(null, c, true, x -> saves.incrementAndGet()).withGmActions(new CampaignView.GmActions() {
                @Override public void deliver(Campaign.Parcel parcel) { }
                @Override public void identify(Campaign.Secret s) { }
                @Override public Campaign.PreparedEncounter captureSelection() { return null; }
                @Override public void deploy(Campaign.PreparedEncounter e, boolean hidden, boolean roll) { }
                @Override public void timeAdvanced(long from, long to) { moved.addAndGet((int) (to - from)); }
                @Override public void announce(String text) { chat.add(text); }
            });
            view.getStage().getScene().getStylesheets().add(CampaignView.class.getResource("/style.css").toExternalForm());
            view.show();
            view.showTab("Entre aventuras");
            this.<Button>find("downtimePay").fire();
            assertEquals(-150, ana.totalGold());
            assertTrue(find("downtimePay").isDisabled(), "so uma vez");
            this.<TextField>find("downtimeCost").setText("abc");
            assertEquals(150, scroll.getCost(), "texto errado nao apaga o custo");
            this.<Button>find("downtimePass").fire();
            assertTrue(scroll.finished() && secret.finished());
            assertEquals(day + 7, c.getCalendar().day);
            assertEquals(7 * 1440, moved.get());
            assertEquals(1, chat.size(), "a escondida nao vai pro chat: " + chat);
            assertTrue(chat.get(0).contains("Lyra") && chat.get(0).contains("Fireball"));
            assertTrue(saves.get() > 1);
        });
        Thread.sleep(400);
        onFx(() -> {
            if (Boolean.getBoolean("vtt.fotos")) { // so pra olhar
                var shot = view.getStage().getScene().snapshot(null);
                BufferedImage o = new BufferedImage((int) shot.getWidth(), (int) shot.getHeight(), BufferedImage.TYPE_INT_ARGB);
                for (int y = 0; y < o.getHeight(); y++) {
                    for (int x = 0; x < o.getWidth(); x++) o.setRGB(x, y, shot.getPixelReader().getArgb(x, y));
                }
                javax.imageio.ImageIO.write(o, "png", new java.io.File("target/entre-aventuras.png"));
            }
            assertEquals("Entre aventuras", view.tabs().getSelectionModel().getSelectedItem().getText(), "continua na aba");
            view.getStage().close();

            view = new CampaignView(null, c.publicCopy(), false, x -> fail("jogador não salva"));
            view.show();
            view.showTab("Entre aventuras");
            assertNull(view.getStage().getScene().lookup("#downtimePass"));
            view.getStage().close();
        });
    }
}
