package com.vttcaseiro.service;

import com.vttcaseiro.model.InvestigationBoard;
import com.vttcaseiro.model.MapObject;
import com.vttcaseiro.model.SceneModel;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Cicatrizes do mapa e as regras do quadro de investigacao. */
class ScarsAndBoardTest {

    @Test
    void danoDeixaAMarcaCerta() {
        assertEquals(MapObject.SCAR_BURN, ScarRules.kindForDamage("fire"));
        assertEquals(MapObject.SCAR_BURN, ScarRules.kindForDamage("Lightning"));
        assertEquals(MapObject.SCAR_BURN, ScarRules.kindForDamage("acid"));
        assertEquals(MapObject.SCAR_FROST, ScarRules.kindForDamage("cold"));
        assertNull(ScarRules.kindForDamage("slashing"));
        assertNull(ScarRules.kindForDamage(null));
    }

    @Test
    void cicatrizNaoRepeteTemLimiteEViajaComOsObjetos() {
        SceneModel s = new SceneModel();
        double cell = s.getGrid().getCellSize();
        MapObject blood = ScarRules.make(MapObject.SCAR_BLOOD, 100, 100, cell, 0);
        assertTrue(blood.isScar());
        assertTrue(blood.isLocked());
        assertNull(blood.getAssetId(), "desenhada pelo programa, sem imagem");
        assertTrue(ScarRules.add(s, blood));
        assertFalse(ScarRules.add(s, ScarRules.make(MapObject.SCAR_BLOOD, 105, 102, cell, 0)), "quase no mesmo lugar: nao repete");
        assertTrue(ScarRules.add(s, ScarRules.make(MapObject.SCAR_BURN, 105, 102, cell, 0)), "outro tipo pode");
        assertTrue(ScarRules.add(s, ScarRules.make(MapObject.SCAR_BLOOD, 105, 102, cell, 1)), "outro andar pode");

        // viaja pela rede / arquivo como objeto: setObjects nao joga fora por nao ter imagem
        List<MapObject> copy = new ArrayList<>(s.getObjects());
        SceneModel other = new SceneModel();
        other.setObjects(copy);
        assertEquals(3, other.getObjects().size());
        assertTrue(other.getObjects().stream().allMatch(MapObject::isScar));
        MapObject bogus = new MapObject(null, 0, 0, 10, 10);
        bogus.setScar("lama");
        assertFalse(bogus.isScar(), "tipo desconhecido vira objeto comum");

        for (int i = 0; i < ScarRules.MAX_PER_SCENE + 10; i++) {
            ScarRules.add(s, ScarRules.make(MapObject.SCAR_BLOOD, 1000 + i * cell, 1000, cell, 0));
        }
        assertEquals(ScarRules.MAX_PER_SCENE, s.getObjects().stream().filter(MapObject::isScar).count(), "passou do limite: a mais antiga sai");
        double newestX = 1000 + (ScarRules.MAX_PER_SCENE + 9) * cell, oldestKeptX = 1000 + 10 * cell;
        assertTrue(s.getObjects().stream().anyMatch(o -> Math.abs(o.getX() + o.getWidth() / 2 - newestX) < 1), "a mais nova fica");
        assertTrue(s.getObjects().stream().anyMatch(o -> Math.abs(o.getX() + o.getWidth() / 2 - oldestKeptX) < 1), "saem so as 10 primeiras");
        assertTrue(s.getObjects().stream().noneMatch(o -> Math.abs(o.getX() + o.getWidth() / 2 - 1000) < 1), "a primeira saiu");
        assertEquals(ScarRules.MAX_PER_SCENE, ScarRules.clear(s));
        assertTrue(s.getObjects().isEmpty());
    }

    @Test
    void quadroDeInvestigacao() {
        InvestigationBoard b = new InvestigationBoard();
        InvestigationBoard.Card a = new InvestigationBoard.Card();
        a.text = "x".repeat(InvestigationBoard.MAX_TEXT + 50);
        a.color = "#000000";
        a.x = Double.NaN;
        assertTrue(b.apply(InvestigationBoard.Op.card(a), "Ana"));
        InvestigationBoard.Card stored = b.findCard(a.id);
        assertEquals(InvestigationBoard.MAX_TEXT, stored.text.length());
        assertEquals(InvestigationBoard.COLORS.get(0), stored.color, "cor fora da lista vira amarelo");
        assertEquals(0, stored.x);
        assertEquals("Ana", stored.author);

        InvestigationBoard.Card edit = new InvestigationBoard.Card();
        edit.id = a.id;
        edit.text = "mudou";
        edit.x = 50;
        assertTrue(b.apply(InvestigationBoard.Op.card(edit), "Beto"));
        assertEquals("mudou", b.findCard(a.id).text);
        assertEquals("Ana", b.findCard(a.id).author, "editar nao troca quem pregou");

        InvestigationBoard.Card c = new InvestigationBoard.Card();
        b.apply(InvestigationBoard.Op.card(c), "Beto");
        InvestigationBoard.Link l = new InvestigationBoard.Link();
        l.from = a.id;
        l.to = c.id;
        assertTrue(b.apply(InvestigationBoard.Op.link(l), "Beto"));
        InvestigationBoard.Link back = new InvestigationBoard.Link();
        back.from = c.id;
        back.to = a.id;
        assertFalse(b.apply(InvestigationBoard.Op.link(back), "Ana"), "ja ligados (em qualquer direcao)");
        InvestigationBoard.Link self = new InvestigationBoard.Link();
        self.from = a.id;
        self.to = a.id;
        assertFalse(b.apply(InvestigationBoard.Op.link(self), "Ana"));
        InvestigationBoard.Link ghost = new InvestigationBoard.Link();
        ghost.from = a.id;
        ghost.to = "nao-existe";
        assertFalse(b.apply(InvestigationBoard.Op.link(ghost), "Ana"));

        assertTrue(b.apply(InvestigationBoard.Op.removeCard(c.id), "Ana"));
        assertTrue(b.getLinks().isEmpty(), "o fio sai junto com a pista");
        assertFalse(b.apply(InvestigationBoard.Op.removeCard("nao-existe"), "Ana"));
        assertFalse(b.apply(null, "Ana"));

        for (int i = 0; i < InvestigationBoard.MAX_CARDS + 5; i++) b.apply(InvestigationBoard.Op.card(new InvestigationBoard.Card()), "Ana");
        assertEquals(InvestigationBoard.MAX_CARDS, b.getCards().size());
        assertEquals(InvestigationBoard.MAX_CARDS, b.sanitize().getCards().size());
    }
}
