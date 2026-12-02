package com.vttcaseiro.library;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.vttcaseiro.app.Log;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Atalhos de imagem do chat: {@code ::nome::} na mensagem manda a imagem guardada com esse nome (reacao, mapa, carta).
 * Ficam em {@code atalhos-imagem.json} na pasta da mesa, nesta maquina -- cada um tem os seus, como as macros. A imagem
 * em si fica no banco de imagens da mesa.
 */
public class ImageShortcuts {
    private static final Log log = Log.of(ImageShortcuts.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    static final String FILE = "atalhos-imagem.json";
    public static final int MAX = 200;
    private static final Pattern TOKEN = Pattern.compile("::([\\p{L}0-9_-]{1,30})::");

    /** Um atalho: nome (sem os ::) e a imagem. */
    public record Shortcut(String name, String assetId) {
    }

    /** O que sai da mensagem: a imagem do primeiro atalho conhecido e o texto sem ele. */
    public record Match(Shortcut shortcut, String rest) {
    }

    private final Path file;

    public ImageShortcuts(Path mesaRoot) {
        this.file = mesaRoot.resolve(FILE);
    }

    /** "Dragão Vermelho" -> "dragao-vermelho"; null se nao sobra nada. */
    public static String normalize(String name) {
        if (name == null) return null;
        String n = Normalizer.normalize(name.strip(), Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("^:+|:+$", "").replaceAll("[\\s]+", "-").replaceAll("[^a-z0-9_-]", "");
        if (n.length() > 30) n = n.substring(0, 30);
        return n.isEmpty() ? null : n;
    }

    public List<Shortcut> list() {
        if (!Files.isRegularFile(file)) return new ArrayList<>();
        try {
            List<Shortcut> raw = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                    new TypeToken<List<Shortcut>>() { }.getType());
            List<Shortcut> out = new ArrayList<>();
            if (raw == null) return out;
            for (Shortcut s : raw) {
                String n = s == null ? null : normalize(s.name());
                if (n != null && ImageAssetStore.isValidAssetId(s.assetId()) && out.stream().noneMatch(o -> o.name().equals(n))) {
                    out.add(new Shortcut(n, s.assetId()));
                }
            }
            return out;
        } catch (IOException | RuntimeException ex) {
            log.warn("atalhos de imagem ilegíveis (" + file + "): " + ex.getMessage());
            return new ArrayList<>();
        }
    }

    public Optional<Shortcut> find(String name) {
        String n = normalize(name);
        return n == null ? Optional.empty() : list().stream().filter(s -> s.name().equals(n)).findFirst();
    }

    /** Guarda (ou troca a imagem de) um atalho. @return o nome como ficou */
    public String put(String name, String assetId) throws IOException {
        String n = normalize(name);
        if (n == null) throw new IllegalArgumentException("Use letras, números, - ou _ no nome do atalho.");
        if (!ImageAssetStore.isValidAssetId(assetId)) throw new IllegalArgumentException("Imagem inválida.");
        List<Shortcut> all = list();
        all.removeIf(s -> s.name().equals(n));
        if (all.size() >= MAX) throw new IllegalArgumentException("Limite de " + MAX + " atalhos.");
        all.add(new Shortcut(n, assetId));
        all.sort(Comparator.comparing(Shortcut::name));
        write(all);
        return n;
    }

    public void remove(String name) throws IOException {
        String n = normalize(name);
        List<Shortcut> all = list();
        if (all.removeIf(s -> s.name().equals(n))) write(all);
    }

    private void write(List<Shortcut> all) throws IOException {
        Path tmp = file.resolveSibling(FILE + ".tmp");
        Files.writeString(tmp, GSON.toJson(all), StandardCharsets.UTF_8);
        Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    /** Primeiro {@code ::nome::} da mensagem que existe nestes atalhos; o texto volta sem ele. */
    public static Optional<Match> match(String text, List<Shortcut> shortcuts) {
        if (text == null || shortcuts == null || shortcuts.isEmpty() || !text.contains("::")) return Optional.empty();
        Matcher m = TOKEN.matcher(text);
        while (m.find()) {
            String n = normalize(m.group(1));
            for (Shortcut s : shortcuts) {
                if (s.name().equals(n)) {
                    String rest = (text.substring(0, m.start()) + " " + text.substring(m.end())).replaceAll("\\s+", " ").strip();
                    return Optional.of(new Match(s, rest));
                }
            }
        }
        return Optional.empty();
    }
}
