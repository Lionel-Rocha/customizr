package com.vttcaseiro.app;

import com.vttcaseiro.model.MapSound;
import javafx.scene.media.Media;
import javafx.scene.media.MediaPlayer;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.ToDoubleFunction;

/**
 * Toca os sons presos no mapa: um loop por som, com o volume de cada um seguindo a distancia (ver SoundReach). Fora do
 * alcance o som pausa (nao gasta nada); o arquivo so e aberto (ou baixado de quem hospeda) quando alguem chega perto.
 * Chamado de tempos em tempos na thread da tela.
 */
public class MapSoundMixer {
    private static final Log log = Log.of(MapSoundMixer.class);

    /** Acha o arquivo do som (pode baixar antes) e devolve o endereco na thread da tela; null = nao tem. */
    public interface Resolver {
        void resolve(String assetId, String name, Consumer<String> uri);
    }

    private static final class Track {
        final String assetId;
        MediaPlayer player;
        double volume;
        double target;
        boolean failed;

        Track(String assetId) {
            this.assetId = assetId;
        }
    }

    private final Map<String, Track> tracks = new HashMap<>();
    private final Resolver resolver;

    public MapSoundMixer(Resolver resolver) {
        this.resolver = resolver;
    }

    /**
     * @param gain   quanto cada som chega em quem ouve (0 a 1, sem o volume do som)
     * @param master volume de "ambiente" desta pessoa (0 = silenciado)
     */
    public void update(List<MapSound> sounds, ToDoubleFunction<MapSound> gain, double master) {
        Set<String> seen = new HashSet<>();
        for (MapSound s : sounds) {
            if (s.getSoundId() == null) continue;
            seen.add(s.getId());
            Track t = tracks.get(s.getId());
            if (t != null && !t.assetId.equals(s.getSoundId())) { // trocou o som: comeca de novo
                dispose(t);
                tracks.remove(s.getId());
                t = null;
            }
            double target = Math.max(0, Math.min(1, gain.applyAsDouble(s) * s.getVolume() * master));
            if (t == null) {
                if (target < 0.005) continue; // ninguem perto: nem abre o arquivo
                Track fresh = new Track(s.getSoundId());
                tracks.put(s.getId(), fresh);
                String id = s.getId();
                resolver.resolve(s.getSoundId(), s.getSoundName(), uri -> start(id, fresh, uri));
                t = fresh;
            }
            t.target = target;
            step(t);
        }
        for (String id : List.copyOf(tracks.keySet())) {
            if (!seen.contains(id)) dispose(tracks.remove(id));
        }
    }

    /** Volume anda metade do caminho por vez (sem degrau quando o token anda) e pausa no silencio. */
    private static void step(Track t) {
        if (t.player == null) return;
        t.volume += (t.target - t.volume) * 0.5;
        if (t.target < 0.005 && t.volume < 0.01) t.volume = 0;
        t.player.setVolume(t.volume);
        MediaPlayer.Status st = t.player.getStatus();
        if (t.volume <= 0) {
            if (st == MediaPlayer.Status.PLAYING) t.player.pause();
        } else if (st != MediaPlayer.Status.PLAYING) {
            t.player.play();
        }
    }

    private void start(String id, Track t, String uri) {
        if (tracks.get(id) != t || t.failed) return; // saiu do mapa enquanto baixava
        if (uri == null) {
            t.failed = true;
            return;
        }
        try {
            MediaPlayer p = new MediaPlayer(new Media(uri));
            p.setCycleCount(MediaPlayer.INDEFINITE);
            p.setVolume(0);
            p.setOnError(() -> log.warn("Som do mapa não tocou: " + p.getError()));
            t.player = p;
            step(t);
        } catch (RuntimeException ex) {
            t.failed = true;
            log.warn("Som do mapa não tocou: " + ex.getMessage());
        }
    }

    private static void dispose(Track t) {
        if (t == null || t.player == null) return;
        t.player.stop();
        t.player.dispose();
        t.player = null;
    }

    public void stopAll() {
        tracks.values().forEach(MapSoundMixer::dispose);
        tracks.clear();
    }

    /** Quantos sons do mapa estao tocando agora (pra teste e pra tela). */
    public int playing() {
        int n = 0;
        for (Track t : tracks.values()) if (t.player != null && t.player.getStatus() == MediaPlayer.Status.PLAYING) n++;
        return n;
    }
}
