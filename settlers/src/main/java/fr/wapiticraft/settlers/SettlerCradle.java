package fr.wapiticraft.settlers;

import java.util.UUID;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

final class SettlerCradle extends BaseEntityBlock {
    static final net.minecraft.world.level.block.state.properties.DirectionProperty FACING=BlockStateProperties.HORIZONTAL_FACING;
    static final net.minecraft.world.level.block.state.properties.BooleanProperty OCCUPIED=BlockStateProperties.OCCUPIED;
    private static final MapCodec<SettlerCradle> CODEC=simpleCodec(SettlerCradle::new);
    private static final VoxelShape SHAPE=box(1,0,1,15,10,15);

    SettlerCradle(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING,Direction.NORTH).setValue(OCCUPIED,false));
    }

    @Override protected MapCodec<? extends BaseEntityBlock> codec(){return CODEC;}
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder){builder.add(FACING,OCCUPIED);}
    @Override public BlockEntity newBlockEntity(BlockPos pos,BlockState state){return new Claim(pos,state);}
    @Override public RenderShape getRenderShape(BlockState state){return RenderShape.MODEL;}
    @Override protected VoxelShape getShape(BlockState state,BlockGetter level,BlockPos pos,CollisionContext context){return SHAPE;}
    // The crib has a 10/16-block rail. Vanilla's default LAND path classification treats
    // partial collision as open floor, which sends adults into the rail indefinitely.
    // Classify it as a barrier, like a fence, so agents route around instead of climbing
    // through an occupied child's bed. The child still approaches an adjacent clear side.
    @Override public net.minecraft.world.level.pathfinder.PathType getBlockPathType(
            BlockState state,BlockGetter level,BlockPos pos,net.minecraft.world.entity.Mob mob){
        return net.minecraft.world.level.pathfinder.PathType.FENCE;
    }
    @Override protected boolean isPathfindable(BlockState state,net.minecraft.world.level.pathfinder.PathComputationType type){
        return false;
    }

    @Override protected BlockState updateShape(BlockState state,Direction d,BlockState next,LevelAccessor level,BlockPos pos,BlockPos neighbor) {
        if(d==Direction.DOWN&&!next.isFaceSturdy(level,neighbor,Direction.UP)) return Blocks.AIR.defaultBlockState();
        return super.updateShape(state,d,next,level,pos,neighbor);
    }

    static boolean belongs(Level level,BlockPos pos,UUID child) {
        return level.hasChunkAt(pos) && level.getBlockEntity(pos) instanceof Claim data
            && child.equals(data.child);
    }

    @Override public boolean isBed(BlockState state,BlockGetter level,BlockPos pos,LivingEntity sleeper) {
        // Clients have the bed pose and orientation; ownership is checked against the saved child on the server.
        return sleeper instanceof Resident r && r.isBaby()
            && (r.level().isClientSide || belongs(r.level(),pos,r.getUUID()));
    }

    @Override public void setBedOccupied(BlockState state,Level level,BlockPos pos,LivingEntity sleeper,boolean occupied) {
        if(state.is(this)&&state.getValue(OCCUPIED)!=occupied) level.setBlock(pos,state.setValue(OCCUPIED,occupied),Block.UPDATE_ALL);
    }

    @Override protected void tick(BlockState state,ServerLevel level,BlockPos pos,RandomSource random) {
        if(level.getBlockEntity(pos) instanceof Claim data && data.child!=null
                && !SettlerFamilies.get(level).hasChildAt(level,pos,data.child)) level.removeBlock(pos,false);
    }

    static final class Claim extends BlockEntity {
        private UUID child;
        Claim(BlockPos pos,BlockState state){super(Settlers.CRADLE_ENTITY.get(),pos,state);}
        void bind(UUID owner){this.child=owner;setChanged();}
        @Override public void onLoad(){
            super.onLoad();
            if(level instanceof ServerLevel server) server.scheduleTick(worldPosition,getBlockState().getBlock(),12);
        }
        @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider registries) {
            super.loadAdditional(tag,registries); child=tag.hasUUID("Child")?tag.getUUID("Child"):null;
        }
        @Override protected void saveAdditional(CompoundTag tag,HolderLookup.Provider registries) {
            super.saveAdditional(tag,registries); if(child!=null) tag.putUUID("Child",child);
        }
    }
}
