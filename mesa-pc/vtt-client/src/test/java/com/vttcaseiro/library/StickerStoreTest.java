package com.vttcaseiro.library;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Figurinhas e GIFs guardados: reduz imagem parada grande, GIF fica igual, a usada por ultimo vem primeiro. */
class StickerStoreTest {

    private static byte[] png(int w, int h) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB), "png", out);
        return out.toByteArray();
    }

    private static byte[] gif() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new BufferedImage(900, 900, BufferedImage.TYPE_INT_RGB), "gif", out);
        return out.toByteArray();
    }

    @Test
    void keepsShrinksAndOrders(@TempDir Path dir) throws Exception {
        StickerStore store = new StickerStore(dir.resolve("figurinhas"), true);
        assertEquals(List.of(), store.list(), "sem pasta: lista vazia (nem cria)");
        assertFalse(Files.exists(dir.resolve("figurinhas")));

        Path big = store.add(png(2000, 1000));
        BufferedImage read = javax.imageio.ImageIO.read(big.toFile());
        assertEquals(StickerStore.STICKER_SIDE, read.getWidth(), "reduzida pro lado maximo");
        assertEquals(StickerStore.STICKER_SIDE / 2, read.getHeight());

        Path small = store.add(png(64, 64));
        Path gif = store.add(gif());
        assertTrue(gif.toString().endsWith(".gif"));
        BufferedImage g = javax.imageio.ImageIO.read(gif.toFile());
        assertEquals(900, g.getWidth(), "GIF nao e mexido (continua animado)");

        Files.setLastModifiedTime(big, java.nio.file.attribute.FileTime.fromMillis(1000));
        Files.setLastModifiedTime(small, java.nio.file.attribute.FileTime.fromMillis(2000));
        Files.setLastModifiedTime(gif, java.nio.file.attribute.FileTime.fromMillis(3000));
        assertEquals(List.of(gif, small, big), store.list());
        store.touch(big);
        assertEquals(big, store.list().get(0), "usada agora vai pra frente");
        assertEquals(small, store.add(png(64, 64)), "a mesma imagem nao duplica");
        assertEquals(3, store.list().size());

        Path outside = Files.writeString(dir.resolve("fora.png"), "x");
        store.remove(outside);
        assertTrue(Files.exists(outside), "so apaga dentro da pasta dela");
        store.remove(small);
        assertEquals(2, store.list().size());

        assertThrows(java.io.IOException.class, () -> store.add("nao e imagem".getBytes()));
        assertTrue(StickerStore.isGif(gif()));
        assertFalse(StickerStore.isGif(png(2, 2)));
    }
}
