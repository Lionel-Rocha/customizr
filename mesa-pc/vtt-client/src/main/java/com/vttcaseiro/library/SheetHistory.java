package com.vttcaseiro.library;

import com.vttcaseiro.app.Log;
import com.vttcaseiro.character.CharacterSheet;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.stream.Stream;

/**
 * Versoes antigas das fichas desta mesa, em {@code historico-fichas/<id da ficha>/<quando>.json}. A versao que esta no
 * disco e guardada ANTES de a nova entrar por cima (a ficha salva a cada mudanca, entao no maximo uma a cada
 * {@link #GAP_MS}, mais a primeira de cada vez que o programa abre e a de quando some muita coisa de uma vez).
 *
 * <p>Falha aqui nunca impede a ficha de ser salva.</p>
 */
public final class SheetHistory {
    public static final String DIR = "historico-fichas";
    static final long GAP_MS = 5 * 60_000L;
    /** Ficam as mais novas e, das outras, a ultima de cada dia. */
    static final int KEEP = 20;
    static final int KEEP_DAYS = 30;

    private static final Log log = Log.of(SheetHistory.class);

    /** Uma versao guardada. */
    public record Version(String sheetId, Path file, LocalDateTime when) {
    }

    /** Ficha que nao esta mais na mesa e a ultima versao dela. */
    public record Deleted(String name, Version version, CharacterSheet sheet) {
    }

    private final Path dir;
    private final Path sheetsDir;
    private final LongSupplier clock;
    /** Fichas que ja tiveram uma versao guardada desde que o programa abriu. */
    private final Set<String> keptNow = new HashSet<>();

    public SheetHistory(Path mesaRoot, Path sheetsDir) {
        this(mesaRoot, sheetsDir, System::currentTimeMillis);
    }

    SheetHistory(Path mesaRoot, Path sheetsDir, LongSupplier clock) {
        this.dir = mesaRoot.resolve(DIR);
        this.sheetsDir = sheetsDir;
        this.clock = clock;
    }

    /** Vai gravar {@code next} no lugar do arquivo {@code currentFile}: guarda a versao de antes, se precisar. */
    public synchronized void beforeSave(CharacterSheet next, String currentFile) {
        try {
            String old = read(currentFile);
            if (old == null) return;
            String now = LibraryStorage.characterToJson(next);
            if (old.equals(now)) return;
            List<Version> versions = versions(next.getId());
            boolean recent = !versions.isEmpty()
                    && Math.abs(clock.getAsLong() - stamp(versions.get(0).file())) < GAP_MS;
            boolean bigLoss = now.length() < old.length() * 0.7;
            if (recent && keptNow.contains(next.getId()) && !bigLoss) return;
            keep(next.getId(), old);
        } catch (IOException | RuntimeException ex) {
            log.warn("Nao deu pra guardar a versao anterior de " + next.getName() + ": " + ex.getMessage());
        }
    }

    /** Guarda agora o que esta no disco (antes de apagar a ficha ou de voltar pra outra versao). */
    public synchronized void keepNow(String sheetId, String currentFile) throws IOException {
        String old = read(currentFile);
        if (old != null) keep(sheetId, old);
    }

    /** Esquece a ficha (o mestre escondeu de quem esta neste computador). */
    public synchronized void forget(String sheetId) throws IOException {
        Path folder = folder(sheetId);
        keptNow.remove(sheetId);
        if (folder == null || !Files.isDirectory(folder)) return;
        try (Stream<Path> files = Files.list(folder)) {
            for (Path f : files.toList()) Files.deleteIfExists(f);
        }
        Files.deleteIfExists(folder);
    }

    /** Versoes da ficha, da mais nova pra mais velha. */
    public synchronized List<Version> versions(String sheetId) {
        Path folder = folder(sheetId);
        if (folder == null || !Files.isDirectory(folder)) return List.of();
        try (Stream<Path> files = Files.list(folder)) {
            return files.filter(f -> f.getFileName().toString().matches("\\d{10,16}\\.json"))
                    .sorted(Comparator.comparingLong(SheetHistory::stamp).reversed())
                    .map(f -> new Version(sheetId, f, dateOf(stamp(f)))).toList();
        } catch (IOException ex) {
            log.warn("Nao deu pra listar o historico: " + ex.getMessage());
            return List.of();
        }
    }

    /** @throws IOException versao ilegivel, ou de outra ficha */
    public CharacterSheet load(Version version) throws IOException {
        CharacterSheet sheet;
        try {
            sheet = LibraryStorage.parseCharacterJson(Files.readString(version.file(), StandardCharsets.UTF_8));
        } catch (RuntimeException ex) {
            throw new IOException("Esta versão não abre (arquivo danificado).", ex);
        }
        if (!version.sheetId().equals(sheet.getId())) throw new IOException("Esta versão é de outra ficha.");
        return sheet;
    }

    /** Fichas com historico que nao estao mais na mesa, da apagada por ultimo pra mais antiga. */
    public synchronized List<Deleted> deleted(Collection<String> existingIds) {
        if (!Files.isDirectory(dir)) return List.of();
        List<Deleted> out = new ArrayList<>();
        try (Stream<Path> folders = Files.list(dir)) {
            for (Path folder : folders.filter(Files::isDirectory).toList()) {
                String id = folder.getFileName().toString();
                if (existingIds.contains(id)) continue;
                for (Version v : versions(id)) { // a mais nova que abre
                    try {
                        CharacterSheet sheet = load(v);
                        out.add(new Deleted(sheet.getName(), v, sheet));
                        break;
                    } catch (IOException ex) {
                        log.warn("Versao ignorada: " + ex.getMessage());
                    }
                }
            }
        } catch (IOException ex) {
            log.warn("Nao deu pra listar as fichas apagadas: " + ex.getMessage());
        }
        out.sort(Comparator.comparing((Deleted d) -> d.version().when()).reversed());
        return out;
    }

    /**
     * O que muda na ficha se voltar de {@code current} pra {@code old} ("Nível: 5 → 4", "Magias que voltam: Fireball").
     * Vazio = igual no que da pra mostrar em poucas linhas.
     */
    public static List<String> changes(CharacterSheet current, CharacterSheet old) {
        List<String> out = new ArrayList<>();
        Map<String, Function<CharacterSheet, Object>> fields = new LinkedHashMap<>();
        fields.put("Classe", CharacterSheet::getClassName);
        fields.put("Subclasse", CharacterSheet::subclassWithBook);
        fields.put("Nível", CharacterSheet::getLevel);
        fields.put("Espécie", CharacterSheet::getSpecies);
        fields.put("Antecedente", CharacterSheet::getBackground);
        fields.put("PV", CharacterSheet::getHpCurrent);
        fields.put("PV máximos", CharacterSheet::getHpMax);
        fields.put("CA", CharacterSheet::getArmorClass);
        fields.put("FOR", CharacterSheet::getStrength);
        fields.put("DES", CharacterSheet::getDexterity);
        fields.put("CON", CharacterSheet::getConstitution);
        fields.put("INT", CharacterSheet::getIntelligence);
        fields.put("SAB", CharacterSheet::getWisdom);
        fields.put("CAR", CharacterSheet::getCharisma);
        fields.put("XP", CharacterSheet::getExperiencePoints);
        fields.forEach((label, get) -> {
            Object a = get.apply(current), b = get.apply(old);
            if (!Objects.equals(blank(a), blank(b))) out.add(label + ": " + shown(a) + " → " + shown(b));
        });
        compare(out, "Características", current.getTraits(), old.getTraits(), t -> t.getName());
        compare(out, "Talentos", current.getFeats(), old.getFeats(), f -> f.getName());
        compare(out, "Magias", current.getSpells(), old.getSpells(), s -> s.getName());
        compare(out, "Ataques", current.getAttacks(), old.getAttacks(), a -> a.getName());
        compare(out, "Itens", current.getInventory().getItems(), old.getInventory().getItems(),
                i -> i.getName() + (i.getQuantity() == 1 ? "" : " x" + i.getQuantity()));
        return out;
    }

    private static <T> void compare(List<String> out, String label, List<T> current, List<T> old, Function<T, String> name) {
        List<String> a = names(current, name), b = names(old, name);
        List<String> back = new ArrayList<>(b);
        a.forEach(back::remove);
        List<String> gone = new ArrayList<>(a);
        b.forEach(gone::remove);
        if (!back.isEmpty()) out.add(label + " que voltam: " + some(back));
        if (!gone.isEmpty()) out.add(label + " que saem: " + some(gone));
    }

    private static <T> List<String> names(List<T> list, Function<T, String> name) {
        List<String> out = new ArrayList<>();
        if (list != null) for (T t : list) if (t != null) out.add(String.valueOf(name.apply(t)));
        return out;
    }

    private static String some(List<String> names) {
        int max = 6;
        return names.size() <= max ? String.join(", ", names)
                : String.join(", ", names.subList(0, max)) + " e mais " + (names.size() - max);
    }

    private static Object blank(Object o) {
        return o instanceof String s && s.isBlank() ? null : o;
    }

    private static String shown(Object o) {
        return blank(o) == null ? "vazio" : String.valueOf(o);
    }

    // ------------------------------------------------------------------ arquivos

    private String read(String currentFile) throws IOException {
        if (currentFile == null) return null;
        Path file = sheetsDir.resolve(LibraryStorage.safeFileName(currentFile) + ".json");
        return Files.isRegularFile(file) ? Files.readString(file, StandardCharsets.UTF_8) : null;
    }

    private void keep(String sheetId, String json) throws IOException {
        Path folder = folder(sheetId);
        if (folder == null) return;
        List<Version> versions = versions(sheetId);
        if (!versions.isEmpty() && json.equals(Files.readString(versions.get(0).file(), StandardCharsets.UTF_8))) {
            keptNow.add(sheetId);
            return; // ja e a ultima guardada
        }
        Files.createDirectories(folder);
        long when = clock.getAsLong();
        // o relogio do computador pode ter voltado: a nova continua sendo a mais nova
        if (!versions.isEmpty()) when = Math.max(when, stamp(versions.get(0).file()) + 1);
        AtomicFiles.writeString(folder.resolve(when + ".json"), json);
        keptNow.add(sheetId);
        prune(sheetId);
    }

    private void prune(String sheetId) throws IOException {
        LocalDate oldest = dateOf(clock.getAsLong()).toLocalDate().minusDays(KEEP_DAYS);
        Set<LocalDate> days = new HashSet<>();
        int n = 0;
        for (Version v : versions(sheetId)) {
            LocalDate day = v.when().toLocalDate();
            boolean lastOfDay = days.add(day);
            if (n++ < KEEP || lastOfDay && !day.isBefore(oldest)) continue;
            Files.deleteIfExists(v.file());
        }
    }

    /** Pasta da ficha; null se o id nao serve pra nome de pasta (o id pode ter vindo da rede). */
    private Path folder(String sheetId) {
        return sheetId != null && sheetId.matches("[A-Za-z0-9_-]{1,80}") ? dir.resolve(sheetId) : null;
    }

    private static long stamp(Path file) {
        String name = file.getFileName().toString();
        return Long.parseLong(name.substring(0, name.length() - ".json".length()));
    }

    private static LocalDateTime dateOf(long millis) {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault());
    }
}
