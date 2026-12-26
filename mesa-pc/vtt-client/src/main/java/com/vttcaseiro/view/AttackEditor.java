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
        // Qualquer atributo (arma com FOR, DES, CAR do Pacto da Lamina...) ou o de conjuracao.
        ComboBox<String> ability = new ComboBox<>();
        ability.getItems().add("(digitar o bônus)");
        for (Ability a : Ability.values()) ability.getItems().add(a.abbreviationPt());
        if (stats.spellAttackBonus() != null) ability.getItems().add("Magia");
        ability.setValue("(digitar o bônus)");
        CheckBox proficient = new CheckBox("proficiente");
        proficient.setSelected(true);
        CheckBox addToDamage = new CheckBox("somar o atributo no dano");
        addToDamage.setSelected(true);
        Runnable fill = () -> {
            String v = ability.getValue();
            if (v == null || v.startsWith("(")) return;
            if (v.equals("Magia")) {
                bonus.setText(signed(stats.spellAttackBonus()));
                return;
            }
            bonus.setText(signed(stats.abilityModifier(abilityByAbbreviation(v))
                    + (proficient.isSelected() ? stats.proficiencyBonus() : 0)));
        };
        ability.valueProperty().addListener((obs, old, v) -> fill.run());
        proficient.selectedProperty().addListener((obs, old, v) -> fill.run());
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
                labeled("Bonus / CD", bonus),
                labeled("Dano e tipo", new HBox(8, damage, addToDamage)),
                labeled("Danos extras", new VBox(4, extras, moreDamage)),
                labeled("Notas", notes));
        content.setPadding(new Insets(10));
        content.setPrefWidth(460);
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        javafx.application.Platform.runLater(name::requestFocus);
        boolean ok = dialog.showAndWait().filter(b -> b == ButtonType.OK).isPresent();
        if (ok) apply(attack, name.getText(), bonus.getText(), damage.getText(), ability.getValue(), addToDamage.isSelected(),
                extraRows.stream().map(p -> new String[]{p[0].getText(), p[1].getText()}).toList(), notes.getText(), stats);
        return ok;
    }

    /** O que a janela grava (separado pra dar pra testar sem tela). */
    static void apply(Attack attack, String name, String bonus, String damage, String chosenAbility, boolean addToDamage,
                      List<String[]> extras, String notes, Stats stats) {
        attack.setName(name.trim());
        attack.setAttackBonusOrDc(bonus.trim());
        String dmg = damage.trim();
        if (addToDamage && chosenAbility != null && !chosenAbility.startsWith("(") && !chosenAbility.equals("Magia")) {
            dmg = withDamageModifier(dmg, stats.abilityModifier(abilityByAbbreviation(chosenAbility)));
        }
        attack.setDamageAndType(dmg);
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
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^((?:\\d*d\\d+)(?:\\s*\\+\\s*\\d*d\\d+)*)(\\s*[+-]\\s*\\d+)?(.*)$")
                .matcher(damage == null ? "" : damage.trim());
        if (!m.matches()) return damage;
        String mod = modifier == 0 ? "" : (modifier > 0 ? "+" + modifier : String.valueOf(modifier));
        return m.group(1).replaceAll("\\s+", "") + mod + m.group(3);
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
