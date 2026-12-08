package com.vttcaseiro.library;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.vttcaseiro.app.Log;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Nota do mestre em cada token (ex.: "tem a chave da cripta", "foge com metade dos PV"). Fica so no computador do
 * mestre, num arquivo da mesa: nunca vai pela rede, entao jogador nenhum recebe.
 */
public final class TokenNotes {
    private static final Log log = Log.of(TokenNotes.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static final int MAX_LENGTH = 2000;

    private final Path file;
    private Map<String, String> notes;

    public TokenNotes(Path mesaRoot) {
        this.file = mesaRoot.resolve("notas-do-mestre-tokens.json");
    }

    /** A nota deste token (null = nenhuma). */
    public synchronized String get(String tokenId) {
        if (tokenId == null) return null;
        return load().get(tokenId);
    }

    /** Grava (texto vazio apaga). */
    public synchronized void set(String tokenId, String text) {
        if (tokenId == null) return;
        String t = text == null ? "" : text.strip();
        if (t.length() > MAX_LENGTH) t = t.substring(0, MAX_LENGTH);
        Map<String, String> map = load();
        if (t.isEmpty()) map.remove(tokenId);
        else map.put(tokenId, t);
        try {
            AtomicFiles.writeString(file, GSON.toJson(map));
        } catch (IOException ex) {
            log.warn("Não deu pra salvar as notas dos tokens: " + ex.getMessage());
        }
    }

    private Map<String, String> load() {
        if (notes != null) return notes;
        notes = new LinkedHashMap<>();
        if (Files.exists(file)) {
            try {
                Map<String, String> read = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                        new TypeToken<Map<String, String>>() { }.getType());
                if (read != null) read.forEach((k, v) -> { if (k != null && v != null && !v.isBlank()) notes.put(k, v); });
            } catch (IOException | RuntimeException ex) {
                BrokenFiles.mark(file);
                log.warn("Não deu pra ler as notas dos tokens: " + ex.getMessage());
            }
        }
        return notes;
    }
}
