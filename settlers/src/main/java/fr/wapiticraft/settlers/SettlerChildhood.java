package fr.wapiticraft.settlers;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;

record SettlerChildhood(GlobalPos home) {
    CompoundTag save() {
        var tag=new CompoundTag();
        tag.putString("Dimension",home.dimension().location().toString());
        tag.putLong("Cradle",home.pos().asLong());
        return tag;
    }

    static SettlerChildhood load(CompoundTag tag) {
        var dim=ResourceLocation.tryParse(tag.getString("Dimension"));
        if(dim==null||!tag.contains("Cradle",Tag.TAG_LONG)) return null;
        return new SettlerChildhood(GlobalPos.of(ResourceKey.create(Registries.DIMENSION,dim),BlockPos.of(tag.getLong("Cradle"))));
    }
}
