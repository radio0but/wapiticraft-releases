package fr.wapiticraft.tools;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

/** Draws the twelve keyboard keys separately so MIDI pitch classes can press them independently. */
public final class PianoBlockEntityRenderer implements BlockEntityRenderer<PianoBlockEntity> {
    private record Key(int pitchClass, float x, float y, float z, float width, float height, float depth,
                       boolean black) {}

    private static final Key[] KEYS = {
        new Key(0, 0.0F, 13.4F, 1.0F, 2.2457F, 1.1F, 5.2F, false),
        new Key(1, 1.8057F, 14.5F, 1.1F, 0.96F, 0.9F, 3.5F, true),
        new Key(2, 2.3257F, 13.4F, 1.0F, 2.2057F, 1.1F, 5.2F, false),
        new Key(3, 4.0914F, 14.5F, 1.1F, 0.96F, 0.9F, 3.5F, true),
        new Key(4, 4.6114F, 13.4F, 1.0F, 2.2057F, 1.1F, 5.2F, false),
        new Key(5, 6.8971F, 13.4F, 1.0F, 2.2057F, 1.1F, 5.2F, false),
        new Key(6, 8.6629F, 14.5F, 1.1F, 0.96F, 0.9F, 3.5F, true),
        new Key(7, 9.1829F, 13.4F, 1.0F, 2.2057F, 1.1F, 5.2F, false),
        new Key(8, 10.9486F, 14.5F, 1.1F, 0.96F, 0.9F, 3.5F, true),
        new Key(9, 11.4686F, 13.4F, 1.0F, 2.2057F, 1.1F, 5.2F, false),
        new Key(10, 13.2343F, 14.5F, 1.1F, 0.96F, 0.9F, 3.5F, true),
        new Key(11, 13.7543F, 13.4F, 1.0F, 2.2457F, 1.1F, 5.2F, false)
    };

    public PianoBlockEntityRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(PianoBlockEntity piano, float partialTick, PoseStack poseStack,
                       MultiBufferSource buffers, int packedLight, int packedOverlay) {
        BlockState state = piano.getBlockState();
        if (state.getValue(PianoBlock.HALF) != DoubleBlockHalf.LOWER) return;
        Direction facing = state.getValue(PianoBlock.FACING);
        float rotation = switch (facing) {
            case NORTH -> 0.0F;
            case EAST -> -90.0F;
            case SOUTH -> 180.0F;
            case WEST -> 90.0F;
            default -> 0.0F;
        };
        poseStack.pushPose();
        poseStack.translate(0.5, 0.0, 0.5);
        poseStack.mulPose(Axis.YP.rotationDegrees(rotation));
        poseStack.translate(-0.5, 0.0, -0.5);
        var renderer = Minecraft.getInstance().getBlockRenderer();
        for (Key key : KEYS) {
            float press = piano.keyProgress(key.pitchClass(), partialTick) * (0.45F / 16.0F);
            poseStack.pushPose();
            poseStack.translate(key.x() / 16.0F, key.y() / 16.0F - press, key.z() / 16.0F);
            poseStack.scale(key.width() / 16.0F, key.height() / 16.0F, key.depth() / 16.0F);
            renderer.renderSingleBlock(key.black() ? Blocks.BLACKSTONE.defaultBlockState() : Blocks.CALCITE.defaultBlockState(),
                poseStack, buffers, packedLight, packedOverlay);
            poseStack.popPose();
        }
        poseStack.popPose();
    }

    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(ModRegistry.PIANO_ENTITY.get(), PianoBlockEntityRenderer::new);
    }
}
