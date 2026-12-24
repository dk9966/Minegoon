package dev.minegoon.actions;

/** When breaking a block should not spend durability on the held item. */
final class ToolWear {

    private ToolWear() {
    }

    static boolean wastesDurability(boolean hasDurability, boolean swordNotCobweb, boolean preferred, float speed) {
        if (!hasDurability) {
            return false;
        }
        if (swordNotCobweb) {
            return true;
        }
        return !preferred || speed <= 1f;
    }
}