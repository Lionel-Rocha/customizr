package com.vttcaseiro.service;

import com.google.gson.Gson;
import com.vttcaseiro.model.Aura;
import com.vttcaseiro.model.Fog;
import com.vttcaseiro.model.MapLight;
import com.vttcaseiro.model.MapZone;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.model.Wall;
import com.vttcaseiro.vision.VisionCheck;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class FloorRulesTest {

    private static TokenModel token(SceneModel s, String name, String owner, int floor, double x) {
        TokenModel t = new TokenModel(name, null);
        t.setOwnerId(owner);
        t.setFloor(floor);
        t.setX(x);
        s.addToken(t);
        return t;
    }

    @Test
    void oldScenesKeepWorkingAndBrokenListsAreIgnored() {
        SceneModel old = new Gson().fromJson("{\"name\":\"Velha\",\"tokens\":[{\"id\":\"a\",\"x\":5}]}", SceneModel.class);
        assertFalse(old.hasFloors());
        assertTrue(old.getFloors().isEmpty());
        assertSame(old.getTokens(), old.onFloor(old.getTokens(), 0), "sem andares, nada e filtrado nem copiado");
        assertSame(old.getFog(), old.fogAt(7));
        Set<Integer> floors = FloorRules.floorsOf(old, t -> true, t -> true);
        assertEquals(Set.of(0), floors);

        assertFalse(new Gson().fromJson("{\"floors\":[null,{\"id\":3},{\"id\":4}]}", SceneModel.class).hasFloors(), "sem a base");
        SceneModel odd = new Gson().fromJson("{\"floors\":[{\"id\":0},{\"id\":2,\"name\":null},{\"id\":2},{\"id\":-1},null]}", SceneModel.class);
        assertEquals(List.of(0, 2), odd.getFloors().stream().map(f -> f.id).toList());
        assertEquals("", odd.getFloors().get(1).name);
        assertEquals(0, odd.knownFloor(9));
    }

    @Test
    void floorsAreAddedMovedAndRemoved() {
        SceneModel s = new SceneModel();
        s.getFog().setEnabled(true);
        int up = s.addFloor("1º andar", true).id;
        int cellar = s.addFloor("Porão", false).id;
        assertEquals(List.of("Porão", "Térreo", "1º andar"), s.getFloors().stream().map(f -> f.name).toList());
        assertTrue(s.fogAt(up).isEnabled() && s.fogAt(up).revealedCount() == 0, "comeca coberto, como a base");
        assertFalse(s.moveFloor(up, true), "ja e o mais alto");
        assertTrue(s.moveFloor(cellar, true));
        assertEquals("Térreo", s.getFloors().get(0).name);

        Fog fog = new Fog();
        fog.setFloor(up);
        fog.setArea(0, 0, 1, 1, true);
        s.setFog(fog);
        assertEquals(4, s.fogAt(up).revealedCount());
        assertEquals(0, s.getFog().revealedCount(), "a da base e outra");
        Fog lost = new Fog();
        lost.setFloor(99);
        s.setFog(lost);
        assertTrue(s.getFog().isEnabled(), "neblina de andar que nao existe nao troca a da base");

        TokenModel t = token(s, "Lyra", "ana", up, 0);
        Wall w = new Wall(0, 0, 100, 0, false);
        w.setFloor(up);
        s.getWalls().add(w);
        MapZone stairs = new MapZone();
        stairs.setTargetFloor(up);
        s.getZones().add(stairs);
        SceneModel copy = new Gson().fromJson(new Gson().toJson(s), SceneModel.class);
        assertEquals(1, copy.onFloor(copy.getWalls(), up).size());
        assertEquals(4, copy.fogAt(up).revealedCount(), "vai junto no arquivo e na rede");

        assertFalse(s.removeFloor(0));
        assertTrue(s.removeFloor(up));
        assertEquals(0, t.getFloor(), "o token vai pra base");
        assertTrue(s.getWalls().isEmpty());
        assertNull(stairs.getTargetFloor());
        assertTrue(s.removeFloor(cellar));
        assertFalse(s.hasFloors());
        for (int i = 0; i < 30; i++) s.addFloor("x", true);
        assertEquals(SceneModel.MAX_FLOORS, s.getFloors().size());
        assertTrue(s.onFloor(s.getWalls(), 1).isEmpty(), "numero reaproveitado nao traz coisa antiga");
    }

    @Test
    void everyoneFollowsTheirOwnTokens() {
        SceneModel s = new SceneModel();
        int up = s.addFloor("Cima", true).id;
        token(s, "Lyra", "ana", up, 0);
        token(s, "Lobo", "ana", 0, 0);
        token(s, "Bento", "beto", up, 0);
        TokenModel secret = token(s, "Oculto", "caio", 0, 0);
        secret.setHiddenFromPlayers(true);
        assertEquals(Set.of(0, up), FloorRules.floorsOf(s, t -> "ana".equals(t.getOwnerId()), FloorRules::playerToken));
        assertEquals(Set.of(up), FloorRules.floorsOf(s, t -> "beto".equals(t.getOwnerId()), FloorRules::playerToken));
        assertEquals(Set.of(up), FloorRules.floorsOf(s, t -> "caio".equals(t.getOwnerId()), FloorRules::playerToken),
                "token escondido nao conta: vai com o grupo");
        assertEquals(0, FloorRules.groupFloor(s, t -> false));
    }

    @Test
    void wallsLightAndSightStayOnTheirFloor() {
        SceneModel s = new SceneModel();
        int up = s.addFloor("Cima", true).id;
        double cell = s.getGrid().getCellSize();
        TokenModel lyra = token(s, "Lyra", "ana", 0, 0);
        lyra.setTremorsenseFeet(60);
        TokenModel same = token(s, "Goblin", null, 0, cell * 3);
        TokenModel above = token(s, "Guarda", null, up, cell * 3);
        Wall w = new Wall(cell * 2, -500, cell * 2, 500, false);
        w.setFloor(up);
        s.getWalls().add(w);
        VisionCheck eyes = VisionCheck.of(s, List.of(lyra));
        assertTrue(eyes.canSee(same), "a parede do andar de cima nao atrapalha aqui");
        assertFalse(eyes.canSee(above), "nem o sentido sismico passa do teto");
        TokenModel guard2 = token(s, "Guarda 2", null, up, 0);
        assertFalse(VisionCheck.of(s, List.of(guard2)).canSee(above), "la em cima a parede vale");

        s.setDark(true);
        lyra.setTremorsenseFeet(0);
        MapLight torch = new MapLight("Tocha", cell * 3.5, cell * 0.5, 20, 20);
        torch.setFloor(up);
        s.getLights().add(torch);
        assertFalse(VisionCheck.of(s, List.of(lyra)).canSee(same), "a luz de cima nao ilumina embaixo");
        torch.setFloor(0);
        assertTrue(VisionCheck.of(s, List.of(lyra)).canSee(same));
    }

    @Test
    void zonesAurasAndSummonsStayOnTheirFloor() {
        SceneModel s = new SceneModel();
        int up = s.addFloor("Cima", true).id;
        double cell = s.getGrid().getCellSize();
        MapZone trap = new MapZone();
        trap.setKind(MapZone.TRAP);
        trap.setBounds(cell * 2, 0, cell, cell);
        trap.setFloor(up);
        s.getZones().add(trap);
        TokenModel lyra = token(s, "Lyra", "ana", 0, cell * 2);
        assertTrue(ZoneRules.entered(s, lyra, 0, 0).isEmpty());
        lyra.setFloor(up);
        assertEquals(1, ZoneRules.entered(s, lyra, 0, 0).size());

        Aura aura = new Aura();
        aura.setEffect("Bless");
        aura.setRadiusFeet(30);
        lyra.setAuras(List.of(aura));
        TokenModel ally = token(s, "Bento", "beto", 0, cell * 3);
        assertTrue(AuraService.desired(s).get(ally.getId()).isEmpty());
        ally.setFloor(up);
        assertEquals(1, AuraService.desired(s).get(ally.getId()).size());

        // portal pra outra cena: o andar da antiga nao vale la
        assertNull(ZoneRules.arrivalPoint(new SceneModel(), null, lyra));
        assertEquals(0, lyra.getFloor());
    }
}
