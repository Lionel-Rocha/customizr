package com.vttcaseiro.library;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.vttcaseiro.app.Log;
import com.vttcaseiro.model.Handout;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.persistence.SceneStorage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Lixeira da mesa: cena ou anotacao apagada vem pra ca e da pra restaurar. Fica na pasta {@code lixeira} da mesa;
 * some sozinha depois de {@link #KEEP_DAYS} dias (ou quando passa de {@link #MAX_ITEMS} coisas, a mais velha sai).
 */
public final class TableTrash {
    private static final Log log = Log.of(TableTrash.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static final String SCENE = "cena";
    public static final String JOURNAL = "diario";
    public static final String MY_NOTE = "anotacao";
    public static final int KEEP_DAYS = 30;
    public static final int MAX_ITEMS = 60;
    private static final long KEEP_MS = KEEP_DAYS * 24L * 60 * 60 * 1000;

    /** Uma coisa na lixeira: o que era ({@link #SCENE}, {@link #JOURNAL} ou {@link #MY_NOTE}), o nome e quando saiu. */
    public record Item(String id, String kind, String name, long deletedAt) {
    }

    private final Path dir;
    private final Path index;

    public TableTrash(Path mesaRoot) {
        this.dir = mesaRoot.resolve("lixeira");
        this.index = dir.resolve("lixeira.json");
    }

    /** O que tem, da mais nova pra mais velha (ja tirando o que venceu). */
    public synchronized List<Item> list() {
        List<Item> items = purge(System.currentTimeMillis());
        items.sort(Comparator.comparingLong(Item::deletedAt).reversed());
        return items;
    }

    public synchronized Item putScene(String name, SceneModel scene) throws IOException {
        Item item = new Item(UUID.randomUUID().toString(), SCENE, name, System.currentTimeMillis());
        Files.createDirectories(dir);
        SceneStorage.save(scene, payload(item));
        add(item);
        return item;
    }

    /** Anotacao do diario do mestre ({@link #JOURNAL}) ou minha ({@link #MY_NOTE}). */
    public synchronized Item putNote(String kind, Handout h) throws IOException {
        Item item = new Item(UUID.randomUUID().toString(), kind, h.getTitle(), System.currentTimeMillis());
        Files.createDirectories(dir);
        AtomicFiles.writeString(payload(item), GSON.toJson(h));
        add(item);
        return item;
    }

    public SceneModel loadScene(Item item) throws IOException {
        return SceneStorage.load(payload(item));
    }

    public Handout loadNote(Item item) throws IOException {
        Handout h = GSON.fromJson(Files.readString(payload(item), StandardCharsets.UTF_8), Handout.class);
        if (h == null) throw new IOException("arquivo vazio");
        return h;
    }

    /** Tira da lixeira (depois de restaurar, ou "apagar de vez"). */
    public synchronized void remove(String id) {
        List<Item> items = read();
        items.removeIf(i -> {
            if (!i.id().equals(id)) return false;
            deletePayload(i);
            return true;
        });
        write(items);
    }

    public synchronized void empty() {
        for (Item i : read()) deletePayload(i);
        write(new ArrayList<>());
    }

    /** Joga fora o que venceu ou passou do limite; devolve o que ficou. */
    public synchronized List<Item> purge(long now) {
        List<Item> items = read();
        items.sort(Comparator.comparingLong(Item::deletedAt).reversed());
        List<Item> keep = new ArrayList<>();
        boolean changed = false;
        for (Item i : items) {
            if (keep.size() < MAX_ITEMS && now - i.deletedAt() <= KEEP_MS && Files.exists(payload(i))) {
                keep.add(i);
            } else {
                deletePayload(i);
                changed = true;
            }
        }
        if (changed) write(keep);
        return keep;
    }

    private void add(Item item) {
        List<Item> items = read();
        items.add(item);
        write(items);
        purge(item.deletedAt());
    }

    private Path payload(Item item) {
        // o id vem do proprio arquivo da lixeira; mesmo assim, so letras, numeros e traco no nome
        return dir.resolve(item.id().replaceAll("[^A-Za-z0-9-]", "_") + ".json");
    }

    private void deletePayload(Item item) {
        try {
            Files.deleteIfExists(payload(item));
        } catch (IOException ex) {
            log.warn("Não deu pra tirar da lixeira: " + ex.getMessage());
        }
    }

    private List<Item> read() {
        if (!Files.exists(index)) return new ArrayList<>();
        try {
            List<Item> list = GSON.fromJson(Files.readString(index, StandardCharsets.UTF_8),
                    new TypeToken<List<Item>>() { }.getType());
            if (list == null) return new ArrayList<>();
            list.removeIf(i -> i == null || i.id() == null || i.kind() == null);
            return new ArrayList<>(list);
        } catch (IOException | RuntimeException ex) {
            BrokenFiles.mark(index);
            log.warn("Não deu pra ler a lixeira: " + ex.getMessage());
            return new ArrayList<>();
        }
    }

    private void write(List<Item> items) {
        try {
            Files.createDirectories(dir);
            AtomicFiles.writeString(index, GSON.toJson(items));
        } catch (IOException ex) {
            log.warn("Não deu pra salvar a lixeira: " + ex.getMessage());
        }
    }
}
