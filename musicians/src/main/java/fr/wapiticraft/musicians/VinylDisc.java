package fr.wapiticraft.musicians;

import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

final class VinylDisc {
    record Release(UUID id,int edition){}
    private VinylDisc(){}
    static Optional<Release> read(ItemStack stack){
        if(!stack.is(MusicianRegistry.VINYL_DISC.get()))return Optional.empty();
        var custom=stack.get(DataComponents.CUSTOM_DATA);
        if(custom==null)return Optional.empty();
        var tag=custom.copyTag().getCompound("WapitiVinyl");
        int edition=tag.getInt("Edition");
        if(!tag.hasUUID("Release")||edition<1||edition>AlbumCatalog.MAX_EDITIONS)return Optional.empty();
        return Optional.of(new Release(tag.getUUID("Release"),edition));
    }
    static ItemStack make(AlbumCatalog.Edition e){
        var disc=new ItemStack(MusicianRegistry.VINYL_DISC.get());
        var data=new CompoundTag();var ref=new CompoundTag();
        ref.putUUID("Release",e.id());ref.putInt("Edition",e.version());
        data.put("WapitiVinyl",ref);
        disc.set(DataComponents.CUSTOM_DATA,CustomData.of(data));
        disc.set(DataComponents.ITEM_NAME,Component.literal(e.title()));
        long seconds=e.duration()/1000;
        List<Component> lore=List.of(Component.literal(e.artist()).withStyle(ChatFormatting.GOLD),
            Component.translatable("item.wapiticraft_musicians.vinyl_disc.edition",e.version(),e.tracks().size(),
                String.format(Locale.ROOT,"%d:%02d",seconds/60,seconds%60)).withStyle(ChatFormatting.GRAY));
        disc.set(DataComponents.LORE,new ItemLore(lore));
        return disc;
    }
}
