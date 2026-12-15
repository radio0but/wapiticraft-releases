package fr.wapiticraft.musicians.client;

import com.simibubi.create.content.decoration.copycat.CopycatBlock;
import com.simibubi.create.content.decoration.copycat.CopycatModel;
import fr.wapiticraft.musicians.MusicianRegistry;
import fr.wapiticraft.musicians.Musicians;
import java.util.List;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.model.data.ModelData;

@EventBusSubscriber(modid = Musicians.ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class StageTileModel extends CopycatModel {
    private final BakedModel baseModel;

    private StageTileModel(BakedModel baseModel) {
        super(baseModel);
        this.baseModel = baseModel;
    }

    @SubscribeEvent
    public static void bake(ModelEvent.ModifyBakingResult event) {
        event.getModels().replaceAll((id, model) -> id.id().getNamespace().equals(Musicians.ID)
                && id.id().getPath().equals("stage_tile") && id.getVariant().isEmpty() ? new StageTileModel(model) : model);
    }

    @SubscribeEvent
    public static void colors(RegisterColorHandlersEvent.Block event) {
        event.register(CopycatBlock.wrappedColor(), MusicianRegistry.STAGE_TILE.get());
    }

    private static boolean defaultMaterial(BlockState material) {
        var id = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(material.getBlock());
        return id.getNamespace().equals("create") && id.getPath().equals("copycat_base");
    }

    @Override
    public ChunkRenderTypeSet getRenderTypes(BlockState state, RandomSource random, ModelData data) {
        BlockState material = getMaterial(data);
        return defaultMaterial(material) ? baseModel.getRenderTypes(state, random, data)
                : getModelOf(material).getRenderTypes(material, random, ModelData.EMPTY);
    }

    @Override
    protected List<BakedQuad> getCroppedQuads(BlockState state, Direction side, RandomSource random,
                                             BlockState material, ModelData data, RenderType layer) {
        return defaultMaterial(material) ? baseModel.getQuads(state, side, random, ModelData.EMPTY, layer)
                : getModelOf(material).getQuads(material, side, random, data, layer);
    }
}
