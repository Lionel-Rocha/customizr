package com.vttcaseiro.app;

import com.vttcaseiro.library.LibraryStorage;
import com.vttcaseiro.model.AudioCommand;
import com.vttcaseiro.model.Campaign;
import com.vttcaseiro.model.StoryScene;
import com.vttcaseiro.repository.MesaRepository;
import com.vttcaseiro.service.ImageAssetService;
import com.vttcaseiro.view.CampaignView;
import com.vttcaseiro.view.StoryView;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.stage.Stage;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Cena de historia na janela principal, na TV e na Campanha, com a musica. */
class StoryUiTest {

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
        assertTrue(done.await(30, TimeUnit.SECONDS), "FX travou");
        if (err.get() != null) throw new AssertionError(err.get());
    }

    private static Field field(String name) throws ReflectiveOperationException {
        Field f = Main.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static void call(Main main, String name) throws ReflectiveOperationException {
        Method m = Main.class.getDeclaredMethod(name);
        m.setAccessible(true);
        m.invoke(main);
    }

    /** So pra olhar, com -Dvtt.fotos=true. */
    private static void snap(Scene scene, String name) throws Exception {
        if (!Boolean.getBoolean("vtt.fotos")) return;
        var shot = scene.snapshot(null);
        BufferedImage o = new BufferedImage((int) shot.getWidth(), (int) shot.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < o.getHeight(); y++) {
            for (int x = 0; x < o.getWidth(); x++) o.setRGB(x, y, shot.getPixelReader().getArgb(x, y));
        }
        javax.imageio.ImageIO.write(o, "png", new java.io.File("target/cena-" + name + ".png"));
    }

    private static byte[] picture(int w, int h, Color a, Color b) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setPaint(new GradientPaint(0, 0, a, w, h, b));
        g.fillRect(0, 0, w, h);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    private static AudioCommand music(Main main) throws Exception {
        return (AudioCommand) field("musicNow").get(main);
    }

    @Test
    void sceneOnMapTvAndCampaignWithItsMusic(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(fxReady, "sem tela");
        Path mesa = Files.createDirectories(dir.resolve("Campanha"));
        AtomicReference<Main> app = new AtomicReference<>();
        AtomicReference<Stage> window = new AtomicReference<>();
        StoryScene s = new StoryScene();
        try {
            onFx(() -> {
                Main main = new Main();
                app.set(main);
                Stage stage = new Stage();
                window.set(stage);
                field("stage").set(main, stage);
                Method m = Main.class.getDeclaredMethod("onMesaChosen", MesaRepository.class);
                m.setAccessible(true);
                m.invoke(main, new LibraryStorage(mesa));
                stage.setWidth(1440);
                stage.setHeight(880);
                stage.show();

                ImageAssetService images = (ImageAssetService) field("imageAssetService").get(main);
                s.title = "A queda da torre";
                s.text = "O chão treme. Lá no alto, o sino toca sozinho.";
                s.gmNotes = "o sino é a chave";
                s.imageAssetId = images.storeBytes(picture(1600, 900, new Color(30, 40, 90), new Color(200, 110, 60)), "fundo.png");
                for (int i = 0; i < 3; i++) {
                    StoryScene.Portrait p = new StoryScene.Portrait();
                    p.name = new String[]{"Lyra", "Bento, o taverneiro", "Vulto"}[i];
                    p.right = i > 0;
                    p.imageAssetId = images.storeBytes(picture(300, 420, new Color(60 + i * 60, 90, 70), Color.BLACK), "r" + i + ".png");
                    s.portraits.add(p);
                }
                s.musicId = "a".repeat(64) + ".mp3"; // (o arquivo nao existe: so confere a ordem de tocar)
                s.musicName = "Tema da torre";
                ((Campaign) field("campaign").get(main)).getStories().add(s);
                AudioCommand before = AudioCommand.play(AudioCommand.MUSIC, "b".repeat(64) + ".mp3", "Taverna");
                Method audio = Main.class.getDeclaredMethod("gmAudio", AudioCommand.class);
                audio.setAccessible(true);
                audio.invoke(main, before);

                call(main, "openTvWindow");
                call(main, "openCampaign");
                CampaignView view = (CampaignView) field("campaignView").get(main);
                view.showTab("Cenas");
                view.getStage().getScene().getRoot().applyCss();
                view.getStage().getScene().getRoot().layout();
                ((Button) view.getStage().getScene().lookup("#storyShow")).fire();
                assertEquals("Tema da torre", music(main).getName());
            });
            Thread.sleep(900);
            onFx(() -> {
                Main main = app.get();
                StoryView shown = (StoryView) field("storyView").get(main);
                StoryView tv = (StoryView) field("tvStory").get(main);
                assertTrue(shown.isVisible() && tv.isVisible());
                assertEquals("", tv.current().gmNotes);
                assertNull(tv.lookup("#storyEnd"), "na TV ninguem clica");
                snap(window.get().getScene(), "mapa");
                snap(tv.getScene(), "tv");
                snap(((CampaignView) field("campaignView").get(main)).getStage().getScene(), "campanha");

                ((Button) shown.lookup("#storyHide")).fire();
                assertFalse(shown.isVisible());
                assertTrue(tv.isVisible(), "esconder so pra mim nao muda a TV");
                main.startStory(s); // mostrar de novo volta
                assertTrue(shown.isVisible());
                ((Button) shown.lookup("#storyEnd")).fire();
                assertFalse(shown.isVisible() || tv.isVisible());
                assertEquals("Taverna", music(main).getName(), "volta a musica de antes");

                main.startStory(s);
                Method audio = Main.class.getDeclaredMethod("gmAudio", AudioCommand.class);
                audio.setAccessible(true);
                audio.invoke(main, AudioCommand.stop(AudioCommand.MUSIC));
                main.endStory();
                assertNull(music(main), "o mestre parou a musica no meio: continua parada");
            });
        } finally {
            onFx(() -> {
                Main main = app.get();
                if (main != null) {
                    Stage tv = (Stage) field("tvStage").get(main);
                    if (tv != null) tv.close();
                    CampaignView view = (CampaignView) field("campaignView").get(main);
                    if (view != null) view.getStage().close();
                }
                if (window.get() != null) window.get().close();
            });
        }
    }
}
