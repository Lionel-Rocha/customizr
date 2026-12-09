package com.vttcaseiro.inventory;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

/**
 * Tipo de item do inventario (pra separar e filtrar na ficha). Item sem tipo escolhido ganha um palpite pelo nome
 * (portugues e ingles: "Longsword", "Poção de Cura"...), entao fichas antigas ja aparecem separadas.
 */
public enum ItemCategory {
    WEAPON("arma", "⚔", "Arma"),
    ARMOR("armadura", "🛡", "Armadura e escudo"),
    CONSUMABLE("consumivel", "🧪", "Consumível (poção, pergaminho, munição)"),
    MAGIC("magico", "✨", "Item mágico"),
    TOOL("ferramenta", "🔧", "Ferramenta e kit"),
    TREASURE("tesouro", "💎", "Tesouro e joia"),
    GEAR("outro", "🎒", "Equipamento geral");

    public final String key;
    public final String icon;
    public final String label;

    ItemCategory(String key, String icon, String label) {
        this.key = key;
        this.icon = icon;
        this.label = label;
    }

    public static ItemCategory fromKey(String key) {
        if (key == null) return null;
        for (ItemCategory c : values()) if (c.key.equals(key)) return c;
        return null;
    }

    /** O tipo do item: o escolhido, ou o palpite pelo nome. */
    public static ItemCategory of(InventoryItem item) {
        if (item == null) return GEAR;
        ItemCategory chosen = fromKey(item.getCategory());
        return chosen != null ? chosen : guess(item.getName());
    }

    private static final List<String> MAGIC_WORDS = List.of("+1", "+2", "+3", "of ", "magic", "magico", "magica", "encantad",
            "ring", "anel", "wand", "varinha", "staff of", "cajado d", "rod of", "bastao d", "amulet", "amuleto", "cloak of",
            "manto d", "boots of", "botas d", "bag of holding", "bolsa devoradora");
    private static final List<String> CONSUMABLE_WORDS = List.of("potion", "pocao", "elixir", "scroll", "pergaminho", "oil of",
            "oleo d", "arrow", "flecha", "bolt", "virote", "bullet", "bala", "dart", "ration", "racao", "racoes", "antitoxin",
            "antitoxina", "holy water", "agua benta", "alchemist's fire", "fogo alquimico", "acid (vial)", "acido (frasco)");
    private static final List<String> ARMOR_WORDS = List.of("armor", "armour", "armadura", "shield", "escudo", "mail", "cota de",
            "plate", "placas", "brigandine", "leather", "couro", "breastplate", "peitoral", "helm", "elmo");
    private static final List<String> WEAPON_WORDS = List.of("longsword", "shortsword", "greatsword", "greataxe", "handaxe",
            "battleaxe", "longbow", "shortbow", "warhammer", "greatclub", "sword","espada", "axe", "machad", "bow", "arco", "crossbow",
            "besta", "dagger", "adaga", "mace", "maca", "hammer", "martelo", "spear", "lanca", "javelin", "azagaia", "dardo",
            "club", "clava", "porrete", "quarterstaff", "bordao", "rapier", "rapieira", "scimitar", "cimitarra", "halberd",
            "alabarda", "glaive", "pike", "pique", "trident", "tridente", "whip", "chicote", "flail", "mangual",
            "maul", "malho", "morningstar", "maca-estrela", "sickle", "foice", "sling", "funda", "lance", "picareta de guerra",
            "war pick", "blowgun", "zarabatana", "net", "rede", "katana");
    private static final List<String> TOOL_WORDS = List.of("tools", "ferramenta", "kit", "supplies", "suprimentos", "instrument",
            "instrumento", "lute", "alaude", "flute", "flauta", "drum", "tambor", "set", "jogo de", "thieves'", "ladrao",
            "herbalism", "herbalismo", "navigator", "navegador", "disguise", "disfarce", "forgery", "falsificacao");
    private static final List<String> TREASURE_WORDS = List.of("gem", "gema", "jewel", "joia", "ruby", "rubi", "diamond",
            "diamante", "emerald", "esmeralda", "sapphire", "safira", "pearl", "perola", "gold bar", "barra de ouro", "crown",
            "coroa", "art object", "obra de arte", "idol", "idolo", "chalice", "calice");

    private static final java.util.regex.Pattern MARKS = java.util.regex.Pattern.compile("\\p{M}");

    /** Palpite pelo nome (sem acento, minusculo). Nada bate: equipamento geral. */
    public static ItemCategory guess(String name) {
        if (name == null || name.isBlank()) return GEAR;
        String n = " " + MARKS.matcher(Normalizer.normalize(name, Normalizer.Form.NFD)).replaceAll("").toLowerCase(Locale.ROOT) + " ";
        if (has(n, CONSUMABLE_WORDS)) return CONSUMABLE;
        if (n.contains("ring mail") || n.contains("cota de aneis")) return ARMOR;
        if (has(n, MAGIC_WORDS) && !n.contains("leather") && !n.contains("couro")) return MAGIC;
        if (has(n, ARMOR_WORDS)) return ARMOR;
        if (has(n, WEAPON_WORDS)) return WEAPON;
        if (has(n, TOOL_WORDS)) return TOOL;
        if (has(n, TREASURE_WORDS)) return TREASURE;
        return GEAR;
    }

    private static boolean has(String text, List<String> words) {
        for (String w : words) {
            int i = text.indexOf(w);
            while (i >= 0) {
                boolean startOk = i == 0 || !Character.isLetter(text.charAt(i - 1));
                // palavra curta ("bow", "set", "gem") tem que acabar ali (ou no plural): nao pega "bowl", "setter"
                if (startOk && (w.length() > 4 || endsWord(text, i + w.length()))) return true; // comeco de palavra ("espada", "espadas"; nao "despadar")
                i = text.indexOf(w, i + 1);
            }
        }
        return false;
    }

    /** Em {@code e} a palavra acaba, ou vem so o plural ("s" / "es") e depois acaba. */
    private static boolean endsWord(String text, int e) {
        if (notLetterAt(text, e)) return true;
        if (text.charAt(e) == 'e' && e + 1 < text.length() && text.charAt(e + 1) == 's') return notLetterAt(text, e + 2);
        return text.charAt(e) == 's' && notLetterAt(text, e + 1);
    }

    private static boolean notLetterAt(String text, int i) {
        return i >= text.length() || !Character.isLetter(text.charAt(i));
    }
}
