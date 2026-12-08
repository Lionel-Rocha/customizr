package com.vttcaseiro.net;

import com.vttcaseiro.model.SceneModel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** Chat: responder, editar, apagar e fixar no topo (o servidor confere quem pode o que). */
class ChatReplyEditPinNetTest {

    /** Grava cada mensagem com o que o servidor disse dela (id, resposta, se e minha). */
    static class ChatRecorder extends GameServerSecurityTest.Recorder {
        volatile GameClient client;
        final List<NetMessage> got = new CopyOnWriteArrayList<>();
        final Map<String, String> edits = new ConcurrentHashMap<>();
        final List<String> deleted = new CopyOnWriteArrayList<>();
        volatile List<NetMessage.ChatPin> pins = List.of();

        @Override
        public void onChat(String p, String text) {
            super.onChat(p, text);
            NetMessage m = client == null ? null : client.lastChat();
            if (m != null && !"servidor".equals(m.player)) got.add(m);
        }

        @Override
        public void onWhisper(String player, String to, String text) {
            NetMessage m = client == null ? null : client.lastChat();
            if (m != null) got.add(m);
        }

        @Override public void onChatEdited(String id, String text) { edits.put(id, text); }
        @Override public void onChatDeleted(String id) { deleted.add(id); }
        @Override public void onChatPins(List<NetMessage.ChatPin> p) { pins = List.copyOf(p); }

        NetMessage withText(String text) {
            for (NetMessage m : got) if (text.equals(m.text)) return m;
            return null;
        }
    }

    private static void waitFor(BooleanSupplier c, String what) throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        while (!c.getAsBoolean()) {
            if (System.currentTimeMillis() > end) fail("Timeout: " + what);
            Thread.sleep(20);
        }
    }

    private static GameClient join(ChatRecorder r, GameServer server, String id, String name, boolean gm) throws Exception {
        GameClient c = new GameClient(r, null, id);
        r.client = c;
        c.connect("localhost", server.getPort(), name, gm);
        return c;
    }

    @Test
    void replyEditDeleteAndPin(@TempDir Path dir) throws Exception {
        GameServer server = new GameServer(0, new SceneModel());
        server.setPlayerKeysFile(dir.resolve("jogadores-chaves.json"));
        server.start();
        ChatRecorder gm = new ChatRecorder();
        ChatRecorder ana = new ChatRecorder();
        ChatRecorder beto = new ChatRecorder();
        GameClient gmC = join(gm, server, "gm", "Mestre", true);
        GameClient anaC = join(ana, server, "ana", "Ana", false);
        GameClient betoC = join(beto, server, "beto", "Beto", false);
        try {
            waitFor(() -> gm.scene != null && ana.scene != null && beto.scene != null, "entraram");

            anaC.sendChat("Ana", "vamos pela porta norte");
            waitFor(() -> beto.withText("vamos pela porta norte") != null && ana.withText("vamos pela porta norte") != null, "chegou");
            NetMessage forBeto = beto.withText("vamos pela porta norte");
            String id = forBeto.chatId;
            assertNotNull(id);
            assertNotEquals(Boolean.TRUE, forBeto.own, "pro Beto a mensagem nao e dele");
            assertEquals(Boolean.TRUE, ana.withText("vamos pela porta norte").own, "pra Ana e dela");

            // responder: quem escreveu e o pedaco vem do servidor (o que o Beto mandou de "replyAuthor" nao vale)
            betoC.setNextReply(id);
            NetMessage forged = NetMessage.chat("Beto", "concordo");
            forged.replyAuthor = "Mestre";
            forged.replyText = "texto inventado";
            betoC.send(forged);
            waitFor(() -> gm.withText("concordo") != null, "resposta");
            NetMessage reply = gm.withText("concordo");
            assertEquals(id, reply.replyId);
            assertEquals("Ana", reply.replyAuthor);
            assertEquals("vamos pela porta norte", reply.replyText);

            // so quem escreveu edita
            betoC.sendChatEdit(id, "mudei a mensagem da Ana");
            Thread.sleep(250);
            assertTrue(gm.edits.isEmpty(), "Beto nao edita a mensagem da Ana");
            anaC.sendChatEdit(id, "vamos pela porta sul");
            waitFor(() -> "vamos pela porta sul".equals(beto.edits.get(id)), "edicao chegou");

            // rolagem no texto nao da pra editar (o resultado nao muda depois)
            anaC.sendChat("Ana", "ataco [[1d20+5]]");
            waitFor(() -> ana.got.stream().anyMatch(m -> m.text.startsWith("ataco ") && !m.text.contains("[[")), "rolagem");
            String rollId = ana.got.stream().filter(m -> m.text.startsWith("ataco ")).findFirst().orElseThrow().chatId;
            anaC.sendChatEdit(rollId, "ataco 25");
            Thread.sleep(250);
            assertFalse(beto.edits.containsKey(rollId));

            // sussurro: a resposta de quem nao recebeu nao leva o texto
            anaC.sendWhisper("Ana", "Mestre", "segredo do mapa");
            waitFor(() -> gm.withText("segredo do mapa") != null, "sussurro");
            String secret = gm.withText("segredo do mapa").chatId;
            betoC.setNextReply(secret);
            betoC.sendChat("Beto", "e ai?");
            waitFor(() -> gm.withText("e ai?") != null, "resposta do Beto");
            assertNull(gm.withText("e ai?").replyText, "Beto nao recebeu o sussurro: nada de citar");

            // fixar: so o mestre, e sussurro nao
            anaC.sendChatPin(id, true);
            Thread.sleep(250);
            assertTrue(beto.pins.isEmpty());
            gmC.sendChatPin(secret, true);
            Thread.sleep(250);
            assertTrue(beto.pins.isEmpty(), "sussurro nao vai pro topo");
            gmC.sendChatPin(id, true);
            waitFor(() -> beto.pins.size() == 1, "fixada");
            assertEquals("vamos pela porta sul", beto.pins.get(0).text());
            assertEquals("Ana", beto.pins.get(0).author());

            // quem chega depois ve a fixada
            ChatRecorder carla = new ChatRecorder();
            GameClient carlaC = join(carla, server, "carla", "Carla", false);
            try {
                waitFor(() -> carla.pins.size() == 1, "Carla ve a fixada");
            } finally {
                carlaC.disconnect();
            }

            // apagar: Beto nao apaga a da Ana; Ana apaga (e sai do topo)
            betoC.sendChatDelete(id);
            Thread.sleep(250);
            assertTrue(gm.deleted.isEmpty());
            anaC.sendChatDelete(id);
            waitFor(() -> beto.deleted.contains(id) && beto.pins.isEmpty(), "apagada e fora do topo");

            // o mestre apaga a de qualquer um
            String betoMsg = gm.withText("concordo").chatId;
            gmC.sendChatDelete(betoMsg);
            waitFor(() -> ana.deleted.contains(betoMsg), "mestre apagou");
        } finally {
            gmC.disconnect();
            anaC.disconnect();
            betoC.disconnect();
            server.stop();
        }
    }

    @Test
    void pinsSurviveARestart(@TempDir Path dir) throws Exception {
        Path keys = dir.resolve("jogadores-chaves.json");
        GameServer server = new GameServer(0, new SceneModel());
        server.setPlayerKeysFile(keys);
        server.start();
        ChatRecorder gm = new ChatRecorder();
        GameClient gmC = join(gm, server, "gm", "Mestre", true);
        try {
            waitFor(() -> gm.scene != null, "entrou");
            gmC.sendChat("Mestre", "Próxima sessão sábado 19h");
            waitFor(() -> gm.withText("Próxima sessão sábado 19h") != null, "chegou");
            gmC.sendChatPin(gm.withText("Próxima sessão sábado 19h").chatId, true);
            waitFor(() -> gm.pins.size() == 1, "fixada");
        } finally {
            gmC.disconnect();
            server.stop();
        }
        GameServer again = new GameServer(0, new SceneModel());
        again.setPlayerKeysFile(keys);
        again.start();
        ChatRecorder ana = new ChatRecorder();
        GameClient anaC = join(ana, again, "ana", "Ana", false);
        try {
            waitFor(() -> ana.pins.size() == 1, "fixada voltou");
            assertEquals("Próxima sessão sábado 19h", ana.pins.get(0).text());
        } finally {
            anaC.disconnect();
            again.stop();
        }
    }
}
