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
 * Notas do mestre de cada cena (o que acontece ali, segredos, falas), pelo nome da cena na lista. Ficam so no
 * computador do mestre, num arquivo da mesa ({@value #FILE}): nunca vao pela rede.
 */
public final class SceneNotes {
    public static final String FILE = "notas-das-cenas.json";
    public static final int MAX_LENGTH = 20000;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path file;
    private Map<String, String> notes;

    public SceneNotes(Path mesaRoot) {
        this.file = mesaRoot.resolve(FILE);
    }

    /** "" = nenhuma. */
    public synchronized String get(String scene) {
        if (scene == null) return "";
        return load().getOrDefault(scene, "");
    }

    /** Grava (texto vazio apaga). */
    public synchronized void set(String scene, String text) {
        if (scene == null) return;
        String t = text == null ? "" : text;
        if (t.length() > MAX_LENGTH) t = t.substring(0, MAX_LENGTH);
        Map<String, String> map = load();
        String old = map.get(scene);
        if (t.isBlank()) {
            if (old == null) return;
            map.remove(scene);
        } else {
            if (t.equals(old)) return;
            map.put(scene, t);
        }
        save();
    }

    /** A cena trocou de nome: a nota vai junto. */
    public synchronized void rename(String from, String to) {
        if (from == null || to == null || from.equals(to)) return;
        Map<String, String> map = load();
        String text = map.remove(from);
        if (text == null) return;
        map.put(to, text);
        save();
    }

    public synchronized void remove(String scene) {
        if (scene != null && load().remove(scene) != null) save();
    }

    private void save() {
        try {
            AtomicFiles.writeString(file, GSON.toJson(notes));
        } catch (IOException ignored) {
            // a nota continua na tela; tenta de novo na proxima mudanca
        }
    }

    private Map<String, String> load() {
        if (notes != null) return notes;
        notes = new LinkedHashMap<>();
        if (Files.isRegularFile(file)) {
            try {
                Map<String, String> read = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                        new TypeToken<Map<String, String>>() { }.getType());
                if (read != null) read.forEach((k, v) -> { if (k != null && v != null && !v.isBlank()) notes.put(k, v); });
            } catch (IOException | RuntimeException ignored) {
                // estragado: comeca vazio
            }
        }
        return notes;
    }
}
