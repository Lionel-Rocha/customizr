package com.vttcaseiro.library;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Historico de PV de cada token (so do mestre, nunca vai pela rede): quanto mudou, em que rodada e quando.
 * Guardado na pasta da mesa ({@value #FILE}); ate {@value #MAX_PER_TOKEN} mudancas por token e
 * {@value #MAX_TOKENS} tokens (os mais antigos saem).
 */
public final class HpHistory {
    public static final String FILE = "historico-pv.json";
    public static final int MAX_PER_TOKEN = 60;
    public static final int MAX_TOKENS = 400;
    private static final Gson GSON = new Gson();

    /** change: negativo = dano, positivo = cura; after = PV depois (null = sem PV); round 0 = fora do combate. */
    public record Entry(long time, int round, int change, Integer after, Integer max) {
    }

    private final Path file;
    private LinkedHashMap<String, List<Entry>> data;

    public HpHistory(Path mesaRoot) {
        this.file = mesaRoot.resolve(FILE);
    }

    private synchronized Map<String, List<Entry>> data() {
        if (data == null) {
            data = new LinkedHashMap<>();
            if (Files.isRegularFile(file)) {
                try {
                    LinkedHashMap<String, List<Entry>> read = GSON.fromJson(Files.readString(file),
                            new TypeToken<LinkedHashMap<String, List<Entry>>>() { }.getType());
                    if (read != null) data.putAll(read);
                } catch (IOException | RuntimeException ignored) {
                    // estragado: comeca vazio
                }
            }
        }
        return data;
    }

    /** Anota uma mudanca (0 = nada). */
    public synchronized void add(String tokenId, int change, Integer after, Integer max, int round) {
        if (tokenId == null || change == 0) return;
        Map<String, List<Entry>> d = data();
        List<Entry> list = d.remove(tokenId); // reinsere no fim: o mais mexido fica por ultimo
        if (list == null) list = new ArrayList<>();
        list.add(new Entry(System.currentTimeMillis(), Math.max(0, round), change, after, max));
        while (list.size() > MAX_PER_TOKEN) list.remove(0);
        d.put(tokenId, list);
        while (d.size() > MAX_TOKENS) d.remove(d.keySet().iterator().next());
        try {
            AtomicFiles.writeString(file, GSON.toJson(d));
        } catch (IOException ignored) {
            // historico e so ajuda: nao trava o jogo
        }
    }

    /** Do mais velho pro mais novo. */
    public synchronized List<Entry> of(String tokenId) {
        List<Entry> list = data().get(tokenId);
        return list == null ? List.of() : List.copyOf(list);
    }

    public synchronized void clear(String tokenId) {
        if (data().remove(tokenId) == null) return;
        try {
            AtomicFiles.writeString(file, GSON.toJson(data()));
        } catch (IOException ignored) {
            // idem
        }
    }
}
