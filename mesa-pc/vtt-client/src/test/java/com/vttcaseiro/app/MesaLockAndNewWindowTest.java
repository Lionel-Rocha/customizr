package com.vttcaseiro.app;

import com.vttcaseiro.view.MesaSelectorView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Duas mesas ao mesmo tempo, cada uma na sua janela: a mesma mesa nunca em duas, e senha nunca na linha de comando. */
class MesaLockAndNewWindowTest {

    @Test
    void aMesaOpensInOneWindowOnly(@TempDir Path dir) throws Exception {
        Path mesa = Files.createDirectories(dir.resolve("Campanha"));
        Path outra = Files.createDirectories(dir.resolve("Outra"));
        assertFalse(MesaLock.inUse(mesa));
        assertTrue(MesaLock.acquire(mesa));
        try {
            assertFalse(MesaLock.acquire(mesa), "a segunda janela nao pega a mesma mesa");
            assertFalse(MesaLock.acquire(dir.resolve("Campanha").resolve("..").resolve("Campanha")), "nem pelo caminho torto");
            assertTrue(MesaLock.inUse(mesa));
            assertTrue(MesaLock.acquire(outra), "outra mesa abre normal");
        } finally {
            MesaLock.release(mesa);
            MesaLock.release(outra);
        }
        assertFalse(MesaLock.inUse(mesa), "fechou: libera");
        assertTrue(MesaLock.acquire(mesa));
        MesaLock.release(mesa);
    }

    @Test
    void newWindowGetsTheMesaButNeverThePasswordsOnTheCommandLine(@TempDir Path dir) {
        Path mesa = dir.resolve("Online - ponte ABC");
        List<String> cmd = NewWindow.command(mesa, true);
        int i = cmd.indexOf(NewWindow.MESA_ARG);
        assertTrue(i > 0);
        assertEquals(mesa.toAbsolutePath().toString(), cmd.get(i + 1));
        assertTrue(cmd.contains(NewWindow.JOIN_ARG));
        assertFalse(String.join(" ", cmd).contains("segredo"));

        NewWindow.Start start = NewWindow.parse(cmd);
        assertNotNull(start);
        assertEquals(mesa.toAbsolutePath(), start.mesa());
        assertTrue(start.join());
        assertNull(NewWindow.parse(List.of()), "sem argumento: tela de escolher mesa, como sempre");
        assertNull(NewWindow.parse(List.of(NewWindow.MESA_ARG)));
        assertFalse(NewWindow.parse(NewWindow.command(mesa, false)).join());
    }

    @Test
    void joinDataTravelsThroughStandardInput() {
        MesaSelectorView.JoinRequest req = new MesaSelectorView.JoinRequest("Ana", "", "", "ABC", "segredo", false, false, null, true);
        String json = new com.google.gson.Gson().toJson(req);
        MesaSelectorView.JoinRequest back = NewWindow.readJoin(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
        assertEquals(req, back);
        assertNull(NewWindow.readJoin(new ByteArrayInputStream("lixo".getBytes(StandardCharsets.UTF_8))));
        assertNull(NewWindow.readJoin(new ByteArrayInputStream(new byte[0])));
    }
}
