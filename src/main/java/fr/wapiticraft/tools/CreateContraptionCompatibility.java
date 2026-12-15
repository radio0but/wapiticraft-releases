package fr.wapiticraft.tools;

import com.simibubi.create.api.contraption.BlockMovementChecks;
import com.simibubi.create.api.contraption.BlockMovementChecks.CheckResult;
import com.simibubi.create.api.behaviour.interaction.MovingInteractionBehaviour;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import fr.wapiticraft.tools.api.GuitarInstruments;

/** Create API hooks for moving a Wapiticraft studio as part of a train carriage. */
public final class CreateContraptionCompatibility {
    private CreateContraptionCompatibility() {}

    public static void register(IEventBus modBus) {
        modBus.addListener(CreateContraptionCompatibility::onCommonSetup);
        modBus.addListener(MovingStudioOpenPayload::register);
    }

    private static void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(CreateContraptionCompatibility::registerCreateHooks);
    }

    private static void registerCreateHooks() {
        // Create 6.0.10 checks whether a block needs moving before it consults the
        // movement-allowed and attachment hooks. Its fallback rejects empty collision
        // shapes, which includes our intentionally non-colliding drum hardware.
        BlockMovementChecks.registerMovementNecessaryCheck((state, level, pos) ->
            isDrumHardware(state.getBlock()) ? CheckResult.SUCCESS : CheckResult.PASS);
        BlockMovementChecks.registerMovementAllowedCheck((state, level, pos) ->
            isPortableStudioBlock(state.getBlock()) ? CheckResult.SUCCESS : CheckResult.PASS);
        BlockMovementChecks.registerAttachedCheck(CreateContraptionCompatibility::isStudioAttachment);
        MovingInteractionBehaviour behaviour = new StudioMovingInteraction();
        for (Block block : new Block[] {
            ModRegistry.WAPITI_COMPUTER.get(), ModRegistry.PIANO.get(), ModRegistry.MICROPHONE.get(),
            ModRegistry.SOUNDKIT_CONSOLE.get(), ModRegistry.MIDI_SPEAKER.get(), ModRegistry.GUITAR_AMPLIFIER.get()
        }) {
            MovingInteractionBehaviour.REGISTRY.register(block, behaviour);
        }
    }

    private static boolean isDrumHardware(Block block) {
        return block instanceof DrumPieceBlock || block instanceof DrumStandBlock;
    }

    private static boolean isPortableStudioBlock(Block block) {
        return block == ModRegistry.WAPITI_COMPUTER.get()
            || block == ModRegistry.PIANO.get()
            || block == ModRegistry.MIDI_SPEAKER.get()
            || block == ModRegistry.GUITAR_AMPLIFIER.get()
            || block == ModRegistry.GUITAR_STAND.get()
            || block == ModRegistry.DRUM_MAT.get()
            || block == ModRegistry.DRUM_STAND.get()
            || block == ModRegistry.DRUM_KICK.get()
            || block == ModRegistry.DRUM_CLOSED_HIHAT.get()
            || block == ModRegistry.DRUM_OPEN_HIHAT.get()
            || block == ModRegistry.DRUM_CRASH.get()
            || block == ModRegistry.DRUM_RIDE.get()
            || block == ModRegistry.DRUM_FLOOR_TOM.get()
            || block == ModRegistry.SOUNDKIT_CONSOLE.get()
            || block == ModRegistry.MICROPHONE.get();
    }

    private static CheckResult isStudioAttachment(BlockState state, Level level, BlockPos pos,
                                                  Direction direction) {
        BlockState neighbor = level.getBlockState(pos.relative(direction));

        if (state.getBlock() instanceof PianoBlock && neighbor.getBlock() instanceof PianoBlock) {
            return CheckResult.SUCCESS;
        }

        boolean drumPiece = state.getBlock() instanceof DrumPieceBlock
            || state.getBlock() instanceof DrumStandBlock;
        if (drumPiece && direction == Direction.DOWN && DrumPlacement.hasNearbyMat(level, pos)) {
            return CheckResult.SUCCESS;
        }
        if (state.is(ModRegistry.DRUM_MAT.get()) && direction == Direction.UP
            && (neighbor.getBlock() instanceof DrumPieceBlock || neighbor.getBlock() instanceof DrumStandBlock)) {
            return CheckResult.SUCCESS;
        }
        if (state.is(ModRegistry.DRUM_MAT.get()) && direction == Direction.DOWN
            && neighbor.isFaceSturdy(level, pos.relative(direction), Direction.UP)) {
            return CheckResult.SUCCESS;
        }
        if (state.is(ModRegistry.DRUM_MAT.get()) && neighbor.is(ModRegistry.DRUM_MAT.get())
            && direction.getAxis().isHorizontal()) {
            return CheckResult.SUCCESS;
        }

        if (state.is(ModRegistry.GUITAR_AMPLIFIER.get()) && direction == Direction.DOWN
            && neighbor.is(ModRegistry.DRUM_MAT.get())) {
            return CheckResult.SUCCESS;
        }
        if (state.is(ModRegistry.DRUM_MAT.get()) && direction == Direction.UP
            && neighbor.is(ModRegistry.GUITAR_AMPLIFIER.get())) {
            return CheckResult.SUCCESS;
        }
        return CheckResult.PASS;
    }

    private static final class StudioMovingInteraction extends MovingInteractionBehaviour {
        @Override
        public boolean handlePlayerInteraction(net.minecraft.world.entity.player.Player player,
                                               net.minecraft.world.InteractionHand hand, BlockPos localPos,
                                               AbstractContraptionEntity entity) {
            if (hand != net.minecraft.world.InteractionHand.MAIN_HAND || player.isShiftKeyDown()) return false;

            StructureBlockInfo clicked = entity.getContraption().getBlocks().get(localPos);
            if (clicked == null) return false;
            BlockState state = clicked.state();
            int frequencySlot = targetedFrequencySlot(player, entity, localPos, state);
            if (frequencySlot >= 0) {
                if (!entity.level().isClientSide && player instanceof ServerPlayer serverPlayer) {
                    BlockPos slotTargetPos = state.getBlock() instanceof PianoBlock
                        && state.getValue(PianoBlock.HALF) == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER
                        ? localPos.below() : localPos;
                    StudioTargetFrequencyService.apply(serverPlayer,
                        StudioTarget.contraption(entity.getUUID(), slotTargetPos), frequencySlot);
                }
                return true;
            }
            MovingStudioOpenPayload.InterfaceType type = interfaceFor(state, entity.getContraption(), localPos);
            if (type == null && state.is(ModRegistry.GUITAR_AMPLIFIER.get())
                && GuitarInstruments.isGuitar(player.getItemInHand(hand))) {
                StudioTarget target = StudioTarget.contraption(entity.getUUID(), localPos);
                if (!entity.level().isClientSide && player instanceof ServerPlayer serverPlayer) {
                    boolean connected = GuitarAmpRouting.toggle(serverPlayer, target);
                    serverPlayer.displayClientMessage(
                        net.minecraft.network.chat.Component.translatable(connected
                            ? "message.wapiticraft_tools.guitar_amp_linked" : "message.wapiticraft_tools.guitar_amp_unlinked"), true);
                    PacketDistributor.sendToPlayer(serverPlayer,
                        new MovingStudioOpenPayload(MovingStudioOpenPayload.InterfaceType.GUITAR_LINK,
                            entity.getId(), localPos));
                }
                return true;
            }
            if (type == null) return false;

            if (!entity.level().isClientSide && player instanceof ServerPlayer serverPlayer) {
                PacketDistributor.sendToPlayer(serverPlayer,
                    new MovingStudioOpenPayload(type, entity.getId(), type == MovingStudioOpenPayload.InterfaceType.DRUM_ROLL
                        ? localPos.below() : localPos));
            }
            return true;
        }

        private static int targetedFrequencySlot(net.minecraft.world.entity.player.Player player,
                                                  AbstractContraptionEntity entity, BlockPos localPos,
                                                  BlockState state) {
            Vec3 eye = player.getEyePosition(1.0F);
            Vec3 direction = player.getViewVector(1.0F);
            double reach = Math.min(6.0, player.blockInteractionRange());
            Vec3 localStart = entity.toLocalVector(eye, 1.0F);
            Vec3 localEnd = entity.toLocalVector(eye.add(direction.scale(reach)), 1.0F);
            BlockHitResult hit = net.minecraft.world.phys.shapes.Shapes.block().clip(localStart, localEnd, localPos);
            if (hit == null) return -1;
            return FrequencyEvents.targetedSlot(state, localPos, hit.getDirection(), hit.getLocation());
        }

        private static MovingStudioOpenPayload.InterfaceType interfaceFor(BlockState state, Contraption contraption,
                                                                           BlockPos localPos) {
            if (state.is(ModRegistry.WAPITI_COMPUTER.get())) return MovingStudioOpenPayload.InterfaceType.COMPUTER;
            if (state.is(ModRegistry.PIANO.get())) return MovingStudioOpenPayload.InterfaceType.PIANO;
            if (state.is(ModRegistry.MICROPHONE.get())) return MovingStudioOpenPayload.InterfaceType.MICROPHONE;
            if (state.is(ModRegistry.SOUNDKIT_CONSOLE.get())) return MovingStudioOpenPayload.InterfaceType.SOUNDKIT;
            if (state.is(ModRegistry.MIDI_SPEAKER.get())) return MovingStudioOpenPayload.InterfaceType.MIDI_SPEAKER;
            if (state.is(ModRegistry.GUITAR_AMPLIFIER.get())) {
                BlockPos matPos = localPos.below();
                StructureBlockInfo mat = contraption.getBlocks().get(matPos);
                return mat != null && mat.state().is(ModRegistry.DRUM_MAT.get())
                    ? MovingStudioOpenPayload.InterfaceType.DRUM_ROLL : null;
            }
            return null;
        }
    }

}
