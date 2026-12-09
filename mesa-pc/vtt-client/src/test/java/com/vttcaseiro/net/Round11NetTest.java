package com.vttcaseiro.net;

import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** Cor do nome, chat silenciado, chamar todos e aliado do grupo. */
class Round11NetTest {

    static class Rec extends GameServerSecurityTest.Recorder {
        volatile List<NetMessage.PlayerInfo> players = List.of();
        final List<Boolean> locks = new CopyOnWriteArrayList<>();
        final List<String> calls = new CopyOnWriteArrayList<>();

        @Override public void onPlayers(List<NetMessage.PlayerInfo> p) { players = p; }
        @Override public void onChatLock(boolean on) { locks.add(on); }
        @Override public void onCallAll(String who) { calls.add(who); }
    }

    private static void waitFor(BooleanSupplier c, String what) throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        while (!c.getAsBoolean()) {
            if (System.currentTimeMillis() > end) fail("Timeout: " + what);
            Thread.sleep(20);
        }
    }

    private static String colorOf(Rec r, String name) {
        for (NetMessage.PlayerInfo p : r.players) if (name.equals(p.name)) return p.nameColor;
        return "?";
    }

    @Test
    void nameColorChatLockAndCallAll() throws Exception {
        GameServer server = new GameServer(0, new SceneModel());
        server.start();
        Rec gm = new Rec();
        Rec ana = new Rec();
        GameClient gmC = new GameClient(gm, null, "gm");
        GameClient anaC = new GameClient(ana, null, "ana");
        try {
            gmC.connect("localhost", server.getPort(), "Mestre", true);
            anaC.connect("localhost", server.getPort(), "Ana", false);
            waitFor(() -> gm.scene != null && ana.scene != null, "entraram");

            anaC.sendNameColor("#12ab34");
            waitFor(() -> "#12AB34".equals(colorOf(gm, "Ana")), "mestre ve a cor da Ana");
            anaC.sendNameColor("vermelho; -fx-font-size: 90"); // cor que nao e cor: some
            waitFor(() -> colorOf(gm, "Ana") == null, "cor invalida vira nenhuma");

            anaC.sendChatLock(true); // jogador nao silencia
            gmC.sendChatLock(true);
            waitFor(() -> ana.locks.contains(true), "Ana soube do chat silenciado");
            anaC.sendChat("Ana", "posso falar?");
            waitFor(() -> ana.chats.stream().anyMatch(c -> c.contains("silenciou o chat agora")), "Ana avisada");
            gmC.sendChat("Mestre", "o mestre fala");
            waitFor(() -> ana.chats.stream().anyMatch(c -> c.contains("o mestre fala")), "mestre continua falando");
            assertFalse(gm.chats.stream().anyMatch(c -> c.contains("posso falar?")), "a fala da Ana nao passou");
            gmC.sendChatLock(false);
            waitFor(() -> ana.locks.contains(false), "liberou");
            anaC.sendChat("Ana", "agora sim");
            waitFor(() -> gm.chats.stream().anyMatch(c -> c.contains("agora sim")), "voltou a falar");

            anaC.sendCallAll(); // so o mestre chama
            gmC.sendCallAll();
            gmC.sendCallAll(); // em seguida: ignorado
            waitFor(() -> !ana.calls.isEmpty(), "chamou");
            Thread.sleep(300);
            assertEquals(List.of("Mestre"), ana.calls);
        } finally {
            anaC.disconnect();
            gmC.disconnect();
            server.stop();
        }
    }

    @Test
    void onlyTheGmMarksAllies() throws Exception {
        GameServer server = new GameServer(0, new SceneModel());
        server.start();
        Rec gm = new Rec();
        Rec ana = new Rec();
        GameClient gmC = new GameClient(gm, null, "gm");
        GameClient anaC = new GameClient(ana, null, "ana");
        try {
            gmC.connect("localhost", server.getPort(), "Mestre", true);
            anaC.connect("localhost", server.getPort(), "Ana", false);
            waitFor(() -> gm.scene != null && ana.scene != null, "entraram");
            TokenModel guard = new TokenModel("Guarda", null);
            guard.setAlly(true);
            guard.setOwnerId("ana");
            gmC.sendAddToken(guard);
            waitFor(() -> !ana.tokensAdded.isEmpty(), "chegou");
            assertTrue(ana.tokensAdded.get(0).isAlly());
            TokenModel mine = com.vttcaseiro.service.UndoService.copy(ana.tokensAdded.get(0));
            mine.setAlly(false);
            mine.setCurrentHp(5);
            anaC.sendUpdateToken(mine);
            waitFor(() -> gm.tokenUpdates.stream().anyMatch(t -> Integer.valueOf(5).equals(t.getCurrentHp())), "a mudanca da Ana passou");
            TokenModel last = gm.tokenUpdates.get(gm.tokenUpdates.size() - 1);
            assertTrue(last.isAlly(), "jogador nao tira o aliado");
        } finally {
            anaC.disconnect();
            gmC.disconnect();
            server.stop();
        }
    }
}
