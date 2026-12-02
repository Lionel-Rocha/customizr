package com.vttcaseiro.library;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.vttcaseiro.app.Log;
import com.vttcaseiro.model.GridSettings;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Grade que o mestre escolheu pras cenas novas desta mesa (tipo, tamanho da casa, pes por casa e se aparece). Fica em
 * {@code grade-padrao.json} na pasta da mesa. Vale pras cenas criadas de uma imagem; mapas importados com grade
 * propria (Dungeondraft, Watabou, Azgaar) continuam com a deles.
 */
public class GridDefaults {
    private static final Log log = Log.of(GridDefaults.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    static final String FILE = "grade-padrao.json";

    private static class Saved {
        String type;
        double cellSize;
        double feetPerCell;
        boolean visible = true;
    }

    private final Path file;

    public GridDefaults(Path mesaRoot) {
        this.file = mesaRoot.resolve(FILE);
    }

    /** A grade guardada (so os campos que valem pra qualquer cena), ou vazio se nao ha. */
    public Optional<GridSettings> load() {
        if (!Files.isRegularFile(file)) return Optional.empty();
        try {
            Saved s = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), Saved.class);
            if (s == null || !(s.cellSize >= 10) || !(s.feetPerCell > 0)) return Optional.empty();
            GridSettings g = new GridSettings();
            g.setType(s.type);
            g.setCellSize(s.cellSize);
            g.setFeetPerCell(s.feetPerCell);
            g.setVisible(s.visible);
            return Optional.of(g);
        } catch (IOException | RuntimeException ex) {
            log.warn("grade padrão ilegível (" + file + "): " + ex.getMessage());
            return Optional.empty();
        }
    }

    public void save(GridSettings g) throws IOException {
        Saved s = new Saved();
        s.type = g.getType();
        s.cellSize = g.getCellSize();
        s.feetPerCell = g.getFeetPerCell();
        s.visible = g.isVisible();
        Path tmp = file.resolveSibling(FILE + ".tmp");
        Files.writeString(tmp, GSON.toJson(s), StandardCharsets.UTF_8);
        Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    public void clear() throws IOException {
        Files.deleteIfExists(file);
    }

    /** Copia a grade guardada pra uma cena nova (se houver). @return se aplicou */
    public boolean applyTo(GridSettings target) {
        Optional<GridSettings> g = load();
        if (g.isEmpty() || target == null) return false;
        target.setType(g.get().getType());
        target.setCellSize(g.get().getCellSize());
        target.setFeetPerCell(g.get().getFeetPerCell());
        target.setVisible(g.get().isVisible());
        return true;
    }

    /** "Quadrada, casa de 70 px, 5 pés" pra mostrar na tela. */
    public static String describe(GridSettings g) {
        String type = g.isHex() ? "Hexagonal" : g.isGridless() ? "Sem grade" : "Quadrada";
        double f = g.getFeetPerCell();
        String feet = f == Math.floor(f) ? String.valueOf((long) f) : String.valueOf(f);
        return type + ", casa de " + Math.round(g.getCellSize()) + " px, " + feet + " pés por casa"
                + (g.isVisible() ? "" : ", grade escondida");
    }
}
