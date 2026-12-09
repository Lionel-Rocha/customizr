package com.vttcaseiro.app;

import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Control;
import javafx.scene.control.Labeled;
import javafx.scene.control.TextInputControl;

import java.text.Normalizer;
import java.util.Locale;

/**
 * Caixa "Procurar opção" das Configuracoes: cada cartao da janela aparece se algum texto dele (rotulos, dicas,
 * opcoes das listas) tiver todas as palavras procuradas, sem ligar pra acento nem maiuscula.
 */
public final class SettingsSearch {
    private SettingsSearch() {
    }

    /** "Música" -> "musica". */
    public static String normalize(String s) {
        if (s == null) return "";
        String d = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return d.toLowerCase(Locale.ROOT);
    }

    /** Todas as palavras de {@code query} aparecem em {@code haystack}? Busca vazia = tudo. */
    public static boolean matches(String haystack, String query) {
        String q = normalize(query).trim();
        if (q.isEmpty()) return true;
        String h = normalize(haystack);
        for (String word : q.split("\\s+")) {
            if (!h.contains(word)) return false;
        }
        return true;
    }

    /** Todo o texto que a pessoa pode ler dentro do no (inclusive as dicas escondidas atras do "Como funciona"). */
    public static String textOf(Node node) {
        StringBuilder sb = new StringBuilder();
        collect(node, sb);
        return sb.toString();
    }

    private static void collect(Node node, StringBuilder sb) {
        if (node == null) return;
        if (node instanceof Labeled l && l.getText() != null) sb.append(l.getText()).append(' ');
        if (node instanceof TextInputControl t && t.getPromptText() != null) sb.append(t.getPromptText()).append(' ');
        if (node instanceof Control c && c.getTooltip() != null && c.getTooltip().getText() != null) {
            sb.append(c.getTooltip().getText()).append(' ');
        }
        if (node instanceof ComboBox<?> cb) {
            for (Object item : cb.getItems()) sb.append(item).append(' ');
        }
        if (node instanceof javafx.scene.control.ScrollPane sp) collect(sp.getContent(), sb);
        if (node instanceof javafx.scene.control.TitledPane tp) collect(tp.getContent(), sb);
        if (node instanceof Parent p) {
            for (Node kid : p.getChildrenUnmodifiable()) collect(kid, sb);
        }
    }
}
