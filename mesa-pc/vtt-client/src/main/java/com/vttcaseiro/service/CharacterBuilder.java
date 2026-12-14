package com.vttcaseiro.service;

import com.google.gson.Gson;
import com.vttcaseiro.character.Ability;
import com.vttcaseiro.character.Attack;
import com.vttcaseiro.character.CharacterSheet;
import com.vttcaseiro.character.CharacterTrait;
import com.vttcaseiro.character.DamageTypes;
import com.vttcaseiro.character.GameSystem;
import com.vttcaseiro.character.Skill;
import com.vttcaseiro.compendium.Compendium;
import com.vttcaseiro.compendium.CompendiumEntry;
import com.vttcaseiro.compendium.CompendiumEntryType;
import com.vttcaseiro.content.DndClass;
import com.vttcaseiro.content.FeatureGrant;
import com.vttcaseiro.content.FeatureType;
import com.vttcaseiro.content.Subclass;
import com.vttcaseiro.inventory.Currency;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Criador guiado de personagem (D&D 5e), sem tela: guarda as escolhas, diz o que falta em cada passo e monta a ficha.
 *
 * <p>Equipamento, quantidade de magias e listas de magias por classe vem de {@code /srd/criacao.json} (so dados do SRD
 * 5.2.1) e valem pras classes de 2024. O que depende de uma escolha que o programa nao sabe fazer nunca e inventado:
 * aparece em {@link #pending()}.</p>
 */
public final class CharacterBuilder {

    public enum Step { BASICS, ORIGIN, ABILITIES, SKILLS, SPELLS, REVIEW }

    public enum ScoreMethod { STANDARD_ARRAY, POINT_BUY, MANUAL }

    public static final List<Integer> STANDARD_ARRAY = List.of(15, 14, 13, 12, 10, 8);
    public static final int POINTS = 27;
    private static final int[] POINT_COST = {0, 1, 2, 3, 4, 5, 7, 9}; // 8 a 15
    /** Livros com as regras de 2024, as mesmas do SRD 5.2.1. */
    private static final Set<String> RULES_2024 = Set.of("XPHB", "SRD52");
    private static final int MAX_NAME = 60;
    /** Caracteristica com o que ainda falta fazer na ficha. */
    public static final String PENDING_NOTE = "Falta fazer (criador de personagem)";

    // ------------------------------------------------------------------ dados do SRD

    static final class Rules {
        Map<String, ClassRules> classes = Map.of();
        Map<String, Armor> armor = Map.of();
        Map<String, Weapon> weapons = Map.of();
        List<List<Integer>> slots = List.of();
    }

    static final class ClassRules {
        String equipment;
        /** full, half ou pact; null = a classe nao conjura. */
        String caster;
        List<Integer> cantrips;
        List<Integer> prepared;
        List<String> spells;
    }

    static final class Armor {
        int ac;
        String kind;
        int strength;
    }

    static final class Weapon {
        String dice;
        String type;
        String category;
        String versatile;
        boolean finesse;
        boolean ranged;
    }

    private static Rules rules;

    static synchronized Rules rules() {
        if (rules == null) {
            try (InputStream in = CharacterBuilder.class.getResourceAsStream("/srd/criacao.json")) {
                if (in == null) throw new IllegalStateException("Faltam os dados do criador de personagem.");
                rules = new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), Rules.class);
            } catch (IOException ex) {
                throw new UncheckedIOException(ex);
            }
        }
        return rules;
    }

    /** O que o antecedente da (lido do texto dele). Lista vazia = o texto nao diz (livro antigo ou caseiro). */
    public record BackgroundInfo(List<Ability> abilities, List<Skill> skills, String tool, String equipment) {
    }

    /** Uma opcao de equipamento: "(A) Greataxe, ... and 15 GP". */
    public record Kit(String letter, String text) {
        @Override
        public String toString() {
            return letter + ": " + text;
        }
    }

    /** Quantas magias a classe escolhe neste nivel e ate que nivel de magia. */
    public record SpellLimits(int cantrips, int prepared, int maxLevel) {
    }

    // ------------------------------------------------------------------ escolhas

    private final Compendium compendium;
    private String name = "";
    private int level = 1;
    private DndClass dndClass;
    private Subclass subclass;
    private CompendiumEntry background;
    private CompendiumEntry species;
    private String size = "Médio";
    private ScoreMethod method = ScoreMethod.STANDARD_ARRAY;
    private final Map<Ability, Integer> base = new EnumMap<>(Ability.class);
    private final Map<Ability, Integer> bonus = new EnumMap<>(Ability.class);
    private final Set<Skill> classSkills = EnumSet.noneOf(Skill.class);
    private Kit classKit;
    private Kit backgroundKit;
    private final Map<String, CompendiumEntry> spells = new LinkedHashMap<>();

    public CharacterBuilder(Compendium compendium) {
        this.compendium = compendium;
        int i = 0;
        for (Ability a : Ability.values()) base.put(a, STANDARD_ARRAY.get(i++));
    }

    public String getName() { return name; }
    public void setName(String name) { this.name = name == null ? "" : name.strip(); }

    public int getLevel() { return level; }

    public void setLevel(int level) {
        this.level = Math.max(1, Math.min(20, level));
        if (subclass != null && !subclassOptions().contains(subclass)) subclass = null;
        dropSpellsOverLevel();
    }

    public DndClass getDndClass() { return dndClass; }

    /** Trocar de classe limpa o que dependia dela (subclasse, pericias, equipamento e magias). */
    public void setDndClass(DndClass dndClass) {
        if (this.dndClass == dndClass) return;
        this.dndClass = dndClass;
        subclass = null;
        classSkills.clear();
        classKit = null;
        spells.clear();
    }

    /** Subclasses que da pra ter neste nivel (vazio = ainda nao escolhe). */
    public List<Subclass> subclassOptions() {
        if (dndClass == null || level < Math.max(1, dndClass.getSubclassUnlockLevel())) return List.of();
        return com.vttcaseiro.content.Books.byBook(dndClass.getSubclasses());
    }

    public Subclass getSubclass() { return subclass; }
    public void setSubclass(Subclass subclass) { this.subclass = subclass != null && subclassOptions().contains(subclass) ? subclass : null; }

    public CompendiumEntry getBackground() { return background; }

    public void setBackground(CompendiumEntry background) {
        if (this.background == background) return;
        this.background = background;
        backgroundKit = null;
        bonus.clear();
        classSkills.removeAll(backgroundInfo().skills()); // a pericia repetida da classe volta a ser escolhida
    }

    public CompendiumEntry getSpecies() { return species; }

    public void setSpecies(CompendiumEntry species) {
        this.species = species;
        if (!sizeOptions().contains(size)) size = sizeOptions().get(0);
    }

    /** Tamanhos que a especie permite. Especie de fora das regras de 2024: os dois, e a pessoa confere no texto. */
    public List<String> sizeOptions() {
        if (species != null && is2024(species.getSource())) {
            if (Set.of("Gnome", "Halfling").contains(species.getName())) return List.of("Pequeno");
            if (Set.of("Dragonborn", "Dwarf", "Elf", "Goliath", "Orc").contains(species.getName())) return List.of("Médio");
        }
        return List.of("Médio", "Pequeno");
    }

    public String getSize() { return size; }
    public void setSize(String size) { if (sizeOptions().contains(size)) this.size = size; }

    public ScoreMethod getMethod() { return method; }

    /** Trocar o jeito recomeca os valores (compra de pontos parte do 8). */
    public void setMethod(ScoreMethod method) {
        if (this.method == method) return;
        this.method = method;
        int i = 0;
        for (Ability a : Ability.values()) {
            base.put(a, method == ScoreMethod.STANDARD_ARRAY ? STANDARD_ARRAY.get(i++) : method == ScoreMethod.POINT_BUY ? 8 : 10);
        }
    }

    public int getBase(Ability ability) { return base.get(ability); }
    public void setBase(Ability ability, int value) { base.put(ability, value); }
    public int getBonus(Ability ability) { return bonus.getOrDefault(ability, 0); }
    public void setBonus(Ability ability, int value) { bonus.put(ability, value); }
    public int score(Ability ability) { return getBase(ability) + getBonus(ability); }

    /** Pontos gastos na compra; -1 = tem valor fora de 8 a 15. */
    public int pointsSpent() {
        int sum = 0;
        for (int v : base.values()) {
            if (v < 8 || v > 15) return -1;
            sum += POINT_COST[v - 8];
        }
        return sum;
    }

    /** Atributos que podem receber o bonus do antecedente (todos, quando o texto dele nao diz). */
    public List<Ability> bonusOptions() {
        List<Ability> fromText = backgroundInfo().abilities();
        return fromText.isEmpty() ? List.of(Ability.values()) : fromText;
    }

    /** Pericias da classe que ainda da pra escolher (sem as que o antecedente ja deu). */
    public List<Skill> skillOptions() {
        if (dndClass == null) return List.of();
        List<Skill> out = new ArrayList<>(CompendiumToSheet.skillChoices(dndClass));
        out.removeAll(backgroundInfo().skills());
        return out;
    }

    public int skillCount() {
        return dndClass == null ? 0 : Math.min(dndClass.getSkillChoiceCount(), skillOptions().size());
    }

    public Set<Skill> getClassSkills() { return classSkills; }

    /** @return false se nao deu (ja escolheu todas, ou nao e uma opcao) */
    public boolean setSkill(Skill skill, boolean chosen) {
        if (!chosen) return classSkills.remove(skill);
        if (!skillOptions().contains(skill) || !classSkills.contains(skill) && classSkills.size() >= skillCount()) return false;
        classSkills.add(skill);
        return true;
    }

    public List<Kit> classKits() {
        ClassRules r = classRules();
        return r == null ? List.of() : kits(r.equipment);
    }

    public List<Kit> backgroundKits() { return kits(backgroundInfo().equipment()); }

    public Kit getClassKit() { return classKit; }
    public void setClassKit(Kit kit) { this.classKit = kit; }
    public Kit getBackgroundKit() { return backgroundKit; }
    public void setBackgroundKit(Kit kit) { this.backgroundKit = kit; }

    // ------------------------------------------------------------------ magias

    /** Regras do SRD pra classe escolhida; null se ela nao e de 2024 (a pessoa confere no livro). */
    private ClassRules classRules() {
        return dndClass == null || !is2024(dndClass.getSourceCode()) ? null : rules().classes.get(dndClass.getClassName());
    }

    private static boolean is2024(String source) {
        return source != null && RULES_2024.contains(source.toUpperCase(Locale.ROOT));
    }

    /** A classe conjura? */
    public boolean casts() {
        ClassRules r = classRules();
        return r != null ? r.caster != null : dndClass != null && dndClass.getSpellcastingAbility() != null;
    }

    /** null = sem limite conhecido (classe de fora do SRD). */
    public SpellLimits spellLimits() {
        ClassRules r = classRules();
        if (r == null || r.caster == null) return null;
        int[] slots = slots(r.caster, level);
        int max = 0;
        for (int i = 0; i < slots.length; i++) if (slots[i] > 0) max = i + 1;
        return new SpellLimits(r.cantrips == null ? 0 : r.cantrips.get(level - 1), r.prepared.get(level - 1), max);
    }

    /** Espacos por nivel de magia (1 a 9). */
    static int[] slots(String caster, int level) {
        int[] out = new int[9];
        if ("pact".equals(caster)) {
            out[Math.min(5, (level + 1) / 2) - 1] = level == 1 ? 1 : level < 11 ? 2 : level < 17 ? 3 : 4;
            return out;
        }
        List<Integer> row = rules().slots.get(("half".equals(caster) ? (level + 1) / 2 : level) - 1);
        for (int i = 0; i < out.length; i++) out[i] = row.get(i);
        return out;
    }

    /**
     * Magias que da pra escolher, por nivel e nome. {@code all} inclui as que nao estao na lista do SRD da classe
     * (outros livros): ai a pessoa confere se a classe pode.
     */
    public List<CompendiumEntry> spellOptions(boolean all) {
        if (!casts()) return List.of();
        SpellLimits limits = spellLimits();
        ClassRules r = rules().classes.get(dndClass.getClassName());
        boolean known = r != null && r.spells != null;
        List<CompendiumEntry> out = new ArrayList<>();
        for (CompendiumEntry e : compendium.byType(CompendiumEntryType.SPELL)) {
            int spellLevel = e.getSpellLevel() == null ? 0 : e.getSpellLevel();
            if (limits != null && (spellLevel > limits.maxLevel() || spellLevel == 0 && limits.cantrips() == 0)) continue;
            if (!all && known && !onList(r.spells, e.getName())) continue;
            out.add(e);
        }
        out.sort(java.util.Comparator.comparingInt((CompendiumEntry e) -> e.getSpellLevel() == null ? 0 : e.getSpellLevel())
                .thenComparing(CompendiumEntry::getName, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    /** Classes que conjuram (tem lista de magias), em ordem alfabetica. */
    public static List<String> spellcastingClasses() {
        return rules().classes.entrySet().stream()
                .filter(en -> en.getValue() != null && en.getValue().spells != null && !en.getValue().spells.isEmpty())
                .map(Map.Entry::getKey).sorted(String.CASE_INSENSITIVE_ORDER).toList();
    }

    /** A magia esta na lista da classe (SRD)? Classe desconhecida = false. */
    public static boolean classHasSpell(String className, String spell) {
        if (className == null || spell == null) return false;
        for (Map.Entry<String, ClassRules> en : rules().classes.entrySet()) {
            if (en.getKey().equalsIgnoreCase(className)) {
                ClassRules r = en.getValue();
                return r != null && r.spells != null && onList(r.spells, spell);
            }
        }
        return false;
    }

    /** O livro poe o nome de um mago na frente ("Alguem's Acid Arrow"); no SRD e so "Acid Arrow". */
    private static boolean onList(Collection<String> list, String spell) {
        String plain = spell.replaceFirst("^\\S+['’]s? ", "");
        return list.stream().anyMatch(s -> s.equalsIgnoreCase(spell) || s.equalsIgnoreCase(plain));
    }

    public Collection<CompendiumEntry> getSpells() { return spells.values(); }

    public boolean hasSpell(CompendiumEntry spell) { return spells.containsKey(spell.getId()); }

    public int chosen(boolean cantrips) {
        return (int) spells.values().stream().filter(e -> cantrips == isCantrip(e)).count();
    }

    private static boolean isCantrip(CompendiumEntry e) {
        return e.getSpellLevel() == null || e.getSpellLevel() == 0;
    }

    /** @return false se ja escolheu todas que pode (ou se a magia e de nivel alto demais) */
    public boolean setSpell(CompendiumEntry spell, boolean chosen) {
        if (!chosen) return spells.remove(spell.getId()) != null;
        if (!casts()) return false;
        if (hasSpell(spell)) return true;
        SpellLimits limits = spellLimits();
        if (limits != null) {
            boolean cantrip = isCantrip(spell);
            if (!cantrip && spell.getSpellLevel() > limits.maxLevel()) return false;
            if (chosen(cantrip) >= (cantrip ? limits.cantrips() : limits.prepared())) return false;
        }
        spells.put(spell.getId(), spell);
        return true;
    }

    /** Nivel menor: saem as magias altas demais e as que passaram do limite (as escolhidas por ultimo). */
    private void dropSpellsOverLevel() {
        List<CompendiumEntry> before = new ArrayList<>(spells.values());
        spells.clear();
        before.forEach(s -> setSpell(s, true));
    }

    // ------------------------------------------------------------------ conferencia

    /** O que falta ou esta errado neste passo (vazio = pode seguir). */
    public List<String> problems(Step step) {
        List<String> out = new ArrayList<>();
        switch (step) {
            case BASICS -> {
                if (name.isBlank()) out.add("Dê um nome pro personagem.");
                if (name.length() > MAX_NAME) out.add("O nome pode ter até " + MAX_NAME + " letras.");
                if (dndClass == null) out.add("Escolha a classe.");
                else if (subclass == null && !subclassOptions().isEmpty()) out.add("Escolha a subclasse.");
            }
            case ORIGIN -> {
                if (background == null) out.add("Escolha o antecedente.");
                if (species == null) out.add("Escolha a espécie.");
            }
            case ABILITIES -> abilityProblems(out);
            case SKILLS -> {
                int left = skillCount() - classSkills.size();
                if (left > 0) out.add(left == 1 ? "Falta escolher 1 perícia da classe." : "Faltam " + left + " perícias da classe.");
                if (!skillOptions().containsAll(classSkills)) out.add("Tem uma perícia que o antecedente já dá: troque por outra.");
                if (!classKits().isEmpty() && (classKit == null || !classKits().contains(classKit))) out.add("Escolha o equipamento da classe.");
                if (!backgroundKits().isEmpty() && (backgroundKit == null || !backgroundKits().contains(backgroundKit))) out.add("Escolha o equipamento do antecedente.");
            }
            case SPELLS -> { } // da pra deixar magias pra depois: entram em pending()
            case REVIEW -> {
                for (Step s : Step.values()) if (s != Step.REVIEW) out.addAll(problems(s));
            }
        }
        return out;
    }

    private void abilityProblems(List<String> out) {
        switch (method) {
            case STANDARD_ARRAY -> {
                List<Integer> values = new ArrayList<>(base.values());
                values.sort(java.util.Comparator.reverseOrder());
                if (!values.equals(STANDARD_ARRAY)) out.add("Use cada valor uma vez só: 15, 14, 13, 12, 10 e 8.");
            }
            case POINT_BUY -> {
                int spent = pointsSpent();
                if (spent < 0) out.add("Na compra de pontos, cada atributo vai de 8 a 15.");
                else if (spent > POINTS) out.add("Passou " + (spent - POINTS) + " ponto(s) do limite de " + POINTS + ".");
                else if (spent < POINTS) out.add("Ainda dá pra gastar " + (POINTS - spent) + " ponto(s).");
            }
            case MANUAL -> {
                if (base.values().stream().anyMatch(v -> v < 3 || v > 18)) out.add("Cada atributo vai de 3 a 18 antes do bônus.");
            }
        }
        List<Integer> given = new ArrayList<>();
        for (Ability a : Ability.values()) {
            int b = getBonus(a);
            if (b == 0) continue;
            given.add(b);
            if (!bonusOptions().contains(a)) out.add("O antecedente não dá bônus em " + a.abbreviationPt() + ".");
            if (score(a) > 20) out.add(a.abbreviationPt() + " passou de 20.");
        }
        given.sort(null);
        if (!given.equals(List.of(1, 2)) && !given.equals(List.of(1, 1, 1))) {
            out.add("Distribua o bônus do antecedente: +2 em um e +1 em outro, ou +1 em três.");
        }
    }

    /** O que a pessoa ainda precisa fazer na ficha: escolhas que o programa nao sabe fazer por ela. */
    public List<String> pending() {
        List<String> out = new ArrayList<>();
        if (dndClass != null) {
            Set<String> choices = new LinkedHashSet<>();
            int improvements = 0;
            for (FeatureGrant g : dndClass.featuresUpToLevel(level, subclass)) {
                if (g.getFeature() == null || g.getFeature().getName() == null) continue;
                if (g.getFeature().getName().equalsIgnoreCase("Ability Score Improvement")) improvements++;
                else if (g.getChoiceGroup() != null || g.getFeature().getType() == FeatureType.CHOICE) choices.add(g.getFeature().getName());
            }
            if (!choices.isEmpty()) out.add("Faça as escolhas de: " + String.join(", ", choices) + ".");
            if (improvements > 0) out.add("Escolha " + improvements + " talento(s) ou aumento(s) de atributo (Ability Score Improvement).");
            out.add("Confira no texto das características da classe e da subclasse se há outra escolha (ferramentas, armas, magias fixas...).");
            if (classRules() == null) {
                out.add("Escolha o equipamento inicial de " + dndClass.getClassName() + " no livro.");
                if (casts()) out.add("Preencha os espaços de magia e confira quantas magias a classe tem.");
            }
        }
        for (String item : undecidedItems()) out.add("Escolha e adicione o item: " + item + ".");
        BackgroundInfo info = backgroundInfo();
        if (background != null) {
            if (info.abilities().isEmpty() || info.skills().isEmpty() || info.equipment().isEmpty()) {
                out.add("Confira no texto do antecedente os atributos, as perícias e o equipamento.");
            }
            if (isChoice(info.tool())) out.add("Escolha a ferramenta do antecedente: " + info.tool() + ".");
            if (compendium.relatedTo(background).stream().anyMatch(e -> e.getFullText() != null && hasChoice(e.getFullText()))) {
                out.add("Faça as escolhas do talento do antecedente.");
            }
        }
        if (species != null && hasChoice(species.getFullText() + "")) {
            out.add("Faça as escolhas da espécie (linhagem, magias, perícias...): estão no texto dela na ficha.");
        }
        if (species != null && !is2024(species.getSource())) out.add("Confira o tamanho, o deslocamento e os bônus da espécie.");
        SpellLimits limits = spellLimits();
        if (limits != null) {
            int cantrips = limits.cantrips() - chosen(true);
            int prepared = limits.prepared() - chosen(false);
            if (cantrips > 0) out.add("Escolha mais " + cantrips + " truque(s).");
            if (prepared > 0) out.add("Escolha mais " + prepared + " magia(s) preparada(s).");
            if (dndClass.getClassName().equals("Wizard")) out.add("Escolha as outras magias do grimório.");
            ClassRules r = classRules();
            List<String> check = spells.values().stream().map(CompendiumEntry::getName).filter(s -> !onList(r.spells, s)).toList();
            if (!check.isEmpty()) out.add("Confira se a sua classe pode ter: " + String.join(", ", check) + ".");
        }
        if (level > 1) out.add("Combine com o mestre o equipamento extra pra quem começa no nível " + level + ".");
        out.add("Escolha os idiomas, a aparência e a história.");
        return out;
    }

    private static boolean hasChoice(String text) {
        return Pattern.compile("\\b(choose|of your choice|your choice)\\b", Pattern.CASE_INSENSITIVE).matcher(text).find();
    }

    // ------------------------------------------------------------------ textos do livro

    public BackgroundInfo backgroundInfo() {
        String text = background == null || background.getFullText() == null ? "" : background.getFullText();
        List<Ability> abilities = new ArrayList<>();
        for (String word : line(text, "Ability Scores").split("[^A-Za-z]+")) {
            for (Ability a : Ability.values()) if (a.name().equalsIgnoreCase(word) && !abilities.contains(a)) abilities.add(a);
        }
        List<Skill> skills = new ArrayList<>();
        String skillText = line(text, "Skill Proficiencies");
        if (!isChoice(skillText)) {
            for (String part : skillText.split("\\s*,\\s*(?:and\\s+)?|\\s+and\\s+")) {
                Skill s = CompendiumToSheet.skillFromToolsName(part);
                if (s != null && !skills.contains(s)) skills.add(s);
            }
        }
        return new BackgroundInfo(abilities, skills, line(text, "Tool Proficiency"), line(text, "Equipment"));
    }

    private static String line(String text, String label) {
        Matcher m = Pattern.compile("(?m)^[-•\\s]*" + Pattern.quote(label) + ":\\s*(.+)$").matcher(text);
        return m.find() ? m.group(1).strip() : "";
    }

    private static boolean isChoice(String text) {
        return text != null && text.regionMatches(true, 0, "choose", 0, 6);
    }

    /** "Choose A or B: (A) ..., and 15 GP; or (B) 75 GP" -> as opcoes. */
    static List<Kit> kits(String text) {
        List<Kit> out = new ArrayList<>();
        if (text == null) return out;
        Matcher m = Pattern.compile("\\(([A-D])\\)\\s*(.+?)(?=;\\s*(?:or\\s+)?\\([A-D]\\)|$)").matcher(text);
        while (m.find()) out.add(new Kit(m.group(1), m.group(2).strip()));
        return out;
    }

    /** Um pedaco da opcao: ouro, um item (com quantidade) ou algo que a pessoa ainda escolhe. */
    record KitPart(int gold, String item, int quantity, boolean undecided) {
    }

    static List<KitPart> parts(Kit kit) {
        List<KitPart> out = new ArrayList<>();
        if (kit == null) return out;
        for (String raw : kit.text().split(",\\s*(?![^()]*\\))")) { // virgula dentro de parenteses nao separa
            String part = raw.strip().replaceFirst("^and\\s+", "");
            Matcher gold = Pattern.compile("(\\d{1,5}) GP").matcher(part);
            if (gold.matches()) {
                out.add(new KitPart(Integer.parseInt(gold.group(1)), null, 0, false));
                continue;
            }
            boolean undecided = part.matches("(?i).*(\\bor\\b|of your choice|\\bchosen\\b|same as above).*");
            Matcher count = Pattern.compile("(\\d{1,3}) (.+)").matcher(part);
            boolean many = count.matches();
            if (!part.isEmpty()) out.add(new KitPart(0, many ? count.group(2) : part, many ? Integer.parseInt(count.group(1)) : 1, undecided));
        }
        return out;
    }

    private List<KitPart> allParts() {
        List<KitPart> out = new ArrayList<>(parts(classKit));
        out.addAll(parts(backgroundKit));
        return out;
    }

    private List<String> undecidedItems() {
        return allParts().stream().filter(KitPart::undecided).map(KitPart::item).distinct().toList();
    }

    /** "Daggers" -> "Dagger", "Pouches" -> "Pouch", "Arcane Focus (Quarterstaff)" -> tambem "Quarterstaff". */
    private static List<String> namesOf(String item) {
        Set<String> out = new LinkedHashSet<>(List.of(item));
        Matcher m = Pattern.compile("(.+?) \\((.+)\\)").matcher(item);
        if (m.matches()) out.addAll(List.of(m.group(2), m.group(1)));
        for (String n : List.copyOf(out)) {
            if (n.endsWith("es")) out.add(n.substring(0, n.length() - 2));
            if (n.endsWith("s")) out.add(n.substring(0, n.length() - 1));
        }
        return List.copyOf(out);
    }

    private static <T> Map.Entry<String, T> find(Map<String, T> table, String item) {
        for (String n : namesOf(item)) {
            for (Map.Entry<String, T> e : table.entrySet()) if (e.getKey().equalsIgnoreCase(n)) return e;
        }
        return null;
    }

    // ------------------------------------------------------------------ ficha

    /** @throws IllegalStateException ainda falta alguma coisa */
    public CharacterSheet build() {
        List<String> missing = problems(Step.REVIEW);
        if (!missing.isEmpty()) throw new IllegalStateException(missing.get(0));
        CharacterSheet sheet = new CharacterSheet(name);
        GameSystem.DND.initialize(sheet);
        sheet.setLevel(level);
        sheet.setStrength(score(Ability.STRENGTH));
        sheet.setDexterity(score(Ability.DEXTERITY));
        sheet.setConstitution(score(Ability.CONSTITUTION));
        sheet.setIntelligence(score(Ability.INTELLIGENCE));
        sheet.setWisdom(score(Ability.WISDOM));
        sheet.setCharisma(score(Ability.CHARISMA));
        sheet.setSize(size);
        if (is2024(species.getSource()) && species.getName().equals("Goliath")) sheet.setSpeed("10,5 m");

        CompendiumToSheet.applyClass(sheet, dndClass, subclass, classSkills);
        BackgroundInfo info = backgroundInfo();
        for (Skill s : info.skills()) sheet.setSkillProficient(s, true);
        if (!info.tool().isBlank() && !isChoice(info.tool())) sheet.setToolProficiencies(info.tool());
        CompendiumToSheet.addEntry(sheet, background, compendium); // com o talento dele
        // sem as magias ligadas: elas sao de TODAS as linhagens da especie, e a pessoa tem uma so
        CompendiumToSheet.addEntry(sheet, species, null);
        for (CompendiumEntry spell : spells.values()) CompendiumToSheet.addEntry(sheet, spell, null);

        fillHitPoints(sheet);
        fillSlots(sheet);
        addItems(sheet);
        sheet.setArmorClass(armorClass(sheet));
        addAttacks(sheet);
        // fica na ficha pra ninguem esquecer (da pra apagar quando terminar)
        sheet.addTrait(new CharacterTrait(PENDING_NOTE, "- " + String.join("\n- ", pending()), "other"));
        return sheet;
    }

    private void fillHitPoints(CharacterSheet sheet) {
        int die = dndClass.getHitDieFaces() > 0 ? dndClass.getHitDieFaces() : 8;
        int con = CharacterSheet.abilityModifier(sheet.getConstitution());
        int hp = Math.max(1, die + con) + (level - 1) * Math.max(1, die / 2 + 1 + con);
        if (species.getName().equals("Dwarf") && (species.getFullText() + "").contains("Dwarven Toughness")) hp += level;
        if (hasTrait(sheet, "Draconic Resilience")) hp += level;
        if (hasTrait(sheet, "Tough")) hp += 2 * level;
        sheet.setHpMax(hp);
        sheet.setHpCurrent(hp);
    }

    private void fillSlots(CharacterSheet sheet) {
        ClassRules r = classRules();
        if (r == null || r.caster == null) return;
        int[] slots = slots(r.caster, level);
        for (int i = 0; i < slots.length; i++) {
            sheet.getSpellSlots().setMax(i + 1, slots[i]);
            sheet.getSpellSlots().setCurrent(i + 1, slots[i]);
        }
    }

    private void addItems(CharacterSheet sheet) {
        for (KitPart p : allParts()) {
            if (p.gold() > 0) {
                sheet.getInventory().getMoney().add(Currency.GOLD, p.gold());
                continue;
            }
            if (p.undecided()) continue;
            CompendiumEntry entry = null;
            for (String n : namesOf(p.item())) {
                entry = compendium.findByTypeAndName(CompendiumEntryType.ITEM, n).orElse(null);
                if (entry != null) break;
            }
            // "Book (history)": guarda o texto inteiro, mas com o peso e o preco do Book
            String shown = entry != null && !p.item().contains("(") ? entry.getName() : p.item();
            double weight = entry == null || entry.getItemWeightLb() == null ? 0 : entry.getItemWeightLb();
            long copper = entry == null || entry.getItemValueGp() == null ? 0 : Math.round(entry.getItemValueGp() * 100);
            sheet.getInventory().addItem(shown, p.quantity(), weight, copper);
        }
    }

    /** A melhor CA com a armadura e o escudo do equipamento (so o que a classe sabe usar) ou sem armadura. */
    private int armorClass(CharacterSheet sheet) {
        int dex = CharacterSheet.abilityModifier(sheet.getDexterity());
        int shield = 0;
        int best = 10 + dex;
        boolean hasShield = false;
        for (KitPart p : allParts()) {
            Map.Entry<String, Armor> found = p.item() == null || p.undecided() ? null : find(rules().armor, p.item());
            if (found == null) continue;
            Armor a = found.getValue();
            switch (a.kind) {
                case "shield" -> hasShield |= sheet.isArmorTrainingShields();
                case "light" -> { if (sheet.isArmorTrainingLight()) best = Math.max(best, a.ac + dex); }
                case "medium" -> { if (sheet.isArmorTrainingMedium()) best = Math.max(best, a.ac + Math.min(2, dex)); }
                default -> { if (sheet.isArmorTrainingHeavy()) best = Math.max(best, a.ac); }
            }
        }
        if (hasShield) shield = rules().armor.get("Shield").ac;
        boolean unarmored = hasTrait(sheet, "Unarmored Defense");
        if (unarmored && dndClass.getClassName().equals("Barbarian")) {
            best = Math.max(best, 10 + dex + CharacterSheet.abilityModifier(sheet.getConstitution()));
        }
        if (hasTrait(sheet, "Draconic Resilience") && is2024(dndClass.getSourceCode())) {
            best = Math.max(best, 10 + dex + CharacterSheet.abilityModifier(sheet.getCharisma()));
        }
        best += shield;
        if (unarmored && dndClass.getClassName().equals("Monk")) { // sem escudo
            best = Math.max(best, 10 + dex + CharacterSheet.abilityModifier(sheet.getWisdom()));
        }
        return best;
    }

    private void addAttacks(CharacterSheet sheet) {
        int str = CharacterSheet.abilityModifier(sheet.getStrength());
        int dex = CharacterSheet.abilityModifier(sheet.getDexterity());
        boolean martialArts = hasTrait(sheet, "Martial Arts");
        String trained = (sheet.getWeaponProficiencies() + "").toLowerCase(Locale.ROOT);
        Set<String> done = new LinkedHashSet<>();
        for (KitPart p : allParts()) {
            Map.Entry<String, Weapon> found = p.item() == null || p.undecided() ? null : find(rules().weapons, p.item());
            if (found == null || !done.add(found.getKey())) continue;
            Weapon w = found.getValue();
            boolean choose = w.finesse || martialArts && w.category.equals("simple") && !w.ranged;
            int mod = w.ranged && !w.finesse ? dex : choose ? Math.max(str, dex) : str;
            // a classe so da arma que sabe usar (a lista dela pode ser "martial com Finesse ou Light")
            boolean proficient = trained.contains(w.category) || trained.contains(found.getKey().toLowerCase(Locale.ROOT));
            int hit = mod + (proficient ? sheet.proficiencyBonus() : 0);
            String damage = w.dice + (mod == 0 ? "" : signed(mod)) + " " + DamageTypes.namePt(w.type.toLowerCase(Locale.ROOT));
            String notes = w.versatile == null ? "" : "Com as duas mãos: " + w.versatile + (mod == 0 ? "" : signed(mod));
            sheet.getAttacks().add(new Attack(found.getKey(), signed(hit), damage, notes));
        }
    }

    private static String signed(int n) {
        return n >= 0 ? "+" + n : String.valueOf(n);
    }

    private static boolean hasTrait(CharacterSheet sheet, String name) {
        return sheet.getTraits().stream().anyMatch(t -> name.equalsIgnoreCase(t.getName()));
    }

    /** Resumo pra conferir antes de criar. */
    public List<String> summary(CharacterSheet sheet) {
        List<String> out = new ArrayList<>();
        out.add(sheet.getName() + ": " + dndClass.getClassName() + (subclass == null ? "" : " (" + com.vttcaseiro.content.Books.label(subclass) + ")")
                + " nível " + level + ", " + species.getName() + ", " + background.getName());
        out.add("PV " + sheet.getHpMax() + ", CA " + sheet.totalArmorClass() + ", deslocamento " + sheet.getSpeed());
        out.add(String.join("  ", Arrays.stream(Ability.values()).map(a -> a.abbreviationPt() + " " + score(a)).toList()));
        out.add("Perícias: " + String.join(", ", Arrays.stream(Skill.values()).filter(sheet::isSkillProficient)
                .map(Skill::getDisplayNamePt).toList()));
        if (!sheet.getAttacks().isEmpty()) {
            out.add("Ataques: " + String.join("; ", sheet.getAttacks().stream()
                    .map(a -> a.getName() + " " + a.getAttackBonusOrDc() + " (" + a.getDamageAndType() + ")").toList()));
        }
        if (!spells.isEmpty()) out.add("Magias: " + String.join(", ", spells.values().stream().map(CompendiumEntry::getName).toList()));
        out.add("Itens: " + String.join(", ", sheet.getInventory().getItems().stream()
                .map(i -> i.getName() + (i.getQuantity() > 1 ? " x" + i.getQuantity() : "")).toList())
                + " e " + sheet.getInventory().getMoney().get(Currency.GOLD) + " PO");
        return out;
    }
}
