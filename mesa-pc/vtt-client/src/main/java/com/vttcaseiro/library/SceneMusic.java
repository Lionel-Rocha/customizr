package com.vttcaseiro.library;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Musica e som ambiente de cada cena (ids da biblioteca de sons da mesa), pelo nome da cena na lista: quando o
 * mestre abre a cena, comecam sozinhos. Arquivo da mesa ({@value #FILE}).
 */
public final class SceneMusic {
    public static final String FILE = "som-das-cenas.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** null = nao muda o que estiver tocando. */
    public record Pick(String music, String ambient) {
        public boolean isEmpty() {
            return music == null && ambient == null;
        }
    }

    private final Path file;
    private Map<String, Pick> picks;

    public SceneMusic(Path mesaRoot) {
        this.file = mesaRoot.resolve(FILE);
    }

    public synchronized Pick get(String scene) {
        Pick p = scene == null ? null : load().get(scene);
        return p == null ? new Pick(null, null) : p;
    }

    public synchronized void set(String scene, Pick pick) {
        if (scene == null) return;
        if (pick == null || pick.isEmpty()) load().remove(scene);
        else load().put(scene, pick);
        save();
    }

    public synchronized void rename(String from, String to) {
        if (from == null || to == null || from.equals(to)) return;
        Pick p = load().remove(from);
        if (p == null) return;
        load().put(to, p);
        save();
    }

    private void save() {
        try {
            AtomicFiles.writeString(file, GSON.toJson(picks));
        } catch (IOException ignored) {
            // tenta de novo na proxima mudanca
        }
    }

    private Map<String, Pick> load() {
        if (picks != null) return picks;
        picks = new LinkedHashMap<>();
        if (Files.isRegularFile(file)) {
            try {
                Map<String, Pick> read = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                        new TypeToken<Map<String, Pick>>() { }.getType());
                if (read != null) read.forEach((k, v) -> { if (k != null && v != null && !v.isEmpty()) picks.put(k, v); });
            } catch (IOException | RuntimeException ignored) {
                // estragado: comeca vazio
            }
        }
        return picks;
    }
}
