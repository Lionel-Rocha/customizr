package com.vttcaseiro.app;

import javafx.beans.property.StringProperty;
import javafx.collections.ListChangeListener;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Control;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Labeled;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.Tooltip;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Programa em outro idioma (ingles, espanhol). Os textos continuam escritos em portugues no codigo; aqui eles sao
 * trocados na hora em que aparecem na tela (rotulos, botoes, menus, dicas, titulos de janela, caixas de dialogo),
 * por um dicionario em {@code /i18n/<idioma>.json} (portugues -> traducao). Texto montado em pedacos ("Rodada " + n)
 * e traduzido pedaco por pedaco. O que nao estiver no dicionario fica em portugues. Nomes de magias, talentos e
 * habilidades ja sao em ingles e nao mudam. Em portugues (o padrao) nada disso roda.
 */
public final class I18n {

    public static final String PREF = "idioma";
    /** Codigo, nome pra mostrar. */
    public static final Map<String, String> LANGUAGES = new LinkedHashMap<>();

    static {
        LANGUAGES.put("pt", "Português");
        LANGUAGES.put("en", "English");
        LANGUAGES.put("es", "Español");
    }

    /** Nao traduzir este no nem o que esta dentro dele (chat, texto que a pessoa escreveu). */
    public static final String SKIP = "no-translate";
    private static final String HOOKED = "i18n.hooked";
    /** Pedacos com menos que isto so trocam se tiverem espaco/pontuacao na ponta (sao pedacos de frase). */
    static final int MIN_FREE_FRAGMENT = 12;

    private static Map<String, String> exact = Collections.emptyMap();
    private static List<String> fragments = Collections.emptyList();
    private static final Map<String, String> cache = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > 6000;
        }
    };
    private static String lang = "pt";
    private static boolean applying;

    private I18n() {
    }

    /** O idioma escolhido nas configuracoes (vale ao abrir o programa). */
    public static String chosen() {
        String l = Boolean.getBoolean("vtt.teste") ? System.getProperty("vtt.idioma", "pt")
                : AppSettings.getString(PREF, "pt");
        return LANGUAGES.containsKey(l) ? l : "pt";
    }

    public static String lang() {
        return lang;
    }

    /** Carrega o dicionario do idioma escolhido e passa a traduzir toda janela que abrir. Chamar uma vez, no inicio. */
    public static void install() {
        load(chosen());
        if (exact.isEmpty()) return;
        Window.getWindows().addListener((ListChangeListener<Window>) c -> {
            while (c.next()) for (Window w : c.getAddedSubList()) hookWindow(w);
        });
        for (Window w : new ArrayList<>(Window.getWindows())) hookWindow(w);
    }

    /** Troca o dicionario (os testes chamam direto). "pt" = sem traducao. */
    static synchronized void load(String language) {
        lang = language;
        cache.clear();
        if ("pt".equals(language)) {
            exact = Collections.emptyMap();
            fragments = Collections.emptyList();
            return;
        }
        Map<String, String> map = new HashMap<>();
        try (InputStream in = I18n.class.getResourceAsStream("/i18n/" + language + ".json")) {
            if (in != null) {
                com.google.gson.reflect.TypeToken<Map<String, String>> type = new com.google.gson.reflect.TypeToken<>() { };
                Map<String, String> read = new com.google.gson.Gson().fromJson(
                        new InputStreamReader(in, StandardCharsets.UTF_8), type.getType());
                if (read != null) map.putAll(read);
            }
        } catch (java.io.IOException | RuntimeException ex) {
            ErrorLog.problem("Idioma " + language + ": " + ex.getMessage());
        }
        map.entrySet().removeIf(e -> e.getKey() == null || e.getValue() == null || e.getKey().isBlank());
        exact = map;
        List<String> frags = new ArrayList<>();
        for (String k : map.keySet()) if (k.strip().length() >= 3) frags.add(k);
        frags.sort(Comparator.comparingInt(String::length).reversed());
        fragments = frags;
    }

    /** O texto no idioma escolhido (ou ele mesmo, se nao tiver traducao). */
    public static synchronized String tr(String text) {
        if (text == null || text.isEmpty() || exact.isEmpty()) return text;
        String hit = exact.get(text);
        if (hit != null) return hit;
        String cached = cache.get(text);
        if (cached != null) return cached;
        String out = translateTrimmed(text);
        if (out == null) out = translateFragments(text);
        cache.put(text, out);
        return out;
    }

    /** "  Salvar " -> "  Save ": a traducao do miolo, com os espacos de volta. */
    private static String translateTrimmed(String text) {
        String core = text.strip();
        if (core.equals(text) || core.isEmpty()) return null;
        String hit = exact.get(core);
        if (hit == null) return null;
        int start = text.indexOf(core);
        return text.substring(0, start) + hit + text.substring(start + core.length());
    }

    /** Troca os pedacos conhecidos (do maior pro menor), sem traduzir de novo o que ja foi trocado. */
    private static String translateFragments(String text) {
        // pedacos: [texto, ja traduzido?]
        List<Object[]> parts = new ArrayList<>();
        parts.add(new Object[] {text, false});
        boolean changed = false;
        for (String frag : fragments) {
            if (frag.length() > text.length()) continue;
            boolean free = frag.length() >= MIN_FREE_FRAGMENT || edgeIsBreak(frag.charAt(0))
                    || edgeIsBreak(frag.charAt(frag.length() - 1));
            if (!free) continue;
            for (int i = 0; i < parts.size(); i++) {
                Object[] p = parts.get(i);
                if ((Boolean) p[1]) continue;
                String s = (String) p[0];
                int at = findWord(s, frag);
                if (at < 0) continue;
                parts.remove(i);
                List<Object[]> add = new ArrayList<>();
                if (at > 0) add.add(new Object[] {s.substring(0, at), false});
                add.add(new Object[] {exact.get(frag), true});
                if (at + frag.length() < s.length()) add.add(new Object[] {s.substring(at + frag.length()), false});
                parts.addAll(i, add);
                changed = true;
                i += add.size() - 1;
            }
        }
        if (!changed) return text;
        StringBuilder sb = new StringBuilder();
        for (Object[] p : parts) sb.append((String) p[0]);
        return sb.toString();
    }

    private static boolean edgeIsBreak(char c) {
        return Character.isWhitespace(c) || ".,:;!?()[]\"'-–—/«»…".indexOf(c) >= 0;
    }

    /** Acha o pedaco sem cortar palavra no meio. */
    private static int findWord(String s, String frag) {
        int from = 0;
        while (true) {
            int at = s.indexOf(frag, from);
            if (at < 0) return -1;
            boolean leftOk = at == 0 || !Character.isLetterOrDigit(s.charAt(at - 1)) || !Character.isLetterOrDigit(frag.charAt(0));
            int end = at + frag.length();
            boolean rightOk = end >= s.length() || !Character.isLetterOrDigit(s.charAt(end))
                    || !Character.isLetterOrDigit(frag.charAt(frag.length() - 1));
            if (leftOk && rightOk) return at;
            from = at + 1;
        }
    }

    // ---- ligacao com a tela ----

    static void hookWindow(Window w) {
        if (w.getProperties().putIfAbsent(HOOKED, Boolean.TRUE) != null) return;
        if (w instanceof Stage s) translate(s.titleProperty());
        if (w instanceof ContextMenu cm) hookMenuItems(cm.getItems());
        if (w.getScene() != null) hookScene(w.getScene());
        w.sceneProperty().addListener((o, a, b) -> {
            if (b != null) hookScene(b);
        });
    }

    static void hookScene(Scene s) {
        if (s.getRoot() != null) hookNode(s.getRoot());
        s.rootProperty().addListener((o, a, b) -> {
            if (b != null) hookNode(b);
        });
    }

    /** Traduz o no e tudo que estiver (ou entrar depois) dentro dele. */
    public static void hookNode(Node n) {
        if (n == null || exact.isEmpty()) return;
        if (n.getStyleClass().contains(SKIP)) return;
        if (n.getProperties().putIfAbsent(HOOKED, Boolean.TRUE) != null) return;
        if (n instanceof Labeled l) translate(l.textProperty());
        if (n instanceof TextInputControl t) translate(t.promptTextProperty());
        if (n instanceof javafx.scene.text.Text t) translate(t.textProperty());
        if (n instanceof DialogPane dp) {
            translate(dp.headerTextProperty());
            translate(dp.contentTextProperty());
        }
        if (n instanceof Control c) {
            if (c.getTooltip() != null) hookTooltip(c.getTooltip());
            c.tooltipProperty().addListener((o, a, b) -> hookTooltip(b));
            if (c.getContextMenu() != null) hookMenuItems(c.getContextMenu().getItems());
            c.contextMenuProperty().addListener((o, a, b) -> {
                if (b != null) hookMenuItems(b.getItems());
            });
        }
        if (n instanceof MenuButton mb) hookMenuItems(mb.getItems());
        if (n instanceof MenuBar bar) {
            for (Menu m : bar.getMenus()) hookMenuItem(m);
            bar.getMenus().addListener((ListChangeListener<Menu>) c -> {
                while (c.next()) for (Menu m : c.getAddedSubList()) hookMenuItem(m);
            });
        }
        if (n instanceof TabPane tp) {
            for (Tab t : tp.getTabs()) hookTab(t);
            tp.getTabs().addListener((ListChangeListener<Tab>) c -> {
                while (c.next()) for (Tab t : c.getAddedSubList()) hookTab(t);
            });
        }
        if (n instanceof javafx.scene.control.ScrollPane sp) {
            if (sp.getContent() != null) hookNode(sp.getContent());
            sp.contentProperty().addListener((o, a, b) -> hookNode(b));
        }
        if (n instanceof javafx.scene.control.TitledPane tp) {
            if (tp.getContent() != null) hookNode(tp.getContent());
            tp.contentProperty().addListener((o, a, b) -> hookNode(b));
        }
        if (n instanceof Labeled l && l.getGraphic() != null) hookNode(l.getGraphic());
        if (n instanceof Parent p) {
            for (Node child : new ArrayList<>(p.getChildrenUnmodifiable())) hookNode(child);
            p.getChildrenUnmodifiable().addListener((ListChangeListener<Node>) c -> {
                while (c.next()) for (Node child : c.getAddedSubList()) hookNode(child);
            });
        }
    }

    private static void hookTab(Tab t) {
        translate(t.textProperty());
        if (t.getTooltip() != null) hookTooltip(t.getTooltip());
        if (t.getContent() != null) hookNode(t.getContent());
        t.contentProperty().addListener((o, a, b) -> hookNode(b));
    }

    private static void hookTooltip(Tooltip t) {
        if (t == null || t.getProperties().putIfAbsent(HOOKED, Boolean.TRUE) != null) return;
        translate(t.textProperty());
    }

    private static void hookMenuItems(List<MenuItem> items) {
        for (MenuItem i : new ArrayList<>(items)) hookMenuItem(i);
        if (items instanceof javafx.collections.ObservableList<MenuItem> obs) {
            obs.addListener((ListChangeListener<MenuItem>) c -> {
                while (c.next()) for (MenuItem i : c.getAddedSubList()) hookMenuItem(i);
            });
        }
    }

    private static void hookMenuItem(MenuItem i) {
        if (i == null || i.getProperties().putIfAbsent(HOOKED, Boolean.TRUE) != null) return;
        translate(i.textProperty());
        if (i instanceof javafx.scene.control.CustomMenuItem cmi && cmi.getContent() != null) hookNode(cmi.getContent());
        if (i.getGraphic() != null) hookNode(i.getGraphic());
        if (i instanceof Menu m) hookMenuItems(m.getItems());
    }

    /** Traduz agora e toda vez que o texto mudar (texto ligado a outra coisa fica como esta). */
    private static void translate(StringProperty p) {
        apply(p);
        p.addListener((o, a, b) -> apply(p));
    }

    private static void apply(StringProperty p) {
        if (applying || p.isBound()) return;
        String now = p.get();
        if (now == null || now.isEmpty()) return;
        String t = tr(now);
        if (t.equals(now)) return;
        applying = true;
        try {
            p.set(t);
        } finally {
            applying = false;
        }
    }

    /** Pra mensagens montadas fora da tela (ex.: nome da lingua no seletor). */
    public static String languageName(String code) {
        return LANGUAGES.getOrDefault(code.toLowerCase(Locale.ROOT), code);
    }
}
