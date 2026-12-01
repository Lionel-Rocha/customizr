package com.vttcaseiro.model;

import com.google.gson.Gson;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Proxima sessao: datas, respostas, data escolhida, fuso, convite, calendario e dados estranhos. */
class SessionPlanTest {

    private static final ZoneId SP = ZoneId.of("America/Sao_Paulo");
    /** 10/12/2026 20:00 em Sao Paulo. */
    private static final long THURSDAY = Instant.parse("2026-12-10T23:00:00Z").toEpochMilli();
    private static final long HOUR = 3_600_000L;

    private final SessionPlan plan = new SessionPlan();

    private boolean answer(SessionPlan.Option o, String id, String name, String value) {
        return plan.answer(plan.getId(), o.id, id, name, value);
    }

    @Test
    void datesAreSortedLimitedAndNotRepeated() {
        plan.addOption(THURSDAY + 24 * HOUR);
        SessionPlan.Option first = plan.addOption(THURSDAY);
        assertEquals(first.id, plan.getOptions().get(0).id);
        assertThrows(IllegalArgumentException.class, () -> plan.addOption(THURSDAY));
        assertThrows(IllegalArgumentException.class, () -> plan.addOption(0));
        assertThrows(IllegalArgumentException.class, () -> plan.addOption(Long.MAX_VALUE));
        for (int i = 2; i < SessionPlan.MAX_OPTIONS; i++) plan.addOption(THURSDAY + i * 100 * HOUR);
        assertThrows(IllegalArgumentException.class, () -> plan.addOption(THURSDAY + HOUR));
    }

    @Test
    void answersAreKeptPerPersonAndWrongOnesAreRefused() {
        SessionPlan.Option a = plan.addOption(THURSDAY), b = plan.addOption(THURSDAY + HOUR);
        assertTrue(plan.waitingFor("ana"));
        assertTrue(answer(a, "ana", "Ana", SessionPlan.YES));
        assertFalse(answer(a, "ana", "Ana", SessionPlan.YES), "igual: nao muda nada");
        assertTrue(plan.waitingFor("ana"), "falta a outra data");
        assertTrue(answer(b, "ana", "Ana", SessionPlan.NO));
        assertFalse(plan.waitingFor("ana"));
        assertTrue(answer(a, "beto", "Beto", SessionPlan.MAYBE));
        assertEquals(1, plan.count(a.id, SessionPlan.YES));
        assertEquals(1, plan.count(a.id, SessionPlan.MAYBE));

        assertFalse(answer(a, "ana", "Ana", "TALVEZ"));
        assertFalse(answer(a, null, "Ana", SessionPlan.NO));
        assertFalse(answer(a, "manual:ana", "Ana", SessionPlan.NO), "nao entra na linha do mestre");
        assertFalse(plan.answer(plan.getId(), "outra", "ana", "Ana", SessionPlan.NO));
        assertFalse(plan.answer("plano antigo", a.id, "ana", "Ana", SessionPlan.NO));
        assertFalse(plan.answer(null, a.id, "ana", "Ana", SessionPlan.NO));

        assertTrue(answer(a, "beto", "Beto", null));
        assertEquals(1, plan.rows(List.of()).size(), "sem nenhuma resposta, a linha sai");
        plan.removeOption(b.id);
        assertNull(plan.answerOf("ana", b.id));
    }

    @Test
    void afterChoosingOnlyThatDateCanBeAnswered() {
        SessionPlan.Option a = plan.addOption(THURSDAY), b = plan.addOption(THURSDAY + HOUR);
        answer(a, "ana", "Ana", SessionPlan.NO);
        plan.choose(b.id);
        assertTrue(plan.waitingFor("ana"), "ainda nao falou da data marcada");
        assertFalse(answer(a, "ana", "Ana", SessionPlan.YES));
        assertTrue(answer(b, "ana", "Ana", SessionPlan.YES));
        plan.choose(null);
        assertEquals(SessionPlan.NO, plan.answerOf("ana", a.id), "as outras respostas continuam");
        plan.choose("nao existe");
        assertTrue(plan.chosen().isEmpty());
        plan.choose(b.id);
        plan.removeOption(b.id);
        assertTrue(plan.chosen().isEmpty());

        String old = plan.getId();
        plan.setPlace("Casa da Ana");
        plan.setNotes("Levem dados");
        plan.clear();
        assertTrue(plan.isEmpty() && plan.rows(List.of()).isEmpty() && plan.getNotes().isEmpty());
        assertEquals("Casa da Ana", plan.getPlace());
        assertNotEquals(old, plan.getId(), "resposta atrasada nao entra no plano novo");
    }

    @Test
    void masterAnswersForSomeoneAndTheirOwnAnswerWinsLater() {
        SessionPlan.Option a = plan.addOption(THURSDAY), b = plan.addOption(THURSDAY + HOUR);
        assertEquals(List.of("Ana", "Beto"), plan.rows(List.of("Beto", "Ana", " ")).stream().map(SessionPlan.Row::name).toList());
        assertTrue(plan.answerFor(null, "Ana", a.id, SessionPlan.NO));
        assertTrue(plan.answerFor(null, "ANA", b.id, SessionPlan.YES));
        assertFalse(plan.answerFor(null, "  ", a.id, SessionPlan.YES));
        assertEquals(2, plan.rows(List.of("Ana", "Beto")).size(), "a mesma pessoa nao aparece duas vezes");

        assertTrue(answer(a, "id-ana", "Ana", SessionPlan.YES));
        assertEquals(1, plan.rows(List.of("Ana")).size());
        assertEquals(SessionPlan.YES, plan.answerOf("id-ana", a.id), "vale o que ela disse");
        assertEquals(SessionPlan.YES, plan.answerOf("id-ana", b.id), "o resto que o mestre marcou continua");
        assertTrue(plan.answerFor("id-ana", "Ana", a.id, SessionPlan.MAYBE), "o mestre corrige a linha dela");
        plan.removePerson("id-ana");
        assertTrue(plan.rows(List.of()).isEmpty());
    }

    @Test
    void peopleAreLimited() {
        SessionPlan.Option a = plan.addOption(THURSDAY);
        for (int i = 0; i < SessionPlan.MAX_PEOPLE + 5; i++) answer(a, "p" + i, "P" + i, SessionPlan.YES);
        assertEquals(SessionPlan.MAX_PEOPLE, plan.count(a.id, SessionPlan.YES));
        assertTrue(answer(a, "p0", "P0", SessionPlan.NO), "quem ja esta na lista continua podendo mudar");
    }

    @Test
    void everyoneSeesTheTimeInTheirOwnZone() {
        assertEquals("qui., 10/12/2026 às 20:00", SessionPlan.dateText(THURSDAY, SP));
        assertEquals("qui., 10/12/2026 às 23:00", SessionPlan.dateText(THURSDAY, ZoneId.of("Europe/Lisbon")));
        assertEquals(THURSDAY, SessionPlan.toMillis(LocalDateTime.of(2026, 12, 10, 20, 0), SP).orElseThrow());
        assertEquals("GMT-3", SessionPlan.zoneText(THURSDAY, SP));
        assertEquals("GMT+5:30", SessionPlan.zoneText(THURSDAY, ZoneId.of("Asia/Kolkata")));
        assertTrue(SessionPlan.toMillis(LocalDateTime.of(2026, 3, 8, 2, 30), ZoneId.of("America/New_York")).isEmpty(),
                "horario pulado pelo horario de verao");
    }

    @Test
    void inviteAndCalendarFile() {
        SessionPlan.Option a = plan.addOption(THURSDAY);
        plan.addOption(THURSDAY + 24 * HOUR);
        plan.setPlace("Rua A, 10; fundos");
        plan.setNotes("Linha 1\nBEGIN:VEVENT\r\n" + "ação ".repeat(30));
        assertTrue(plan.invite("Fogo", SP).contains("- qui., 10/12/2026 às 20:00 (GMT-3)"));
        assertTrue(plan.calendarFile("Fogo", Instant.EPOCH).isEmpty(), "so com a data marcada");
        plan.choose(a.id);
        assertTrue(plan.invite("Fogo", SP).startsWith("Próxima sessão de Fogo: qui., 10/12/2026"));

        String ics = plan.calendarFile("Fogo, a \\ saga", Instant.EPOCH).orElseThrow();
        assertTrue(ics.contains("DTSTART:20261210T230000Z\r\n"), ics);
        assertTrue(ics.contains("DTEND:20261211T030000Z\r\n"));
        assertTrue(ics.contains("SUMMARY:RPG: Fogo\\, a \\\\ saga\r\n"));
        assertTrue(ics.contains("LOCATION:Rua A\\, 10\\; fundos\r\n"));
        assertEquals(1, ics.split("(?m)^BEGIN:VEVENT", -1).length - 1, "o recado nao cria outro evento");
        for (String line : ics.split("\r\n")) assertTrue(line.getBytes(StandardCharsets.UTF_8).length <= 75, line);
        assertTrue(ics.replace("\r\n ", "").contains("Linha 1\\nBEGIN:VEVENT\\nação ação"), "juntando as linhas, o texto volta inteiro");
        assertFalse(ics.replace("\r\n", "").contains("\n"));
    }

    @Test
    void strangeDataFromAFileOrTheNetworkIsFixed() {
        SessionPlan bad = new Gson().fromJson("{\"id\":null,\"options\":[null,{\"id\":\"a\",\"startsAt\":" + THURSDAY + "},"
                + "{\"id\":\"a\",\"startsAt\":" + (THURSDAY + 1) + "},{\"id\":\"b\",\"startsAt\":-5},{\"startsAt\":5}],"
                + "\"chosenId\":\"zzz\",\"hours\":999,\"place\":null,\"notes\":\"" + "x".repeat(5000) + "\",\"people\":{\"p\":null,"
                + "\"q\":{\"name\":null,\"answers\":{\"a\":\"YES\"}},\"r\":{\"name\":\"Rui\",\"answers\":{\"a\":\"YES\",\"b\":\"YES\",\"c\":null}},"
                + "\"s\":{\"name\":\"Sá\",\"answers\":null}}}", SessionPlan.class).sanitize();
        assertNotNull(bad.getId());
        assertEquals(1, bad.getOptions().size());
        assertTrue(bad.chosen().isEmpty());
        assertEquals(24, bad.getHours());
        assertEquals("", bad.getPlace());
        assertEquals(SessionPlan.MAX_NOTES, bad.getNotes().length());
        assertEquals(List.of("Rui"), bad.rows(List.of()).stream().map(SessionPlan.Row::name).toList());
        new Gson().fromJson("{\"options\":null,\"people\":null}", SessionPlan.class).sanitize();
    }

    @Test
    void itIsSavedWithTheCampaignAndOldFilesStillOpen(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve(Campaign.FILE), "{\"nextSession\":null}");
        Campaign old = Campaign.load(dir);
        SessionPlan.Option a = old.getNextSession().addOption(THURSDAY);
        old.getNextSession().answer(old.getNextSession().getId(), a.id, "ana", "Ana", SessionPlan.YES);
        old.save(dir);

        Campaign again = Campaign.load(dir);
        assertEquals(old.getNextSession().getId(), again.getNextSession().getId());
        assertEquals(SessionPlan.YES, again.getNextSession().answerOf("ana", a.id));
        assertEquals(SessionPlan.YES, again.publicCopy().getNextSession().answerOf("ana", a.id), "os jogadores veem quem vai");
    }
}
