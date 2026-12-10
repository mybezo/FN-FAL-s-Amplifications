package ne.fnfal113.fnamplifications.compressed;

import io.github.thebusybiscuit.slimefun4.api.items.ItemGroup;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItemStack;
import io.github.thebusybiscuit.slimefun4.api.recipes.RecipeType;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.github.thebusybiscuit.slimefun4.libraries.dough.config.Config;
import io.github.thebusybiscuit.slimefun4.libraries.dough.items.CustomItemStack;
import ne.fnfal113.fnamplifications.FNAmplifications;
import ne.fnfal113.fnamplifications.items.FNAmpItems;
import ne.fnfal113.fnamplifications.machines.ElectricCompressor;
import ne.fnfal113.fnamplifications.machines.ElectricIngotCondenser;
import ne.fnfal113.fnamplifications.machines.ElectricRecycler;
import ne.fnfal113.fnamplifications.machines.ElectricTransformer;
import ne.fnfal113.fnamplifications.materialgenerators.implementations.CustomMaterialGenerator;
import me.mrCookieSlime.Slimefun.Objects.SlimefunItem.abstractItems.AContainer;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import javax.annotation.Nonnull;
import java.io.File;
import java.lang.reflect.Method;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

/**
 * Registers the compressed material generators (several generators combined into one), configured by
 * {@code compressed.yml}.
 * <p>
 * Every generator gets a compressed version per multiplier. The first enabled multiplier is crafted from the
 * original generator in the Compressor, every next one from 2 of the previous multiplier. Only the highest
 * multiplier is listed in the guide, the lower ones are in a hidden group.
 */
public final class CompressedSetup {

    private static final int[] MULTIPLIERS = {8, 16, 32, 64};
    private static final String FILE_NAME = "compressed.yml";
    private static final String GENERATORS_SECTION = "generators";

    private static final String MACHINES_SECTION = "machines";
    private static final int MACHINE_TIERS = 3;
    // the energy numbers in the lore (J/s, J Capacity), they are multiplied
    private static final Pattern ENERGY_PATTERN = Pattern.compile("((?:[&§][0-9a-fk-orx])*)(\\d+)(?= J)");

    @FunctionalInterface
    private interface MachineConstructor {
        AContainer create(ItemGroup group, SlimefunItemStack item, RecipeType type, ItemStack[] recipe);
    }

    /** An electric machine of this addon with its tiers: {@code <id>_1}, {@code <id>_2}, {@code <id>_3}. */
    private record MachineType(@Nonnull String id, @Nonnull MachineConstructor constructor, boolean largeLayout) {}

    // the large layout (7 inputs, 21 outputs) is for machines whose recipes have a single input
    private static final List<MachineType> MACHINES = List.of(
        new MachineType("FN_FAL_COMPRESSOR", ElectricCompressor::new, true),
        new MachineType("FN_FAL_RECYCLER", ElectricRecycler::new, true),
        new MachineType("FN_FAL_CONDENSER", ElectricIngotCondenser::new, false),
        new MachineType("FN_FAL_TRANSFORMER", ElectricTransformer::new, false)
    );

    private CompressedSetup() {}

    public static void setup(@Nonnull FNAmplifications plugin) {
        List<CustomMaterialGenerator> generators = getGenerators(plugin);
        Config cfg = loadConfig(plugin, generators);

        if (!cfg.getBoolean("enabled")) {
            return;
        }

        // a multiplier is only available when all the lower multipliers are enabled
        List<Integer> multipliers = new ArrayList<>();
        for (int multiplier : MULTIPLIERS) {
            if (!cfg.getBoolean("multipliers.x" + multiplier)) {
                break;
            }
            multipliers.add(multiplier);
        }
        if (multipliers.isEmpty()) {
            return;
        }

        ItemGroup hiddenGroup = new HiddenItemGroup(
            new NamespacedKey(plugin, "compressed_hidden"),
            new CustomItemStack(Material.BARRIER, "&9Compressed Generator")
        );

        int count = 0;
        int highest = multipliers.get(multipliers.size() - 1);

        for (CustomMaterialGenerator generator : generators) {
            if (!cfg.getBoolean(GENERATORS_SECTION + "." + generator.getId()) || generator.isDisabled()) {
                continue;
            }

            ItemStack previous = generator.getItem();
            int previousMultiplier = 1;

            for (int multiplier : multipliers) {
                SlimefunItemStack item = createItemStack(generator, multiplier);
                ItemStack[] recipe = new ItemStack[9];
                recipe[0] = previous.clone();
                recipe[0].setAmount(multiplier / previousMultiplier);

                // only the highest multiplier is listed in the guide, the lower ones are still craftable
                ItemGroup group = multiplier == highest ? FNAmpItems.COMPRESSED_GENERATORS : hiddenGroup;
                new CompressedMaterialGenerator(group, item, RecipeType.COMPRESSOR, recipe, generator, multiplier)
                    .register(plugin);
                count++;

                previous = item;
                previousMultiplier = multiplier;
            }
        }

        if (count > 0) {
            plugin.getLogger().log(Level.INFO, "Registered {0} compressed material generators.", count);
        }

        registerMachines(plugin, cfg, multipliers, highest, hiddenGroup);
    }

    /**
     * Registers the compressed versions of the electric machines. They rely on the compressed machine support
     * of the Slimefun fork, so nothing is registered on a Slimefun that does not have it.
     */
    private static void registerMachines(@Nonnull FNAmplifications plugin, @Nonnull Config cfg,
                                         @Nonnull List<Integer> multipliers, int highest, @Nonnull ItemGroup hiddenGroup) {
        Method setCompressed;
        try {
            setCompressed = AContainer.class.getMethod("setCompressed", AContainer.class, int.class, boolean.class);
        } catch (NoSuchMethodException e) {
            plugin.getLogger().info("This Slimefun has no compressed machine support, the compressed machines are skipped.");
            return;
        }

        int count = 0;
        for (MachineType type : MACHINES) {
            for (int tier = 1; tier <= MACHINE_TIERS; tier++) {
                String id = type.id() + "_" + tier;
                SlimefunItem base = SlimefunItem.getById(id);
                if (!cfg.getBoolean(MACHINES_SECTION + "." + id) || !(base instanceof AContainer) || base.isDisabled()) {
                    continue;
                }

                try {
                    count += registerMachine(plugin, type, (AContainer) base, multipliers, highest, hiddenGroup, setCompressed);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                    plugin.getLogger().log(Level.SEVERE, "Could not register the compressed versions of " + id, e);
                }
            }
        }

        if (count > 0) {
            plugin.getLogger().log(Level.INFO, "Registered {0} compressed machines.", count);
        }
    }

    private static int registerMachine(@Nonnull FNAmplifications plugin, @Nonnull MachineType type, @Nonnull AContainer base,
                                       @Nonnull List<Integer> multipliers, int highest, @Nonnull ItemGroup hiddenGroup,
                                       @Nonnull Method setCompressed) throws ReflectiveOperationException {
        int count = 0;
        ItemStack previous = base.getItem();
        int previousMultiplier = 1;

        for (int multiplier : multipliers) {
            SlimefunItemStack item = createMachineStack(base, multiplier);
            ItemStack[] recipe = new ItemStack[9];
            recipe[0] = previous.clone();
            recipe[0].setAmount(multiplier / previousMultiplier);

            ItemGroup group = multiplier == highest ? FNAmpItems.COMPRESSED_MACHINES : hiddenGroup;
            AContainer compressed = type.constructor().create(group, item, RecipeType.COMPRESSOR, recipe);
            compressed.setCapacity((int) Math.min(Integer.MAX_VALUE, (long) base.getCapacity() * multiplier));
            compressed.setEnergyConsumption(base.getEnergyConsumption());
            compressed.setProcessingSpeed(base.getSpeed());
            setCompressed.invoke(compressed, base, multiplier, type.largeLayout());
            compressed.register(plugin);
            count++;

            previous = item;
            previousMultiplier = multiplier;
        }
        return count;
    }

    /**
     * The name is "<original name> (N)", the energy numbers of the lore are multiplied.
     */
    @Nonnull
    private static SlimefunItemStack createMachineStack(@Nonnull AContainer base, int multiplier) {
        ItemStack item = base.getItem().clone();
        ItemMeta meta = item.getItemMeta();

        meta.setDisplayName(base.getItemName() + ChatColor.GRAY + " (" + ChatColor.GREEN + multiplier + ChatColor.GRAY + ")");

        List<String> lore = new ArrayList<>();
        if (meta.hasLore()) {
            for (String line : meta.getLore()) {
                lore.add(scaleEnergy(line, multiplier));
            }
        }
        while (!lore.isEmpty() && ChatColor.stripColor(lore.get(lore.size() - 1)).isBlank()) {
            lore.remove(lore.size() - 1);
        }
        lore.add("");
        lore.add(ChatColor.GRAY + "" + multiplier + " machines in 1");
        meta.setLore(lore);
        item.setItemMeta(meta);

        return new SlimefunItemStack(base.getId() + "_X" + multiplier, item);
    }

    @Nonnull
    private static String scaleEnergy(@Nonnull String line, int multiplier) {
        if (!line.contains(" J")) {
            return line;
        }

        Matcher matcher = ENERGY_PATTERN.matcher(line);
        StringBuilder builder = new StringBuilder();
        while (matcher.find()) {
            long value;
            try {
                value = Long.parseLong(matcher.group(2));
            } catch (NumberFormatException e) {
                continue;
            }
            matcher.appendReplacement(builder, Matcher.quoteReplacement(matcher.group(1) + (value * multiplier)));
        }
        matcher.appendTail(builder);
        return builder.toString();
    }

    /**
     * Loads {@code compressed.yml}, missing options are added and existing values are kept.
     */
    @Nonnull
    private static Config loadConfig(@Nonnull FNAmplifications plugin, @Nonnull List<CustomMaterialGenerator> generators) {
        if (!new File(plugin.getDataFolder(), FILE_NAME).exists()) {
            plugin.saveResource(FILE_NAME, false);
        }

        Config cfg = new Config(plugin, FILE_NAME);
        cfg.setDefaultValue("enabled", false);
        for (int multiplier : MULTIPLIERS) {
            cfg.setDefaultValue("multipliers.x" + multiplier, true);
        }
        for (CustomMaterialGenerator generator : generators) {
            cfg.setDefaultValue(GENERATORS_SECTION + "." + generator.getId(), true);
        }
        for (MachineType type : MACHINES) {
            for (int tier = 1; tier <= MACHINE_TIERS; tier++) {
                cfg.setDefaultValue(MACHINES_SECTION + "." + type.id() + "_" + tier, true);
            }
        }
        cfg.save();
        return cfg;
    }

    /**
     * The original (not compressed) generators of this addon, in registration order.
     */
    @Nonnull
    private static List<CustomMaterialGenerator> getGenerators(@Nonnull FNAmplifications plugin) {
        List<CustomMaterialGenerator> list = new ArrayList<>();
        for (SlimefunItem item : Slimefun.getRegistry().getAllSlimefunItems()) {
            if (item instanceof CustomMaterialGenerator && item.getAddon() == plugin
                && ((CustomMaterialGenerator) item).getMultiplier() == 1) {
                list.add((CustomMaterialGenerator) item);
            }
        }
        return list;
    }

    /**
     * The name is "<original name> &a(N)", the lore is the original lore plus the combined amount.
     */
    @Nonnull
    private static SlimefunItemStack createItemStack(@Nonnull CustomMaterialGenerator generator, int multiplier) {
        ItemStack item = generator.getItem().clone();
        ItemMeta meta = item.getItemMeta();

        // only the multiplier at the end is green, the name keeps its color
        meta.setDisplayName(generator.getItemName() + " " + ChatColor.GREEN + "(" + multiplier + ")");

        List<String> lore = meta.hasLore() ? new ArrayList<>(meta.getLore()) : new ArrayList<>();
        lore.add(Math.min(1, lore.size()), ChatColor.GRAY + "Combines " + multiplier + " machines into one.");
        meta.setLore(lore);
        item.setItemMeta(meta);

        return new SlimefunItemStack(generator.getId() + "_X" + multiplier, item);
    }
}
