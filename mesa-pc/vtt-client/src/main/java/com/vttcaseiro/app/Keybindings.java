package com.vttcaseiro.app;

import javafx.scene.input.KeyCode;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Atalhos que cada um pode trocar (Configuracoes > Atalhos do teclado). Fica nas preferencias desta maquina
 * ("atalho.&lt;acao&gt;" = "Ctrl+Shift+K", "DIGIT1"...; vazio = sem tecla). Esc, setas e Delete continuam fixos.
 * Os do mapa so valem com o foco fora dos campos de texto; os "em qualquer lugar" valem na janela toda.
 */
public final class Keybindings {
    /** Tecla com Ctrl/Shift/Alt (Ctrl = Cmd no Mac). */
    public record Combo(KeyCode code, boolean ctrl, boolean shift, boolean alt) {
        public static Combo of(KeyCode code) {
            return code == null ? null : new Combo(code, false, false, false);
        }

        /** "Ctrl+Shift+K", "1", "F1". */
        public String label() {
            StringBuilder sb = new StringBuilder();
            if (ctrl) sb.append("Ctrl+");
            if (alt) sb.append("Alt+");
            if (shift) sb.append("Shift+");
            return sb.append(Keybindings.label(code)).toString();
        }

        /** Como fica guardado: "Ctrl+Shift+K" com o nome da tecla do JavaFX (sem modificador = so o nome). */
        public String store() {
            StringBuilder sb = new StringBuilder();
            if (ctrl) sb.append("Ctrl+");
            if (alt) sb.append("Alt+");
            if (shift) sb.append("Shift+");
            return sb.append(code.name()).toString();
        }

        /** O contrario de store(); null se nao der pra ler. */
        public static Combo parse(String s) {
            if (s == null || s.isBlank()) return null;
            String[] parts = s.trim().split("\\+");
            boolean ctrl = false, shift = false, alt = false;
            for (int i = 0; i < parts.length - 1; i++) {
                switch (parts[i].trim().toLowerCase(java.util.Locale.ROOT)) {
                    case "ctrl" -> ctrl = true;
                    case "shift" -> shift = true;
                    case "alt" -> alt = true;
                    default -> {
                        return null;
                    }
                }
            }
            try {
                return new Combo(KeyCode.valueOf(parts[parts.length - 1].trim()), ctrl, shift, alt);
            } catch (IllegalArgumentException ex) {
                return null;
            }
        }

        Combo normalized() {
            return new Combo(normalize(code), ctrl, shift, alt);
        }

        Combo withoutShift() {
            return new Combo(code, ctrl, false, alt);
        }
    }

    /** acao -> nome mostrado, na ordem da janela. */
    public static final Map<String, String> ACTIONS = new LinkedHashMap<>();
    private static final Map<String, Combo> DEFAULTS = new LinkedHashMap<>();
    /** Acoes que valem na janela toda (as outras so com o mapa em foco). */
    public static final Set<String> GLOBAL = Set.of("search", "undo");

    static {
        add("tool.1", "Medir", KeyCode.DIGIT1);
        add("tool.2", "Área de efeito", KeyCode.DIGIT2);
        add("tool.3", "Lápis", KeyCode.DIGIT3);
        add("tool.4", "Texto no mapa", KeyCode.DIGIT4);
        add("tool.5", "Borracha", KeyCode.DIGIT5);
        add("tool.6", "Revelar neblina (mestre)", KeyCode.DIGIT6);
        add("tool.7", "Cobrir neblina (mestre)", KeyCode.DIGIT7);
        add("tool.8", "Parede (mestre)", KeyCode.DIGIT8);
        add("tool.9", "Porta (mestre)", KeyCode.DIGIT9);
        add("tools.off", "Desligar ferramenta (além do Esc)", KeyCode.DIGIT0);
        add("target", "Mirar nos escolhidos", KeyCode.T);
        add("rotate", "Girar 45° (Shift: volta)", KeyCode.R);
        add("hide", "Esconder / revelar (mestre)", KeyCode.H);
        add("mytoken", "Ir até o meu token (de novo: o próximo)", KeyCode.C);
        add("pan.up", "Andar pelo mapa: cima (só a sua tela)", KeyCode.W);
        add("pan.left", "Andar pelo mapa: esquerda", KeyCode.A);
        add("pan.down", "Andar pelo mapa: baixo", KeyCode.S);
        add("pan.right", "Andar pelo mapa: direita", KeyCode.D);
        add("help", "Ajuda dos atalhos", KeyCode.F1);
        add("search", "Busca única (fichas, monstros, cenas...)", new Combo(KeyCode.K, true, false, false));
        add("undo", "Desfazer no mapa", new Combo(KeyCode.Z, true, false, false));
    }

    private static void add(String id, String label, KeyCode key) {
        add(id, label, Combo.of(key));
    }

    private static void add(String id, String label, Combo combo) {
        ACTIONS.put(id, label);
        DEFAULTS.put(id, combo);
    }

    private Keybindings() {
    }

    public static boolean isGlobal(String action) {
        return GLOBAL.contains(action);
    }

    public static KeyCode defaultKey(String action) {
        Combo c = DEFAULTS.get(action);
        return c == null ? null : c.code();
    }

    public static Combo defaultCombo(String action) {
        return DEFAULTS.get(action);
    }

    /** Atalho da acao agora (null = sem tecla). */
    public static Combo comboFor(String action) {
        String saved = AppSettings.getString("atalho." + action, null);
        if (saved == null) return DEFAULTS.get(action);
        if (saved.isEmpty()) return null;
        Combo c = Combo.parse(saved);
        return c == null ? DEFAULTS.get(action) : c;
    }

    /** Tecla da acao (sem os modificadores), null = sem tecla. */
    public static KeyCode keyFor(String action) {
        Combo c = comboFor(action);
        return c == null ? null : c.code();
    }

    /** Acao desta tecla sem modificadores (o teclado numerico vale como os numeros de cima), ou null. */
    public static String actionFor(KeyCode code) {
        return actionFor(Combo.of(code), false);
    }

    /**
     * Acao deste atalho, ou null. {@code shiftFallback}: sem nenhuma com Shift, vale a mesma tecla sem Shift
     * (Shift+R gira pro outro lado).
     */
    public static String actionFor(Combo pressed, boolean shiftFallback) {
        if (pressed == null || pressed.code() == null) return null;
        Combo k = pressed.normalized();
        for (String a : ACTIONS.keySet()) {
            Combo c = comboFor(a);
            if (c != null && k.equals(c.normalized())) return a;
        }
        if (shiftFallback && pressed.shift()) return actionFor(pressed.withoutShift(), false);
        return null;
    }

    /** Troca o atalho (null = sem tecla); quem usava o mesmo fica sem (devolve qual acao perdeu, ou null). */
    public static String set(String action, Combo combo) {
        String lost = null;
        if (combo != null) {
            for (String a : ACTIONS.keySet()) {
                Combo c = comboFor(a);
                if (!a.equals(action) && c != null && c.normalized().equals(combo.normalized())) {
                    AppSettings.setString("atalho." + a, "");
                    lost = a;
                }
            }
        }
        AppSettings.setString("atalho." + action, combo == null ? "" : combo.store());
        return lost;
    }

    /** Troca so a tecla (sem modificadores). */
    public static String set(String action, KeyCode key) {
        return set(action, Combo.of(key));
    }

    public static void resetAll() {
        for (String a : ACTIONS.keySet()) AppSettings.setString("atalho." + a, DEFAULTS.get(a).store());
    }

    /** Teclas que nao podem ser usadas (sao fixas). */
    public static boolean reserved(KeyCode k) {
        return k == KeyCode.ESCAPE || k == KeyCode.UP || k == KeyCode.DOWN || k == KeyCode.LEFT || k == KeyCode.RIGHT
                || k == KeyCode.DELETE || k == KeyCode.BACK_SPACE || k == KeyCode.SHIFT || k == KeyCode.CONTROL
                || k == KeyCode.ALT || k == KeyCode.ALT_GRAPH || k == KeyCode.WINDOWS || k == KeyCode.META
                || k == KeyCode.TAB || k == KeyCode.ENTER || k == KeyCode.SPACE;
    }

    /** So aperta Ctrl, Shift ou Alt (ainda falta a tecla). */
    public static boolean modifierOnly(KeyCode k) {
        return k == KeyCode.SHIFT || k == KeyCode.CONTROL || k == KeyCode.ALT || k == KeyCode.ALT_GRAPH
                || k == KeyCode.WINDOWS || k == KeyCode.META || k == KeyCode.COMMAND;
    }

    /** Por que este atalho nao pode ser usado (ja e de outra coisa fixa), ou null se pode. */
    public static String whyNot(Combo c) {
        if (c == null || c.code() == null) return null;
        KeyCode k = normalize(c.code());
        if (reserved(c.code())) return "A tecla " + c.code().getName() + " é fixa (ou não pode ser atalho). Escolha outra.";
        if (c.ctrl() && !c.alt() && !c.shift() && (k == KeyCode.C || k == KeyCode.V || k == KeyCode.F || k == KeyCode.A
                || k == KeyCode.X)) {
            return c.label() + " já é copiar, colar ou procurar. Escolha outra.";
        }
        if (c.alt() && !c.ctrl() && !c.shift() && k.compareTo(KeyCode.DIGIT1) >= 0 && k.compareTo(KeyCode.DIGIT6) <= 0) {
            return c.label() + " abre as abas da lateral. Escolha outra.";
        }
        if (c.shift() && !c.ctrl() && !c.alt() && k.compareTo(KeyCode.DIGIT1) >= 0 && k.compareTo(KeyCode.DIGIT9) <= 0) {
            return c.label() + " toca a mesa de efeitos sonoros do mestre. Escolha outra.";
        }
        return null;
    }

    /** "1", "T", "F1", "—" (sem tecla). */
    public static String label(KeyCode k) {
        if (k == null) return "—";
        String n = k.getName();
        return n.startsWith("Numpad ") ? n.substring(7) : n;
    }

    /** "Ctrl+K", "—" (sem tecla). */
    public static String label(Combo c) {
        return c == null ? "—" : c.label();
    }

    private static KeyCode normalize(KeyCode k) {
        if (k == null) return null;
        return switch (k) {
            case NUMPAD0 -> KeyCode.DIGIT0;
            case NUMPAD1 -> KeyCode.DIGIT1;
            case NUMPAD2 -> KeyCode.DIGIT2;
            case NUMPAD3 -> KeyCode.DIGIT3;
            case NUMPAD4 -> KeyCode.DIGIT4;
            case NUMPAD5 -> KeyCode.DIGIT5;
            case NUMPAD6 -> KeyCode.DIGIT6;
            case NUMPAD7 -> KeyCode.DIGIT7;
            case NUMPAD8 -> KeyCode.DIGIT8;
            case NUMPAD9 -> KeyCode.DIGIT9;
            default -> k;
        };
    }
}
