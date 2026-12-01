package com.vttcaseiro.view;

import com.vttcaseiro.model.Campaign;
import com.vttcaseiro.model.RelationMap;
import javafx.application.Platform;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Aba "Relações": ligar, arrastar e ver o que os jogadores recebem. */
class RelationsUiTest {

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

    private Scene scene() {
        Scene s = view.getStage().getScene();
        s.getRoot().applyCss();
        s.getRoot().layout();
        return s;
    }

    @SuppressWarnings("unchecked")
    private <T extends Node> T find(String id) {
        Node n = scene().lookup("#" + id);
        assertNotNull(n, id);
        return (T) n;
    }

    private Label person(String name) {
        return scene().getRoot().lookupAll(".relation-person").stream().map(n -> (Label) n)
                .filter(l -> l.getText().equals(name)).findFirst().orElse(null);
    }

    private long lines() {
        // o desenho da aba aberta (o lookupAll repete nos)
        javafx.scene.layout.Pane surface = (javafx.scene.layout.Pane) person("Bento").getParent();
        return surface.getChildren().stream().filter(n -> n instanceof javafx.scene.shape.Line).count();
    }

    private static MouseEvent mouse(javafx.event.EventType<MouseEvent> type, Node n, double x, double y) {
        Point2D at = n.localToScene(x, y);
        return new MouseEvent(type, at.getX(), at.getY(), 0, 0, MouseButton.PRIMARY, 1, false, false, false, false,
                true, false, false, true, false, false, null);
    }

    @Test
    void masterConnectsMovesAndPreviews() throws Exception {
        Assumptions.assumeTrue(fxReady, "sem tela");
        Campaign c = new Campaign();
        Campaign.PlayerRecord ana = new Campaign.PlayerRecord();
        ana.player = "Ana";
        ana.character = "Lyra";
        c.getPlayers().add(ana);
        Campaign.Faction guild = new Campaign.Faction();
        guild.name = "Guilda";
        guild.visible = true;
        c.getFactions().add(guild);
        Campaign.Npc bento = new Campaign.Npc();
        bento.name = "Bento";
        bento.faction = "Guilda";
        bento.visible = true;
        Campaign.Npc spy = new Campaign.Npc();
        spy.name = "Vulto";
        c.getNpcs().add(bento);
        c.getNpcs().add(spy);
        AtomicInteger saves = new AtomicInteger();
        onFx(() -> {
            view = new CampaignView(null, c, true, x -> saves.incrementAndGet());
            view.getStage().getScene().getStylesheets().add(CampaignView.class.getResource("/style.css").toExternalForm());
            view.show();
            view.showTab("Relações");
        });
        Thread.sleep(400);
        onFx(() -> {
            var people = RelationMap.people(c);
            this.<ComboBox<RelationMap.Person>>find("relationFrom").setValue(people.get(bento.id));
            this.<ComboBox<RelationMap.Person>>find("relationTo").setValue(people.get(ana.id));
            this.<TextField>find("relationLabel").setText("confia em");
            this.<Button>find("relationAdd").fire();
            this.<ComboBox<RelationMap.Person>>find("relationTo").setValue(people.get(spy.id));
            this.<TextField>find("relationLabel").setText("trabalha pra");
            this.<Button>find("relationAdd").fire();
            assertEquals(2, c.getRelations().getLinks().size());
            assertEquals(2, saves.get());

            Label l = person("Bento");
            double before = l.getLayoutX();
            MouseEvent press = mouse(MouseEvent.MOUSE_PRESSED, l, 5, 5);
            MouseEvent drag = mouse(MouseEvent.MOUSE_DRAGGED, l, 65, 45);
            assertTrue(l.localToScene(0, 0).getX() > 0 && l.localToScene(0, 0).getX() < scene().getWidth(), "cabe na janela");
            l.fireEvent(press);
            l.fireEvent(drag);
            l.fireEvent(mouse(MouseEvent.MOUSE_RELEASED, l, 5, 5));
            assertEquals(before + 60, l.getLayoutX(), 1.5, "acompanha o mouse");
            assertEquals(3, saves.get());

            ((CheckBox) scene().getRoot().lookup(".relation-show")).setSelected(true);
            assertTrue(c.getRelations().getLinks().get(0).visible);
        });
        Thread.sleep(400);
        onFx(() -> {
            if (Boolean.getBoolean("vtt.fotos")) { // so pra olhar
                var shot = scene().snapshot(null);
                BufferedImage o = new BufferedImage((int) shot.getWidth(), (int) shot.getHeight(), BufferedImage.TYPE_INT_ARGB);
                for (int y = 0; y < o.getHeight(); y++) {
                    for (int x = 0; x < o.getWidth(); x++) o.setRGB(x, y, shot.getPixelReader().getArgb(x, y));
                }
                javax.imageio.ImageIO.write(o, "png", new java.io.File("target/relacoes.png"));
            }

            assertNotNull(person("Vulto"));
            assertEquals(3, lines(), "2 ligacoes + a da faccao");
            this.<CheckBox>find("relationAsPlayers").setSelected(true);
            assertNull(person("Vulto"), "os jogadores nao conhecem");
            assertEquals(2, lines());
            this.<CheckBox>find("relationAsPlayers").setSelected(false);
            this.<ComboBox<RelationMap.Person>>find("relationFocus").setValue(RelationMap.people(c).get(spy.id));
            assertNull(person("Lyra"));
            assertNotNull(person("Bento"));

            bento.name = "Bento Novo";
            view.showTab("PdMs");
            view.showTab("Relações");
            assertNotNull(person("Bento Novo"), "o nome mudou em outra aba");
            view.getStage().close();

            view = new CampaignView(null, c.publicCopy(), false, x -> fail("jogador não salva"));
            view.show();
            view.showTab("Relações");
            assertNull(scene().lookup("#relationAdd"));
            assertNull(person("Vulto"));
            view.getStage().close();
        });
    }
}
