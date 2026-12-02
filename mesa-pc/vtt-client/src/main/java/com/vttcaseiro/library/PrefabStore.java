package com.vttcaseiro.library;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.vttcaseiro.app.Log;
import com.vttcaseiro.model.Prefab;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Conjuntos prontos da mesa: um JSON por conjunto em {@code conjuntos/} na pasta da mesa. */
public class PrefabStore {
    private static final Log log = Log.of(PrefabStore.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    static final String FOLDER = "conjuntos";

    private final Path dir;

    public PrefabStore(Path mesaRoot) {
        this.dir = mesaRoot.resolve(FOLDER);
    }

    /** Nome de arquivo seguro (sem barra, ponto no comeco nem caractere proibido do Windows). */
    static String fileOf(String name) {
        String n = name == null ? "" : name.strip().replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "").replaceAll("^\\.+", "");
        if (n.length() > 60) n = n.substring(0, 60).strip();
        return n.isEmpty() ? null : n + ".json";
    }

    public List<String> names() {
        List<String> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) return out;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "*.json")) {
            for (Path f : files) out.add(f.getFileName().toString().replaceFirst("\\.json$", ""));
        } catch (IOException ex) {
            log.warn("conjuntos ilegíveis: " + ex.getMessage());
        }
        out.sort(String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    public Optional<Prefab> load(String name) {
        String f = fileOf(name);
        if (f == null || !Files.isRegularFile(dir.resolve(f))) return Optional.empty();
        try {
            Prefab p = GSON.fromJson(Files.readString(dir.resolve(f), StandardCharsets.UTF_8), Prefab.class);
            if (p == null) return Optional.empty();
            p.setName(name);
            p.getObjects().removeIf(o -> o == null || !ImageAssetStore.isValidAssetId(o.getAssetId()));
            p.getWalls().removeIf(java.util.Objects::isNull);
            p.getLights().removeIf(java.util.Objects::isNull);
            p.getObjects().forEach(com.vttcaseiro.model.MapObject::sanitize);
            p.getLights().forEach(com.vttcaseiro.model.MapLight::sanitize);
            return Optional.of(p);
        } catch (IOException | RuntimeException ex) {
            log.warn("conjunto ilegível (" + f + "): " + ex.getMessage());
            return Optional.empty();
        }
    }

    /** @return o nome como ficou guardado */
    public String save(String name, Prefab p) throws IOException {
        String f = fileOf(name);
        if (f == null) throw new IllegalArgumentException("Dê um nome ao conjunto.");
        if (p.parts() == 0) throw new IllegalArgumentException("Nada dentro da área: objetos, paredes, portas ou luzes.");
        if (p.parts() > Prefab.MAX_PARTS) throw new IllegalArgumentException("Peças demais (até " + Prefab.MAX_PARTS + ").");
        Files.createDirectories(dir);
        Path tmp = dir.resolve(f + ".tmp");
        Files.writeString(tmp, GSON.toJson(p), StandardCharsets.UTF_8);
        Files.move(tmp, dir.resolve(f), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        return f.replaceFirst("\\.json$", "");
    }

    public void delete(String name) throws IOException {
        String f = fileOf(name);
        if (f != null) Files.deleteIfExists(dir.resolve(f));
    }
}
