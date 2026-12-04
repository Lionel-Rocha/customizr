package com.vttcaseiro.fivetools;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * No 5etools, muita entrada e so uma copia ({@code _copy}) de outra com algumas diferencas: monstros, itens, as
 * subclasses de 2014 nas classes de 2024... Aqui elas ficam completas antes de ir pros importadores (sem isso o monstro
 * entrava so com o nome e a subclasse, sem habilidades). Copia cuja base nao existe fica de fora.
 * <p>
 * Mesma logica do {@code FiveToolsCopies} do servidor do site (Jackson), aqui com Gson e com mais tipos de
 * {@code _mod} (os monstros usam muito: trocar palavra no texto, acrescentar acao...).
 */
public final class FiveToolsCopies {

    /** Campos que falam so da entrada original: nao passam pra copia, a nao ser que o {@code _preserve} peca. */
    private static final Set<String> NOT_COPIED = Set.of("page", "otherSources", "referenceSources", "srd", "srd52",
            "basicRules", "basicRules2024", "freeRules2024", "reprintedAs", "hasFluff", "hasFluffImages", "hasToken",
            "fluff", "_versions", "token", "tokenUrl");
    /** Na regra de 2024, a subclasse de 2014 comeca no nivel 3. */
    private static final int SUBCLASS_LEVEL_2024 = 3;

    /** Entradas prontas e as copias que ficaram de fora por falta da base. */
    public record Resolved(List<JsonObject> entries, List<JsonObject> missing) {}

    private FiveToolsCopies() {}

    /** Monstros, itens, especies...: chave nome + livro. */
    public static Resolved byNameAndSource(List<JsonObject> entries) {
        return new Copier(entries, FiveToolsCopies::itemKey).resolve(entries);
    }

    // ------------------------------------------------------------------ classes

    /** Um class-*.json com as copias montadas (o original nao muda). */
    public static JsonObject classes(JsonObject payload) {
        JsonObject out = payload.deepCopy();
        List<JsonObject> rawClasses = list(payload, "class");
        List<JsonObject> rawSubclasses = list(payload, "subclass");
        List<JsonObject> rawFeatures = list(payload, "subclassFeature");

        Copier classCopier = new Copier(rawClasses, FiveToolsCopies::itemKey);
        Resolved classes = classCopier.resolve(rawClasses);
        Resolved subclasses = new Copier(rawSubclasses, FiveToolsCopies::subclassKey).resolve(rawSubclasses);
        Resolved features = new Copier(rawFeatures, FiveToolsCopies::subclassFeatureKey).resolve(rawFeatures);

        // classe copiada: leva tambem as habilidades da classe de origem
        List<JsonObject> classFeatures = new ArrayList<>(list(out, "classFeature"));
        for (JsonObject copy : rawClasses) {
            JsonObject full = copy.has("_copy") ? classCopier.find(copy) : null;
            if (full == null) continue;
            if (full.has("classFeatures") && full.get("classFeatures").isJsonArray() && !full.getAsJsonArray("classFeatures").isEmpty()) {
                addCitedClassFeatures(full, list(payload, "classFeature"), classFeatures);
                continue;
            }
            JsonObject base = copy.getAsJsonObject("_copy");
            Set<String> have = new HashSet<>();
            for (JsonObject f : classFeatures) if (ofClass(f, text(copy, "name"), text(copy, "source"))) have.add(grantKey(f));
            for (JsonObject f : list(payload, "classFeature")) {
                if (!ofClass(f, text(base, "name"), text(base, "source")) || bool(f, "isClassFeatureVariant")
                        || !have.add(grantKey(f))) continue;
                JsonObject clone = f.deepCopy();
                clone.addProperty("classSource", text(copy, "source"));
                classFeatures.add(clone);
            }
        }

        // subclasse: as habilidades citadas na lista dela podem estar em outra classe ou subclasse
        Map<String, JsonObject> byKey = new HashMap<>();
        for (JsonObject f : features.entries()) byKey.putIfAbsent(subclassFeatureKey(f), f);
        Set<String> copies = new HashSet<>();
        for (JsonObject s : rawSubclasses) if (s.has("_copy")) copies.add(subclassKey(s));
        Set<String> classes2024 = new HashSet<>();
        for (JsonObject c : classes.entries()) if ("one".equals(text(c, "edition"))) classes2024.add(itemKey(c));
        List<JsonObject> subclassFeatures = new ArrayList<>(features.entries());
        for (JsonObject subclass : subclasses.entries()) {
            boolean moved = copies.contains(subclassKey(subclass))
                    && classes2024.contains(key(text(subclass, "className"), text(subclass, "classSource")));
            addCitedFeatures(subclass, moved ? SUBCLASS_LEVEL_2024 : 1, byKey, subclassFeatures);
        }

        out.add("class", array(classes.entries()));
        out.add("classFeature", array(classFeatures));
        out.add("subclass", array(subclasses.entries()));
        out.add("subclassFeature", array(subclassFeatures));
        return out;
    }

    private static void addCitedClassFeatures(JsonObject dndClass, List<JsonObject> original, List<JsonObject> features) {
        Map<String, JsonObject> byKey = new HashMap<>();
        for (JsonObject f : original) {
            byKey.putIfAbsent(key(text(f, "name"), text(f, "className"), text(f, "classSource"), text(f, "level"),
                    text(f, "source")), f);
        }
        Set<String> have = new HashSet<>();
        for (JsonObject f : features) if (ofClass(f, text(dndClass, "name"), text(dndClass, "source"))) have.add(grantKey(f));
        Deque<String> pending = references(dndClass.get("classFeatures"), "classFeature");
        Set<String> seen = new HashSet<>();
        while (!pending.isEmpty()) {
            String k = classReferenceKey(pending.poll());
            JsonObject cited = k == null || !seen.add(k) ? null : byKey.get(k);
            if (cited == null) continue;
            collectCited(cited.get("entries"), "refClassFeature", "classFeature", pending);
            if (ofClass(cited, text(dndClass, "name"), text(dndClass, "source")) || !have.add(grantKey(cited))) continue;
            JsonObject clone = cited.deepCopy();
            clone.addProperty("className", text(dndClass, "name"));
            clone.addProperty("classSource", text(dndClass, "source"));
            features.add(clone);
        }
    }

    private static void addCitedFeatures(JsonObject subclass, int minLevel, Map<String, JsonObject> byKey,
                                         List<JsonObject> features) {
        Set<String> have = new HashSet<>();
        for (JsonObject f : features) if (ofSubclass(f, subclass)) have.add(grantKey(f));
        Deque<String> pending = references(subclass.get("subclassFeatures"), "subclassFeature");
        Set<String> seen = new HashSet<>();
        while (!pending.isEmpty()) {
            String k = referenceKey(pending.poll());
            JsonObject cited = k == null || !seen.add(k) ? null : byKey.get(k);
            if (cited == null) continue;
            collectCited(cited.get("entries"), "refSubclassFeature", "subclassFeature", pending);
            if (ofSubclass(cited, subclass)) continue;
            JsonObject clone = cited.deepCopy();
            clone.addProperty("className", text(subclass, "className"));
            clone.addProperty("classSource", text(subclass, "classSource"));
            clone.addProperty("subclassShortName", text(subclass, "shortName"));
            clone.addProperty("subclassSource", text(subclass, "source"));
            clone.addProperty("level", Math.max(minLevel, intOf(cited, "level")));
            if (have.add(grantKey(clone))) features.add(clone);
        }
    }

    private static Deque<String> references(JsonElement list, String field) {
        Deque<String> out = new ArrayDeque<>();
        if (list == null || !list.isJsonArray()) return out;
        for (JsonElement ref : list.getAsJsonArray()) {
            String reference = ref.isJsonPrimitive() ? ref.getAsString()
                    : ref.isJsonObject() ? text(ref.getAsJsonObject(), field) : null;
            if (reference != null) out.add(reference);
        }
        return out;
    }

    /** Habilidades citadas dentro do texto de outra ({@code refClassFeature} e {@code refSubclassFeature}). */
    private static void collectCited(JsonElement node, String type, String field, Deque<String> pending) {
        if (node == null) return;
        if (node.isJsonObject()) {
            JsonObject o = node.getAsJsonObject();
            if (type.equals(text(o, "type")) && text(o, field) != null) pending.add(text(o, field));
            for (var e : o.entrySet()) collectCited(e.getValue(), type, field, pending);
        } else if (node.isJsonArray()) {
            for (JsonElement child : node.getAsJsonArray()) collectCited(child, type, field, pending);
        }
    }

    /** {@code nome|classe|fonte da classe|nivel|fonte}; fonte da classe vazia e o PHB. */
    private static String classReferenceKey(String reference) {
        String[] p = reference.split("\\|", -1);
        if (p.length < 4) return null;
        String classSource = p[2].isBlank() ? "PHB" : p[2];
        return key(p[0], p[1], classSource, p[3], p.length > 4 && !p[4].isBlank() ? p[4] : classSource);
    }

    /** {@code nome|classe|fonte da classe|subclasse|fonte da subclasse|nivel|fonte}; fonte vazia e o PHB. */
    private static String referenceKey(String reference) {
        String[] p = reference.split("\\|", -1);
        if (p.length < 6) return null;
        String subclassSource = p[4].isBlank() ? "PHB" : p[4];
        return key(p[0], p[1], p[2].isBlank() ? "PHB" : p[2], p[3], subclassSource, p[5],
                p.length > 6 && !p[6].isBlank() ? p[6] : subclassSource);
    }

    private static boolean ofClass(JsonObject feature, String name, String source) {
        return key(text(feature, "className"), text(feature, "classSource")).equals(key(name, source));
    }

    private static boolean ofSubclass(JsonObject feature, JsonObject subclass) {
        return key(text(feature, "className"), text(feature, "classSource"),
                text(feature, "subclassShortName"), text(feature, "subclassSource"))
                .equals(key(text(subclass, "className"), text(subclass, "classSource"),
                        text(subclass, "shortName"), text(subclass, "source")));
    }

    private static String grantKey(JsonObject feature) {
        return key(text(feature, "name"), text(feature, "source"), text(feature, "level"));
    }

    static String itemKey(JsonObject n) {
        return key(text(n, "name"), text(n, "source"));
    }

    private static String subclassKey(JsonObject n) {
        return key(text(n, "shortName"), text(n, "source"), text(n, "className"), text(n, "classSource"));
    }

    private static String subclassFeatureKey(JsonObject n) {
        return key(text(n, "name"), text(n, "className"), text(n, "classSource"), text(n, "subclassShortName"),
                text(n, "subclassSource"), text(n, "level"), text(n, "source"));
    }

    private static String key(String... parts) {
        List<String> clean = new ArrayList<>();
        for (String part : parts) clean.add(part == null ? "" : part.trim().toLowerCase(Locale.ROOT));
        return String.join("|", clean);
    }

    static String text(JsonObject node, String field) {
        JsonElement value = node == null ? null : node.get(field);
        return value == null || !value.isJsonPrimitive() ? null : value.getAsString();
    }

    private static boolean bool(JsonObject node, String field) {
        JsonElement v = node.get(field);
        return v != null && v.isJsonPrimitive() && v.getAsJsonPrimitive().isBoolean() && v.getAsBoolean();
    }

    private static int intOf(JsonObject node, String field) {
        try {
            JsonElement v = node.get(field);
            return v == null || !v.isJsonPrimitive() ? 0 : v.getAsInt();
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    static List<JsonObject> list(JsonObject root, String field) {
        List<JsonObject> out = new ArrayList<>();
        JsonElement value = root == null ? null : root.get(field);
        if (value != null && value.isJsonArray()) {
            for (JsonElement e : value.getAsJsonArray()) if (e.isJsonObject()) out.add(e.getAsJsonObject());
        }
        return out;
    }

    static JsonArray array(List<JsonObject> nodes) {
        JsonArray out = new JsonArray();
        nodes.forEach(out::add);
        return out;
    }

    /** Monta as copias de uma lista. Copia de copia tambem; em circulo conta como base que falta. */
    static final class Copier {
        private final Map<String, JsonObject> byKey = new HashMap<>();
        private final Function<JsonObject, String> keyOf;

        Copier(List<JsonObject> entries, Function<JsonObject, String> keyOf) {
            this.keyOf = keyOf;
            for (JsonObject entry : entries) byKey.putIfAbsent(keyOf.apply(entry), entry);
        }

        Resolved resolve(List<JsonObject> entries) {
            List<JsonObject> done = new ArrayList<>();
            List<JsonObject> missing = new ArrayList<>();
            for (JsonObject entry : entries) {
                JsonObject full = find(entry);
                if (full == null) missing.add(entry);
                else done.add(full);
            }
            return new Resolved(done, missing);
        }

        JsonObject find(JsonObject entry) {
            return find(entry, new HashSet<>());
        }

        private JsonObject find(JsonObject entry, Set<String> path) {
            if (!entry.has("_copy") || !entry.get("_copy").isJsonObject()) return entry;
            if (!path.add(keyOf.apply(entry))) return null;
            // a base e achada pelos campos do _copy; o que ele nao diz e igual ao da copia
            JsonObject target = entry.deepCopy();
            for (var field : entry.getAsJsonObject("_copy").entrySet()) target.add(field.getKey(), field.getValue());
            JsonObject base = byKey.get(keyOf.apply(target));
            JsonObject full = base == null ? null : find(base, path);
            return full == null ? null : merge(entry, full);
        }

        static JsonObject merge(JsonObject copy, JsonObject base) {
            JsonObject copyInfo = copy.getAsJsonObject("_copy");
            JsonObject preserve = copyInfo.has("_preserve") && copyInfo.get("_preserve").isJsonObject()
                    ? copyInfo.getAsJsonObject("_preserve") : new JsonObject();
            boolean all = bool(preserve, "*");
            JsonObject out = new JsonObject();
            for (var field : base.entrySet()) {
                if (all || !NOT_COPIED.contains(field.getKey()) || bool(preserve, field.getKey())) {
                    out.add(field.getKey(), field.getValue().deepCopy());
                }
            }
            for (var field : copy.entrySet()) {
                if (field.getKey().equals("_copy")) continue;
                if (field.getValue().isJsonNull()) out.remove(field.getKey()); // null tira o campo da base
                else out.add(field.getKey(), field.getValue().deepCopy());
            }
            if (copyInfo.has("_mod") && copyInfo.get("_mod").isJsonObject()) {
                for (var mod : copyInfo.getAsJsonObject("_mod").entrySet()) {
                    JsonElement v = mod.getValue();
                    if (v.isJsonPrimitive() && "remove".equals(v.getAsString())) {
                        out.remove(mod.getKey());
                    } else if (v.isJsonArray()) {
                        for (JsonElement change : v.getAsJsonArray()) {
                            if (change.isJsonObject()) apply(out, mod.getKey(), change.getAsJsonObject());
                        }
                    } else if (v.isJsonObject()) {
                        apply(out, mod.getKey(), v.getAsJsonObject());
                    }
                }
            }
            return out;
        }

        /** Uma mudanca do {@code _mod} num campo ({@code *} = em todos os textos). O que nao muda o texto e ignorado. */
        static void apply(JsonObject out, String field, JsonObject change) {
            String mode = text(change, "mode");
            if (mode == null) return;
            if ("replaceTxt".equals(mode)) {
                replaceText(out, field, change);
                return;
            }
            if ("*".equals(field)) return;
            JsonElement current = out.get(field);
            JsonArray items = itemsOf(change.get("items"));
            switch (mode) {
                case "appendArr", "appendIfNotExistsArr" -> {
                    JsonArray list = current != null && current.isJsonArray() ? current.getAsJsonArray() : new JsonArray();
                    for (JsonElement item : items) {
                        if ("appendIfNotExistsArr".equals(mode) && list.contains(item)) continue;
                        list.add(item.deepCopy());
                    }
                    out.add(field, list);
                }
                case "prependArr" -> {
                    JsonArray list = new JsonArray();
                    items.forEach(i -> list.add(i.deepCopy()));
                    if (current != null && current.isJsonArray()) current.getAsJsonArray().forEach(list::add);
                    out.add(field, list);
                }
                case "insertArr" -> {
                    if (current == null || !current.isJsonArray()) return;
                    int at = Math.max(0, Math.min(current.getAsJsonArray().size(), intOf(change, "index")));
                    JsonArray list = new JsonArray();
                    JsonArray old = current.getAsJsonArray();
                    for (int i = 0; i < old.size(); i++) {
                        if (i == at) items.forEach(it -> list.add(it.deepCopy()));
                        list.add(old.get(i));
                    }
                    if (at >= old.size()) items.forEach(it -> list.add(it.deepCopy()));
                    out.add(field, list);
                }
                case "removeArr" -> {
                    if (current == null || !current.isJsonArray()) return;
                    JsonArray names = itemsOf(change.has("names") ? change.get("names") : change.get("items"));
                    JsonArray list = new JsonArray();
                    for (JsonElement e : current.getAsJsonArray()) {
                        boolean gone = false;
                        for (JsonElement n : names) {
                            if (n.equals(e) || (n.isJsonPrimitive() && e.isJsonObject()
                                    && n.getAsString().equals(text(e.getAsJsonObject(), "name")))) {
                                gone = true;
                                break;
                            }
                        }
                        if (!gone) list.add(e);
                    }
                    out.add(field, list);
                }
                case "replaceArr", "replaceOrAppendArr" -> {
                    if (current == null || !current.isJsonArray()) {
                        if ("replaceOrAppendArr".equals(mode)) out.add(field, items.deepCopy());
                        return;
                    }
                    JsonElement target = change.get("replace");
                    JsonArray old = current.getAsJsonArray();
                    JsonArray list = new JsonArray();
                    boolean found = false;
                    for (int i = 0; i < old.size(); i++) {
                        if (!found && matches(target, old.get(i), i)) {
                            found = true;
                            items.forEach(it -> list.add(it.deepCopy()));
                        } else {
                            list.add(old.get(i));
                        }
                    }
                    if (!found && "replaceOrAppendArr".equals(mode)) items.forEach(it -> list.add(it.deepCopy()));
                    out.add(field, list);
                }
                default -> { } // scalarAddProp, addSpells...: mudam numeros do bloco; o texto da copia ja diz
            }
        }

        private static boolean matches(JsonElement target, JsonElement value, int index) {
            if (target == null) return false;
            if (target.isJsonPrimitive()) {
                String t = target.getAsString();
                return value.isJsonObject() ? t.equals(text(value.getAsJsonObject(), "name"))
                        : value.isJsonPrimitive() && t.equals(value.getAsString());
            }
            if (target.isJsonObject()) {
                JsonObject o = target.getAsJsonObject();
                if (o.has("index")) return intOf(o, "index") == index;
                if (o.has("regex") && value.isJsonPrimitive()) {
                    try {
                        return Pattern.compile(text(o, "regex")).matcher(value.getAsString()).find();
                    } catch (PatternSyntaxException ex) {
                        return false;
                    }
                }
            }
            return false;
        }

        private static JsonArray itemsOf(JsonElement items) {
            if (items == null || items.isJsonNull()) return new JsonArray();
            if (items.isJsonArray()) return items.getAsJsonArray();
            JsonArray one = new JsonArray();
            one.add(items);
            return one;
        }

        /** Troca palavras ({@code replace} -> {@code with}, expressao do JavaScript) nos textos do campo. */
        private static void replaceText(JsonObject out, String field, JsonObject change) {
            String from = text(change, "replace");
            String with = text(change, "with");
            if (from == null || with == null) return;
            String flags = text(change, "flags");
            Pattern p;
            try {
                p = Pattern.compile(from, flags != null && flags.contains("i") ? Pattern.CASE_INSENSITIVE : 0);
            } catch (PatternSyntaxException ex) {
                return;
            }
            // "$1" e "$&" do JavaScript viram "$1" e "$0"; qualquer outro "$" e letra mesmo
            String replacement = with.replace("\\", "\\\\").replace("$&", "$0").replaceAll("\\$(?![0-9])", "\\\\\\$");
            int groups = p.matcher("").groupCount();
            java.util.regex.Matcher refs = Pattern.compile("\\$(\\d)").matcher(replacement);
            while (refs.find()) if (Integer.parseInt(refs.group(1)) > groups) return; // pede um grupo que nao existe
            boolean onlyNames = "name".equals(text(change, "props")) || hasOnly(change.get("props"), "name");
            if ("*".equals(field)) {
                for (var e : new ArrayList<>(out.entrySet())) {
                    if (e.getKey().equals("name") || e.getKey().equals("source")) continue;
                    out.add(e.getKey(), replaceIn(e.getValue(), p, replacement, onlyNames));
                }
            } else if (out.has(field)) {
                out.add(field, replaceIn(out.get(field), p, replacement, onlyNames));
            }
        }

        private static boolean hasOnly(JsonElement props, String name) {
            if (props == null || !props.isJsonArray() || props.getAsJsonArray().size() != 1) return false;
            JsonElement only = props.getAsJsonArray().get(0);
            return only.isJsonPrimitive() && name.equals(only.getAsString());
        }

        private static JsonElement replaceIn(JsonElement e, Pattern p, String with, boolean onlyNames) {
            if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
                return onlyNames ? e : new JsonPrimitive(p.matcher(e.getAsString()).replaceAll(with));
            }
            if (e.isJsonArray()) {
                JsonArray out = new JsonArray();
                for (JsonElement c : e.getAsJsonArray()) out.add(replaceIn(c, p, with, onlyNames));
                return out;
            }
            if (e.isJsonObject()) {
                JsonObject out = new JsonObject();
                for (var f : e.getAsJsonObject().entrySet()) {
                    JsonElement v = f.getValue();
                    if (onlyNames) {
                        out.add(f.getKey(), f.getKey().equals("name") && v.isJsonPrimitive()
                                ? new JsonPrimitive(p.matcher(v.getAsString()).replaceAll(with))
                                : replaceIn(v, p, with, true));
                    } else if (f.getKey().equals("type") || f.getKey().equals("source")) {
                        out.add(f.getKey(), v);
                    } else {
                        out.add(f.getKey(), replaceIn(v, p, with, false));
                    }
                }
                return out;
            }
            return e;
        }
    }
}
