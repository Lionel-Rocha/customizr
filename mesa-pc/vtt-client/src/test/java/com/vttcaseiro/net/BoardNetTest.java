package com.vttcaseiro.net;

import com.vttcaseiro.model.InvestigationBoard;
import com.vttcaseiro.model.SceneModel;
import org.junit.jupiter.api.Test;

import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** Quadro de investigacao pela rede: jogador prega, todos veem; espectador nao mexe; quem entra depois recebe. */
class BoardNetTest {

    static class Rec extends GameServerSecurityTest.Recorder {
        final InvestigationBoard board = new InvestigationBoard();

        @Override public synchronized void onBoardState(InvestigationBoard b) {
            board.getCards().clear();
            board.getLinks().clear();
            board.getCards().addAll(b.getCards());
            board.getLinks().addAll(b.getLinks());
        }

        @Override public synchronized void onBoardOp(InvestigationBoard.Op op) { board.apply(op, null); }

        synchronized int cards() { return board.getCards().size(); }

        synchronized int links() { return board.getLinks().size(); }
    }

    private static void waitFor(BooleanSupplier c, String what) throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        while (!c.getAsBoolean()) {
            if (System.currentTimeMillis() > end) fail("Timeout: " + what);
            Thread.sleep(20);
        }
    }

    private static InvestigationBoard.Card card(String text) {
        InvestigationBoard.Card c = new InvestigationBoard.Card();
        c.text = text;
        return c;
    }

    @Test
    void pistasChegamPraTodosEEspectadorSoOlha() throws Exception {
        GameServer server = new GameServer(0, new SceneModel());
        server.start();
        Rec gm = new Rec();
        Rec ana = new Rec();
        Rec ze = new Rec();
        Rec late = new Rec();
        GameClient gmC = new GameClient(gm, null, "gm");
        GameClient anaC = new GameClient(ana, null, "ana");
        GameClient zeC = new GameClient(ze, null, "ze");
        GameClient lateC = new GameClient(late, null, "late");
        zeC.setSpectator(true);
        try {
            gmC.connect("localhost", server.getPort(), "Mestre", true);
            anaC.connect("localhost", server.getPort(), "Ana", false);
            zeC.connect("localhost", server.getPort(), "Ze", false);
            Thread.sleep(200);

            InvestigationBoard.Card a = card("O anel tem o brasão do duque");
            InvestigationBoard.Card b = card("O duque sumiu na noite do baile");
            anaC.sendBoardOp(InvestigationBoard.Op.card(a));
            anaC.sendBoardOp(InvestigationBoard.Op.card(b));
            waitFor(() -> gm.cards() == 2 && ze.cards() == 2 && ana.cards() == 2, "pistas chegaram");
            synchronized (gm) {
                assertEquals("Ana", gm.board.findCard(a.id).author, "o servidor carimba quem pregou");
            }
            InvestigationBoard.Link l = new InvestigationBoard.Link();
            l.from = a.id;
            l.to = b.id;
            anaC.sendBoardOp(InvestigationBoard.Op.link(l));
            waitFor(() -> gm.links() == 1, "fio chegou");

            zeC.sendBoardOp(InvestigationBoard.Op.card(card("espectador tentando")));
            zeC.sendBoardOp(InvestigationBoard.Op.removeCard(a.id));
            Thread.sleep(300);
            assertEquals(2, gm.cards(), "espectador nao mexe");

            lateC.connect("localhost", server.getPort(), "Beto", false);
            waitFor(() -> late.cards() == 2 && late.links() == 1, "quem entra depois recebe o quadro");

            gmC.sendBoardOp(InvestigationBoard.Op.removeCard(a.id));
            waitFor(() -> ana.cards() == 1 && ana.links() == 0, "tirar a pista leva o fio junto");
        } finally {
            lateC.disconnect();
            zeC.disconnect();
            anaC.disconnect();
            gmC.disconnect();
            server.stop();
        }
    }
}
