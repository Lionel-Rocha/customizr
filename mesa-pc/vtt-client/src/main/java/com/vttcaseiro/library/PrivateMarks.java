package com.vttcaseiro.library;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.vttcaseiro.app.Log;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Marcas particulares no mapa ("bau que nao abrimos", "porta trancada"): so de quem marcou, guardadas neste
 * computador e nunca mandadas pela rede. Cada mapa tem as suas (a chave junta a mesa e o nome da cena).
 */
public final class PrivateMarks {
    private static final Log log = Log.of(PrivateMarks.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static final int MAX_PER_MAP = 200;
    public static final int MAX_TEXT = 200;

    /** Uma marca: posicao no mapa e o texto. */
    public static final class Mark {
        private String id = UUID.randomUUID().toString();
        private double x;
        private double y;
        private String text = "";

        public Mark() {
        }

        public Mark(double x, double y, String text) {
            this.x = x;
            this.y = y;
            setText(text);
        }

        public String getId() { return id; }
        public double getX() { return x; }
        public double getY() { return y; }
        public String getText() { return text == null ? "" : text; }
        public void setText(String text) {
            String t = text == null ? "" : text.strip();
            this.text = t.length() > MAX_TEXT ? t.substring(0, MAX_TEXT) : t;
        }
        public void setPosition(double x, double y) {
            this.x = x;
            this.y = y;
        }
    }

    private final Path file;
    private Map<String, List<Mark>> all;

    public PrivateMarks(Path file) {
        this.file = file;
    }

    /** As marcas deste mapa (copia). */
    public synchronized List<Mark> get(String mapKey) {
        List<Mark> list = load().get(mapKey);
        return list == null ? new ArrayList<>() : new ArrayList<>(list);
    }

    /** Poe ou troca (pelo id). */
    public synchronized void put(String mapKey, Mark mark) {
        if (mapKey == null || mark == null) return;
        List<Mark> list = load().computeIfAbsent(mapKey, k -> new ArrayList<>());
        list.removeIf(m -> m.getId().equals(mark.getId()));
        list.add(mark);
        while (list.size() > MAX_PER_MAP) list.remove(0);
        save();
    }

    /** O mapa mudou de nome: as marcas vao junto (somam com as que ja houver no nome novo). */
    public synchronized void renameMap(String oldKey, String newKey) {
        if (oldKey == null || newKey == null || oldKey.equals(newKey)) return;
        List<Mark> moving = load().remove(oldKey);
        if (moving == null) return;
        List<Mark> target = all.computeIfAbsent(newKey, k -> new ArrayList<>());
        target.addAll(moving);
        while (target.size() > MAX_PER_MAP) target.remove(0);
        save();
    }

    public synchronized void remove(String mapKey, String id) {
        List<Mark> list = load().get(mapKey);
        if (list == null || !list.removeIf(m -> m.getId().equals(id))) return;
        if (list.isEmpty()) all.remove(mapKey);
        save();
    }

    private Map<String, List<Mark>> load() {
        if (all != null) return all;
        all = new LinkedHashMap<>();
        if (Files.exists(file)) {
            try {
                Map<String, List<Mark>> read = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                        new TypeToken<Map<String, List<Mark>>>() { }.getType());
                if (read != null) {
                    read.forEach((k, v) -> {
                        if (k == null || v == null) return;
                        List<Mark> ok = new ArrayList<>();
                        for (Mark m : v) if (m != null && m.id != null) ok.add(m);
                        if (!ok.isEmpty()) all.put(k, ok);
                    });
                }
            } catch (IOException | RuntimeException ex) {
                BrokenFiles.mark(file);
                log.warn("Não deu pra ler as marcas: " + ex.getMessage());
            }
        }
        return all;
    }

    private void save() {
        try {
            Files.createDirectories(file.getParent());
            AtomicFiles.writeString(file, GSON.toJson(all));
        } catch (IOException ex) {
            log.warn("Não deu pra salvar as marcas: " + ex.getMessage());
        }
    }
}
