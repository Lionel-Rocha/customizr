package com.vttcaseiro.service;

import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Token que segue outro (familiar, montaria, escolta): quando quem vai na frente anda, quem segue anda o mesmo tanto,
 * e quem segue esses tambem. So no mesmo andar. Arrastar quem segue muda so a distancia dele pro da frente.
 */
public final class FollowRules {

    private FollowRules() {
    }

    /** Um token levado junto, com onde ele estava. */
    public record Moved(TokenModel token, double oldX, double oldY) {
    }

    /** Leva junto quem segue {@code leader} (direta ou indiretamente) pelo mesmo deslocamento. */
    public static List<Moved> drag(SceneModel scene, TokenModel leader, double dx, double dy) {
        List<Moved> out = new ArrayList<>();
        if (scene == null || leader == null || leader.getId() == null) return out;
        if (!Double.isFinite(dx) || !Double.isFinite(dy) || (dx == 0 && dy == 0)) return out;
        int floor = scene.floorOf(leader);
        Set<String> seen = new HashSet<>();
        seen.add(leader.getId());
        Deque<String> next = new ArrayDeque<>();
        next.add(leader.getId());
        while (!next.isEmpty()) {
            String id = next.poll();
            for (TokenModel t : scene.getTokens()) {
                if (t.getId() == null || !id.equals(t.getFollowingId()) || !seen.add(t.getId())) continue;
                if (scene.floorOf(t) != floor) continue;
                out.add(new Moved(t, t.getX(), t.getY()));
                t.setX(t.getX() + dx);
                t.setY(t.getY() + dy);
                next.add(t.getId());
            }
        }
        return out;
    }

    /** {@code token} segue (direta ou indiretamente) algum destes ids. */
    public static boolean followsAny(SceneModel scene, TokenModel token, Set<String> ids) {
        if (scene == null || token == null || ids == null || ids.isEmpty()) return false;
        Set<String> seen = new HashSet<>();
        String at = token.getFollowingId();
        while (at != null && seen.add(at)) {
            if (ids.contains(at)) return true;
            at = find(scene, at).map(TokenModel::getFollowingId).orElse(null);
        }
        return false;
    }

    /** Seguir {@code leaderId} faria um circulo (A segue B que segue A). */
    public static boolean wouldLoop(SceneModel scene, TokenModel follower, String leaderId) {
        if (follower == null || leaderId == null) return false;
        if (leaderId.equals(follower.getId())) return true;
        Set<String> seen = new HashSet<>();
        String at = leaderId;
        while (at != null && seen.add(at)) {
            if (at.equals(follower.getId())) return true;
            String cur = at;
            at = scene == null ? null : find(scene, cur).map(TokenModel::getFollowingId).orElse(null);
        }
        return false;
    }

    /** Quem {@code token} segue, se ainda esta na cena. */
    public static java.util.Optional<TokenModel> leaderOf(SceneModel scene, TokenModel token) {
        if (scene == null || token == null || token.getFollowingId() == null) return java.util.Optional.empty();
        return find(scene, token.getFollowingId());
    }

    private static java.util.Optional<TokenModel> find(SceneModel scene, String id) {
        return scene.getTokens().stream().filter(t -> Objects.equals(id, t.getId())).findFirst();
    }
}
