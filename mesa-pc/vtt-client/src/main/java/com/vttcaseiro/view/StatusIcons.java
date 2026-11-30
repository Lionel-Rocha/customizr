package com.vttcaseiro.view;

import com.vttcaseiro.app.Log;
import com.vttcaseiro.library.ImageAssetStore;
import com.vttcaseiro.model.Condition;
import com.vttcaseiro.net.StatusIconSet;
import javafx.scene.image.Image;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Imagens das condicoes e dos marcadores dos tokens. O programa NAO traz nenhuma: cada um importa o pacote que tem
 * (uma pasta ou um .zip com PNGs: "Blind.png", "Flying.png"...). Elas ficam so neste computador e, quando o mestre
 * abre a mesa, vao pros jogadores dele como qualquer imagem da mesa. Sem imagem, vale a bolinha com letras.
 */
public final class StatusIcons {
    private static final Log log = Log.of(StatusIcons.class);
    static final long MAX_FILE = 1024 * 1024;

    /** As deste computador: nome -> arquivo (null = ainda nao leu a pasta). */
    private static Map<String, Path> local;
    /** As da mesa onde estou (o mestre mandou): nome -> id da imagem. */
    private static Map<String, String> table = Map.of();
    private static ImageAssetStore tableImages;
    private static final Map<String, Image> cache = new HashMap<>();

    private StatusIcons() {
    }

    public static Path folder() {
        return Path.of(System.getProperty("user.home"), ".vttcaseiro", "condicoes");
    }

    /** Icone da condicao oficial no pacote (os nomes dos arquivos sao em ingles). */
    public static String nameFor(Condition c) {
        return c == Condition.BLINDED ? "Blind" : c.name().charAt(0) + c.name().substring(1).toLowerCase(Locale.ROOT);
    }

    /** Icones da mesa atual (vazio = so os deste computador). */
    public static synchronized void setTable(Map<String, String> icons, ImageAssetStore images) {
        table = icons == null ? Map.of() : Map.copyOf(icons);
        tableImages = images;
        cache.clear();
    }

    /** Uma imagem chegou pela rede: e de algum icone? (entao os tokens precisam ser redesenhados) */
    public static synchronized boolean arrived(String assetId) {
        boolean mine = table.containsValue(assetId);
        if (mine) cache.clear();
        return mine;
    }

    /** A imagem do icone, ou null se nao tem. */
    public static synchronized Image get(String name) {
        if (name == null) return null;
        if (cache.containsKey(name)) return cache.get(name);
        Image img = null;
        try {
            byte[] bytes = null;
            String id = table.get(name);
            if (id != null && tableImages != null && tableImages.exists(id)) bytes = tableImages.read(id);
            else if (local().containsKey(name)) bytes = Files.readAllBytes(local().get(name));
            if (bytes != null) {
                Image read = new Image(new ByteArrayInputStream(bytes), 96, 96, true, true);
                if (!read.isError()) img = read;
            }
        } catch (IOException | RuntimeException ex) {
            log.warn("Icone " + name + " nao abriu: " + ex.getMessage());
        }
        cache.put(name, img);
        return img;
    }

    /** Marcadores que existem (os da mesa e os deste computador), fora os das condicoes oficiais. */
    public static synchronized List<String> markers() {
        TreeSet<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        names.addAll(table.keySet());
        names.addAll(local().keySet());
        for (Condition c : Condition.values()) names.remove(nameFor(c));
        return new ArrayList<>(names);
    }

    private static Map<String, Path> local() {
        if (local == null) local = read(folder());
        return local;
    }

    static Map<String, Path> read(Path folder) {
        Map<String, Path> out = new TreeMap<>();
        if (!Files.isDirectory(folder)) return out;
        try (Stream<Path> files = Files.list(folder)) {
            files.filter(Files::isRegularFile).forEach(p -> {
                String name = iconName(p.getFileName().toString());
                if (name != null && out.size() < StatusIconSet.MAX) out.put(name, p);
            });
        } catch (IOException | java.io.UncheckedIOException ex) {
            log.warn("Pasta das condicoes: " + ex.getMessage());
        }
        return out;
    }

    /** "Held-Action.png" -> "Held-Action"; null se nao e um PNG com nome simples. */
    static String iconName(String file) {
        if (!file.toLowerCase(Locale.ROOT).endsWith(".png")) return null;
        String name = file.substring(0, file.length() - 4).strip();
        return StatusIconSet.validName(name) ? name : null;
    }

    /** Importa os PNGs de uma pasta (e das pastas dentro dela) ou de um .zip. Devolve quantos entraram. */
    public static int importFrom(Path source) throws IOException {
        int n = importFrom(source, folder());
        synchronized (StatusIcons.class) {
            local = null;
            cache.clear();
        }
        return n;
    }

    static int importFrom(Path source, Path target) throws IOException {
        Map<String, byte[]> found = new LinkedHashMap<>();
        if (Files.isDirectory(source)) {
            List<Path> files;
            try (Stream<Path> walk = Files.walk(source, 5)) {
                files = walk.filter(Files::isRegularFile).limit(2000).toList();
            } catch (java.io.UncheckedIOException ex) {
                throw ex.getCause();
            }
            for (Path p : files) {
                String name = iconName(p.getFileName().toString());
                if (name != null && Files.size(p) <= MAX_FILE) add(found, name, Files.readAllBytes(p));
            }
        } else {
            try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(source))) {
                int seen = 0;
                for (ZipEntry e = zip.getNextEntry(); e != null && seen < 2000; e = zip.getNextEntry(), seen++) {
                    if (e.isDirectory()) continue;
                    // so o nome do arquivo: a pasta de dentro do zip nao decide onde ele vai parar
                    String file = e.getName().replace('\\', '/');
                    String name = iconName(file.substring(file.lastIndexOf('/') + 1));
                    if (name == null) continue;
                    byte[] bytes = zip.readNBytes((int) MAX_FILE + 1);
                    if (bytes.length <= MAX_FILE) add(found, name, bytes);
                }
            }
        }
        if (found.isEmpty()) return 0;
        Files.createDirectories(target);
        for (Map.Entry<String, byte[]> e : found.entrySet()) {
            com.vttcaseiro.library.AtomicFiles.writeBytes(target.resolve(e.getKey() + ".png"), e.getValue());
        }
        return found.size();
    }

    private static void add(Map<String, byte[]> found, String name, byte[] bytes) {
        boolean png = bytes.length > 8 && (bytes[0] & 0xff) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G';
        if (png && found.size() < StatusIconSet.MAX) found.put(name, bytes);
    }

    /** Guarda as deste computador entre as imagens da mesa, pra mandar pros jogadores: nome -> id. */
    public static synchronized Map<String, String> publish(ImageAssetStore store) {
        Map<String, String> out = new LinkedHashMap<>();
        if (store == null) return out;
        for (Map.Entry<String, Path> e : local().entrySet()) {
            try (InputStream in = Files.newInputStream(e.getValue())) {
                out.put(e.getKey(), store.store(in.readNBytes((int) MAX_FILE), e.getKey() + ".png"));
            } catch (IOException | RuntimeException ex) {
                log.warn("Icone " + e.getKey() + " nao foi pra mesa: " + ex.getMessage());
            }
        }
        return out;
    }

    /** Nome pra mostrar. Magias e features ficam em ingles, como no livro. */
    public static String label(String name) {
        String pt = LABELS.get(name);
        return pt != null ? pt : name.replace('-', ' ').replaceAll("([a-z])([A-Z0-9])", "$1 $2");
    }

    private static final Map<String, String> LABELS = Map.ofEntries(
            Map.entry("Aura", "Aura"), Map.entry("Banished", "Banido"), Map.entry("Burrowing", "Cavando"),
            Map.entry("Climbing", "Escalando"), Map.entry("Concentrating", "Concentrado"), Map.entry("Confused", "Confuso"),
            Map.entry("Cursed", "Amaldiçoado"), Map.entry("Dead", "Morto"), Map.entry("Drowning", "Afogando"),
            Map.entry("Dying", "Morrendo"), Map.entry("Encumbered", "Sobrecarregado"), Map.entry("Enlarged", "Aumentado"),
            Map.entry("Flying", "Voando"), Map.entry("Frozen", "Congelado"), Map.entry("Hidden", "Escondido"),
            Map.entry("Inspiration", "Inspirado"), Map.entry("Marked", "Marcado"), Map.entry("On-Fire", "Em chamas"),
            Map.entry("Raging", "Rage"), Map.entry("Hasted", "Haste"), Map.entry("Blessed", "Bless"),
            Map.entry("Hexed", "Hex"), Map.entry("Shrunken", "Reduzido"), Map.entry("Silenced", "Silenciado"),
            Map.entry("Slowed", "Lento"), Map.entry("Stable", "Estável"), Map.entry("Suffocating", "Sufocando"),
            Map.entry("Warded", "Protegido"), Map.entry("Held-Action", "Ação preparada"),
            Map.entry("Up", "Seta pra cima"), Map.entry("Down", "Seta pra baixo"));
}
