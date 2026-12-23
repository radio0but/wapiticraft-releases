package fr.wapiticraft.musicians.mixin;

import fr.wapiticraft.musicians.client.AntlerCreative;
import net.minecraft.client.multiplayer.ClientAdvancements;
import net.minecraft.network.protocol.game.ClientboundUpdateAdvancementsPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientAdvancements.class)
abstract class SecretProgressRefreshMixin {
    @Inject(method="update", at=@At("RETURN"))
    private void wapiti$refreshSecretCreativeTab(ClientboundUpdateAdvancementsPacket packet, CallbackInfo ci) {
        if (packet.shouldReset() || packet.getRemoved().contains(AntlerCreative.SUCCESS)
                || packet.getProgress().containsKey(AntlerCreative.SUCCESS)) AntlerCreative.refresh();
    }
}
