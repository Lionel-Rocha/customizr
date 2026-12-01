package com.vttcaseiro.model;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/**
 * A proxima sessao da campanha: datas propostas pelo mestre, quem pode em cada uma e a data escolhida. O horario e
 * guardado em milissegundos (UTC): cada pessoa ve no fuso do proprio computador.
 */
public class SessionPlan {

    public static final String YES = "YES";
    public static final String MAYBE = "MAYBE";
    public static final String NO = "NO";
    public static final int MAX_OPTIONS = 6;
    static final int MAX_PEOPLE = 60;
    static final int MAX_NAME = 60;
    static final int MAX_PLACE = 300;
    static final int MAX_NOTES = 1000;
    /** Chave de quem o mestre marcou na mao (nao entrou pela rede). */
    private static final String MANUAL = "manual:";
    /** 01/01/2000 a 01/01/2200. */
    private static final long MIN_TIME = 946_684_800_000L;
    private static final long MAX_TIME = 7_258_118_400_000L;
    private static final Locale PT = Locale.of("pt", "BR");

    public static class Option {
        public String id = UUID.randomUUID().toString();
        public long startsAt;

        public Option() {
        }

        public Option(long startsAt) {
            this.startsAt = startsAt;
        }
    }

    /** As respostas de uma pessoa: id da data -> YES, MAYBE ou NO. */
    public static class Person {
        public String name = "";
        public Map<String, String> answers = new HashMap<>();
    }

    /** Uma linha da tela. {@code key} null = ainda nao respondeu nada. */
    public record Row(String key, String name, Map<String, String> answers) {
    }

    /** Muda quando o mestre recomeca: resposta atrasada do plano antigo nao entra no novo. */
    private String id = UUID.randomUUID().toString();
    private List<Option> options = new ArrayList<>();
    private String chosenId;
    private int hours = 4;
    private String place = "";
    private String notes = "";
    /** id do jogador (ou "manual:nome") -> respostas. */
    private Map<String, Person> people = new LinkedHashMap<>();

    public String getId() { return id; }
    public int getHours() { return hours; }
    public void setHours(int hours) { this.hours = Math.max(1, Math.min(24, hours)); }
    public String getPlace() { return place; }
    public void setPlace(String place) { this.place = clip(place, MAX_PLACE); }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = clip(notes, MAX_NOTES); }

    /** Datas propostas, da mais cedo pra mais tarde. */
    public List<Option> getOptions() {
        return options.stream().sorted(Comparator.comparingLong(o -> o.startsAt)).toList();
    }

    public boolean isEmpty() { return options.isEmpty(); }

    public Optional<Option> chosen() {
        return options.stream().filter(o -> o.id.equals(chosenId)).findFirst();
    }

    /** Datas que aceitam resposta agora: todas, ou so a escolhida. */
    public List<Option> openOptions() {
        return chosen().map(List::of).orElseGet(this::getOptions);
    }

    /** @throws IllegalArgumentException data invalida, repetida, ou ja tem datas demais */
    public Option addOption(long startsAt) {
        if (startsAt < MIN_TIME || startsAt > MAX_TIME) throw new IllegalArgumentException("Essa data não vale.");
        if (options.stream().anyMatch(o -> o.startsAt == startsAt)) throw new IllegalArgumentException("Essa data já está na lista.");
        if (options.size() >= MAX_OPTIONS) throw new IllegalArgumentException("Dá pra propor até " + MAX_OPTIONS + " datas.");
        Option o = new Option(startsAt);
        options.add(o);
        return o;
    }

    public void removeOption(String optionId) {
        options.removeIf(o -> o.id.equals(optionId));
        if (optionId != null && optionId.equals(chosenId)) chosenId = null;
        cleanAnswers();
    }

    /** null = volta a perguntar sobre todas as datas. */
    public void choose(String optionId) {
        chosenId = options.stream().anyMatch(o -> o.id.equals(optionId)) ? optionId : null;
    }

    /** Recomeca do zero (o lugar e a duracao continuam, porque costumam ser os mesmos). */
    public void clear() {
        id = UUID.randomUUID().toString();
        options.clear();
        people.clear();
        chosenId = null;
        notes = "";
    }

    // ------------------------------------------------------------------ respostas

    /**
     * Guarda a resposta de um jogador.
     *
     * @param answer YES, MAYBE, NO ou null pra tirar
     * @return mudou alguma coisa? (false tambem quando o pedido nao vale)
     */
    public boolean answer(String planId, String optionId, String playerId, String name, String answer) {
        if (!id.equals(planId) || playerId == null || playerId.isBlank() || playerId.startsWith(MANUAL)) return false;
        if (!put(playerId, name, optionId, answer)) return false;
        // o mestre tinha marcado por essa pessoa: vale o que ela respondeu, e o resto vai junto
        Person mine = people.get(playerId);
        Person manual = people.remove(manualKey(name));
        if (manual != null && mine != null) manual.answers.forEach((o, a) -> { if (!o.equals(optionId)) mine.answers.putIfAbsent(o, a); });
        return true;
    }

    /** O mestre marca por alguem: numa linha que ja existe ({@code key}) ou pelo nome. */
    public boolean answerFor(String key, String name, String optionId, String answer) {
        String target = key != null && people.containsKey(key) ? key : manualKey(name);
        return target != null && put(target, name, optionId, answer);
    }

    public void removePerson(String key) {
        people.remove(key);
    }

    private static String manualKey(String name) {
        String n = clip(name, MAX_NAME).strip();
        return n.isEmpty() ? null : MANUAL + n.toLowerCase(Locale.ROOT);
    }

    private boolean put(String key, String name, String optionId, String answer) {
        if (answer != null && !valid(answer) || openOptions().stream().noneMatch(o -> o.id.equals(optionId))) return false;
        Person p = people.get(key);
        if (java.util.Objects.equals(p == null ? null : p.answers.get(optionId), answer)) return false;
        if (p == null) {
            if (people.size() >= MAX_PEOPLE) return false;
            p = new Person();
            people.put(key, p);
        }
        p.name = clip(name, MAX_NAME).strip();
        if (answer == null) p.answers.remove(optionId);
        else p.answers.put(optionId, answer);
        if (p.answers.isEmpty()) people.remove(key);
        return true;
    }

    private static boolean valid(String answer) {
        return YES.equals(answer) || MAYBE.equals(answer) || NO.equals(answer);
    }

    public String answerOf(String playerId, String optionId) {
        Person p = playerId == null ? null : people.get(playerId);
        return p == null ? null : p.answers.get(optionId);
    }

    /** Falta esta pessoa responder alguma data? */
    public boolean waitingFor(String playerId) {
        return openOptions().stream().anyMatch(o -> answerOf(playerId, o.id) == null);
    }

    public long count(String optionId, String answer) {
        return people.values().stream().filter(p -> answer.equals(p.answers.get(optionId))).count();
    }

    /** Quem respondeu e, depois, quem da campanha ainda nao respondeu. */
    public List<Row> rows(List<String> campaignPlayers) {
        List<Row> out = new ArrayList<>();
        people.forEach((key, p) -> out.add(new Row(key, p.name, Map.copyOf(p.answers))));
        for (String name : campaignPlayers) {
            String n = clip(name, MAX_NAME).strip();
            if (n.isEmpty() || out.stream().anyMatch(r -> r.name().equalsIgnoreCase(n))) continue;
            out.add(new Row(null, n, Map.of()));
        }
        out.sort(Comparator.comparing(Row::name, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    // ------------------------------------------------------------------ arquivo e rede

    /** Conserta o que veio estranho do arquivo ou da rede. */
    SessionPlan sanitize() {
        if (id == null || id.isBlank() || id.length() > 80) id = UUID.randomUUID().toString();
        options = options == null ? new ArrayList<>() : new ArrayList<>(options);
        java.util.Set<String> ids = new java.util.HashSet<>();
        options.removeIf(o -> o == null || o.id == null || o.id.isBlank() || o.id.length() > 80
                || o.startsAt < MIN_TIME || o.startsAt > MAX_TIME || !ids.add(o.id));
        while (options.size() > MAX_OPTIONS) options.remove(options.size() - 1);
        if (chosen().isEmpty()) chosenId = null;
        hours = Math.max(1, Math.min(24, hours));
        place = clip(place, MAX_PLACE);
        notes = clip(notes, MAX_NOTES);
        Map<String, Person> clean = new LinkedHashMap<>();
        if (people != null) people.forEach((key, p) -> {
            if (key == null || key.isBlank() || key.length() > 100 || p == null || clean.size() >= MAX_PEOPLE) return;
            p.name = clip(p.name, MAX_NAME).strip();
            if (p.answers == null) p.answers = new HashMap<>();
            if (!p.name.isEmpty()) clean.put(key, p);
        });
        people = clean;
        cleanAnswers();
        return this;
    }

    private void cleanAnswers() {
        people.values().forEach(p -> p.answers.entrySet().removeIf(e -> e.getValue() == null || !valid(e.getValue())
                || options.stream().noneMatch(o -> o.id.equals(e.getKey()))));
        people.values().removeIf(p -> p.answers.isEmpty());
    }

    private static String clip(String s, int max) {
        return s == null ? "" : s.length() > max ? s.substring(0, max) : s;
    }

    // ------------------------------------------------------------------ textos

    /** "qui., 10/12/2026 às 20:00" no fuso pedido. */
    public static String dateText(long startsAt, ZoneId zone) {
        ZonedDateTime t = Instant.ofEpochMilli(startsAt).atZone(zone);
        return t.getDayOfWeek().getDisplayName(TextStyle.SHORT, PT) + ", " + DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm").format(t);
    }

    /** Horario do relogio desse fuso em milissegundos. Vazio = esse horario nao existe la (pulo do horario de verao). */
    public static Optional<Long> toMillis(LocalDateTime local, ZoneId zone) {
        return zone.getRules().getValidOffsets(local).isEmpty() ? Optional.empty()
                : Optional.of(local.atZone(zone).toInstant().toEpochMilli());
    }

    /** "GMT-3", "GMT+5:30". */
    static String zoneText(long at, ZoneId zone) {
        ZoneOffset offset = zone.getRules().getOffset(Instant.ofEpochMilli(at));
        int minutes = offset.getTotalSeconds() / 60, abs = Math.abs(minutes);
        return "GMT" + (minutes < 0 ? "-" : "+") + abs / 60 + (abs % 60 == 0 ? "" : ":" + String.format("%02d", abs % 60));
    }

    /** Convite pra colar no WhatsApp, Discord... */
    public String invite(String campaign, ZoneId zone) {
        List<String> out = new ArrayList<>();
        Optional<Option> date = chosen();
        Function<Option, String> text = o -> dateText(o.startsAt, zone) + " (" + zoneText(o.startsAt, zone) + ")";
        if (date.isPresent()) {
            out.add("Próxima sessão de " + campaign + ": " + text.apply(date.get()));
        } else {
            out.add("Qual data dá pra você na próxima sessão de " + campaign + "?");
            for (Option o : getOptions()) out.add("- " + text.apply(o));
        }
        out.add("Duração: umas " + hours + " h");
        if (!place.isBlank()) out.add("Onde: " + place.strip());
        if (!notes.isBlank()) out.add(notes.strip());
        return String.join("\n", out);
    }

    /** Arquivo de calendario (.ics) da data escolhida. */
    public Optional<String> calendarFile(String campaign, Instant now) {
        return chosen().map(o -> {
            DateTimeFormatter utc = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
            Instant start = Instant.ofEpochMilli(o.startsAt);
            StringBuilder out = new StringBuilder();
            for (String line : List.of("BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Customizr//Proxima sessao//PT",
                    "BEGIN:VEVENT", "UID:" + escape(id) + "@customizr", "DTSTAMP:" + utc.format(now),
                    "DTSTART:" + utc.format(start), "DTEND:" + utc.format(start.plusSeconds(hours * 3600L)),
                    "SUMMARY:" + escape("RPG: " + campaign), "LOCATION:" + escape(place), "DESCRIPTION:" + escape(notes),
                    "END:VEVENT", "END:VCALENDAR")) {
                out.append(fold(line)).append("\r\n");
            }
            return out.toString();
        });
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replaceAll("\\R", "\\\\n")
                .replaceAll("\\p{Cntrl}", "");
    }

    /** Linha do .ics vai ate 75 bytes; a continuacao comeca com espaco (sem cortar uma letra no meio). */
    private static String fold(String line) {
        StringBuilder out = new StringBuilder();
        int bytes = 0;
        for (int i = 0; i < line.length(); ) {
            int cp = line.codePointAt(i);
            String c = Character.toString(cp);
            int size = c.getBytes(StandardCharsets.UTF_8).length;
            if (bytes + size > 75) {
                out.append("\r\n ");
                bytes = 1;
            }
            out.append(c);
            bytes += size;
            i += Character.charCount(cp);
        }
        return out.toString();
    }
}
