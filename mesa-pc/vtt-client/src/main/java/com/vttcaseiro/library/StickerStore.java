package com.vttcaseiro.library;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

/**
 * Figurinhas (ou GIFs) guardados por quem usa este computador, pra mandar em qualquer mesa. Cada uma e um arquivo da
 * pasta (nome = hash do conteudo); a lista vem das usadas por ultimo primeiro. Imagem parada grande e reduzida pra
 * {@link #STICKER_SIDE} px (figurinha nao precisa mais, e viaja pela rede); GIF fica como esta, pra continuar animado.
 */
public final class StickerStore {

    /** Lado maximo de uma figurinha parada. */
    public static final int STICKER_SIDE = 512;
    /** Quantas cabem na pasta (as mais antigas saem). */
    public static final int MAX_ITEMS = 300;
    /** Tamanho maximo de um arquivo (o mesmo das imagens da mesa). */
    public static final int MAX_BYTES = 4 * 1024 * 1024;

    private final Path folder;
    private final boolean shrink;

    /** @param shrink true = reduz imagem parada grande (figurinhas); false = guarda igual (GIFs). */
    public StickerStore(Path folder, boolean shrink) {
        this.folder = folder;
        this.shrink = shrink;
    }

    public Path folder() {
        return folder;
    }

    /** As guardadas, da usada por ultimo pra mais antiga. */
    public List<Path> list() {
        if (!Files.isDirectory(folder)) return List.of();
        List<Path> out = new ArrayList<>();
        try (Stream<Path> files = Files.list(folder)) {
            files.filter(p -> Files.isRegularFile(p) && extensionOf(p.getFileName().toString()) != null).forEach(out::add);
        } catch (IOException e) {
            return List.of();
        }
        out.sort((a, b) -> Long.compare(modified(b), modified(a)));
        return out;
    }

    /** Guarda (ou so marca como recente, se ja tinha). Devolve o arquivo. */
    public Path add(byte[] bytes) throws IOException {
        if (bytes == null || bytes.length == 0) throw new IOException("imagem vazia");
        String ext = extensionOf(bytes);
        if (ext == null) throw new IOException("não é uma imagem JPG, PNG ou GIF");
        if (shrink && !".gif".equals(ext)) {
            byte[] smaller = shrink(bytes);
            if (smaller != null) {
                bytes = smaller;
                ext = ".png";
            }
        }
        if (bytes.length > MAX_BYTES) throw new IOException("imagem grande demais (mais de 4 MB)");
        Files.createDirectories(folder);
        Path target = folder.resolve(hash(bytes) + ext);
        if (!Files.exists(target)) AtomicFiles.writeBytes(target, bytes);
        touch(target);
        trim();
        return target;
    }

    /** Usou agora: vai pro comeco da lista. */
    public void touch(Path file) {
        try {
            if (inside(file)) Files.setLastModifiedTime(file, FileTime.fromMillis(System.currentTimeMillis()));
        } catch (IOException ignored) {
            // so a ordem da lista
        }
    }

    public void remove(Path file) throws IOException {
        if (inside(file)) Files.deleteIfExists(file);
    }

    private boolean inside(Path file) {
        return file != null && file.toAbsolutePath().normalize().getParent() != null
                && file.toAbsolutePath().normalize().getParent().equals(folder.toAbsolutePath().normalize());
    }

    private void trim() {
        List<Path> all = list();
        for (int i = MAX_ITEMS; i < all.size(); i++) {
            try {
                Files.deleteIfExists(all.get(i));
            } catch (IOException ignored) {
                // fica pra proxima
            }
        }
    }

    private static long modified(Path p) {
        try {
            return Files.getLastModifiedTime(p).toMillis();
        } catch (IOException e) {
            return 0;
        }
    }

    /** Imagem parada maior que {@link #STICKER_SIDE}: PNG reduzido (null = nao precisa ou nao deu). */
    static byte[] shrink(byte[] bytes) {
        try {
            java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(new ByteArrayInputStream(bytes));
            if (img == null) return null;
            int w = img.getWidth();
            int h = img.getHeight();
            if (w <= STICKER_SIDE && h <= STICKER_SIDE) return null;
            double scale = Math.min((double) STICKER_SIDE / w, (double) STICKER_SIDE / h);
            int nw = Math.max(1, (int) Math.round(w * scale));
            int nh = Math.max(1, (int) Math.round(h * scale));
            java.awt.image.BufferedImage out = new java.awt.image.BufferedImage(nw, nh, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics2D g = out.createGraphics();
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(java.awt.RenderingHints.KEY_RENDERING, java.awt.RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(img, 0, 0, nw, nh, null);
            g.dispose();
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            javax.imageio.ImageIO.write(out, "png", buf);
            return buf.toByteArray();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Extensao pelo conteudo (PNG, JPG ou GIF), ou null. */
    public static String extensionOf(byte[] b) {
        if (b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return ".png";
        if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return ".jpg";
        if (b.length >= 6 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F' && b[3] == '8') return ".gif";
        return null;
    }

    private static String extensionOf(String name) {
        String n = name.toLowerCase(java.util.Locale.ROOT);
        return n.endsWith(".png") ? ".png" : n.endsWith(".jpg") ? ".jpg" : n.endsWith(".gif") ? ".gif" : null;
    }

    /** A imagem (pelo conteudo) e um GIF. */
    public static boolean isGif(byte[] b) {
        return ".gif".equals(b == null ? null : extensionOf(b));
    }

    private static String hash(byte[] b) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b)).substring(0, 32);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
