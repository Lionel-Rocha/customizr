package com.vttcaseiro.app;

import com.vttcaseiro.character.CharacterTrait;
import com.vttcaseiro.mob.MobSheet;
import com.vttcaseiro.model.TokenModel;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.stage.FileChooser;
import java.io.File;
import java.io.IOException;

/**
 * NPC rapido: cria um NPC com nome, raca e atributos em poucos cliques.
 * Separado do Main pra ele ficar menor; o resto da tela e acessado por {@code ui}.
 */
final class QuickNpc {
    private final Main ui;

    QuickNpc(Main ui) {
        this.ui = ui;
        super();
    }

    // ---------------- NPC rapido ----------------

    void onQuickNpc() {
        if (!ui.masterOnly("cria NPCs")) return;
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
        dialog.setTitle("NPC rápido");
        dialog.setHeaderText("Vira uma ficha de monstro simples + token no mapa");
        dialog.initOwner(ui.stage);
        TextField name = new TextField();
        name.setPromptText("Taverneiro Bram");
        TextField ac = new TextField("12");
        TextField hp = new TextField("11");
        TextField dex = new TextField("10");
        TextField atkName = new TextField("Porrete");
        TextField atkBonus = new TextField("+3");
        TextField atkDamage = new TextField("1d6+1 contundente");
        TextField notes = new TextField();
        notes.setPromptText("Gentil, deve dinheiro ao Barao");
        String[] portrait = {null};
        Label portraitInfo = new Label("Sem retrato");
        portraitInfo.getStyleClass().add("label-muted");
        Button choose = new Button("Retrato...");
        choose.setOnAction(e -> {
            javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
            chooser.getExtensionFilters().add(com.vttcaseiro.view.ImageFiles.filter());
            java.io.File f = com.vttcaseiro.view.ImagePicker.open(chooser, ui.stage);
            if (f == null) return;
            try {
                portrait[0] = ui.imageAssetService.importFile(f.toPath());
                portraitInfo.setText(f.getName());
            } catch (IOException ex) {
                ui.showError("Retrato: " + ex.getMessage());
            }
        });
        javafx.scene.layout.GridPane g = new javafx.scene.layout.GridPane();
        g.setHgap(8);
        g.setVgap(6);
        g.addRow(0, new Label("Nome"), name);
        javafx.scene.Node cultureRow = ui.azgaarUi.cultureNameRow(name);
        g.add(cultureRow, 1, 6, 5, 1);
        if (cultureRow.isManaged()) g.add(new Label("Estilo"), 0, 6);
        g.addRow(1, new Label("CA"), ac, new Label("PV"), hp, new Label("DES"), dex);
        g.addRow(2, new Label("Ataque"), atkName, new Label("bonus"), atkBonus);
        g.addRow(3, new Label("Dano"), atkDamage);
        g.addRow(4, new Label("Notas"), notes);
        g.addRow(5, choose, portraitInfo);
        // pericias que ele treinou (atributo + proficiencia); as outras aparecem na ficha so com o atributo
        javafx.scene.control.MenuButton skillPick = new javafx.scene.control.MenuButton("Nenhuma treinada");
        java.util.Map<com.vttcaseiro.character.Skill, javafx.scene.control.CheckBox> skillChecks =
                new java.util.EnumMap<>(com.vttcaseiro.character.Skill.class);
        for (com.vttcaseiro.character.Skill sk : com.vttcaseiro.character.Skill.values()) {
            CheckBox cb = new CheckBox(sk.getDisplayNamePt() + " (" + sk.getAbility().abbreviationPt() + ")");
            cb.getStyleClass().add("menu-check");
            skillChecks.put(sk, cb);
            skillPick.getItems().add(new javafx.scene.control.CustomMenuItem(cb, false));
            cb.setOnAction(e -> {
                String chosen = skillChecks.entrySet().stream().filter(x -> x.getValue().isSelected())
                        .map(x -> x.getKey().getDisplayNamePt()).collect(java.util.stream.Collectors.joining(", "));
                skillPick.setText(chosen.isEmpty() ? "Nenhuma treinada" : chosen);
            });
        }
        skillPick.setMaxWidth(Double.MAX_VALUE);
        g.add(new Label("Perícias"), 0, 7);
        g.add(skillPick, 1, 7, 5, 1);
        dialog.getDialogPane().setContent(g);
        dialog.getDialogPane().getButtonTypes().addAll(javafx.scene.control.ButtonType.OK,
                javafx.scene.control.ButtonType.CANCEL);
        dialog.showAndWait().filter(b -> b == javafx.scene.control.ButtonType.OK).ifPresent(b -> {
            try {
                MobSheet npc = buildQuickNpc(name.getText(), ac.getText(), hp.getText(), dex.getText(),
                        atkName.getText(), atkBonus.getText(), atkDamage.getText(), notes.getText(), portrait[0]);
                skillChecks.forEach((sk, cb) -> {
                    if (cb.isSelected()) com.vttcaseiro.mob.MobBonuses.set(npc, sk,
                            com.vttcaseiro.mob.MobBonuses.bonus(npc, sk)
                                    + com.vttcaseiro.mob.MobBonuses.proficiency(npc.getChallengeRating()));
                });
                ui.mobService.save(npc);
                ui.refreshMobList();
                TokenModel token = com.vttcaseiro.service.TokenLink.tokenFromMob(npc, npc.getName());
                ui.placeAtViewCenter(token);
                ui.addTokenToScene(token);
                ui.logEntries.add(LogEntry.system("NPC criado: " + npc.getName() + " (ficha na lista de monstros)."));
            } catch (IOException | RuntimeException ex) {
                ui.showError("Não foi possível criar o NPC: " + ex.getMessage());
            }
        });
    }

    /** Monta a ficha de monstro do NPC rapido (o ataque no formato que o MobAttack le). */
    static MobSheet buildQuickNpc(String name, String ac, String hp, String dex, String atkName, String atkBonus,
                                  String atkDamage, String notes, String portraitAssetId) {
        MobSheet npc = new MobSheet(name == null || name.isBlank() ? "NPC" : name.strip());
        npc.setArmorClass(parseIntOr(ac, 10));
        npc.setHitPointsAverage(parseIntOr(hp, 4));
        npc.setHitPointsFormula("");
        npc.setDexterity(parseIntOr(dex, 10));
        npc.setCreatureType("NPC");
        String dmg = atkDamage == null ? "" : atkDamage.strip();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(\\d*d\\d+(?:\\s*[+-]\\s*\\d+)?)\\s*(.*)$").matcher(dmg);
        if (atkName != null && !atkName.isBlank()) {
            String bonus = atkBonus == null || atkBonus.isBlank() ? "+0" : atkBonus.strip();
            if (!bonus.startsWith("+") && !bonus.startsWith("-")) bonus = "+" + bonus;
            String hit = m.matches() ? "Hit: (" + m.group(1).replace(" ", "") + ") " + m.group(2) + " damage." : "Hit: " + dmg;
            npc.getActions().add(new com.vttcaseiro.character.CharacterTrait(atkName.strip(),
                    "Attack Roll: " + bonus + ". " + hit, "action"));
        }
        if (notes != null && !notes.isBlank()) {
            npc.getTraits().add(new com.vttcaseiro.character.CharacterTrait("Notas", notes.strip(), "trait"));
        }
        npc.setPortraitImageAssetId(portraitAssetId);
        return npc;
    }

    private static int parseIntOr(String text, int def) {
        try {
            return Integer.parseInt(text == null ? "" : text.strip().replace("+", ""));
        } catch (NumberFormatException ex) {
            return def;
        }
    }

}
