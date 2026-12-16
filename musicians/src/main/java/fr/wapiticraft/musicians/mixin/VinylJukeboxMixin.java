package fr.wapiticraft.musicians.mixin;

import fr.wapiticraft.musicians.VinylPlayback;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(JukeboxBlockEntity.class)
abstract class VinylJukeboxMixin {
    @Inject(method="tick",at=@At("RETURN"))
    private static void wapiti$observe(Level level, BlockPos pos, BlockState state,JukeboxBlockEntity box,CallbackInfo ci){
        if(level instanceof ServerLevel server)VinylPlayback.observe(server,box);
    }
    @Inject(method="setTheItem",at=@At("RETURN"))
    private void wapiti$changed(ItemStack stack,CallbackInfo ci){
        var box=(JukeboxBlockEntity)(Object)this;
        if(box.getLevel() instanceof ServerLevel server)VinylPlayback.changed(server,box);
    }
}
