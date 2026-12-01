package top.customizr.system.service;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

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

/**
 * No 5etools, muita entrada e so uma copia ({@code _copy}) de outra com algumas diferencas: itens, as subclasses de
 * 2014 nas classes de 2024, as classes do WoW... Aqui elas ficam completas antes de ir pros importadores. Sem isso a
 * subclasse entrava sem habilidades e o item, sem raridade. Copia cuja base nao veio no arquivo fica de fora.
 */
final class FiveToolsCopies {

    /** Campos que falam so da entrada original: nao passam pra copia, a nao ser que o {@code _preserve} peca. */
    private static final Set<String> NOT_COPIED = Set.of("page", "otherSources", "referenceSources", "srd", "srd52",
            "basicRules", "basicRules2024", "freeRules2024", "reprintedAs", "hasFluff", "hasFluffImages", "hasToken",
            "fluff", "_versions");
    /** Na regra de 2024, a subclasse de 2014 comeca no nivel 3. */
    private static final int SUBCLASS_LEVEL_2024 = 3;

    /** Entradas prontas e as copias que ficaram de fora por falta da base. */
    record Resolved(List<JsonNode> entries, List<JsonNode> missing) {}

    record ResolvedClasses(ObjectNode payload, List<JsonNode> missing) {}

    private FiveToolsCopies() {}

    // ------------------------------------------------------------------ itens

    static Resolved items(List<JsonNode> entries) {
        Copier copier = new Copier(entries, FiveToolsCopies::itemKey);
        return copier.resolve(entries);
    }

    // ------------------------------------------------------------------ classes

    /** Devolve um arquivo novo (o original nao muda) so com entradas completas. */
    static ResolvedClasses classes(JsonNode payload) {
        ObjectNode out = JsonNodeFactory.instance.objectNode();
        for (var field : payload.properties()) {
            out.set(field.getKey(), field.getValue().deepCopy());
        }
        List<JsonNode> rawClasses = list(payload, "class");
        List<JsonNode> rawSubclasses = list(payload, "subclass");
        List<JsonNode> rawFeatures = list(payload, "subclassFeature");
        List<JsonNode> missing = new ArrayList<>();

        Copier classCopier = new Copier(rawClasses, FiveToolsCopies::itemKey);
        Resolved classes = classCopier.resolve(rawClasses);
        Resolved subclasses = new Copier(rawSubclasses, FiveToolsCopies::subclassKey).resolve(rawSubclasses);
        Resolved features = new Copier(rawFeatures, FiveToolsCopies::subclassFeatureKey).resolve(rawFeatures);
        missing.addAll(classes.missing());
        missing.addAll(subclasses.missing());
        missing.addAll(features.missing());

        // classe copiada: leva tambem as habilidades da classe de origem (as opcionais ficam so na original)
        List<JsonNode> classFeatures = new ArrayList<>(list(out, "classFeature"));
        for (JsonNode copy : rawClasses) {
            if (!copy.has("_copy") || classCopier.find(copy) == null) continue;
            Set<String> have = new HashSet<>();
            for (JsonNode f : classFeatures) {
                if (ofClass(f, text(copy, "name"), text(copy, "source"))) have.add(grantKey(f));
            }
            for (JsonNode f : list(payload, "classFeature")) {
                if (!ofClass(f, text(copy.path("_copy"), "name"), text(copy.path("_copy"), "source"))
                        || f.path("isClassFeatureVariant").asBoolean(false) || !have.add(grantKey(f))) continue;
                ObjectNode clone = (ObjectNode) f.deepCopy();
                clone.put("classSource", text(copy, "source"));
                classFeatures.add(clone);
            }
        }

        // subclasse: as habilidades citadas na lista dela podem estar em outra classe ou subclasse
        Map<String, JsonNode> byKey = new HashMap<>();
        for (JsonNode f : features.entries()) byKey.putIfAbsent(subclassFeatureKey(f), f);
        Set<String> copies = new HashSet<>();
        for (JsonNode s : rawSubclasses) if (s.has("_copy")) copies.add(subclassKey(s));
        Set<String> classes2024 = new HashSet<>();
        for (JsonNode c : classes.entries()) {
            if ("one".equals(text(c, "edition"))) classes2024.add(itemKey(c));
        }
        List<JsonNode> subclassFeatures = new ArrayList<>(features.entries());
        for (JsonNode subclass : subclasses.entries()) {
            boolean moved = copies.contains(subclassKey(subclass))
                    && classes2024.contains(key(text(subclass, "className"), text(subclass, "classSource")));
            addCitedFeatures(subclass, moved ? SUBCLASS_LEVEL_2024 : 1, byKey, subclassFeatures);
        }

        out.set("class", array(classes.entries()));
        out.set("classFeature", array(classFeatures));
        out.set("subclass", array(subclasses.entries()));
        out.set("subclassFeature", array(subclassFeatures));
        return new ResolvedClasses(out, missing);
    }

    private static void addCitedFeatures(JsonNode subclass, int minLevel, Map<String, JsonNode> byKey,
                                         List<JsonNode> features) {
        Set<String> have = new HashSet<>();
        for (JsonNode f : features) if (ofSubclass(f, subclass)) have.add(grantKey(f));
        Deque<String> pending = new ArrayDeque<>();
        for (JsonNode ref : subclass.path("subclassFeatures")) {
            String reference = ref.isTextual() ? ref.asText() : text(ref, "subclassFeature");
            if (reference != null) pending.add(reference);
        }
        Set<String> seen = new HashSet<>();
        while (!pending.isEmpty()) {
            String key = referenceKey(pending.poll());
            JsonNode cited = key == null || !seen.add(key) ? null : byKey.get(key);
            if (cited == null) continue;
            collectCited(cited.path("entries"), pending);
            if (ofSubclass(cited, subclass)) continue;
            ObjectNode clone = (ObjectNode) cited.deepCopy();
            clone.put("className", text(subclass, "className"));
            clone.put("classSource", text(subclass, "classSource"));
            clone.put("subclassShortName", text(subclass, "shortName"));
            clone.put("subclassSource", text(subclass, "source"));
            clone.put("level", Math.max(minLevel, cited.path("level").asInt()));
            if (have.add(grantKey(clone))) features.add(clone);
        }
    }

    /** Habilidades citadas dentro do texto de outra ({@code refSubclassFeature}). */
    private static void collectCited(JsonNode node, Deque<String> pending) {
        if (node.isObject() && "refSubclassFeature".equals(text(node, "type")) && text(node, "subclassFeature") != null) {
            pending.add(text(node, "subclassFeature"));
        }
        if (node.isObject() || node.isArray()) {
            for (JsonNode child : node) collectCited(child, pending);
        }
    }

    /** {@code nome|classe|fonte da classe|subclasse|fonte da subclasse|nivel|fonte}; fonte vazia e o PHB. */
    private static String referenceKey(String reference) {
        String[] p = reference.split("\\|", -1);
        if (p.length < 6) return null;
        String subclassSource = p[4].isBlank() ? "PHB" : p[4];
        return key(p[0], p[1], p[2].isBlank() ? "PHB" : p[2], p[3], subclassSource, p[5],
                p.length > 6 && !p[6].isBlank() ? p[6] : subclassSource);
    }

    private static boolean ofClass(JsonNode feature, String name, String source) {
        return key(text(feature, "className"), text(feature, "classSource")).equals(key(name, source));
    }

    private static boolean ofSubclass(JsonNode feature, JsonNode subclass) {
        return key(text(feature, "className"), text(feature, "classSource"),
                text(feature, "subclassShortName"), text(feature, "subclassSource"))
                .equals(key(text(subclass, "className"), text(subclass, "classSource"),
                        text(subclass, "shortName"), text(subclass, "source")));
    }

    private static String grantKey(JsonNode feature) {
        return key(text(feature, "name"), text(feature, "source"), text(feature, "level"));
    }

    private static String itemKey(JsonNode n) {
        return key(text(n, "name"), text(n, "source"));
    }

    private static String subclassKey(JsonNode n) {
        return key(text(n, "shortName"), text(n, "source"), text(n, "className"), text(n, "classSource"));
    }

    private static String subclassFeatureKey(JsonNode n) {
        return key(text(n, "name"), text(n, "className"), text(n, "classSource"), text(n, "subclassShortName"),
                text(n, "subclassSource"), text(n, "level"), text(n, "source"));
    }

    private static String key(String... parts) {
        List<String> clean = new ArrayList<>();
        for (String part : parts) clean.add(part == null ? "" : part.trim().toLowerCase(Locale.ROOT));
        return String.join("|", clean);
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() || value.isContainer() ? null : value.asText();
    }

    private static List<JsonNode> list(JsonNode root, String field) {
        List<JsonNode> out = new ArrayList<>();
        JsonNode value = root.get(field);
        if (value != null && value.isArray()) value.forEach(out::add);
        return out;
    }

    private static ArrayNode array(List<JsonNode> nodes) {
        ArrayNode out = JsonNodeFactory.instance.arrayNode();
        nodes.forEach(out::add);
        return out;
    }

    /** Monta as copias de uma lista. Copia de copia tambem; em circulo conta como base que falta. */
    private static final class Copier {
        private final Map<String, JsonNode> byKey = new HashMap<>();
        private final Function<JsonNode, String> keyOf;

        Copier(List<JsonNode> entries, Function<JsonNode, String> keyOf) {
            this.keyOf = keyOf;
            for (JsonNode entry : entries) if (entry.isObject()) byKey.putIfAbsent(keyOf.apply(entry), entry);
        }

        Resolved resolve(List<JsonNode> entries) {
            List<JsonNode> done = new ArrayList<>();
            List<JsonNode> missing = new ArrayList<>();
            for (JsonNode entry : entries) {
                JsonNode full = find(entry);
                if (full == null) missing.add(entry);
                else done.add(full);
            }
            return new Resolved(done, missing);
        }

        JsonNode find(JsonNode entry) {
            return find(entry, new HashSet<>());
        }

        private JsonNode find(JsonNode entry, Set<String> path) {
            if (!entry.isObject() || !entry.path("_copy").isObject()) return entry;
            if (!path.add(keyOf.apply(entry))) return null;
            // a base e achada pelos campos do _copy; o que ele nao diz e igual ao da copia
            ObjectNode target = (ObjectNode) entry.deepCopy();
            for (var field : entry.path("_copy").properties()) target.set(field.getKey(), field.getValue());
            JsonNode base = byKey.get(keyOf.apply(target));
            JsonNode full = base == null ? null : find(base, path);
            return full == null ? null : merge(entry, full);
        }

        private static JsonNode merge(JsonNode copy, JsonNode base) {
            JsonNode preserve = copy.path("_copy").path("_preserve");
            boolean all = preserve.path("*").asBoolean(false);
            ObjectNode out = JsonNodeFactory.instance.objectNode();
            for (var field : base.properties()) {
                if (all || !NOT_COPIED.contains(field.getKey()) || preserve.path(field.getKey()).asBoolean(false)) {
                    out.set(field.getKey(), field.getValue().deepCopy());
                }
            }
            for (var field : copy.properties()) {
                if (field.getKey().equals("_copy")) continue;
                if (field.getValue().isNull()) out.remove(field.getKey());   // null tira o campo da base
                else out.set(field.getKey(), field.getValue().deepCopy());
            }
            // das mudancas do _mod, so "remove" mexe em campo que a gente guarda (as outras trocam pedacos do texto)
            for (var mod : copy.path("_copy").path("_mod").properties()) {
                if ("remove".equals(mod.getValue().isTextual() ? mod.getValue().asText() : null)) out.remove(mod.getKey());
            }
            return out;
        }
    }
}
