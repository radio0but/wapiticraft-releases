package fr.wapiticraft.settlers;

import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;

final class PortraitBrush extends Item {
    PortraitBrush(Properties props){super(props);}
    @Override public InteractionResult useOn(UseOnContext use){
        var level=use.getLevel();var face=use.getClickedFace();var p=use.getPlayer();
        if(p==null||p.isSpectator()||!face.getAxis().isHorizontal())return InteractionResult.PASS;
        if(!(level instanceof ServerLevel server))return InteractionResult.SUCCESS;
        var brush=use.getItemInHand();
        var tag=brush.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
        var dim=server.dimension().location().toString();
        var clicked=use.getClickedPos();
        if(p.isShiftKeyDown()||!tag.contains("First",Tag.TAG_LONG)||!dim.equals(tag.getString("Dimension"))){
            tag.putLong("First",clicked.asLong());tag.putString("Dimension",dim);tag.putString("Face",face.getName());
            brush.set(DataComponents.CUSTOM_DATA,CustomData.of(tag));
            p.displayClientMessage(Component.translatable(CivicNetwork.T+"wall_first"),true);return InteractionResult.CONSUME;
        }
        if(!face.getName().equals(tag.getString("Face"))){
            p.displayClientMessage(Component.translatable(CivicNetwork.T+"wall_plane"),true);return InteractionResult.CONSUME;
        }
        var first=BlockPos.of(tag.getLong("First"));
        var result=FamilyPortraitWalls.get(server).designate(server,first,clicked,face,
            pos->server.mayInteract(p,pos)&&p.mayUseItemAt(pos,face,brush));
        if(result.equals("wall_saved"))brush.remove(DataComponents.CUSTOM_DATA);
        p.displayClientMessage(Component.translatable(CivicNetwork.T+result),true);
        return InteractionResult.CONSUME;
    }
}
