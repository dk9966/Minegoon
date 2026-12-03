package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.trips.Lender.Holding;
import dev.minegoon.trips.Lender.Kind;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class LenderTest {

    private static Holding only(Map<Material, Integer> theirs, Kind kind) {
        List<Holding> holdings = Lender.gear(theirs, Set.of(kind));
        assertEquals(1, holdings.size());
        return holdings.getFirst();
    }

    @Test
    void thePlayerKeepsTheirBestAndSparesTheRestBestFirst() {
        Holding swords = only(Map.of(Material.STONE_SWORD, 1, Material.DIAMOND_SWORD, 1, Material.IRON_SWORD, 2),
            Kind.SWORD);
        assertEquals(Material.DIAMOND_SWORD, swords.best());
        assertEquals(List.of(Material.IRON_SWORD, Material.STONE_SWORD), List.copyOf(swords.spares().keySet()));
        assertEquals(2, swords.spares().get(Material.IRON_SWORD));
        assertNull(swords.stored());
    }

    @Test
    void aDiamondPickaxeSuggestsTheOldIronOneInAChest() {
        Holding pickaxes = only(Map.of(Material.DIAMOND_PICKAXE, 1), Kind.PICKAXE);
        assertTrue(pickaxes.spares().isEmpty());
        assertEquals(Material.IRON_PICKAXE, pickaxes.stored());
        assertEquals("pickaxe: they keep their diamond_pickaxe; nothing spare; likely in a chest: iron_pickaxe",
            pickaxes.describe());
    }

    @Test
    void twoShieldsSpareOneAndASingleShieldSuggestsAnotherStored() {
        Holding two = only(Map.of(Material.SHIELD, 2), Kind.SHIELD);
        assertEquals(Map.of(Material.SHIELD, 1), two.spares());
        assertNull(two.stored());
        Holding one = only(Map.of(Material.SHIELD, 1), Kind.SHIELD);
        assertTrue(one.spares().isEmpty());
        assertEquals(Material.SHIELD, one.stored());
    }

    @Test
    void armorRanksWithinEachSlot() {
        List<Holding> armor = Lender.gear(Map.of(Material.LEATHER_HELMET, 1, Material.CHAINMAIL_HELMET, 1,
            Material.IRON_BOOTS, 1, Material.DIAMOND_BOOTS, 1), Set.of(Kind.HELMET, Kind.BOOTS));
        assertEquals(Kind.HELMET, armor.get(0).kind());
        assertEquals(Material.CHAINMAIL_HELMET, armor.get(0).best());
        assertEquals(Set.of(Material.LEATHER_HELMET), armor.get(0).spares().keySet());
        assertEquals(Material.DIAMOND_BOOTS, armor.get(1).best());
        assertEquals(Set.of(Material.IRON_BOOTS), armor.get(1).spares().keySet());
    }

    @Test
    void ironArmorSuggestsNothingStored() {
        assertNull(only(Map.of(Material.IRON_CHESTPLATE, 1), Kind.CHESTPLATE).stored());
    }

    @Test
    void aPickaxeIsNotAnAxe() {
        assertEquals(Kind.PICKAXE, Lender.kindOf(Material.IRON_PICKAXE).orElseThrow());
        assertEquals(Kind.AXE, Lender.kindOf(Material.STONE_AXE).orElseThrow());
        assertEquals(Kind.BUCKET, Lender.kindOf(Material.WATER_BUCKET).orElseThrow());
        assertTrue(Lender.kindOf(Material.COBBLESTONE).isEmpty());
    }

    @Test
    void anEmptyInventoryCarriesNone() {
        Holding none = only(Map.of(), Kind.SWORD);
        assertNull(none.best());
        assertTrue(none.spares().isEmpty());
        assertNull(none.stored());
        assertEquals("sword: they carry none", none.describe());
    }
}
