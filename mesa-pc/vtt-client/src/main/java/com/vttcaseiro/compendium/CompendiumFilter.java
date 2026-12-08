package com.vttcaseiro.compendium;

import java.util.List;
import java.util.function.BiPredicate;

/**
 * Filtros da busca do compendio: tipo, nivel e escola da magia, e classe
 * (a lista de magias da classe vem do criador de personagem). Campo null =
 * nao filtra por ele.
 */
public record CompendiumFilter(CompendiumEntryType type, Integer spellLevel, String school, String dndClass) {

    public static final CompendiumFilter NONE = new CompendiumFilter(null, null, null, null);

    public boolean isEmpty() {
        return type == null && spellLevel == null && blank(school) && blank(dndClass);
    }

    /** Nivel, escola ou classe so fazem sentido pra magia. */
    public boolean spellOnly() {
        return spellLevel != null || !blank(school) || !blank(dndClass);
    }

    /** classHasSpell(classe, nomeDaMagia). */
    public boolean matches(CompendiumEntry e, BiPredicate<String, String> classHasSpell) {
        if (type != null && e.getType() != type) return false;
        if (!spellOnly()) return true;
        if (e.getType() != CompendiumEntryType.SPELL) return false;
        if (spellLevel != null && !spellLevel.equals(e.getSpellLevel())) return false;
        if (!blank(school) && (e.getSpellSchool() == null || !e.getSpellSchool().equalsIgnoreCase(school))) return false;
        return blank(dndClass) || classHasSpell.test(dndClass, e.getName());
    }

    public List<CompendiumEntry> apply(List<CompendiumEntry> list, BiPredicate<String, String> classHasSpell) {
        if (isEmpty()) return list;
        return list.stream().filter(e -> matches(e, classHasSpell)).toList();
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
