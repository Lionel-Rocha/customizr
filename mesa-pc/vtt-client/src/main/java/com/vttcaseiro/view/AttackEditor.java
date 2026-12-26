package com.vttcaseiro.view;

import com.vttcaseiro.character.Ability;
import com.vttcaseiro.character.Attack;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.List;

/**
 * Janela de um ataque: nome, bonus ou CD (calculado por atributo, se quiser), dano e tipo, danos extras de
 * outros tipos ("+ 2d6 gelo") e notas. A mesma pra ficha de personagem e pra ficha de monstro.
 */
public final class AttackEditor {

    /** De onde sai o bonus quando escolhem um atributo. spellAttackBonus null = sem a opcao "Magia". */
    public interface Stats {
        int abilityModifier(Ability ability);

        int proficiencyBonus();

        default Integer spellAttackBonus() {
            return null;
        }
    }

    private AttackEditor() {
    }

    public static boolean edit(Window owner, String who, Attack attack, Stats stats) {
        TextField name = new TextField(attack.getName());
        name.setPromptText("Espada longa, Mordida...");
        TextField bonus = new TextField(attack.getAttackBonusOrDc());
        bonus.setPromptText("+5 ou CD 13");
        TextField damage = new TextField(attack.getDamageAndType());
        damage.setPromptText("1d8+3 cortante");
        TextField notes = new TextField(attack.getNotes());
        notes.setPromptText("alcance, efeitos ao acertar...");
        // Qualquer atributo (arma com FOR, DES, CAR do Pacto da Lamina, magia com INT/SAB/CAR...) ou o de conjuracao.
        // Com atributo, o bonus/CD e o dano saem sozinhos (atributo + proficiencia + extra) e ficam guardados pra
        // acompanhar quando o atributo ou o ND/nivel mudarem.
        ComboBox<String> ability = new ComboBox<>();
        ability.setId("attackAbility");
        ability.getItems().add(MANUAL);
        for (Ability a : Ability.values()) ability.getItems().add(a.abbreviationPt());
        if (stats.spellAttackBonus() != null) ability.getItems().add("Magia");
        ability.setValue(attack.getAbility() != null ? attack.getAbility().abbreviationPt() : MANUAL);
        CheckBox proficient = new CheckBox("proficiente");
        proficient.setSelected(attack.isProficient());
        javafx.scene.control.ToggleGroup kind = new javafx.scene.control.ToggleGroup();
        javafx.scene.control.RadioButton toHit = new javafx.scene.control.RadioButton("pra acertar");
        javafx.scene.control.RadioButton dc = new javafx.scene.control.RadioButton("CD (o alvo faz salvaguarda)");
        dc.setId("attackIsDc");
        toHit.setToggleGroup(kind);
        dc.setToggleGroup(kind);
        (attack.isSaveDc() ? dc : toHit).setSelected(true);
        dc.setTooltip(new Tooltip("Magia ou efeito com CD (sopro, veneno, Fireball...): CD = 8 + atributo + proficiência + extra."));
        ComboBox<String> saveAbility = new ComboBox<>();
        saveAbility.getItems().add("");
        for (Ability a : Ability.values()) saveAbility.getItems().add(a.abbreviationPt());
        saveAbility.setValue(attack.getSaveAbility() == null ? "" : attack.getSaveAbility());
        saveAbility.setPromptText("salvaguarda");
        saveAbility.setTooltip(new Tooltip("Qual salvaguarda o alvo faz."));
        javafx.scene.control.Spinner<Integer> extraBonus = new javafx.scene.control.Spinner<>(-10, 10, attack.getExtraBonus());
        extraBonus.setId("attackExtraBonus");
        extraBonus.setEditable(true);
        extraBonus.setPrefWidth(70);
        extraBonus.setTooltip(new Tooltip("A mais pra acertar ou na CD: arma +1, foco arcano, bênção..."));
        CheckBox addToDamage = new CheckBox("somar o atributo no dano");
        addToDamage.setSelected(attack.getAbility() == null || attack.isAbilityOnDamage());
        javafx.scene.control.Spinner<Integer> extraDamageBonus = new javafx.scene.control.Spinner<>(-10, 20, attack.getExtraDamageBonus());
        extraDamageBonus.setId("attackExtraDamage");
        extraDamageBonus.setEditable(true);
        extraDamageBonus.setPrefWidth(70);
        extraDamageBonus.setTooltip(new Tooltip("Modificador fixo a mais no dano: arma +1, Fúria..."));
        Label preview = new Label();
        preview.setId("attackPreview");
        preview.getStyleClass().add("label-muted");
        Runnable fill = () -> {
            String v = ability.getValue();
            boolean auto = v != null && !v.startsWith("(") && !v.equals("Magia");
            for (Node n : List.of(proficient, toHit, dc, extraBonus, extraDamageBonus)) n.setDisable(!auto);
            saveAbility.setDisable(!auto || !dc.isSelected());
            proficient.setDisable(!auto || dc.isSelected());
            bonus.setEditable(!auto);
            if (v == null || v.startsWith("(")) {
                preview.setText("");
                return;
            }
            if (v.equals("Magia")) {
                bonus.setText(signed(stats.spellAttackBonus()));
                preview.setText("");
                return;
            }
            Attack probe = new Attack("", "", damage.getText(), "");
            probe.setAbility(abilityByAbbreviation(v));
            probe.setProficient(proficient.isSelected());
            probe.setSaveDc(dc.isSelected());
            probe.setSaveAbility(saveAbility.getValue());
            probe.setExtraBonus(extraBonus.getValue());
            probe.setAbilityOnDamage(addToDamage.isSelected());
            probe.setExtraDamageBonus(extraDamageBonus.getValue());
            probe.recompute(stats::abilityModifier, stats.proficiencyBonus());
            bonus.setText(probe.getAttackBonusOrDc());
            preview.setText("Fica: " + probe.getAttackBonusOrDc()
                    + (probe.getDamageAndType().isBlank() ? "" : ", " + probe.getDamageAndType())
                    + "   (proficiência " + signed(stats.proficiencyBonus()) + ")");
        };
        ability.valueProperty().addListener((obs, old, v) -> fill.run());
        proficient.selectedProperty().addListener((obs, old, v) -> fill.run());
        kind.selectedToggleProperty().addListener((obs, old, v) -> fill.run());
        saveAbility.valueProperty().addListener((obs, old, v) -> fill.run());
        extraBonus.valueProperty().addListener((obs, old, v) -> fill.run());
        extraDamageBonus.valueProperty().addListener((obs, old, v) -> fill.run());
        addToDamage.selectedProperty().addListener((obs, old, v) -> fill.run());
        damage.textProperty().addListener((obs, old, v) -> fill.run());
        // danos de outro tipo na mesma arma ("+ 2d6 gelo"): cada um rola e cai no alvo com a resistencia dele
        VBox extras = new VBox(4);
        List<TextField[]> extraRows = new ArrayList<>();
        java.util.function.BiConsumer<String, String> addExtra = (dice, type) -> {
            TextField d = new TextField(dice);
            d.setPromptText("2d6");
            d.setPrefColumnCount(7);
            ComboBox<String> t = new ComboBox<>();
            t.setEditable(true);
            t.getItems().setAll(com.vttcaseiro.character.DamageTypes.namesPt());
            t.setPromptText("tipo (gelo, fogo...)");
            t.getEditor().setText(type);
            TextField[] pair = {d, t.getEditor()};
            extraRows.add(pair);
            Button x = new Button("✕");
            x.setTooltip(new Tooltip("Tirar este dano extra"));
            HBox line = new HBox(6, new Label("+"), d, t, x);
            line.setAlignment(Pos.CENTER_LEFT);
            x.setOnAction(ev -> {
                extraRows.remove(pair);
                extras.getChildren().remove(line);
            });
            extras.getChildren().add(line);
        };
        for (Attack.ExtraDamage x : attack.getExtraDamage()) addExtra.accept(x.getDice(), x.getType());
        Button moreDamage = new Button("+ Dano extra");
        moreDamage.setId("moreDamage");
        moreDamage.setTooltip(new Tooltip("Dano a mais de outro tipo na mesma arma (ex.: 2d6 gelo). Rola junto e cada "
                + "tipo conta a resistência do alvo separado."));
        moreDamage.setOnAction(ev -> addExtra.accept("", ""));

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Ataque" + (who == null || who.isBlank() ? "" : " - " + who));
        if (owner != null) dialog.initOwner(owner);
        VBox content = new VBox(8,
                labeled("Nome", name),
                labeled("Atributo", new HBox(8, ability, proficient)),
                labeled("Rola", new HBox(8, toHit, dc, saveAbility)),
                labeled("Bônus extra", new HBox(8, extraBonus, new Label("pra acertar / na CD"))),
                labeled("Bonus / CD", bonus),
                labeled("Dano e tipo", new HBox(8, damage, addToDamage)),
                labeled("Extra no dano", new HBox(8, extraDamageBonus, new Label("fixo, somado ao dano"))),
                preview,
                labeled("Danos extras", new VBox(4, extras, moreDamage)),
                labeled("Notas", notes));
        content.setPadding(new Insets(10));
        content.setPrefWidth(460);
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        fill.run();
        javafx.application.Platform.runLater(name::requestFocus);
        boolean ok = dialog.showAndWait().filter(b -> b == ButtonType.OK).isPresent();
        if (ok) {
            commit(extraBonus);
            commit(extraDamageBonus);
            apply(attack, name.getText(), bonus.getText(), damage.getText(), ability.getValue(), proficient.isSelected(),
                    dc.isSelected(), saveAbility.getValue(), extraBonus.getValue(), addToDamage.isSelected(),
                    extraDamageBonus.getValue(),
                    extraRows.stream().map(p -> new String[]{p[0].getText(), p[1].getText()}).toList(), notes.getText(), stats);
        }
        return ok;
    }

    static final String MANUAL = "(digitar o bônus)";

    private static void commit(javafx.scene.control.Spinner<Integer> s) {
        try {
            s.getValueFactory().setValue(Integer.parseInt(s.getEditor().getText().trim()));
        } catch (NumberFormatException ex) {
            s.getEditor().setText(String.valueOf(s.getValue()));
        }
    }

    /** O que a janela grava (separado pra dar pra testar sem tela): ataque pra acertar, proficiente, sem extras. */
    static void apply(Attack attack, String name, String bonus, String damage, String chosenAbility, boolean addToDamage,
                      List<String[]> extras, String notes, Stats stats) {
        apply(attack, name, bonus, damage, chosenAbility, true, false, null, 0, addToDamage, 0, extras, notes, stats);
    }

    /**
     * O que a janela grava. Com atributo escolhido, guarda as escolhas no ataque e calcula o bonus (ou a CD) e o
     * dano; sem atributo ("digitar" ou "Magia"), fica o que foi escrito.
     */
    static void apply(Attack attack, String name, String bonus, String damage, String chosenAbility, boolean proficient,
                      boolean saveDc, String saveAbility, int extraBonus, boolean addToDamage, int extraDamageBonus,
                      List<String[]> extras, String notes, Stats stats) {
        attack.setName(name.trim());
        attack.setAttackBonusOrDc(bonus.trim());
        attack.setDamageAndType(damage.trim());
        boolean auto = chosenAbility != null && !chosenAbility.startsWith("(") && !chosenAbility.equals("Magia");
        attack.setAbility(auto ? abilityByAbbreviation(chosenAbility) : null);
        attack.setProficient(proficient);
        attack.setSaveDc(auto && saveDc);
        attack.setSaveAbility(auto && saveDc ? saveAbility : null);
        attack.setExtraBonus(auto ? extraBonus : 0);
        attack.setAbilityOnDamage(addToDamage);
        attack.setExtraDamageBonus(auto ? extraDamageBonus : 0);
        if (auto) attack.recompute(stats::abilityModifier, stats.proficiencyBonus());
        List<Attack.ExtraDamage> chosen = new ArrayList<>();
        for (String[] p : extras) {
            Attack.ExtraDamage x = new Attack.ExtraDamage(p[0].trim(), p[1].trim());
            if (!x.getDice().isEmpty()) chosen.add(x);
        }
        attack.setExtraDamage(chosen);
        attack.setNotes(notes.trim());
    }

    static Ability abilityByAbbreviation(String abbreviation) {
        for (Ability a : Ability.values()) if (a.abbreviationPt().equals(abbreviation)) return a;
        return Ability.STRENGTH;
    }

    /**
     * Troca o modificador fixo do dano pelo do atributo: "1d8+2 cortante" com +4 vira "1d8+4 cortante";
     * "2d6 fogo" vira "2d6+4 fogo". Os dados e o tipo ficam como estao.
     */
    static String withDamageModifier(String damage, int modifier) {
        return Attack.withDamageModifier(damage, modifier);
    }

    private static String signed(int v) {
        return v >= 0 ? "+" + v : String.valueOf(v);
    }

    private static HBox labeled(String label, Node field) {
        Label l = new Label(label);
        l.setMinWidth(Region.USE_PREF_SIZE);
        HBox box = new HBox(8, l, field);
        box.setAlignment(Pos.CENTER_LEFT);
        if (field instanceof Region region) HBox.setHgrow(region, Priority.ALWAYS);
        return box;
    }
}
