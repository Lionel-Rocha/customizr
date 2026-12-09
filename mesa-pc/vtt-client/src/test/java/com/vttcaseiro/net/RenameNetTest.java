package com.vttcaseiro.net;

import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.service.ChatCommands;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** Trocar de nome sem sair da mesa: a lista de todos atualiza e o id continua o mesmo. */
class RenameNetTest {

    static class Rec extends GameServerSecurityTest.Recorder {
        volatile List<NetMessage.PlayerInfo> players = List.of();
        final List<String> renamed = new CopyOnWriteArrayList<>();

        @Override public void onPlayers(List<NetMessage.PlayerInfo> p) { players = p; }
        @Override public void onRenamed(String name) { renamed.add(name); }
    }

    private static void waitFor(BooleanSupplier c, String what) throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        while (!c.getAsBoolean()) {
            if (System.currentTimeMillis() > end) fail("Timeout: " + what);
            Thread.sleep(20);
        }
    }

    private static boolean listed(Rec r, String name) {
        for (NetMessage.PlayerInfo p : r.players) if (name.equals(p.name)) return true;
        return false;
    }

    @Test
    void renameUpdatesEveryonesListAndKeepsTheId() throws Exception {
        GameServer server = new GameServer(0, new SceneModel());
        server.start();
        Rec gm = new Rec();
        Rec ana = new Rec();
        Rec beto = new Rec();
        GameClient gmC = new GameClient(gm, null, "gm");
        GameClient anaC = new GameClient(ana, null, "ana");
        GameClient betoC = new GameClient(beto, null, "beto");
        try {
            gmC.connect("localhost", server.getPort(), "Mestre", true);
            anaC.connect("localhost", server.getPort(), "Ana", false);
            betoC.connect("localhost", server.getPort(), "Beto", false);
            waitFor(() -> listed(gm, "Beto") && listed(gm, "Ana"), "entraram");
            String id = anaC.getSession().playerId();

            anaC.sendRename("Aninha");
            waitFor(() -> listed(gm, "Aninha") && !listed(gm, "Ana"), "lista do mestre trocou");
            waitFor(() -> listed(beto, "Aninha"), "lista do Beto trocou");
            waitFor(() -> ana.renamed.contains("Aninha"), "Ana soube do nome novo");
            assertEquals("Aninha", anaC.getSession().playerName());
            assertEquals(id, anaC.getSession().playerId(), "o id (dono de tokens e fichas) nao muda");
            waitFor(() -> gm.chats.stream().anyMatch(c -> c.contains("Ana agora se chama Aninha")), "aviso no chat");

            Thread.sleep(GameServer.RENAME_EVERY_MS + 100);
            betoC.sendRename("Aninha"); // nome de outra pessoa: vira "Aninha (2)"
            waitFor(() -> beto.renamed.contains("Aninha (2)"), "nome repetido ganhou numero");
        } finally {
            betoC.disconnect();
            anaC.disconnect();
            gmC.disconnect();
            server.stop();
        }
    }

    @Test
    void nameCommand() {
        assertEquals(ChatCommands.Type.RENAME, ChatCommands.parse("/nome Lyra Ventoleste").type());
        assertEquals("Lyra Ventoleste", ChatCommands.parse("/nome Lyra Ventoleste").text());
        assertEquals(ChatCommands.Type.ERROR, ChatCommands.parse("/nome").type());
    }
}
