package com.vttcaseiro.net;

import com.vttcaseiro.model.SceneModel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** Cada mensagem do chat ganha um id do servidor; reacoes viajam por ele; figurinha so com imagem. */
class ChatReactNetTest {

    private static void waitFor(BooleanSupplier c, String what) throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        while (!c.getAsBoolean()) {
            if (System.currentTimeMillis() > end) fail("Timeout: " + what);
            Thread.sleep(20);
        }
    }

    static class Rec extends Priority3NetTest.Rec {
        GameClient me;
        final List<String> ids = new CopyOnWriteArrayList<>();
        final List<String> reactions = new CopyOnWriteArrayList<>();
        final List<String> images = new CopyOnWriteArrayList<>();

        @Override public void onChat(String p, String text) {
            super.onChat(p, text);
            if (!"servidor".equals(p)) ids.add(me.lastChatId() + "|" + text);
        }

        @Override public void onChatImage(String p, String assetId, String caption, String to) {
            images.add(assetId + "|" + me.lastChatSticker() + "|" + caption + "|" + me.lastChatId());
        }

        @Override public void onChatReaction(String chatId, String player, String emoji) {
            reactions.add(chatId + "|" + player + "|" + emoji);
        }
    }

    @Test
    void messagesGetIdsAndReactionsTravel() throws Exception {
        GameServer server = new GameServer(0, new SceneModel(), null, "senha", "mestre");
        server.start();
        Rec gm = new Rec();
        Rec ana = new Rec();
        Rec ze = new Rec();
        GameClient gmC = new GameClient(gm, null, "gm");
        GameClient anaC = new GameClient(ana, null, "ana");
        GameClient zeC = new GameClient(ze, null, "ze");
        gm.me = gmC;
        ana.me = anaC;
        ze.me = zeC;
        zeC.setSpectator(true);
        try {
            gmC.connect("localhost", server.getPort(), "Mestre", true, "senha", "mestre");
            anaC.connect("localhost", server.getPort(), "Ana", false, "senha", null);
            zeC.connect("localhost", server.getPort(), "Zé", false, "senha", null);
            waitFor(() -> gm.scene != null && ana.scene != null && ze.scene != null, "conectados");

            anaC.sendChat("Ana", "rolei 20!");
            waitFor(() -> gm.ids.stream().anyMatch(s -> s.endsWith("|rolei 20!")) && ana.ids.stream().anyMatch(s -> s.endsWith("|rolei 20!")),
                    "mensagem chegou");
            String gmId = gm.ids.stream().filter(s -> s.endsWith("|rolei 20!")).findFirst().orElseThrow().split("[|]")[0];
            String anaId = ana.ids.stream().filter(s -> s.endsWith("|rolei 20!")).findFirst().orElseThrow().split("[|]")[0];
            assertNotNull(gmId);
            assertEquals(gmId, anaId, "o mesmo id pra todos");

            gmC.sendChatReaction(gmId, "🔥");
            zeC.sendChatReaction(gmId, "😂"); // espectador tambem reage
            gmC.sendChatReaction(gmId, "💩"); // fora da lista: ignorado
            gmC.sendChatReaction("../x", "👍"); // id estranho: ignorado
            waitFor(() -> ana.reactions.size() >= 2, "reacoes chegaram");
            Thread.sleep(200);
            assertEquals(java.util.Set.of(gmId + "|Mestre|🔥", gmId + "|Zé|😂"), new java.util.HashSet<>(ana.reactions));
            assertEquals(2, ana.reactions.size());

            // figurinha: vai marcada e sem legenda; sem imagem nao existe figurinha
            NetMessage sticker = NetMessage.chatSticker("Ana", "a".repeat(64) + ".png", null);
            sticker.text = "legenda que nao vale";
            anaC.send(sticker);
            waitFor(() -> !gm.images.isEmpty(), "figurinha chegou");
            String[] got = gm.images.get(0).split("[|]", -1);
            assertEquals("true", got[1]);
            assertEquals("", got[2]);
            assertFalse(got[3].isBlank(), "figurinha tambem tem id");
            NetMessage fake = NetMessage.chat("Ana", "sem imagem");
            fake.sticker = true;
            anaC.send(fake);
            waitFor(() -> gm.ids.stream().anyMatch(s -> s.endsWith("|sem imagem")), "texto chegou");
            assertEquals(1, gm.images.size(), "texto com sticker=true continua texto");
        } finally {
            gmC.disconnect();
            anaC.disconnect();
            zeC.disconnect();
            server.stop();
        }
    }
}
