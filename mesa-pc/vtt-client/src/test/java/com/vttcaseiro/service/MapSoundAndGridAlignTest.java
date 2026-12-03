package com.vttcaseiro.service;

import com.vttcaseiro.importer.MapImageFit;
import com.vttcaseiro.library.LibraryStorage;
import com.vttcaseiro.model.MapSound;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.Wall;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Sons presos no mapa (volume pela distancia, parede abafa) e alinhar a grade com o desenho do mapa. */
class MapSoundAndGridAlignTest {

    private static final double PPF = 14; // 70 px por casa de 5 pes

    private static MapSound sound(double x, double y, int feet) {
        MapSound s = new MapSound("Fogueira", x, y, feet);
        s.setSound("fogo.ogg", "fogo");
        return s;
    }

    @Test
    void volumeFallsWithDistanceAndEndsAtTheRadius() {
        MapSound s = sound(0, 0, 30); // 30 pes = 420 px
        assertEquals(1.0, SoundReach.gain(s, 0, 0, List.of(), PPF), 1e-9, "em cima: cheio");
        assertEquals(0.5, SoundReach.gain(s, 210, 0, List.of(), PPF), 1e-9, "na metade do raio");
        assertEquals(0.0, SoundReach.gain(s, 420, 0, List.of(), PPF), 1e-9, "no fim do raio some");
        assertEquals(0.0, SoundReach.gain(s, 1000, 0, List.of(), PPF), 1e-9);
        s.setOn(false);
        assertEquals(0.0, SoundReach.gain(s, 0, 0, List.of(), PPF), 1e-9, "desligado");
    }

    @Test
    void wallsMuffleWindowsLessOpenDoorsNot() {
        MapSound s = sound(0, 0, 30);
        Wall wall = new Wall(100, -200, 100, 200, false);
        assertEquals(0.5 * SoundReach.THROUGH_WALL, SoundReach.gain(s, 210, 0, List.of(wall), PPF), 1e-9);
        Wall window = new Wall(100, -200, 100, 200, false);
        window.setKind(false, true);
        assertEquals(0.5 * SoundReach.THROUGH_WINDOW, SoundReach.gain(s, 210, 0, List.of(window), PPF), 1e-9);
        Wall door = new Wall(100, -200, 100, 200, true);
        door.setOpen(true);
        assertEquals(0.5, SoundReach.gain(s, 210, 0, List.of(door), PPF), 1e-9, "porta aberta nao abafa");
        assertEquals(0.5, SoundReach.gain(s, 0, 210, List.of(wall), PPF), 1e-9, "parede que nao esta no caminho");
        s.setMuffled(false);
        assertEquals(0.5, SoundReach.gain(s, 210, 0, List.of(wall), PPF), 1e-9, "sino atravessa parede");
    }

    @Test
    void theClosestTokenOfThePersonCounts() {
        MapSound s = sound(0, 0, 30);
        double g = SoundReach.gain(s, List.of(new double[]{900, 0}, new double[]{105, 0}), List.of(), PPF);
        assertEquals(0.75, g, 1e-9);
        assertEquals(0, SoundReach.gain(s, List.of(), List.of(), PPF), 1e-9);
    }

    @Test
    void soundsAreCleanedAndBelongToTheirFloor() {
        MapSound s = new MapSound(null, Double.NaN, 5, 99999);
        s.setVolume(7);
        s.setSound("  ", "x");
        assertEquals("Som", s.getName());
        assertEquals(0, s.getX());
        assertEquals(MapSound.MAX_FEET, s.getRadiusFeet());
        assertEquals(1, s.getVolume());
        assertNull(s.getSoundId());

        SceneModel scene = new SceneModel();
        int floor = scene.addFloor("Porão", false).id;
        MapSound down = sound(10, 10, 20);
        down.setFloor(floor);
        scene.getSounds().add(down);
        scene.getSounds().add(sound(0, 0, 20));
        assertTrue(scene.removeFloor(floor));
        assertEquals(1, scene.getSounds().size(), "o som do andar apagado vai junto");

        List<MapSound> many = new java.util.ArrayList<>();
        for (int i = 0; i < SceneModel.MAX_SOUNDS + 5; i++) many.add(sound(i, i, 10));
        scene.setSounds(many);
        assertEquals(SceneModel.MAX_SOUNDS, scene.getSounds().size());
    }

    @Test
    void onlyTheMasterPutsSoundsOnTheMap(@TempDir Path dir) throws Exception {
        SceneModel scene = new SceneModel();
        TableAndEncounterTest.FakePort port = new TableAndEncounterTest.FakePort();
        TableService table = new TableService(new SceneService(scene), new CharacterService(new LibraryStorage(dir)), port);
        MapSound s = sound(50, 50, 20);
        assertTrue(table.addSound(s));
        table.editSound(s, x -> x.setRadiusFeet(60));
        assertEquals(60, scene.getSounds().get(0).getRadiusFeet());
        port.gm = false;
        assertFalse(table.addSound(sound(0, 0, 10)));
        table.removeSound(s);
        assertEquals(1, scene.getSounds().size(), "jogador nao tira");
        port.gm = true;
        table.removeSound(s);
        assertTrue(scene.getSounds().isEmpty());
    }

    @Test
    void gridAlignMeasuresTheCellAndTheBorderToCut() {
        // 3 x 2 casas de 50 px desenhadas a partir de (120, 85) na imagem em tamanho original
        GridAlign.Result r = GridAlign.compute(120, 85, 150, 100, 3, 2, 1.0);
        assertEquals(50, r.cellPx(), 1e-9);
        assertEquals(20, r.cropLeft());
        assertEquals(35, r.cropTop());
        assertTrue(r.needsCrop());

        // mapa mostrado na metade do tamanho da imagem: a conta volta pra pixels da imagem
        GridAlign.Result half = GridAlign.compute(60, 42.5, 75, 50, 3, 2, 2.0);
        assertEquals(50, half.cellPx(), 1e-9);
        assertEquals(20, half.cropLeft());

        GridAlign.Result aligned = GridAlign.compute(100.3, 199.8, 100, 100, 1, 1, 1.0);
        assertFalse(aligned.needsCrop(), "menos de 1 px: ja esta alinhado");

        assertEquals(3, GridAlign.guessCells(150, 50));
        assertEquals(1, GridAlign.guessCells(10, 50));
        assertThrows(IllegalArgumentException.class, () -> GridAlign.compute(0, 0, 30, 30, 5, 5, 1.0), "casa pequena demais");
        assertThrows(IllegalArgumentException.class, () -> GridAlign.compute(0, 0, 30, 30, 0, 1, 1.0));
    }

    @Test
    void cropCutsTheBorderOfTheMapImage() throws Exception {
        BufferedImage img = new BufferedImage(100, 80, BufferedImage.TYPE_INT_ARGB);
        img.setRGB(10, 5, 0xFFFF0000);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        MapImageFit.Fitted cut = MapImageFit.crop(out.toByteArray(), "abc.png", 10, 5);
        assertEquals(".png", cut.extension());
        BufferedImage back = ImageIO.read(new ByteArrayInputStream(cut.bytes()));
        assertEquals(90, back.getWidth());
        assertEquals(75, back.getHeight());
        assertEquals(0xFFFF0000, back.getRGB(0, 0), "o ponto (10,5) virou o canto");
        assertThrows(java.io.IOException.class, () -> MapImageFit.crop(out.toByteArray(), "abc.png", 100, 0));
    }
}
