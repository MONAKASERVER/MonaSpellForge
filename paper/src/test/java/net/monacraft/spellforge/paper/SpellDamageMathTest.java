package net.monacraft.spellforge.paper;

import org.bukkit.GameMode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SpellDamageMathTest {
    @org.junit.jupiter.api.Test void damageCapAllowsMoreThan1200AndRejectsInvalidNumbers(){
        org.junit.jupiter.api.Assertions.assertEquals(5000,DefaultSpellService.limitDamage(5000,1000000));
        org.junit.jupiter.api.Assertions.assertEquals(1000,DefaultSpellService.limitDamage(5000,1000));
        org.junit.jupiter.api.Assertions.assertEquals(0,DefaultSpellService.limitDamage(Double.NaN,1000000));
        org.junit.jupiter.api.Assertions.assertEquals(0,DefaultSpellService.limitDamage(5000,Double.POSITIVE_INFINITY));
    }

    @Test void armorMultiplierMatchesVanillaBounds() {
        assertEquals(1.0, DefaultSpellService.armorMultiplier(20, 0, 0), 0.0001);
        assertTrue(DefaultSpellService.armorMultiplier(20, 20, 8) < 1.0);
        assertTrue(DefaultSpellService.armorMultiplier(20, 20, 8) >= 0.2);
    }

    @Test void reducingArmorAlwaysIncreasesDeliveredDamage() {
        double fullArmor = DefaultSpellService.armorMultiplier(30, 20, 8);
        double penetratedArmor = DefaultSpellService.armorMultiplier(30, 9, 8);
        assertTrue(penetratedArmor > fullArmor);
    }

    @Test void creativeAndSpectatorRemainImmuneToPluginDamage() {
        assertTrue(DefaultSpellService.isDamageImmune(GameMode.CREATIVE));
        assertTrue(DefaultSpellService.isDamageImmune(GameMode.SPECTATOR));
        assertFalse(DefaultSpellService.isDamageImmune(GameMode.SURVIVAL));
        assertFalse(DefaultSpellService.isDamageImmune(GameMode.ADVENTURE));
    }
}
