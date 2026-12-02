package com.vttcaseiro.service;

import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Token que segue outro: anda o mesmo tanto, em cadeia, sem circulo e so no mesmo andar. */
class FollowRulesTest {

    private static TokenModel at(SceneModel s, String name, double x, double y) {
        TokenModel t = new TokenModel(name, null);
        t.setX(x);
        t.setY(y);
        s.addToken(t);
        return t;
    }

    @Test
    void followersMoveByTheSameAmountInAChain() {
        SceneModel s = new SceneModel();
        TokenModel hero = at(s, "Lyra", 100, 100);
        TokenModel horse = at(s, "Cavalo", 170, 100);
        TokenModel cart = at(s, "Carroça", 240, 100);
        TokenModel other = at(s, "Goblin", 500, 500);
        horse.setFollowingId(hero.getId());
        cart.setFollowingId(horse.getId());

        hero.setX(150);
        hero.setY(130);
        List<FollowRules.Moved> moved = FollowRules.drag(s, hero, 50, 30);

        assertEquals(2, moved.size());
        assertEquals(220, horse.getX());
        assertEquals(130, horse.getY());
        assertEquals(290, cart.getX());
        assertEquals(170, moved.get(0).oldX(), "lembra de onde saiu");
        assertEquals(500, other.getX());
        assertTrue(FollowRules.drag(s, hero, 0, 0).isEmpty());
    }

    @Test
    void noCircleAndNoSelfFollow() {
        SceneModel s = new SceneModel();
        TokenModel a = at(s, "A", 0, 0);
        TokenModel b = at(s, "B", 0, 0);
        b.setFollowingId(a.getId());
        assertTrue(FollowRules.wouldLoop(s, a, b.getId()), "A seguir B faria circulo");
        assertTrue(FollowRules.wouldLoop(s, a, a.getId()));
        assertFalse(FollowRules.wouldLoop(s, b, a.getId()));
        a.setFollowingId(a.getId());
        assertNull(a.getFollowingId(), "nao segue a si mesmo");

        // mesmo se um circulo vier pronto (arquivo editado), arrastar termina
        a.setFollowingId(b.getId());
        assertEquals(1, FollowRules.drag(s, a, 10, 0).size());
    }

    @Test
    void onlyOnTheSameFloor() {
        SceneModel s = new SceneModel();
        int up = s.addFloor("Cima", true).id;
        TokenModel hero = at(s, "Lyra", 0, 0);
        TokenModel bird = at(s, "Coruja", 0, 0);
        bird.setFollowingId(hero.getId());
        bird.setFloor(up);
        assertTrue(FollowRules.drag(s, hero, 70, 0).isEmpty());
        assertEquals(0, bird.getX());
    }

    @Test
    void followsAnyLooksUpTheChain() {
        SceneModel s = new SceneModel();
        TokenModel a = at(s, "A", 0, 0);
        TokenModel b = at(s, "B", 0, 0);
        TokenModel c = at(s, "C", 0, 0);
        b.setFollowingId(a.getId());
        c.setFollowingId(b.getId());
        assertTrue(FollowRules.followsAny(s, c, Set.of(a.getId())));
        assertFalse(FollowRules.followsAny(s, a, Set.of(b.getId(), c.getId())));
        assertEquals("B", FollowRules.leaderOf(s, c).orElseThrow().getName());
    }

    @Test
    void copiedWithTheRestOfTheState() {
        TokenModel a = new TokenModel("A", null);
        TokenModel b = new TokenModel("B", null);
        b.setFollowingId("x1");
        a.copyStateFrom(b);
        assertEquals("x1", a.getFollowingId());
    }
}
