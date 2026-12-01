package com.vttcaseiro.model;

/**
 * Como o token era antes de se transformar. Fica so na {@link Campaign} do mestre, e nao no token: o token vai pros
 * jogadores, e um disfarce seria descoberto olhando os dados.
 */
public class OriginalForm {
    public String imageAssetId;
    public String imagePath;
    public String imageData;
    public double widthCells = 1;
    public double heightCells = 1;
    public int visionFeet;
    /** Os PV temporarios da forma somem quando ela acaba. */
    public boolean dropTempHp;
    /** Ja avisou que os PV temporarios acabaram. */
    public boolean warned;
}
