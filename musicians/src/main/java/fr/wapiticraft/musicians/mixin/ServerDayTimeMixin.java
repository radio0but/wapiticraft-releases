package fr.wapiticraft.musicians.mixin;

import fr.wapiticraft.musicians.ShowWarpTime;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLevel.class)
abstract class ServerDayTimeMixin {
    @Shadow @Final private boolean tickTime;

    @Redirect(method = "tickTime", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;advanceDaytime()J"))
    private long showDaylightStep(ServerLevel level) {
        long step = ShowWarpTime.takeAdvance(level);
        if (step >= 0) return step;
        float speed = level.getDayTimePerTick();
        if (speed < 0) return 1L;
        float advanced = level.getDayTimeFraction() + speed;
        long wholeTicks = (long) advanced;
        level.setDayTimeFraction(advanced - wholeTicks);
        return wholeTicks;
    }

    @Inject(method = "tickTime", at = @At("TAIL"))
    private void advancePausedDaylightDuringShow(CallbackInfo callback) {
        var level = (ServerLevel) (Object) this;
        if (!tickTime || level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT)) return;
        long step = ShowWarpTime.takeAdvance(level);
        if (step > 0) level.setDayTime(level.getDayTime() + step);
    }
}
