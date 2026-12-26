package com.vttcaseiro.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.vttcaseiro.character.Ability;
import com.vttcaseiro.character.CharacterSheet;
import com.vttcaseiro.character.Resource;
import com.vttcaseiro.character.SpellSlots;
import com.vttcaseiro.content.Books;
import com.vttcaseiro.inventory.Currency;
import com.vttcaseiro.inventory.InventoryItem;
import com.vttcaseiro.inventory.ItemCategory;
import com.vttcaseiro.model.Condition;

import java.util.Map;
import java.util.Set;

/**
 * A ficha inteira no navegador: quais campos dele podem mudar (nunca o id, o dono, se esta escondida nem o modelo) e os
 * numeros prontos que a pagina mostra. O valor novo chega no mesmo formato da ficha salva.
 */
final class WebSheetEdit {
    private static final Set<String> TEXT = Set.of("playerName", "species", "className", "background", "subclass",
            "speed", "size", "weaponProficiencies", "toolProficiencies", "appearance", "age", "height", "weight", "eyes", "skin",
            "hair", "alignment", "personalityTraits", "ideals", "bonds", "flaws", "backstory", "concentratingOn", "initiativeDice");
    private static final Map<String, int[]> NUMBERS = Map.ofEntries(
            Map.entry("level", new int[]{1, 20}), Map.entry("strength", new int[]{1, 30}), Map.entry("dexterity", new int[]{1, 30}),
            Map.entry("constitution", new int[]{1, 30}), Map.entry("intelligence", new int[]{1, 30}),
            Map.entry("wisdom", new int[]{1, 30}), Map.entry("charisma", new int[]{1, 30}),
            Map.entry("hpMax", new int[]{0, 9999}), Map.entry("hpCurrent", new int[]{0, 9999}), Map.entry("hpTemp", new int[]{0, 9999}),
            Map.entry("armorClass", new int[]{0, 99}), Map.entry("experiencePoints", new int[]{0, 9_999_999}),
            Map.entry("initiativeBonus", new int[]{-20, 20}), Map.entry("exhaustionLevel", new int[]{0, 6}),
            Map.entry("deathSaveSuccesses", new int[]{0, 3}), Map.entry("deathSaveFailures", new int[]{0, 3}));
    private static final Set<String> FLAGS = Set.of("heroicInspiration", "shieldEquipped", "armorTrainingLight",
            "armorTrainingMedium", "armorTrainingHeavy", "armorTrainingShields");
    /** Listas e objetos que vao inteiros. */
    private static final Set<String> LISTS = Set.of("traits", "feats", "attacks", "spells", "resources", "languages", "conditions",
            "effects", "attunedItems", "damageResistances", "damageImmunities", "damageVulnerabilities",
            "savingThrowProficiencies", "skillProficiencies", "skillExpertise");
    private static final Set<String> OBJECTS = Set.of("inventory", "spellSlots");
    static final int MAX_TEXT = 50_000;
    static final int MAX_LIST = 500;
    /** Ficha inteira maior que isso nao entra (passaria do limite de linha de quem recebe). */
    static final int MAX_SHEET = 2_000_000;

    private WebSheetEdit() {
    }

    /** Copia da ficha com os campos de {@code set} trocados. @throws IllegalArgumentException campo ou valor que nao serve */
    static CharacterSheet apply(CharacterSheet sheet, JsonObject set) {
        JsonObject json = JsonParser.parseString(NetCodec.toJson(sheet)).getAsJsonObject();
        for (Map.Entry<String, JsonElement> e : set.entrySet()) {
            String field = e.getKey();
            JsonElement v = e.getValue();
            if (field.equals("name")) {
                String name = text(field, v).strip();
                if (name.isEmpty()) throw new IllegalArgumentException("o nome não pode ficar vazio.");
                json.addProperty("name", name.length() > 200 ? name.substring(0, 200) : name);
            } else if (TEXT.contains(field)) {
                String text = text(field, v);
                if (field.equals("subclass") && !text.equals(str(json.get("subclass")))) json.remove("subclassSource");
                if (text.isBlank()) json.remove(field);
                else json.addProperty(field, text);
            } else if (NUMBERS.containsKey(field)) {
                int[] range = NUMBERS.get(field);
                int n;
                try {
                    n = v.getAsInt();
                } catch (RuntimeException ex) {
                    throw new IllegalArgumentException("número inválido em " + field + ".");
                }
                json.addProperty(field, Math.max(range[0], Math.min(range[1], n)));
            } else if (FLAGS.contains(field)) {
                json.addProperty(field, v.isJsonPrimitive() && v.getAsBoolean());
            } else if (field.equals("spellcastingAbility")) {
                String a = v.isJsonNull() ? "" : v.getAsString();
                if (a.isBlank()) json.remove(field);
                else json.addProperty(field, Ability.valueOf(a).name());
            } else if (LISTS.contains(field)) {
                if (!v.isJsonArray() || v.getAsJsonArray().size() > MAX_LIST) throw new IllegalArgumentException("lista inválida em " + field + ".");
                for (JsonElement x : v.getAsJsonArray()) if (x.isJsonNull()) throw new IllegalArgumentException("item vazio em " + field + ".");
                json.add(field, v);
            } else if (OBJECTS.contains(field)) {
                if (!v.isJsonObject()) throw new IllegalArgumentException("valor inválido em " + field + ".");
                json.add(field, v);
            } else {
                throw new IllegalArgumentException("o campo " + field + " não muda pelo navegador.");
            }
        }
        if (json.toString().length() > MAX_SHEET) throw new IllegalArgumentException("a ficha ficou grande demais.");
        CharacterSheet out;
        try {
            out = NetCodec.fromJson(json.toString(), CharacterSheet.class);
            tidy(out);
            WebGateway.derived(out); // se a pagina nao conseguir mostrar, nao entra
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("valor que a ficha não entende.");
        }
        return out;
    }

    private static String spellType(String text) {
        if (text == null || text.isBlank()) return "";
        String t = text.strip();
        if (t.equalsIgnoreCase("cura") || t.equalsIgnoreCase("healing") || t.equalsIgnoreCase("curación")) return "healing";
        return java.util.Objects.requireNonNullElse(com.vttcaseiro.character.DamageTypes.find(t), "");
    }

    /** O Gson poe os valores direto nos campos: passa pelos limites de cada um. */
    private static void tidy(CharacterSheet s) {
        s.setHitDiceSpent(s.getHitDiceSpent()); // o nivel pode ter caido
        for (int lvl = SpellSlots.MIN_LEVEL; lvl <= SpellSlots.MAX_LEVEL; lvl++) {
            SpellSlots slots = s.getSpellSlots();
            int current = slots.getCurrent(lvl);
            slots.setMax(lvl, Math.max(0, Math.min(99, slots.getMax(lvl))));
            slots.setCurrent(lvl, Math.max(0, Math.min(slots.getMax(lvl), current)));
        }
        for (Resource r : s.getResources()) {
            int current = r.getCurrent();
            r.setMax(Math.max(0, Math.min(999, r.getMax())));
            r.setCurrent(current);
        }
        for (InventoryItem i : s.getInventory().getItems()) i.setQuantity(i.getQuantity());
        for (Currency c : Currency.values()) {
            if (s.getInventory().getMoney().get(c) < 0) throw new IllegalArgumentException("moeda negativa");
        }
        for (com.vttcaseiro.character.Attack a : s.getAttacks()) {
            java.util.List<com.vttcaseiro.character.Attack.ExtraDamage> extras = new java.util.ArrayList<>();
            for (var x : a.getExtraDamage()) {
                if (x == null || x.text().isEmpty()) continue;
                if (x.getDice().length() > 40 || x.getType().length() > 40) throw new IllegalArgumentException("dano extra");
                extras.add(x);
            }
            if (extras.size() > 10) throw new IllegalArgumentException("dano extra");
            a.setExtraDamage(extras);
        }
        for (com.vttcaseiro.character.PreparedSpell sp : s.getSpells()) {
            // a pagina manda o tipo em portugues ("fogo", "cura"): guarda a chave ("fire", "healing")
            sp.setDamageType(spellType(sp.getDamageType()));
            java.util.List<com.vttcaseiro.character.PreparedSpell.ExtraDamage> extras = new java.util.ArrayList<>();
            for (var x : sp.getExtraDamage()) {
                if (x == null || x.getDice().isBlank()) continue;
                if (x.getDice().length() > 40 || x.getDicePerLevel().length() > 40 || x.getDamageType().length() > 40) {
                    throw new IllegalArgumentException("dano da magia");
                }
                x.setDamageType(spellType(x.getDamageType()));
                if ("healing".equals(x.getDamageType())) x.setDamageType("");
                extras.add(x);
            }
            if (extras.size() > com.vttcaseiro.character.PreparedSpell.MAX_EXTRA_DAMAGE) throw new IllegalArgumentException("dano da magia");
            sp.setExtraDamage(extras);
        }
        s.getConditions().removeIf(c -> {
            try {
                Condition.valueOf(c);
                return false;
            } catch (IllegalArgumentException ex) {
                return true;
            }
        });
        // nome desconhecido vira null no Gson
        if (new java.util.HashSet<>(s.getSkillProficiencies()).contains(null)
                || new java.util.HashSet<>(s.getSavingThrowProficiencies()).contains(null)) throw new IllegalArgumentException("pericia");
        s.getSkillExpertise().retainAll(s.getSkillProficiencies());
    }

    /** Numeros e listas prontas, alem das contas de WebGateway.derived. */
    static void addDetails(JsonObject d, CharacterSheet s) {
        d.addProperty("subclassBook", Books.label(s.getSubclassSource()));
        d.addProperty("speed", s.speedWithExhaustion());
        d.addProperty("weight", Math.round(s.getInventory().getTotalWeightLb() * 10) / 10.0);
        d.addProperty("hpNow", s.hpNow());
        d.addProperty("dying", s.needsDeathSave());
        JsonArray dice = new JsonArray();
        s.hitDiceTotals().forEach((die, total) -> {
            JsonObject o = new JsonObject();
            o.addProperty("die", die);
            o.addProperty("total", total);
            o.addProperty("left", s.hitDiceRemainingOf(die));
            dice.add(o);
        });
        d.add("hitDice", dice);
        JsonObject money = new JsonObject();
        for (Currency c : Currency.values()) money.addProperty(c.name(), s.getInventory().getMoney().get(c));
        d.add("money", money);
        JsonArray kinds = new JsonArray();
        for (InventoryItem i : s.getInventory().getItems()) kinds.add(ItemCategory.of(i).icon);
        d.add("itemIcons", kinds);
    }

    static String abilityName(Ability a) {
        return switch (a) {
            case STRENGTH -> "Força";
            case DEXTERITY -> "Destreza";
            case CONSTITUTION -> "Constituição";
            case INTELLIGENCE -> "Inteligência";
            case WISDOM -> "Sabedoria";
            case CHARISMA -> "Carisma";
        };
    }

    private static String text(String field, JsonElement v) {
        if (v == null || v.isJsonNull()) return "";
        if (!v.isJsonPrimitive()) throw new IllegalArgumentException("texto inválido em " + field + ".");
        String s = v.getAsString();
        if (s.length() > MAX_TEXT) throw new IllegalArgumentException("texto grande demais em " + field + ".");
        return s;
    }

    private static String str(JsonElement e) {
        return e == null || e.isJsonNull() ? "" : e.getAsString();
    }
}
