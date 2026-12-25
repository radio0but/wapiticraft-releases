package fr.wapiticraft.settlers;

import java.util.*;
import fr.wapiticraft.settlers.domain.YuleFootprint;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.state.BlockState;

/** The original tree blueprint is a seasonal use of a permanent town center. */
final class YuleTreeConstruction implements TownCenters.SeasonalConstruction {
    @Override public String id(){return "yule";}
    @Override public java.util.OptionalInt season(MinecraftServer server){return YuleSeason.current(server);}
    @Override public BlockState block(int style){return YulePiece.event(style);}
    private static final Map<Integer,List<TownCenters.Piece>> DESIGNS=new HashMap<>();
    public List<TownCenters.Piece> design(int width){return DESIGNS.computeIfAbsent(width,YuleTreeConstruction::generate);}
    private static List<TownCenters.Piece> generate(int width){
        var list=new ArrayList<TownCenters.Piece>();
        int height=new YuleFootprint(0,0,width).height();
        int radius=(width-1)/2,low=-radius,high=width-radius-1;
        for(int y=0;y<height;y++)list.add(new TownCenters.Piece(0,y,0,y==height-1?4:y<2?0:1));
        for(int y=2;y<height-2;y++){
            double progress=(double)(y-2)/(height-4);
            double envelope=(width/2.0)*(1.0-progress)*.97;
            int limit=(int)Math.ceil(envelope);
            for(int x=Math.max(low,-limit);x<=Math.min(high,limit);x++)
            for(int z=Math.max(low,-limit);z<=Math.min(high,limit);z++){
                if(x==0&&z==0)continue;
                double radial=Math.sqrt(x*x+z*z);
                if(radial>envelope)continue;
                boolean outside=radial+.67>=envelope;
                int hue=Math.floorMod(x*37+z*17+y*13,11);
                int style=(outside&&hue<4&&y<height-3)?(hue==0?3:2):1;
                list.add(new TownCenters.Piece(x,y,z,style));
            }
        }
        list.sort(Comparator.comparingInt(TownCenters.Piece::y).thenComparingInt(v->Math.abs(v.x())+Math.abs(v.z())));
        return List.copyOf(list);
    }
}
