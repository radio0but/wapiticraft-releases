package fr.wapiticraft.settlers;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;

final class YuleDecorItem extends BlockItem {
    YuleDecorItem(YulePiece block,Properties properties){super(block,properties);}
    @Override public InteractionResult place(BlockPlaceContext ctx){
        if(ctx.getLevel() instanceof ServerLevel level){
            var year=YuleSeason.current(level.getServer());
            var at=ctx.getClickedPos();
            var decorations=YuleLooseDecor.get(level);
            if(year.isEmpty()||!decorations.canTrack(at)){
                if(ctx.getPlayer()!=null)ctx.getPlayer().displayClientMessage(
                    Component.translatable(year.isEmpty()?"settlers.yule.inactive":"settlers.yule.decor_limit"),true);
                return InteractionResult.FAIL;
            }
            var result=super.place(ctx);
            var state=level.getBlockState(at);
            if(result.consumesAction()&&state.is(getBlock())&&!state.getValue(YulePiece.SEASONAL))
                decorations.placed(at,year.getAsInt(),state.getValue(YulePiece.STYLE));
            return result;
        }
        return super.place(ctx);
    }
}
