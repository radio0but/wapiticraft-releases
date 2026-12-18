package fr.wapiticraft.settlers.client;

import fr.wapiticraft.settlers.Settlers;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

@EventBusSubscriber(modid=Settlers.ID, value=Dist.CLIENT)
public final class YuleClient {
    private static boolean active;
    public static boolean active() { return active; }
    private static boolean refreshTabs;
    private static final net.minecraft.client.gui.components.toasts.SystemToast.SystemToastId YULE =
        new net.minecraft.client.gui.components.toasts.SystemToast.SystemToastId(7000);
    public static void update(boolean value,boolean prompt) {
        if(active!=value){active=value;refreshTabs=true;}
        if(prompt){
            var mc=Minecraft.getInstance();
            mc.getToasts().addToast(net.minecraft.client.gui.components.toasts.SystemToast.multiline(mc,YULE,
                net.minecraft.network.chat.Component.translatable("settlers.yule.toast"),
                net.minecraft.network.chat.Component.translatable("settlers.yule.choose_site")));
        }
    }
    private static void refresh(Minecraft mc){
        if(!refreshTabs||mc.player==null||mc.level==null)return;
        refreshTabs=false;
        var params=new net.minecraft.world.item.CreativeModeTab.ItemDisplayParameters(
            mc.level.enabledFeatures(),mc.player.canUseGameMasterBlocks(),mc.level.registryAccess());
        var tab=net.minecraft.core.registries.BuiltInRegistries.CREATIVE_MODE_TAB.get(
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("wapiticraft_tools","collection"));
        if(tab!=null)tab.buildContents(params);
        net.minecraft.world.item.CreativeModeTabs.searchTab().buildContents(params);
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { active = false; refreshTabs=true; }

    /** Ambient cosmetic particles only. Never writes snow layers or edits rain/thunder. */
    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        refresh(mc);
        if (!active || mc.player == null || mc.level == null || mc.isPaused()
                || mc.player.tickCount % 2 != 0 || !mc.level.dimensionType().hasSkyLight()) return;
        var world = mc.level;
        var who = mc.player;
        var rand = world.getRandom();
        for (int i=0; i<5; ++i) {
            double x = who.getX()+(rand.nextDouble()-.5)*24;
            double z = who.getZ()+(rand.nextDouble()-.5)*24;
            double y = who.getY()+2+rand.nextDouble()*7;
            var at = BlockPos.containing(x,y,z);
            if (!world.hasChunkAt(at) || !world.getBlockState(at).isAir()
                || at.getY() < world.getHeight(Heightmap.Types.MOTION_BLOCKING, at.getX(), at.getZ())) continue;
            world.addParticle(ParticleTypes.SNOWFLAKE,x,y,z,(rand.nextDouble()-.5)*.025,-.025,(rand.nextDouble()-.5)*.025);
        }
    }
}
