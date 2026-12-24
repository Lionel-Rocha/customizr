package top.customizr.system.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import lombok.Getter;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Ataque da ficha ("Espada longa", +5, 1d8+3 cortante). */
@Entity
@Table(name = "sheet_attacks")
@Getter
public class SheetAttack {

    @Id
    private UUID id;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sheet_id", nullable = false)
    private Sheet sheet;

    @Column(nullable = false)
    private String name;

    @Column(name = "attack_bonus", nullable = false)
    private int attackBonus;

    /** Expressao de dano, ex.: "1d8+3". */
    @Column(nullable = false, length = 60)
    private String damage;

    @Column(name = "damage_type", length = 40)
    private String damageType;

    @Column(length = 500)
    private String notes;

    /** Danos a mais de outros tipos ("3d8+3 cortante + 2d6 frio"); cada um rola e conta resistencia separado. */
    @ElementCollection
    @CollectionTable(name = "sheet_attack_extra_damage", joinColumns = @JoinColumn(name = "attack_id"))
    @OrderColumn(name = "position")
    private List<ExtraDamage> extraDamage = new ArrayList<>();

    public static final int MAX_EXTRA_DAMAGE = 10;

    protected SheetAttack() {}

    SheetAttack(Sheet sheet, String name, int attackBonus, String damage, String damageType, String notes) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Falta o nome do ataque");
        }
        DiceRoller.roll(damage, sides -> 1); // valida a expressao de dano
        this.id = UUID.randomUUID();
        this.sheet = sheet;
        this.name = name.trim();
        this.attackBonus = attackBonus;
        this.damage = damage.replaceAll("\\s+", "");
        this.damageType = damageType == null || damageType.isBlank() ? null : damageType.trim();
        this.notes = notes == null || notes.isBlank() ? null : notes.trim();
    }

    SheetAttack(Sheet sheet, String name, int attackBonus, String damage, String damageType, String notes,
                List<ExtraDamage> extras) {
        this(sheet, name, attackBonus, damage, damageType, notes);
        if (extras != null) {
            if (extras.size() > MAX_EXTRA_DAMAGE) throw new IllegalArgumentException("No máximo " + MAX_EXTRA_DAMAGE + " danos extras");
            for (ExtraDamage e : extras) if (e != null) extraDamage.add(e);
        }
    }

    /** "1d8+3 slashing + 2d6 cold" (codigos como estao gravados). */
    public String damageSummary() {
        StringBuilder b = new StringBuilder(damage + (damageType == null ? "" : " " + damageType));
        for (ExtraDamage e : extraDamage) b.append(" + ").append(e.getDice()).append(e.getDamageType() == null ? "" : " " + e.getDamageType());
        return b.toString();
    }
}
