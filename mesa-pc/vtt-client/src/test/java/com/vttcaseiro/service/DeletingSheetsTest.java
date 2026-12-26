package com.vttcaseiro.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Copia atrasada de uma ficha que acabei de apagar nao traz ela de volta. */
class DeletingSheetsTest {
    @Test
    void ignoraCopiaAteOServidorConfirmar() {
        DeletingSheets d = new DeletingSheets();
        assertFalse(d.ignoresSync("ficha-1"));
        d.mark("ficha-1");
        assertTrue(d.ignoresSync("ficha-1"), "copia que chegou antes do apagar");
        assertFalse(d.ignoresSync("ficha-2"), "as outras fichas continuam chegando");
        d.done("ficha-1");
        assertFalse(d.ignoresSync("ficha-1"), "depois de confirmado (ou recuperado) volta ao normal");
        d.mark("ficha-3");
        d.clear();
        assertFalse(d.ignoresSync("ficha-3"), "saiu da mesa");
        d.mark(null);
        assertFalse(d.ignoresSync(null));
    }
}
