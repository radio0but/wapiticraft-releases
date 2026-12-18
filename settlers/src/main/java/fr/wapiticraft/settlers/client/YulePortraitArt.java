package fr.wapiticraft.settlers.client;

import com.mojang.blaze3d.platform.NativeImage;
import fr.wapiticraft.settlers.FamilyPosterData;
import fr.wapiticraft.settlers.Settlers;
import fr.wapiticraft.settlers.domain.YulePhotoPixels;
import fr.wapiticraft.settlers.domain.YulePhotoPixels.Subject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

/** A frozen family scene using the same original skin art as the residents in the world. */
final class YulePortraitArt {
    static final int W=YulePhotoPixels.W,H=YulePhotoPixels.H;
    private static final LinkedHashMap<List<Subject>,ResourceLocation> CACHE=new LinkedHashMap<>(32,.75F,true);
    private static long serial;

    static ResourceLocation texture(FamilyPosterData art){
        var people=new ArrayList<Subject>();
        for(int i=0;i<Math.min(6,art.cards().size());i++)people.add(new Subject(art.cards().get(i).face(),art.child(i)));
        var key=List.copyOf(people);
        var old=CACHE.get(key);
        if(old!=null)return old;
        var scene=YulePhotoPixels.render(key);
        var pixels=new NativeImage(W,H,false);
        for(int y=0;y<H;y++)for(int x=0;x<W;x++){
            int c=scene[y*W+x];
            pixels.setPixelRGBA(x,y,0xff000000|(c&255)<<16|(c&0xff00)|(c>>16&255));
        }
        var manager=Minecraft.getInstance().getTextureManager();
        if(CACHE.size()>=32){var it=CACHE.entrySet().iterator();manager.release(it.next().getValue());it.remove();}
        var id=ResourceLocation.fromNamespaceAndPath(Settlers.ID,"dynamic/yule_portrait/"+Long.toUnsignedString(++serial));
        manager.register(id,new DynamicTexture(pixels));CACHE.put(key,id);
        return id;
    }
}
