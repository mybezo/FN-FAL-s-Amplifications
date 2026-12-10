package ne.fnfal113.fnamplifications.compressed;

import io.github.thebusybiscuit.slimefun4.api.items.ItemGroup;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItemStack;
import io.github.thebusybiscuit.slimefun4.api.recipes.RecipeType;
import ne.fnfal113.fnamplifications.materialgenerators.implementations.CustomMaterialGenerator;
import org.bukkit.inventory.ItemStack;

import javax.annotation.ParametersAreNonnullByDefault;

/**
 * Several material generators in one: it runs at the speed of the original generator, and every cycle
 * produces as many items as the multiplier (as far as they fit into the chest). It never wears out.
 */
public class CompressedMaterialGenerator extends CustomMaterialGenerator {

    @ParametersAreNonnullByDefault
    public CompressedMaterialGenerator(ItemGroup itemGroup, SlimefunItemStack item, RecipeType recipeType,
                                       ItemStack[] recipe, CustomMaterialGenerator base, int multiplier) {
        super(itemGroup, item, recipeType, recipe, base, multiplier);

        setItem(base.getProduct());
        setMaterialName(base.getMaterialName());
    }
}
