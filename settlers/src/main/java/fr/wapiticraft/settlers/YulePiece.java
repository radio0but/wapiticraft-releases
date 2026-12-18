package fr.wapiticraft.settlers;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
final class YulePiece extends Block {
    static final IntegerProperty STYLE = IntegerProperty.create("style",0,4);
    static final BooleanProperty SEASONAL = BooleanProperty.create("seasonal");
    YulePiece(Properties settings){
        super(settings);
        registerDefaultState(stateDefinition.any().setValue(STYLE,2).setValue(SEASONAL,false));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b) {
        b.add(STYLE,SEASONAL);
    }
    @Override protected void onRemove(BlockState state,net.minecraft.world.level.Level level,net.minecraft.core.BlockPos pos,BlockState replacement,boolean moving){
        if(level instanceof net.minecraft.server.level.ServerLevel server&&!state.equals(replacement)&&!state.getValue(SEASONAL))
            YuleLooseDecor.get(server).removed(pos);
        super.onRemove(state,level,pos,replacement,moving);
    }
    static BlockState event(int style) {
        return Settlers.YULE_PIECE.get().defaultBlockState().setValue(STYLE,style).setValue(SEASONAL,true);
    }
}
