package com.vttcaseiro.net;

import com.vttcaseiro.library.ImageAssetStore;
import com.vttcaseiro.model.Campaign;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.StoryScene;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** Cena de historia: todos recebem so o que aparece na tela, com as imagens. */
class StoryNetTest {

    static class Rec extends CampaignNetTest.Rec {
        final List<StoryScene> stories = Collections.synchronizedList(new ArrayList<>());

        @Override public void onStory(StoryScene s) { stories.add(s); }

        StoryScene last() { return stories.isEmpty() ? null : stories.get(stories.size() - 1); }
    }

    private static void waitFor(BooleanSupplier c, String what) throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        while (!c.getAsBoolean()) {
            if (System.currentTimeMillis() > end) fail("Timeout: " + what);
            Thread.sleep(20);
        }
    }

    @Test
    void preparedScenesStayWithTheMasterAndSanitizeRepairs() {
        Campaign c = new Campaign();
        StoryScene s = new StoryScene();
        s.title = "SEGREDO";
        s.imageAssetId = "../../arquivo.png";
        s.musicId = "nao-e-um-som";
        for (int i = 0; i < 10; i++) s.portraits.add(i == 0 ? null : new StoryScene.Portrait());
        c.getStories().add(s);
        assertFalse(new com.google.gson.Gson().toJson(c.publicCopy()).contains("SEGREDO"));
        assertEquals(1, c.getStories().size());
        c.sanitize();
        assertNull(s.imageAssetId);
        assertNull(s.musicId);
        assertEquals(StoryScene.MAX_PORTRAITS, s.portraits.size());
        assertTrue(new com.google.gson.Gson().fromJson("{}", Campaign.class).getStories().isEmpty());
    }

    @Test
    void everyoneSeesItAndThePicturesArrive(@TempDir Path a, @TempDir Path b, @TempDir Path server) throws Exception {
        ImageAssetStore gmStore = new ImageAssetStore(a), anaStore = new ImageAssetStore(b), serverStore = new ImageAssetStore(server);
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB), "png", png);
        String picture = gmStore.store(png.toByteArray(), "cena.png");
        GameServer srv = new GameServer(0, new SceneModel(), serverStore, null, "mestre");
        srv.start();
        Rec gm = new Rec();
        Rec ana = new Rec();
        Rec late = new Rec();
        GameClient gmC = new GameClient(gm, gmStore, "gm");
        GameClient anaC = new GameClient(ana, anaStore, "ana");
        GameClient lateC = new GameClient(late, null, "late");
        try {
            gmC.connect("localhost", srv.getPort(), "Mestre", true, null, "mestre");
            anaC.connect("localhost", srv.getPort(), "Ana", false);
            waitFor(() -> gm.scene != null && ana.scene != null, "entraram");
            StoryScene s = new StoryScene();
            s.title = "A queda da torre";
            s.imageAssetId = picture;
            s.gmNotes = "SEGREDO";
            s.musicName = "SEGREDO";
            gmC.sendStory(s); // mesmo que o programa esquecesse de limpar, o servidor limpa
            waitFor(() -> ana.last() != null, "Ana ve");
            assertEquals("A queda da torre", ana.last().title);
            assertEquals("", ana.last().gmNotes);
            assertNull(ana.last().musicName);
            waitFor(() -> anaStore.exists(picture), "a imagem chega");

            StoryScene fake = new StoryScene();
            fake.title = "falsa";
            anaC.sendStory(fake);
            anaC.sendStory(null);
            lateC.connect("localhost", srv.getPort(), "Edu", false, null, null);
            waitFor(() -> late.last() != null, "quem entra depois ve");
            assertEquals("A queda da torre", late.last().title, "jogador nao troca nem encerra");
            gmC.sendStory(null);
            waitFor(() -> late.last() == null && ana.last() == null, "encerrou pra todos");
        } finally {
            gmC.disconnect();
            anaC.disconnect();
            lateC.disconnect();
            srv.stop();
        }
    }
}
