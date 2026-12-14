package com.vttcaseiro.content;

import java.util.List;
import java.util.Map;

/** Nome do livro de cada sigla ("XGE" -> "Xanathar's Guide to Everything"), pra dizer de onde vem cada subclasse. */
public final class Books {
    private static final Map<String, String> NAMES = Map.ofEntries(
            Map.entry("XPHB", "Player's Handbook (2024)"),
            Map.entry("XDMG", "Dungeon Master's Guide (2024)"),
            Map.entry("PHB", "Player's Handbook (2014)"),
            Map.entry("DMG", "Dungeon Master's Guide (2014)"),
            Map.entry("SCAG", "Sword Coast Adventurer's Guide"),
            Map.entry("XGE", "Xanathar's Guide to Everything"),
            Map.entry("TCE", "Tasha's Cauldron of Everything"),
            Map.entry("GGR", "Guildmasters' Guide to Ravnica"),
            Map.entry("ERLW", "Eberron: Rising from the Last War"),
            Map.entry("EGW", "Explorer's Guide to Wildemount"),
            Map.entry("MOT", "Mythic Odysseys of Theros"),
            Map.entry("VRGR", "Van Richten's Guide to Ravenloft"),
            Map.entry("FTD", "Fizban's Treasury of Dragons"),
            Map.entry("SCC", "Strixhaven: A Curriculum of Chaos"),
            Map.entry("DSOTDQ", "Dragonlance: Shadow of the Dragon Queen"),
            Map.entry("BGG", "Bigby Presents: Glory of the Giants"),
            Map.entry("BMT", "The Book of Many Things"),
            Map.entry("AAG", "Astral Adventurer's Guide"),
            Map.entry("AI", "Acquisitions Incorporated"),
            Map.entry("PSA", "Plane Shift: Amonkhet"),
            Map.entry("PSK", "Plane Shift: Kaladesh"),
            Map.entry("PSX", "Plane Shift: Ixalan"),
            Map.entry("PSI", "Plane Shift: Innistrad"),
            Map.entry("PSZ", "Plane Shift: Zendikar"),
            Map.entry("PSD", "Plane Shift: Dominaria"),
            Map.entry("ABH", "Astarion's Book of Hungers"),
            Map.entry("FRAIF", "Forgotten Realms: Adventures in Faerûn"),
            Map.entry("FRHOF", "Forgotten Realms: Heroes of Faerûn"),
            Map.entry("NF", "Netheril's Fall"),
            Map.entry("LFL", "Lorwyn: First Light"),
            Map.entry("EFA", "Eberron: Forge of the Artificer"),
            Map.entry("RHW", "Ravenloft: The Horrors Within"),
            Map.entry("AU", "Arcana Unleashed"),
            Map.entry("WOW", "World of Warcraft"),
            Map.entry("SRD", "System Reference Document"));

    private Books() {
    }

    /** Nome do livro; sigla desconhecida volta como veio. null/vazio = "". */
    public static String name(String code) {
        if (code == null || code.isBlank()) return "";
        return NAMES.getOrDefault(code.strip().toUpperCase(java.util.Locale.ROOT), code.strip());
    }

    /** "Xanathar's Guide to Everything (XGE)"; sigla desconhecida = so ela. */
    public static String label(String code) {
        String n = name(code);
        return n.isEmpty() || n.equals(code.strip()) ? n : n + " (" + code.strip() + ")";
    }

    /** "Hexblade — Xanathar's Guide to Everything (XGE)". */
    public static String label(Subclass s) {
        String book = label(s.getSourceCode());
        return book.isEmpty() ? s.getName() : s.getName() + " — " + book;
    }

    /** Mesmas subclasses, juntas por livro (os de 2024 primeiro; dentro de cada livro, por nome). */
    public static List<Subclass> byBook(List<Subclass> subclasses) {
        java.util.Map<String, List<Subclass>> groups = new java.util.TreeMap<>(java.util.Comparator
                .comparing((String c) -> !c.startsWith("X") || c.equals("XGE")) // os de 2024 primeiro
                .thenComparing(c -> name(c), String.CASE_INSENSITIVE_ORDER).thenComparing(c -> c));
        for (Subclass s : subclasses) {
            groups.computeIfAbsent(s.getSourceCode() == null ? "" : s.getSourceCode(), k -> new java.util.ArrayList<>()).add(s);
        }
        List<Subclass> out = new java.util.ArrayList<>();
        for (List<Subclass> g : groups.values()) {
            g.sort(java.util.Comparator.comparing(x -> x.getName() == null ? "" : x.getName(), String.CASE_INSENSITIVE_ORDER));
            out.addAll(g);
        }
        return out;
    }
}
