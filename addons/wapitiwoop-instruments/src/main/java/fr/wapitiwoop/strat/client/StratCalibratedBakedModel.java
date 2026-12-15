package fr.wapitiwoop.strat.client;

import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemTransform;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import fr.wapitiwoop.strat.pose.StratPoseConfig;
import fr.wapitiwoop.strat.pose.StratPoseSettings;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3f;

import java.util.List;

/** Applies the artist-approved guitar hand and inventory transforms in every normal game build. */
final class StratCalibratedBakedModel implements BakedModel {
    private final BakedModel delegate;
    private final ResourceLocation instrument;

    StratCalibratedBakedModel(BakedModel delegate, ResourceLocation instrument) {
        this.delegate = delegate;
        this.instrument = instrument;
    }

    @Override public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random) {
        return delegate.getQuads(state, side, random);
    }
    @Override public boolean useAmbientOcclusion() { return delegate.useAmbientOcclusion(); }
    @Override public boolean isGui3d() { return delegate.isGui3d(); }
    @Override public boolean usesBlockLight() { return delegate.usesBlockLight(); }
    @Override public boolean isCustomRenderer() { return delegate.isCustomRenderer(); }
    @Override public TextureAtlasSprite getParticleIcon() { return delegate.getParticleIcon(); }
    @Override public net.minecraft.client.renderer.block.model.ItemOverrides getOverrides() { return delegate.getOverrides(); }

    @Override
    public ItemTransforms getTransforms() {
        ItemTransforms original = delegate.getTransforms();
        float[] activeHand = StratArmAnimation.renderGuitarTransform(instrument);
        StratPoseConfig config = StratPoseSettings.get(instrument);
        ItemTransform hand = activeHand == null ? tuned(config.contextTransform(StratPoseConfig.CONTEXT_HAND)) : tuned(activeHand);
        return new ItemTransforms(
            hand,
            hand,
            original.firstPersonLeftHand,
            original.firstPersonRightHand,
            original.head,
            tuned(config.contextTransform(StratPoseConfig.CONTEXT_ICON)),
            original.ground,
            tuned(config.contextTransform(StratPoseConfig.CONTEXT_STAND))
        );
    }

    private static ItemTransform transform(float rx, float ry, float rz,
                                           float x, float y, float z, float scale) {
        return new ItemTransform(new Vector3f(rx, ry, rz), new Vector3f(x, y, z),
            new Vector3f(scale, scale, scale));
    }

    private static ItemTransform tuned(float[] values) {
        return transform(values[0], values[1], values[2], values[3], values[4], values[5], values[6]);
    }
}
