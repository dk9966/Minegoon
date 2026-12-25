package dev.minegoon.harness;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.minegoon.MainThread;
import dev.minegoon.ItemSet;
import dev.minegoon.actions.InventoryStacks;
import dev.minegoon.jobs.Foreman;
import dev.minegoon.spawn.Helper;
import dev.minegoon.trips.Prospector;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/** Lab harness: apply a trip's starting state from trip-setup.json and verify before the clock runs. */
public final class TripSetup {

    private TripSetup() {
    }

    public record Result(boolean ok, List<String> errors) {
    }

    public static Result applyAndVerify(MainThread main, Helper helper, Prospector prospector, Foreman foreman,
                                        Path specFile, Path resultFile) {
        JsonObject spec = readJson(specFile);
        return main.call(() -> {
            foreman.stop();
            HarnessMarks.beginTrip();
            helper.reset();
            helper.morning();
            helper.clearMobs();
            if (spec.has("memory") && spec.getAsJsonObject("memory").has("exploration")
                && !spec.getAsJsonObject("memory").get("exploration").getAsBoolean()) {
                // keep exploration map
            } else {
                prospector.forget();
            }
            List<String> applyErrors = apply(helper, spec);
            List<String> verifyErrors = applyErrors.isEmpty() ? verify(helper, spec) : List.of();
            List<String> errors = new ArrayList<>(applyErrors);
            errors.addAll(verifyErrors);
            writeResult(resultFile, errors.isEmpty(), errors);
            return new Result(errors.isEmpty(), errors);
        });
    }

    private static List<String> apply(Helper helper, JsonObject spec) {
        List<String> errors = new ArrayList<>();
        Player player = helper.player();
        if (player == null) {
            return List.of("helper is not in the world");
        }
        if (spec.has("world")) {
            applyWorld(player.getWorld(), spec.getAsJsonObject("world"), errors);
        }
        if (spec.has("dimension")) {
            String target = spec.get("dimension").getAsString();
            World world = HarnessWorlds.resolve(player, target, errors);
            if (world != null && !player.getWorld().equals(world)) {
                Location at = player.getLocation();
                player.teleport(new Location(world, at.getX(), at.getY(), at.getZ(), at.getYaw(), at.getPitch()));
            }
        }
        if (spec.has("position")) {
            JsonObject position = spec.getAsJsonObject("position");
            errors.addAll(teleport(player, position));
            double wantedY = position.has("y") ? position.get("y").getAsDouble() : player.getLocation().getY();
            int routeY = position.has("route_y")
                ? (int) Math.floor(position.get("route_y").getAsDouble())
                : (int) Math.floor(wantedY);
            boolean deep = routeY < 0;
            errors.addAll(HarnessWorlds.ensureSafeStand(player, deep, routeY));
        }
        player.getInventory().clear();
        player.getInventory().setArmorContents(null);
        player.getInventory().setItemInOffHand(null);
        if (spec.has("inventory")) {
            errors.addAll(applyInventory(player, spec.getAsJsonObject("inventory")));
        }
        if (spec.has("vitals")) {
            applyVitals(player, spec.getAsJsonObject("vitals"));
        }
        if (spec.has("experience")) {
            player.setTotalExperience(spec.get("experience").getAsInt());
            player.setLevel(player.getTotalExperience());
        }
        player.getActivePotionEffects().forEach(effect -> player.removePotionEffect(effect.getType()));
        if (spec.has("effects")) {
            errors.addAll(applyEffects(player, spec.getAsJsonArray("effects")));
        }
        if (errors.isEmpty() && spec.has("harness")) {
            HarnessLab.begin(helper, spec.getAsJsonObject("harness"), player.getLocation());
        }
        return errors;
    }

    private static List<String> verify(Helper helper, JsonObject spec) {
        List<String> errors = new ArrayList<>();
        Player player = helper.player();
        if (player == null) {
            return List.of("helper is not in the world");
        }
        if (spec.has("dimension")) {
            String target = spec.get("dimension").getAsString();
            if (!HarnessWorlds.sameDimension(player, target)) {
                errors.add("dimension wanted " + target + " got " + player.getWorld().getName());
            }
        }
        if (spec.has("vitals")) {
            errors.addAll(verifyVitals(player, spec.getAsJsonObject("vitals")));
        }
        if (spec.has("inventory")) {
            errors.addAll(verifyInventory(player, spec.getAsJsonObject("inventory")));
        }
        if (spec.has("experience") && player.getTotalExperience() != spec.get("experience").getAsInt()) {
            errors.add("experience wanted " + spec.get("experience").getAsInt() + " got " + player.getTotalExperience());
        }
        if (spec.has("world")) {
            errors.addAll(verifyWorld(player.getWorld(), spec.getAsJsonObject("world")));
        }
        if (spec.has("position")) {
            JsonObject position = spec.getAsJsonObject("position");
            double wantedY = position.has("y") ? position.get("y").getAsDouble() : player.getLocation().getY();
            int routeY = position.has("route_y")
                ? (int) Math.floor(position.get("route_y").getAsDouble())
                : (int) Math.floor(wantedY);
            errors.addAll(routeY < 0 ? List.of() : verifySafeSurface(player));
        }
        return errors;
    }

    private static void applyWorld(World world, JsonObject worldSpec, List<String> errors) {
        if (worldSpec.has("time")) {
            world.setTime(worldSpec.get("time").getAsLong());
        }
        if (worldSpec.has("weather")) {
            String weather = worldSpec.get("weather").getAsString().toLowerCase(Locale.ROOT);
            if ("clear".equals(weather)) {
                world.setStorm(false);
                world.setThundering(false);
                world.setClearWeatherDuration(20 * 60 * 60);
            } else if ("rain".equals(weather) || "storm".equals(weather)) {
                world.setStorm(true);
                world.setThundering("storm".equals(weather));
            } else {
                errors.add("unknown weather " + weather);
            }
        }
        if (worldSpec.has("difficulty")) {
            Difficulty wanted = parseDifficulty(worldSpec.get("difficulty").getAsString(), errors);
            if (wanted != null) {
                world.setDifficulty(wanted);
            }
        }
    }

    private static List<String> verifyWorld(World world, JsonObject worldSpec) {
        List<String> errors = new ArrayList<>();
        if (worldSpec.has("difficulty")) {
            List<String> local = new ArrayList<>();
            Difficulty wanted = parseDifficulty(worldSpec.get("difficulty").getAsString(), local);
            errors.addAll(local);
            if (wanted != null && world.getDifficulty() != wanted) {
                errors.add("difficulty wanted " + wanted.name().toLowerCase(Locale.ROOT) + " got "
                    + world.getDifficulty().name().toLowerCase(Locale.ROOT));
            }
        }
        return errors;
    }

    private static Difficulty parseDifficulty(String raw, List<String> errors) {
        String key = raw.toLowerCase(Locale.ROOT);
        return switch (key) {
            case "peaceful" -> Difficulty.PEACEFUL;
            case "easy" -> Difficulty.EASY;
            case "normal" -> Difficulty.NORMAL;
            case "hard" -> Difficulty.HARD;
            default -> {
                errors.add("unknown difficulty " + raw);
                yield null;
            }
        };
    }

    private static List<String> teleport(Player player, JsonObject position) {
        double x = position.get("x").getAsDouble();
        double y = position.get("y").getAsDouble();
        double z = position.get("z").getAsDouble();
        float yaw = position.has("yaw") ? position.get("yaw").getAsFloat() : player.getLocation().getYaw();
        float pitch = position.has("pitch") ? position.get("pitch").getAsFloat() : player.getLocation().getPitch();
        player.teleport(new Location(player.getWorld(), x, y, z, yaw, pitch));
        return List.of();
    }

    /** Stand on top of the highest solid column with air for feet and head. */
    private static List<String> ensureSafeSurface(Player player) {
        World world = player.getWorld();
        int x = player.getLocation().getBlockX();
        int z = player.getLocation().getBlockZ();
        int top = world.getHighestBlockYAt(x, z);
        Location here = player.getLocation();
        for (int y = top + 1; y <= top + 5; y++) {
            if (safeStand(world, x, y, z)) {
                player.teleport(new Location(world, x + 0.5, y, z + 0.5, here.getYaw(), here.getPitch()));
                return List.of();
            }
        }
        return List.of("no safe surface at " + x + " " + z + " (top block y=" + top + ")");
    }

    private static List<String> verifySafeSurface(Player player) {
        World world = player.getWorld();
        int x = player.getLocation().getBlockX();
        int y = player.getLocation().getBlockY();
        int z = player.getLocation().getBlockZ();
        return safeStand(world, x, y, z) ? List.of() : List.of("helper is inside blocks at " + x + " " + y + " " + z);
    }

    private static boolean safeStand(World world, int x, int y, int z) {
        return standPassable(world.getBlockAt(x, y, z)) && standPassable(world.getBlockAt(x, y + 1, z))
            && !standPassable(world.getBlockAt(x, y - 1, z));
    }

    private static boolean standPassable(Block block) {
        return block.isPassable() || block.isLiquid();
    }

    private static List<String> applyInventory(Player player, JsonObject inventory) {
        List<String> errors = new ArrayList<>();
        PlayerInventory inv = player.getInventory();
        if (inventory.has("armor")) {
            errors.addAll(wearArmor(inv, inventory.getAsJsonObject("armor")));
        }
        if (inventory.has("slots")) {
            JsonArray slotSpecs = inventory.getAsJsonArray("slots");
            Set<Integer> reserved = new HashSet<>();
            for (JsonElement element : slotSpecs) {
                reserved.add(element.getAsJsonObject().get("index").getAsInt());
            }
            for (JsonElement element : slotSpecs) {
                errors.addAll(setSlot(inv, element.getAsJsonObject(), reserved));
            }
        }
        if (inventory.has("held_slot")) {
            inv.setHeldItemSlot(inventory.get("held_slot").getAsInt());
        }
        return errors;
    }

    private static List<String> wearArmor(PlayerInventory inv, JsonObject armor) {
        List<String> errors = new ArrayList<>();
        putArmor(inv::setHelmet, armor, "head", "helmet", errors);
        putArmor(inv::setChestplate, armor, "chest", "chestplate", errors);
        putArmor(inv::setLeggings, armor, "legs", "leggings", errors);
        putArmor(inv::setBoots, armor, "feet", "boots", errors);
        if (armor.has("offhand")) {
            ItemStack stack = stackFrom(armor.get("offhand"), errors, "offhand");
            if (stack != null) {
                inv.setItemInOffHand(stack);
            }
        }
        return errors;
    }

    private interface ArmorSlot {
        void set(ItemStack stack);
    }

    private static void putArmor(ArmorSlot slot, JsonObject armor, String key, String alt, List<String> errors) {
        JsonElement raw = armor.has(key) ? armor.get(key) : armor.get(alt);
        if (raw == null) {
            return;
        }
        ItemStack stack = stackFrom(raw, errors, key);
        if (stack != null) {
            slot.set(stack);
        }
    }

    private static List<String> setSlot(PlayerInventory inv, JsonObject slot, Set<Integer> reservedSlots) {
        List<String> errors = new ArrayList<>();
        int index = slot.get("index").getAsInt();
        if (index < 0 || index > 35) {
            errors.add("inventory index out of range: " + index);
            return errors;
        }
        ItemStack stack = stackFrom(slot, errors, "slot " + index);
        if (stack != null) {
            int damage = stack.getItemMeta() instanceof Damageable damageable ? damageable.getDamage() : 0;
            if (stack.getAmount() > stack.getMaxStackSize()) {
                int placed = InventoryStacks.placeUnitsRespectingReserved(inv, index, stack.getType(),
                    stack.getAmount(), damage, reservedSlots);
                if (placed < stack.getAmount()) {
                    errors.add("slot " + index + ": only placed " + placed + " of " + stack.getAmount() + " "
                        + stack.getType().getKey().value());
                }
            } else if (stack.getAmount() > 1 && stack.getMaxStackSize() == 1) {
                int placed = InventoryStacks.placeUnitsRespectingReserved(inv, index, stack.getType(),
                    stack.getAmount(), damage, reservedSlots);
                if (placed < stack.getAmount()) {
                    errors.add("slot " + index + ": only placed " + placed + " of " + stack.getAmount() + " "
                        + stack.getType().getKey().value());
                }
            } else {
                inv.setItem(index, stack);
            }
        }
        return errors;
    }

    private static ItemStack stackFrom(JsonElement raw, List<String> errors, String where) {
        if (raw.isJsonPrimitive()) {
            return stack(material(raw.getAsString(), errors, where), 1, 0, errors, where);
        }
        JsonObject object = raw.getAsJsonObject();
        String item = object.has("item") ? object.get("item").getAsString() : object.get("id").getAsString();
        int count = object.has("count") ? object.get("count").getAsInt() : 1;
        int damage = object.has("damage") ? object.get("damage").getAsInt() : 0;
        return stack(material(item, errors, where), count, damage, errors, where);
    }

    private static ItemStack stack(Material material, int count, int damage, List<String> errors, String where) {
        if (material == null) {
            return null;
        }
        ItemStack item = new ItemStack(material, Math.max(1, count));
        if (damage > 0 && item.getItemMeta() instanceof Damageable damageable) {
            int max = item.getType().getMaxDurability();
            damageable.setDamage(Math.min(damage, Math.max(0, max - 1)));
            item.setItemMeta(damageable);
        }
        return item;
    }

    private static Material material(String name, List<String> errors, String where) {
        String key = name.toLowerCase(Locale.ROOT);
        if (key.startsWith("minecraft:")) {
            key = key.substring("minecraft:".length());
        }
        Material material = ItemSet.materialForSetup(key);
        if (material == null) {
            errors.add(where + ": unknown item " + name);
        }
        return material;
    }

    private static void applyVitals(Player player, JsonObject vitals) {
        if (vitals.has("health")) {
            double max = player.getAttribute(Attribute.MAX_HEALTH).getValue();
            player.setHealth(Math.min(vitals.get("health").getAsDouble(), max));
        }
        if (vitals.has("food")) {
            player.setFoodLevel(vitals.get("food").getAsInt());
        }
        if (vitals.has("saturation")) {
            player.setSaturation(vitals.get("saturation").getAsFloat());
        }
    }

    private static List<String> verifyVitals(Player player, JsonObject vitals) {
        List<String> errors = new ArrayList<>();
        if (vitals.has("health")) {
            double wanted = vitals.get("health").getAsDouble();
            if (Math.abs(player.getHealth() - wanted) > 0.01) {
                errors.add("health wanted " + wanted + " got " + player.getHealth());
            }
        }
        if (vitals.has("food") && player.getFoodLevel() != vitals.get("food").getAsInt()) {
            errors.add("food wanted " + vitals.get("food").getAsInt() + " got " + player.getFoodLevel());
        }
        return errors;
    }

    private static List<String> applyEffects(Player player, JsonArray effects) {
        List<String> errors = new ArrayList<>();
        for (JsonElement element : effects) {
            JsonObject effect = element.getAsJsonObject();
            String typeName = effect.get("type").getAsString().toLowerCase(Locale.ROOT);
            PotionEffectType type = PotionEffectType.getByName(typeName);
            if (type == null) {
                errors.add("unknown effect " + typeName);
                continue;
            }
            int amplifier = effect.has("amplifier") ? effect.get("amplifier").getAsInt() : 0;
            int duration = effect.has("duration_ticks") ? effect.get("duration_ticks").getAsInt() : 200;
            player.addPotionEffect(new PotionEffect(type, duration, amplifier));
        }
        return errors;
    }

    private static List<String> verifyInventory(Player player, JsonObject inventory) {
        List<String> errors = new ArrayList<>();
        PlayerInventory inv = player.getInventory();
        if (inventory.has("held_slot")
            && inv.getHeldItemSlot() != inventory.get("held_slot").getAsInt()) {
            errors.add("held_slot wanted " + inventory.get("held_slot").getAsInt() + " got " + inv.getHeldItemSlot());
        }
        if (inventory.has("slots")) {
            for (JsonElement element : inventory.getAsJsonArray("slots")) {
                JsonObject slot = element.getAsJsonObject();
                int index = slot.get("index").getAsInt();
                ItemStack wanted = stackFrom(slot, errors, "verify slot " + index);
                ItemStack have = inv.getItem(index);
                if (!similar(wanted, have)) {
                    errors.add("slot " + index + " wanted " + describe(wanted) + " got " + describe(have));
                }
            }
        }
        if (inventory.has("armor")) {
            JsonObject armor = inventory.getAsJsonObject("armor");
            checkArmor(errors, "head", inv.getHelmet(), armor, "helmet");
            checkArmor(errors, "chest", inv.getChestplate(), armor, "chestplate");
            checkArmor(errors, "legs", inv.getLeggings(), armor, "leggings");
            checkArmor(errors, "feet", inv.getBoots(), armor, "boots");
        }
        return errors;
    }

    private static void checkArmor(List<String> errors, String key, ItemStack have, JsonObject armor, String alt) {
        JsonElement raw = armor.has(key) ? armor.get(key) : armor.get(alt);
        if (raw == null) {
            return;
        }
        List<String> local = new ArrayList<>();
        ItemStack wanted = stackFrom(raw, local, key);
        errors.addAll(local);
        if (!local.isEmpty()) {
            return;
        }
        if (!similar(wanted, have)) {
            errors.add("armor " + key + " wanted " + describe(wanted) + " got " + describe(have));
        }
    }

    private static boolean similar(ItemStack wanted, ItemStack have) {
        if (wanted == null || wanted.getType().isAir()) {
            return have == null || have.getType().isAir();
        }
        if (have == null || have.getType().isAir()) {
            return false;
        }
        if (wanted.getType() != have.getType() || wanted.getAmount() != have.getAmount()) {
            return false;
        }
        int wantedDamage = wanted.getItemMeta() instanceof Damageable wantedMeta ? wantedMeta.getDamage() : 0;
        int haveDamage = have.getItemMeta() instanceof Damageable haveMeta ? haveMeta.getDamage() : 0;
        return wantedDamage == haveDamage;
    }

    private static String describe(ItemStack stack) {
        if (stack == null || stack.getType().isAir()) {
            return "empty";
        }
        return ItemSet.key(stack.getType()) + " x" + stack.getAmount();
    }

    private static JsonObject readJson(Path file) {
        try {
            return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static void writeResult(Path file, boolean ok, List<String> errors) {
        JsonObject root = new JsonObject();
        root.addProperty("ok", ok);
        JsonArray array = new JsonArray();
        errors.forEach(array::add);
        root.add("errors", array);
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, new GsonBuilder().setPrettyPrinting().create().toJson(root));
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}