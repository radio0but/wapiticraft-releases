package fr.wapiticraft.tools;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public final class FrequencyEvents {
    private FrequencyEvents() {}
    public static void interact(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || event.getHand()!=InteractionHand.MAIN_HAND) return;
        ServerLevel level=player.serverLevel(); BlockPos clicked=event.getPos(); BlockPos pos=base(level,clicked);
        if (!FrequencyNetwork.isConfigurable(level,pos)) return;
        int slot=targetedSlot(level,clicked,event.getFace(),event.getHitVec().getLocation());
        if (slot<0) return;
        ItemStack held=player.getItemInHand(event.getHand());
        event.setCanceled(true); event.setCancellationResult(InteractionResult.CONSUME);
        String id=held.isEmpty()?"":BuiltInRegistries.ITEM.getKey(held.getItem()).toString();
        String[] previous=FrequencyNetwork.read(level,pos);
        if ((slot==0?previous[0]:previous[1]).equals(id)) {
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable(id.isEmpty()
                ? "message.wapiticraft_tools.frequency_slot_already_empty"
                : "message.wapiticraft_tools.frequency_slot_same_item", slot+1), true);
            return;
        }
        FrequencyNetwork.set(level,pos,slot,id);
        player.displayClientMessage(id.isEmpty()
            ? net.minecraft.network.chat.Component.translatable("message.wapiticraft_tools.frequency_slot_cleared", slot+1)
            : net.minecraft.network.chat.Component.translatable("message.wapiticraft_tools.frequency_slot_set",
                slot+1, held.getHoverName()), true);
        level.playSound(null, clicked, net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(),
            net.minecraft.sounds.SoundSource.BLOCKS, 0.25F, id.isEmpty()?0.85F:1.15F);
    }

    /** Returns the exact physical slot under the crosshair, or -1 outside both visible recesses. */
    public static int targetedSlot(BlockGetter level, BlockPos clicked, Direction face, Vec3 hit) {
        return targetedSlot(level.getBlockState(clicked), clicked, face, hit);
    }

    /** Same slot geometry for blocks inside a moving Create contraption. */
    public static int targetedSlot(net.minecraft.world.level.block.state.BlockState state, BlockPos clicked,
                                   Direction face, Vec3 hit) {
        Direction facing=state.hasProperty(PianoBlock.FACING)?state.getValue(PianoBlock.FACING)
            :state.hasProperty(GuitarAmplifierBlock.FACING)?state.getValue(GuitarAmplifierBlock.FACING)
            :state.hasProperty(WapitiComputerBlock.FACING)?state.getValue(WapitiComputerBlock.FACING)
            :state.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING)
                ?state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING):Direction.NORTH;
        double dx=hit.x-clicked.getX(), dz=hit.z-clicked.getZ();
        double localX,localZ;
        switch(facing) {
            case EAST -> { localX=dz; localZ=1-dx; }
            case SOUTH -> { localX=1-dx; localZ=1-dz; }
            case WEST -> { localX=1-dz; localZ=dx; }
            default -> { localX=dx; localZ=dz; }
        }
        if(state.getBlock() instanceof PianoBlock) {
            double localY=hit.y-clicked.getY();
            if(face!=facing || state.getValue(PianoBlock.HALF)!=net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER
                || state.getValue(PianoBlock.LEFT) || localY<6/16.0 || localY>10/16.0) return -1;
            if(localX>=3/16.0 && localX<=7/16.0) return 0;
            if(localX>=9/16.0 && localX<=13/16.0) return 1;
            return -1;
        }
        if(state.is(ModRegistry.GUITAR_AMPLIFIER.get())) {
            if(face!=Direction.UP || localZ<5/16.0 || localZ>9/16.0) return -1;
            if(localX>=3/16.0 && localX<=7/16.0) return 0;
            if(localX>=9/16.0 && localX<=13/16.0) return 1;
            return -1;
        }
        if(state.is(ModRegistry.MICROPHONE.get())) {
            double localY=hit.y-clicked.getY();
            if(face!=facing || localY<2/16.0 || localY>6/16.0) return -1;
            if(localX>=3/16.0 && localX<=7/16.0) return 0;
            if(localX>=9/16.0 && localX<=13/16.0) return 1;
            return -1;
        }
        if(state.is(ModRegistry.WAPITI_COMPUTER.get())) {
            if(face!=facing.getClockWise() || hit.y-clicked.getY()<6/16.0 || hit.y-clicked.getY()>10/16.0
                || localX<14.5/16.0) return -1;
            if(localZ>=8/16.0 && localZ<=12/16.0) return 0;
            if(localZ>=12/16.0 && localZ<=16/16.0) return 1;
        }
        return -1;
    }
    public static void broken(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level) FrequencyNetwork.remove(level, base(level,event.getPos()));
    }
    public static void serverTick(ServerTickEvent.Post event) {
        for (ServerLevel level : event.getServer().getAllLevels()) FrequencySlotDisplays.tickMobile(level);
        if (event.getServer().getTickCount() % 20 == 0) {
            for (ServerLevel level : event.getServer().getAllLevels()) FrequencyNetwork.cleanupMovedDisplays(level);
        }
        if (event.getServer().getTickCount() % 200 != 0) return;
        for (ServerLevel level : event.getServer().getAllLevels()) FrequencyNetwork.pruneLoaded(level);
    }
    private static BlockPos base(ServerLevel level,BlockPos pos) {
        var state=level.getBlockState(pos);
        if (state.getBlock() instanceof PianoBlock && state.getValue(PianoBlock.HALF)==net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER) return pos.below();
        return pos;
    }
}
