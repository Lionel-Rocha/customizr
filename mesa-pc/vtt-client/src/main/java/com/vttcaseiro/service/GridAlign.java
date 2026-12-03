package com.vttcaseiro.service;

/**
 * Alinhar a grade com a grade desenhada na imagem do mapa: o mestre arrasta um retangulo por cima de algumas casas do
 * desenho e diz quantas sao. Sai o tamanho da casa (em pixels da imagem) e quanto cortar da borda de cima e da esquerda
 * pra a grade do desenho comecar no canto (a grade da mesa sempre comeca no 0,0: neblina, tokens e paredes contam
 * assim). Sem tela, pra testar.
 */
public final class GridAlign {
    /** Tamanho da casa em pixels da imagem e o corte da borda (0 = ja alinhado). */
    public record Result(double cellPx, int cropLeft, int cropTop) {
        public boolean needsCrop() {
            return cropLeft > 0 || cropTop > 0;
        }
    }

    private GridAlign() {
    }

    /** Quantas casas da grade atual cabem no comprimento (pra sugerir no dialogo); no minimo 1. */
    public static int guessCells(double lengthPx, double currentCell) {
        if (!(currentCell > 1) || !(lengthPx > 0)) return 1;
        return (int) Math.max(1, Math.min(200, Math.round(lengthPx / currentCell)));
    }

    /**
     * @param x,y,w,h      o retangulo, em pixels do mapa como aparece na mesa
     * @param across,down  quantas casas do desenho o retangulo cobre
     * @param imagePerMap  pixels da imagem por pixel do mapa (1 = imagem no tamanho original)
     */
    public static Result compute(double x, double y, double w, double h, int across, int down, double imagePerMap) {
        if (across < 1 || down < 1 || !(w > 0) || !(h > 0) || !(imagePerMap > 0)) {
            throw new IllegalArgumentException("Arraste um retângulo e diga quantas casas ele cobre.");
        }
        double cell = (w / across + h / down) / 2 * imagePerMap;
        if (!(cell >= 10)) throw new IllegalArgumentException("Casa pequena demais (menos de 10 px): arraste por cima de mais casas.");
        if (cell > com.vttcaseiro.model.GridSettings.MAX_CELL_SIZE) {
            throw new IllegalArgumentException("Casa grande demais: confira quantas casas o retângulo cobre.");
        }
        return new Result(cell, crop(x * imagePerMap, cell), crop(y * imagePerMap, cell));
    }

    /** Quanto cortar pra a linha da grade do desenho que passa em {@code start} cair no 0. */
    static int crop(double start, double cell) {
        double r = start % cell;
        if (r < 0) r += cell;
        int c = (int) Math.round(r);
        return c < 1 || c >= Math.round(cell) - 0.5 ? 0 : c; // menos de 1 px de diferenca: ja esta alinhado
    }
}
