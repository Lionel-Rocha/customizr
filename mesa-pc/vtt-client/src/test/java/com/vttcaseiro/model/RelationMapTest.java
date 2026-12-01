package com.vttcaseiro.model;

import com.google.gson.Gson;
import com.vttcaseiro.model.RelationMap.Link;
import com.vttcaseiro.model.RelationMap.Tone;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RelationMapTest {

    private final Campaign c = new Campaign();
    private final Campaign.Npc bento = npc("Bento", true);
    private final Campaign.Npc spy = npc("ESPIAO", false);
    private final Campaign.Faction guild = new Campaign.Faction();
    private final Campaign.PlayerRecord ana = new Campaign.PlayerRecord();

    RelationMapTest() {
        guild.name = "Guilda";
        guild.visible = true;
        ana.player = "Ana";
        c.getFactions().add(guild);
        c.getPlayers().add(ana);
    }

    private Campaign.Npc npc(String name, boolean visible) {
        Campaign.Npc n = new Campaign.Npc();
        n.name = name;
        n.visible = visible;
        c.getNpcs().add(n);
        return n;
    }

    @Test
    void connectsOnlyDifferentPeopleAndUsesTheirNames() {
        assertNull(c.getRelations().connect(bento.id, bento.id, "x", Tone.GOOD));
        assertNull(c.getRelations().connect(null, bento.id, "x", Tone.GOOD));
        Link l = c.getRelations().connect(bento.id, ana.id, " amigo ", null);
        assertEquals("amigo", l.label);
        assertFalse(l.visible, "comeca escondida");
        assertEquals("Ana", RelationMap.people(c).get(ana.id).name(), "sem personagem usa o nome do jogador");
        assertEquals(4, RelationMap.people(c).size());

        bento.faction = " guilda ";
        spy.faction = "Outra";
        assertEquals(1, RelationMap.memberships(c).size());
        assertEquals(guild.id, RelationMap.memberships(c).get(0).to);
    }

    @Test
    void playersOnlyReceiveWhatTheyKnow() {
        RelationMap r = c.getRelations();
        Link hidden = r.connect(bento.id, guild.id, "SEGREDO-1", Tone.BAD);
        Link withSpy = r.connect(bento.id, spy.id, "SEGREDO-2", Tone.BAD);
        withSpy.visible = true; // marcada, mas o espiao esta escondido
        Link shown = r.connect(ana.id, bento.id, "confia", Tone.GOOD);
        shown.visible = true;
        r.place(spy.id, 10, 10);
        r.place(bento.id, 300, 200);
        spy.faction = "Guilda";

        Campaign pub = c.publicCopy();
        String json = new Gson().toJson(pub);
        assertFalse(json.contains("SEGREDO") || json.contains("ESPIAO") || json.contains(spy.id), json);
        assertEquals(1, pub.getRelations().getLinks().size());
        assertEquals("confia", pub.getRelations().getLinks().get(0).label);
        assertTrue(RelationMap.memberships(pub).isEmpty());
        assertEquals(300, pub.getRelations().layout(RelationMap.people(pub)).get(bento.id).x);
        assertEquals(3, r.getLinks().size(), "a do mestre continua inteira");
        assertFalse(hidden.visible);
    }

    @Test
    void everyoneGetsAPlaceInsideTheDrawing() {
        for (int i = 0; i < 40; i++) npc("N" + i, true);
        c.getRelations().place(ana.id, Double.NaN, 99999);
        var layout = c.getRelations().layout(RelationMap.people(c));
        assertEquals(44, layout.size());
        assertTrue(layout.values().stream().allMatch(s -> s.x >= 0 && s.x <= RelationMap.WIDTH && s.y >= 0 && s.y <= RelationMap.HEIGHT));
    }

    @Test
    void deletedPeopleAndBrokenFilesAreCleaned() {
        c.getRelations().connect(bento.id, spy.id, "x", Tone.GOOD);
        c.getRelations().place(spy.id, 5, 5);
        c.getNpcs().remove(spy);
        c.sanitize();
        assertTrue(c.getRelations().getLinks().isEmpty());

        assertTrue(new Gson().fromJson("{}", Campaign.class).sanitize().getRelations().getLinks().isEmpty());
        assertTrue(new Gson().fromJson("{\"relations\":{\"links\":[null,{}],\"spots\":null}}", Campaign.class)
                .sanitize().getRelations().getLinks().isEmpty());
    }
}
