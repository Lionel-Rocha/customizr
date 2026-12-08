package com.vttcaseiro.view;

import javafx.stage.FileChooser;

import java.util.List;
import java.util.Locale;

/**
 * Tipos de imagem que a mesa aceita em tudo (mapa, token, objeto, efeito, retrato, galeria): JPG, JPEG, PNG e GIF.
 * GIF animado continua animado (os bytes viajam intactos e a tela usa ImageView).
 */
public final class ImageFiles {

    public static final List<String> EXTENSIONS = List.of(".png", ".jpg", ".jpeg", ".gif");

    private ImageFiles() {
    }

    /** Filtro das janelas de escolher arquivo. */
    public static FileChooser.ExtensionFilter filter() {
        return new FileChooser.ExtensionFilter("Imagens (JPG, JPEG, PNG, GIF)", "*.png", "*.jpg", "*.jpeg", "*.gif",
                "*.PNG", "*.JPG", "*.JPEG", "*.GIF");
    }

    /** Imagem da tela (ex.: copiada de outro programa) em PNG; null se nao der. */
    public static byte[] toPng(javafx.scene.image.Image img) {
        if (img == null || img.getPixelReader() == null) return null;
        int w = (int) img.getWidth();
        int h = (int) img.getHeight();
        if (w <= 0 || h <= 0 || (long) w * h > 4096L * 4096L) return null;
        int[] argb = new int[w * h];
        img.getPixelReader().getPixels(0, 0, w, h, javafx.scene.image.PixelFormat.getIntArgbInstance(), argb, 0, w);
        java.awt.image.BufferedImage out = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        out.setRGB(0, 0, w, h, argb, 0, w);
        java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
        try {
            if (!javax.imageio.ImageIO.write(out, "png", buf)) return null;
        } catch (java.io.IOException ex) {
            return null;
        }
        return buf.toByteArray();
    }

    /** O arquivo e de um tipo aceito? (pelo nome; o conteudo a tela confere ao abrir) */
    public static boolean accepts(String fileName) {
        if (fileName == null) return false;
        String lower = fileName.toLowerCase(Locale.ROOT);
        return EXTENSIONS.stream().anyMatch(lower::endsWith);
    }
}
