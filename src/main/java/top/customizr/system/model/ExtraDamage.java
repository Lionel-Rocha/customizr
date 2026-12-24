package top.customizr.system.model;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.Getter;

/** Dano a mais de outro tipo no mesmo ataque ("+ 2d6 frio"). Fica na tabela sheet_attack_extra_damage. */
@Embeddable
@Getter
public class ExtraDamage {

    /** Expressao de dano, ex.: "2d6". */
    @Column(name = "dice", nullable = false, length = 60)
    private String dice;

    @Column(name = "damage_type", length = 40)
    private String damageType;

    protected ExtraDamage() {}

    public ExtraDamage(String dice, String damageType) {
        if (dice == null || dice.isBlank()) throw new IllegalArgumentException("Falta o dado do dano extra");
        String clean = dice.replaceAll("\\s+", "");
        if (clean.length() > 60) throw new IllegalArgumentException("Dano extra comprido demais");
        DiceRoller.roll(clean, sides -> 1); // valida a expressao
        this.dice = clean;
        String type = damageType == null || damageType.isBlank() ? null : damageType.trim();
        if (type != null && type.length() > 40) throw new IllegalArgumentException("Tipo de dano comprido demais");
        this.damageType = type;
    }
}
