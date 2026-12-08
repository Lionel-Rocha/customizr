package com.vttcaseiro.library;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.vttcaseiro.app.Log;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Modelos de anotacao do diario: os prontos (PdM, lugar, pista, sessao) e os que a pessoa salvou. Os dela ficam em
 * {@code ~/.vttcaseiro/modelos/anotacoes.json} (valem em todas as mesas e vao junto em "levar pra outro computador").
 */
public class NoteTemplateStore {
    private static final Log log = Log.of(NoteTemplateStore.class);
    private static final Gson GSON = new Gson();
    public static final int MAX_TEMPLATES = 60;

    /** Um modelo: nome, texto que ja vem escrito e etiquetas. {@code builtIn} = pronto (nao apaga). */
    public record Template(String name, String text, List<String> tags, boolean builtIn) {
    }

    public static final List<Template> BUILT_IN = List.of(
            new Template("PdM", "Aparência:\n\nO que quer:\n\nO que sabe:\n\nOnde está:\n\nComo fala:\n", List.of("pdm"), true),
            new Template("Lugar", "Como é:\n\nQuem está lá:\n\nO que tem pra achar:\n\nSegredos:\n", List.of("lugar"), true),
            new Template("Pista", "O que é:\n\nOnde foi achada:\n\nAponta pra:\n", List.of("pista"), true),
            new Template("Sessão", "Data:\n\nO que aconteceu:\n\nPendências:\n\nPróxima vez:\n", List.of("sessão"), true),
            new Template("Facção", "Quem lidera:\n\nO que quer:\n\nAliados e inimigos:\n\nComo vê o grupo:\n", List.of("facção"), true),
            new Template("Item", "Aparência:\n\nO que faz:\n\nDe onde veio:\n", List.of("item"), true));

    private final Path file;

    public NoteTemplateStore(Path file) {
        this.file = file;
    }

    /** Os prontos e depois os meus. */
    public List<Template> all() {
        List<Template> out = new ArrayList<>(BUILT_IN);
        out.addAll(mine());
        return out;
    }

    /** So os que eu salvei. */
    public List<Template> mine() {
        List<Template> out = new ArrayList<>();
        if (file == null || !Files.isRegularFile(file)) return out;
        try {
            List<Template> read = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                    new TypeToken<List<Template>>() { }.getType());
            if (read != null) {
                for (Template t : read) {
                    if (t == null || t.name() == null || t.name().isBlank() || out.size() >= MAX_TEMPLATES) continue;
                    out.add(new Template(t.name().strip(), t.text() == null ? "" : t.text(),
                            t.tags() == null ? List.of() : t.tags(), false));
                }
            }
        } catch (IOException | RuntimeException ex) {
            log.warn("Não li os modelos de anotação: " + ex.getMessage());
        }
        return out;
    }

    /** Salva (ou troca, se ja tem um com esse nome) um modelo meu. */
    public void save(String name, String text, List<String> tags) throws IOException {
        String n = name == null ? "" : name.strip();
        if (n.isEmpty()) throw new IOException("O modelo precisa de um nome.");
        for (Template b : BUILT_IN) {
            if (b.name().equalsIgnoreCase(n)) throw new IOException("\"" + b.name() + "\" é um modelo pronto: escolha outro nome.");
        }
        List<Template> list = mine();
        list.removeIf(t -> t.name().equalsIgnoreCase(n));
        if (list.size() >= MAX_TEMPLATES) throw new IOException("Já tem " + MAX_TEMPLATES + " modelos: apague algum antes.");
        list.add(new Template(n, text == null ? "" : text, tags == null ? List.of() : List.copyOf(tags), false));
        write(list);
    }

    public void delete(String name) throws IOException {
        List<Template> list = mine();
        if (list.removeIf(t -> t.name().equalsIgnoreCase(name))) write(list);
    }

    private void write(List<Template> list) throws IOException {
        Files.createDirectories(file.getParent());
        AtomicFiles.writeString(file, GSON.toJson(list));
    }
}
