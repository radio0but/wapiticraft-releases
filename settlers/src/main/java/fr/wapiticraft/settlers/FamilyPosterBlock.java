package fr.wapiticraft.settlers;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.*;

/** Lower left segment is the sole owner of the frozen genealogy. */
public final class FamilyPosterBlock extends HorizontalDirectionalBlock implements EntityBlock {
    private static final MapCodec<FamilyPosterBlock> CODEC=simpleCodec(FamilyPosterBlock::new);
    public static final IntegerProperty PART=IntegerProperty.create("part",0,15);
    private static final ThreadLocal<Boolean> removing=ThreadLocal.withInitial(()->false);
    private static final VoxelShape[] SHAPES={box(0,0,0,16,16,2),box(14,0,0,16,16,16),
        box(0,0,14,16,16,16),box(0,0,0,2,16,16)};
    private final boolean photo,wide;
    public boolean wide(){return wide;}
    private int pieces(){return wide?2:photo?1:16;}
    public boolean photo(){return photo;}
    FamilyPosterBlock(Properties props){this(props,false);}
    FamilyPosterBlock(Properties props,boolean photo){this(props,photo,false);}
    FamilyPosterBlock(Properties props,boolean photo,boolean wide){
        super(props);this.photo=photo;this.wide=wide;registerDefaultState(stateDefinition.any().setValue(FACING,Direction.NORTH).setValue(PART,0));
    }
    @Override protected MapCodec<FamilyPosterBlock> codec(){return CODEC;}
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b){b.add(FACING,PART);}
    public static Direction facing(BlockState state){return state.getValue(FACING);}
    static BlockPos cell(BlockPos anchor,Direction face,int n){return anchor.relative(face.getCounterClockWise(),n%4).above(n/4);}
    static BlockPos anchor(BlockPos position,BlockState state){
        int n=state.getValue(PART);return position.relative(facing(state).getClockWise(),n%4).below(n/4);
    }
    @Override public BlockState getStateForPlacement(BlockPlaceContext context){
        var face=context.getClickedFace();var level=context.getLevel();
        if(!face.getAxis().isHorizontal())return null;
        if(photo&&(!hasPortrait(context.getItemInHand())||wide!=(readItem(context.getItemInHand()).cards().size()>1)))return null;
        var start=context.getClickedPos();
        for(int i=0;i<pieces();i++){
            var p=cell(start,face,i);
            if(!level.isInWorldBounds(p)||!level.getWorldBorder().isWithinBounds(p)||!level.hasChunkAt(p)
                ||!level.getBlockState(p).isAir()||!hasBacking(level,p,face)
                ||context.getPlayer()!=null&&(!level.mayInteract(context.getPlayer(),p)||!context.getPlayer().mayUseItemAt(p,face,context.getItemInHand())))return null;
        }
        return defaultBlockState().setValue(FACING,face);
    }
    static boolean hasBacking(LevelReader level,BlockPos p,Direction face){
        var backing=p.relative(face.getOpposite());return level.hasChunkAt(backing)&&level.getBlockState(backing).isFaceSturdy(level,backing,face);
    }
    @Override protected VoxelShape getShape(BlockState state,BlockGetter level,BlockPos pos,CollisionContext context){
        return SHAPES[facing(state).get2DDataValue()];
    }
    @Override public BlockState rotate(BlockState state,Rotation rot){return state.setValue(FACING,rot.rotate(facing(state)));}
    @Override public BlockState mirror(BlockState state,Mirror mirror){return state.rotate(mirror.getRotation(facing(state)));}
    @Override public BlockEntity newBlockEntity(BlockPos p,BlockState state){return state.getValue(PART)==0?new Data(p,state):null;}
    @Override public void setPlacedBy(Level level,BlockPos pos,BlockState state,LivingEntity placer,ItemStack item){
        if(!(level instanceof ServerLevel server)||state.getValue(PART)!=0)return;
        for(int i=1;i<pieces();i++)server.setBlock(cell(pos,facing(state),i),state.setValue(PART,i),Block.UPDATE_ALL);
        if(server.getBlockEntity(pos) instanceof Data data){
            var custom=item.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
            if(custom.hasUUID("Subject"))data.subject(custom.getUUID("Subject"));
            data.update(readItem(item));
            if(photo&&placer instanceof ServerPlayer player&&player.isCreative()){
                // Creative placement normally restores the held stack's count. Remove the
                // actual hand slot instead so a genuine portrait moves rather than duplicates.
                for(var hand:InteractionHand.values()){
                    if(player.getItemInHand(hand)==item){
                        player.setItemInHand(hand,ItemStack.EMPTY);
                        break;
                    }
                }
            }
        }
    }
    @Override protected InteractionResult useWithoutItem(BlockState state,Level level,BlockPos pos,Player p,BlockHitResult hit){
        if(p instanceof ServerPlayer sp&&level.getBlockEntity(anchor(pos,state)) instanceof Data data){
            CivicNetwork.showPoster(sp,data.poster,photo);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
    @Override public ItemStack getCloneItemStack(BlockState state,net.minecraft.world.phys.HitResult hit,
        LevelReader level,BlockPos pos,Player player){
        // Pick Block (including Ctrl+pick) cannot create a second keepsake.
        return photo?new ItemStack(Settlers.EMPTY_FRAME.get()):ItemStack.EMPTY;
    }
    @Override public BlockState playerWillDestroy(Level world,BlockPos pos,BlockState state,Player player){
        if(world instanceof ServerLevel level){
            var snapshot=at(level,pos,state);
            if(photo||!player.isCreative())Block.popResource(level,pos,recovered(level,pos,state,snapshot));
            removeParts(level,pos,state,false);
        }
        return super.playerWillDestroy(world,pos,state,player);
    }
    @Override protected void neighborChanged(BlockState state,Level world,BlockPos pos,Block source,BlockPos from,boolean moving){
        if(!removing.get()&&world instanceof ServerLevel level&&from.equals(pos.relative(facing(state).getOpposite()))
            &&level.hasChunkAt(from)&&!hasBacking(level,pos,facing(state))){
            Block.popResource(level,pos,recovered(level,pos,state,at(level,pos,state)));
            removeParts(level,pos,state,true);
        }
    }
    @Override protected void onRemove(BlockState old,Level level,BlockPos pos,BlockState next,boolean moving){
        if(!removing.get()&&!next.is(this)&&level instanceof ServerLevel server)removeParts(server,pos,old,false);
        super.onRemove(old,level,pos,next,moving);
    }
    private void removeParts(ServerLevel level,BlockPos pos,BlockState state,boolean includeClicked){
        var base=anchor(pos,state);var face=facing(state);
        removing.set(true);
        try{
            for(int i=0;i<pieces();i++){
                var p=cell(base,face,i);
                if((!includeClicked&&p.equals(pos))||!level.hasChunkAt(p))continue;
                var old=level.getBlockState(p);
                if(old.is(this)&&facing(old)==face&&old.getValue(PART)==i)level.removeBlock(p,false);
            }
        }finally{removing.set(false);}
    }
    static FamilyPosterData at(Level level,BlockPos pos,BlockState state){
        return level.getBlockEntity(anchor(pos,state)) instanceof Data data?data.poster:FamilyPosterData.EMPTY;
    }
    static FamilyPosterData readItem(ItemStack stack){
        return FamilyPosterData.load(stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompound("FamilyPoster"));
    }
    private static boolean hasPortrait(ItemStack item){
        var tag=item.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
        var photo=FamilyPosterData.load(tag.getCompound("FamilyPoster"));
        return photo.cards().size()>1||tag.hasUUID("Subject")&&!photo.cards().isEmpty();
    }
    private ItemStack recovered(Level level,BlockPos pos,BlockState state,FamilyPosterData poster){
        var item=printed(poster,photo);
        if(level.getBlockEntity(anchor(pos,state)) instanceof Data data&&data.subject()!=null){
            var nbt=item.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
            nbt.putUUID("Subject",data.subject());item.set(DataComponents.CUSTOM_DATA,CustomData.of(nbt));
        }
        return photo&&!hasPortrait(item)?ItemStack.EMPTY:item;
    }
    static ItemStack printed(FamilyPosterData poster,boolean photo){
        var item=new ItemStack(photo?(poster.cards().size()>1?Settlers.YULE_PHOTO_ITEM.get():Settlers.SETTLER_PHOTO_ITEM.get()):Settlers.FAMILY_POSTER_ITEM.get());
        if(!poster.cards().isEmpty()){
            var data=new CompoundTag();data.put("FamilyPoster",poster.save());item.set(DataComponents.CUSTOM_DATA,CustomData.of(data));
            var first=poster.cards().getFirst();
            var title=first.spouse().isBlank()?net.minecraft.network.chat.Component.literal(first.first()):
                net.minecraft.network.chat.Component.translatable("settlers.civic.story_and",first.first(),first.spouse());
            item.set(DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.translatable(
                photo&&poster.cards().size()>1?"settlers.yule.group_photo":photo?"settlers.civic.photo_item":"settlers.civic.poster_item",title));
        }
        return item;
    }
    public static final class Data extends BlockEntity {
        private FamilyPosterData poster=FamilyPosterData.EMPTY;
        private java.util.UUID subject;
        java.util.UUID subject(){return subject;}
        void subject(java.util.UUID id){subject=id;setChanged();}
        Data(BlockPos p,BlockState state){super(Settlers.FAMILY_POSTER_DATA.get(),p,state);}
        public FamilyPosterData poster(){return poster;}
        void update(FamilyPosterData snapshot){
            poster=snapshot;setChanged();if(level!=null)level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),Block.UPDATE_CLIENTS);
        }
        @Override protected void saveAdditional(CompoundTag tag,HolderLookup.Provider provider){
            super.saveAdditional(tag,provider);tag.put("Poster",poster.save());if(subject!=null)tag.putUUID("Subject",subject);
        }
        @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider provider){
            super.loadAdditional(tag,provider);poster=FamilyPosterData.load(tag.getCompound("Poster"));subject=tag.hasUUID("Subject")?tag.getUUID("Subject"):null;
        }
        @Override public CompoundTag getUpdateTag(HolderLookup.Provider provider){return saveWithoutMetadata(provider);}
        @Override public ClientboundBlockEntityDataPacket getUpdatePacket(){return ClientboundBlockEntityDataPacket.create(this);}
    }
}
