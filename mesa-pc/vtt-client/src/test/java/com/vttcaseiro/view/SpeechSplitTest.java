package com.vttcaseiro.view;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SpeechSplitTest {

    @Test
    void quotesAndDashAreSpeech() {
        List<SpeechSplit.Piece> p = SpeechSplit.split("Ele grita \"Parem!\" e corre.");
        assertEquals(List.of(new SpeechSplit.Piece("Ele grita ", false), new SpeechSplit.Piece("\"Parem!\"", true),
                new SpeechSplit.Piece(" e corre.", false)), p);
        assertEquals(List.of(new SpeechSplit.Piece("— Quem está aí?", true)), SpeechSplit.split("— Quem está aí?"));
        assertTrue(SpeechSplit.hasSpeech("Lyra: “Vamos.”"));
        assertTrue(SpeechSplit.hasSpeech("narração\n— fala"));
    }

    @Test
    void loneQuotesAreNotSpeech() {
        assertFalse(SpeechSplit.hasSpeech("tem 5\" de altura"));
        assertFalse(SpeechSplit.hasSpeech("\"\""));
        assertFalse(SpeechSplit.hasSpeech("um - traço comum"));
        assertEquals("abc", SpeechSplit.split("abc").get(0).text());
    }
}
