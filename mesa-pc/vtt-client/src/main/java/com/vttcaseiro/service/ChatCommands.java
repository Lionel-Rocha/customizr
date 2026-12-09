package com.vttcaseiro.service;

import java.util.List;
import java.util.Locale;

/**
 * Interpreta o que foi digitado no chat (sem executar nada -- quem executa
 * e o Main). Separado pra ser testavel e pra a lista de comandos ficar num
 * lugar so.
 */
public final class ChatCommands {

    private ChatCommands() {
    }

    public enum Type { TEXT, ROLL, HIDDEN_ROLL, WHISPER, HELP, ERROR, EMPTY, TABLE, EMOTE, LANGUAGE, POLL, AWAY, DRAW, COIN, CALC, RENAME }

    /** {@code target} so em WHISPER; {@code text} = mensagem, expressao ou erro. */
    public record Command(Type type, String target, String text) {
    }

    public static final String HELP = "Comandos: /r 2d6+3 (rola pra todos) | /gr 1d20+5 (rola escondido: só você "
            + "e o mestre) | /w Nome mensagem (sussurro) | /w mestre mensagem (sussurro pros mestres) | "
            + "/tabela Nome (rola uma tabela aleatoria; /tabela sozinho lista) | /me acao (ex.: /me saca a espada) | "
            + "[[1d20+5]] no meio do texto rola ali mesmo. | /em Elvish texto (fala num idioma: quem nao conhece ve embaralhado) | "
            + "/votar Pergunta? | Opcao 1 | Opcao 2 (enquete) | /ausente recado (avisa que saiu um pouco; /voltei ou qualquer "
            + "mensagem tira) | ::nome:: manda a imagem desse atalho. | /sortear (um jogador ao acaso; ou /sortear Ana, Beto, "
            + "porta) | /moeda (cara ou coroa) | /nome Ana (troca o seu nome na mesa) | /calc (2d6+3)*2 (conta com dados, vezes e dividir).";

    public static Command parse(String raw) {
        String text = raw == null ? "" : raw.trim();
        if (text.isEmpty()) return new Command(Type.EMPTY, null, "");
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.equals("/ajuda") || lower.equals("/help") || lower.equals("/?")) {
            return new Command(Type.HELP, null, HELP);
        }
        if (lower.startsWith("/gr ")) return new Command(Type.HIDDEN_ROLL, null, text.substring(4).trim());
        if (lower.startsWith("/r ")) return new Command(Type.ROLL, null, text.substring(3).trim());
        if (lower.startsWith("/roll ")) return new Command(Type.ROLL, null, text.substring(6).trim());
        if (lower.startsWith("/w ")) return parseWhisper(text.substring(3).trim());
        if (lower.startsWith("/me ") && text.length() > 4) return new Command(Type.EMOTE, null, text);
        if (lower.startsWith("/em ") || lower.startsWith("/idioma ")) {
            String rest = text.substring(text.indexOf(' ') + 1).trim();
            String lang;
            String said;
            if (rest.startsWith("\"")) {
                int end = rest.indexOf('"', 1);
                if (end < 0) return new Command(Type.ERROR, null, "Feche as aspas do idioma: /em \"Deep Speech\" texto");
                lang = rest.substring(1, end).trim();
                said = rest.substring(end + 1).trim();
            } else {
                int sp = rest.indexOf(' ');
                lang = sp < 0 ? rest : rest.substring(0, sp);
                said = sp < 0 ? "" : rest.substring(sp + 1).trim();
            }
            if (lang.isEmpty() || said.isEmpty()) return new Command(Type.ERROR, null, "Use: /em Elvish texto");
            return new Command(Type.LANGUAGE, lang, said);
        }
        if (lower.startsWith("/votar ") || lower.startsWith("/enquete ")) {
            return new Command(Type.POLL, null, text.substring(text.indexOf(' ') + 1).trim());
        }
        if (lower.equals("/ausente") || lower.equals("/afk") || lower.startsWith("/ausente ") || lower.startsWith("/afk ")) {
            int sp = text.indexOf(' ');
            return new Command(Type.AWAY, "on", sp < 0 ? "" : text.substring(sp + 1).trim());
        }
        if (lower.equals("/voltei")) return new Command(Type.AWAY, "off", "");
        if (lower.equals("/sortear") || lower.equals("/sorteio")) return new Command(Type.DRAW, null, "");
        if (lower.startsWith("/sortear ") || lower.startsWith("/sorteio ")) return new Command(Type.DRAW, null, text.substring(text.indexOf(' ') + 1).trim());
        if (lower.equals("/moeda") || lower.equals("/coin")) return new Command(Type.COIN, null, "");
        if (lower.equals("/nome")) return new Command(Type.ERROR, null, "Escreva o nome novo: /nome Ana");
        if (lower.startsWith("/nome ")) return new Command(Type.RENAME, null, text.substring(6).trim());
        if (lower.equals("/calc")) return new Command(Type.ERROR, null, "Escreva a conta: /calc (2d6+3)*2");
        if (lower.startsWith("/calc ")) return new Command(Type.CALC, null, text.substring(6).trim());
        if (lower.equals("/tabela") || lower.equals("/t")) return new Command(Type.TABLE, null, "");
        if (lower.startsWith("/tabela ")) return new Command(Type.TABLE, null, text.substring(8).trim());
        if (lower.startsWith("/t ")) return new Command(Type.TABLE, null, text.substring(3).trim());
        if (text.startsWith("/")) return new Command(Type.ERROR, null, "Comando desconhecido. Digite /ajuda pra ver os comandos.");
        return new Command(Type.TEXT, null, text);
    }

    /** "/sortear Ana, Beto; porta" -> [Ana, Beto, porta] (virgula, ponto e virgula ou barra; vazios saem). */
    public static java.util.List<String> drawOptions(String rest) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (rest == null) return out;
        for (String s : rest.split("[,;|]")) {
            String t = s.strip();
            if (!t.isEmpty() && !out.contains(t)) out.add(t);
        }
        return out;
    }

    /**
     * "/votar Pergunta? | A | B" ou "/votar \"A\" \"B\"": pergunta (se tiver ?) e de 2 a 10 opcoes; null se nao der.
     */
    public static java.util.List<String> pollParts(String rest) {
        java.util.List<String> parts = new java.util.ArrayList<>();
        if (rest == null) return null;
        if (rest.contains("|")) {
            for (String p : rest.split("\\|")) if (!p.isBlank()) parts.add(p.strip());
        } else {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"([^\"]+)\"|(\\S+)").matcher(rest);
            while (m.find()) parts.add(m.group(1) != null ? m.group(1).strip() : m.group(2));
        }
        String question = !parts.isEmpty() && parts.get(0).endsWith("?") ? parts.remove(0) : "";
        if (parts.size() < 2) return null;
        java.util.List<String> out = new java.util.ArrayList<>();
        out.add(question);
        out.addAll(parts.subList(0, Math.min(10, parts.size())));
        return out;
    }

    /** "/w Nome texto". Nome com espaco: aspas ("/w \"Ana Clara\" oi"). */
    private static Command parseWhisper(String rest) {
        String to;
        String message;
        if (rest.startsWith("\"")) {
            int end = rest.indexOf('"', 1);
            if (end < 0) return new Command(Type.ERROR, null, "Feche as aspas do nome: /w \"Ana Clara\" mensagem");
            to = rest.substring(1, end).trim();
            message = rest.substring(end + 1).trim();
        } else {
            int space = rest.indexOf(' ');
            to = space < 0 ? rest : rest.substring(0, space);
            message = space < 0 ? "" : rest.substring(space + 1).trim();
        }
        if (to.isEmpty() || message.isEmpty()) {
            return new Command(Type.ERROR, null, "Use: /w Nome mensagem  (ou /w mestre mensagem)");
        }
        return new Command(Type.WHISPER, to, message);
    }
    /** Um comando do chat pra lista de completar: o que vai na caixa e a explicacao curta. */
    public record Suggestion(String command, String hint) {
    }

    /** Comandos que a lista de completar mostra (os apelidos ficam de fora pra lista nao repetir). */
    public static final List<Suggestion> SUGGESTIONS = List.of(
            new Suggestion("/r ", "rola pra todos: /r 2d6+3"),
            new Suggestion("/gr ", "rola escondido (só você e o mestre)"),
            new Suggestion("/w ", "sussurro: /w Nome mensagem"),
            new Suggestion("/me ", "ação: /me saca a espada"),
            new Suggestion("/em ", "fala num idioma: /em Elvish texto"),
            new Suggestion("/tabela ", "rola uma tabela aleatória"),
            new Suggestion("/votar ", "enquete: /votar Pergunta? | Sim | Não"),
            new Suggestion("/sortear", "sorteia um jogador (ou /sortear Ana, Beto)"),
            new Suggestion("/moeda", "cara ou coroa"),
            new Suggestion("/calc ", "conta com dados: /calc (2d6+3)*2"),
            new Suggestion("/nome ", "troca o seu nome na mesa"),
            new Suggestion("/ausente", "avisa que saiu um pouco"),
            new Suggestion("/voltei", "avisa que voltou"),
            new Suggestion("/ajuda", "lista todos os comandos"));

    /** Comandos que comecam com o que foi digitado ("/s" -> /sortear); vazio se nao for comando ou ja tiver espaco. */
    public static List<Suggestion> complete(String typed) {
        if (typed == null || !typed.startsWith("/") || typed.contains(" ")) return List.of();
        String low = typed.toLowerCase(Locale.ROOT);
        List<Suggestion> out = new java.util.ArrayList<>();
        for (Suggestion sg : SUGGESTIONS) {
            if (sg.command().startsWith(low) && !sg.command().trim().equals(low)) out.add(sg);
        }
        return out;
    }
}
