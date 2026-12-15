package fr.wapitiwoop.strat.client;

import fr.wapitiwoop.strat.WapitiStrat;
import fr.wapitiwoop.strat.pose.InstrumentPoseProfiles;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ModelEvent;

/** Keeps the calibrated Wapiti-Strat transforms active without any development tuner. */
@EventBusSubscriber(modid = WapitiStrat.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class StratCalibratedModelHooks {
    private StratCalibratedModelHooks() {}

    @SubscribeEvent
    public static void applyCalibratedTransforms(ModelEvent.ModifyBakingResult event) {
        InstrumentPoseProfiles.all().forEach(profile -> {
            ModelResourceLocation inventory = ModelResourceLocation.inventory(profile.id());
            event.getModels().computeIfPresent(inventory,
                (id, model) -> new StratCalibratedBakedModel(model, profile.id()));
        });
    }
}
