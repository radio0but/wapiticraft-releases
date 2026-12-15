package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.decoration.Painting;
import net.minecraft.world.entity.decoration.PaintingVariant;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Item qui pose toujours la variante d’affiche associée, plutôt qu’une peinture aléatoire. */
public final class PosterItem extends Item {
    private final String variantId;

    public PosterItem(String variantId) {
        super(new Item.Properties().stacksTo(16));
        this.variantId = variantId;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Direction face = context.getClickedFace();
        Player player = context.getPlayer();
        Level level = context.getLevel();
        if (face.getAxis().isVertical() || (player != null && !player.mayUseItemAt(context.getClickedPos(), face, context.getItemInHand()))) {
            return InteractionResult.FAIL;
        }

        BlockPos hangingPos = context.getClickedPos().relative(face);
        var key = ModRegistry.posterKey(variantId);
        var variant = level.registryAccess().registryOrThrow(Registries.PAINTING_VARIANT).getHolder(key);
        if (variant.isEmpty()) {
            WapiticraftTools.LOGGER.error("Missing painting variant for Wapiticraft poster: {}", key.location());
            return InteractionResult.FAIL;
        }
        Painting painting = new Painting(level, hangingPos, face, variant.get());
        if (!painting.survives()) return InteractionResult.CONSUME;

        if (!level.isClientSide) {
            painting.playPlacementSound();
            level.gameEvent(player, GameEvent.ENTITY_PLACE, Vec3.atCenterOf(hangingPos));
            level.addFreshEntity(painting);
            if (player == null || !player.getAbilities().instabuild) context.getItemInHand().shrink(1);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
