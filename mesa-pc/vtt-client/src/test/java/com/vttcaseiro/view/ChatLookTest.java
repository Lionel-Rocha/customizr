package com.vttcaseiro.view;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Tamanho e cor da letra do chat (Configuracoes). */
class ChatLookTest {
    @AfterEach
    void back() {
        ChatLook.set(0, null);
    }

    @Test
    void themeLookAddsNoStyle() {
        ChatLook.set(0, "");
        assertEquals("", ChatLook.textStyle(true, false));
        assertEquals("", ChatLook.textStyle(false, false));
    }

    @Test
    void sizeAndColorGoToTheTextButLinksKeepTheirColor() {
        ChatLook.set(18, "#80C0FF");
        assertEquals("-fx-font-size: 18px;-fx-text-fill: #80C0FF;", ChatLook.textStyle(true, false));
        assertEquals("-fx-font-size: 18px;-fx-fill: #80C0FF;", ChatLook.textStyle(false, false));
        assertEquals("-fx-font-size: 18px;", ChatLook.textStyle(false, true), "link e emote: so o tamanho");
    }

    @Test
    void badValuesAreIgnoredOrClamped() {
        ChatLook.set(500, "red; -fx-effect: x");
        assertEquals("-fx-font-size: 32px;", ChatLook.textStyle(true, false));
        ChatLook.set(3, null);
        assertEquals("-fx-font-size: 9px;", ChatLook.textStyle(true, false));
    }
}
