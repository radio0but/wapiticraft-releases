package fr.wapiticraft.settlers;

import com.mojang.serialization.MapCodec;
import com.simibubi.create.content.contraptions.actors.seat.SeatBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

final class VenueSeat extends SeatBlock implements EntityBlock {
    private static final MapCodec<VenueSeat> DINING=simpleCodec(p->new VenueSeat(p,false));
    private static final MapCodec<VenueSeat> CONCERT=simpleCodec(p->new VenueSeat(p,true));
    private static final VoxelShape BASE=box(2,0,2,14,8,14);
    final boolean concert;

    VenueSeat(Properties properties,boolean concert) {
        super(properties,concert?DyeColor.RED:DyeColor.BROWN);
        this.concert=concert;
        registerDefaultState(defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.NORTH));
    }
    @Override public MapCodec<? extends VenueSeat> codec(){return concert?CONCERT:DINING;}
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(BlockStateProperties.HORIZONTAL_FACING);
    }
    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        var state=super.getStateForPlacement(context);
        return state==null?null:state.setValue(BlockStateProperties.HORIZONTAL_FACING,context.getHorizontalDirection().getOpposite());
    }
    @Override public VoxelShape getShape(BlockState state,BlockGetter level,BlockPos pos,CollisionContext context) {
        var back=state.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite();
        return Shapes.or(BASE,switch(back) {
            case NORTH -> box(2,8,2,14,15,4);
            case SOUTH -> box(2,8,12,14,15,14);
            case WEST -> box(2,8,2,4,15,14);
            default -> box(12,8,2,14,15,14);
        });
    }
    static void faceOccupant(BlockState chair,Resident resident){
        var yaw=chair.getValue(BlockStateProperties.HORIZONTAL_FACING).toYRot();
        resident.setYRot(yaw);
        resident.setYHeadRot(yaw);
        resident.setYBodyRot(yaw);
    }
    @Override public void updateEntityAfterFallOn(BlockGetter level,Entity entity) {
        var v=entity.getDeltaMovement();
        if(v.y<0)entity.setDeltaMovement(v.x,0,v.z);
    }
    @Override public BlockEntity newBlockEntity(BlockPos pos,BlockState state){return new Index(pos,state);}
    @Override protected ItemInteractionResult useItemOn(ItemStack item,BlockState state,Level level,BlockPos pos,
                Player player,InteractionHand hand,BlockHitResult hit) {
        if(player.isSpectator()||player.isShiftKeyDown()||player.isPassenger())return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        if(level instanceof ServerLevel s){
            if(isSeatOccupied(s,pos)||VenueDirectory.get(s).reserved(pos,s.getGameTime())) {
                player.displayClientMessage(Component.translatable("settlers.venue.busy"),true);
            } else if(!concert) {
                sitDown(s,pos,player);
            } else if(!ShowBridge.available()||!ShowTickets.admitPlayer(s,pos,player,item)) {
                player.displayClientMessage(Component.translatable("settlers.venue.ticket_required"),true);
            }
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    static final class Index extends BlockEntity {
        Index(BlockPos pos,BlockState state){super(Settlers.VENUE_SEAT_INDEX.get(),pos,state);}
        @Override public void onLoad(){
            super.onLoad();
            if(level instanceof ServerLevel s)VenueDirectory.get(s).add(worldPosition);
        }
        @Override public void setRemoved(){
            if(level instanceof ServerLevel s)VenueDirectory.get(s).remove(worldPosition);
            super.setRemoved();
        }
    }
}
