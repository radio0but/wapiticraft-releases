package fr.wapiticraft.settlers;

import java.util.*;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** The ordinary town garden is the fallback between seasonal events. */
final class GardenConstruction implements TownCenters.SeasonalConstruction {
    static final int FIRST_STYLE=10;
    private static final int MOSS=10, POPPY=11, DANDELION=12, CORNFLOWER=13, AZURE=14;
    private static final int BENCH_NORTH=15, BENCH_SOUTH=16, BENCH_EAST=17, BENCH_WEST=18;
    private static final Map<Integer,List<TownCenters.Piece>> DESIGNS=new HashMap<>();
    @Override public String id(){return "garden";}
    // A stable season identifier avoids rebuilding an existing garden at New Year.
    @Override public OptionalInt season(MinecraftServer server){
        return YuleSeason.current(server).isPresent()?OptionalInt.empty():OptionalInt.of(0);
    }
    @Override public BlockState block(int style){return material(style);}
    static BlockState material(int style){
        return switch(style){
            case MOSS -> Blocks.MOSS_BLOCK.defaultBlockState();
            case POPPY -> Blocks.POTTED_POPPY.defaultBlockState();
            case DANDELION -> Blocks.POTTED_DANDELION.defaultBlockState();
            case CORNFLOWER -> Blocks.POTTED_CORNFLOWER.defaultBlockState();
            case AZURE -> Blocks.POTTED_AZURE_BLUET.defaultBlockState();
            case BENCH_NORTH -> bench(Direction.NORTH);
            case BENCH_SOUTH -> bench(Direction.SOUTH);
            case BENCH_EAST -> bench(Direction.EAST);
            case BENCH_WEST -> bench(Direction.WEST);
            default -> throw new IllegalArgumentException("Unknown garden piece "+style);
        };
    }
    private static BlockState bench(Direction direction){
        return Blocks.SPRUCE_STAIRS.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,direction);
    }
    @Override public List<TownCenters.Piece> design(int width){return DESIGNS.computeIfAbsent(width,GardenConstruction::generate);}
    private static List<TownCenters.Piece> generate(int width){
        var pieces=new ArrayList<TownCenters.Piece>();
        int radius=(width-1)/2;
        if(radius==1){
            pieces.add(new TownCenters.Piece(-1,0,0,BENCH_WEST));
            pieces.add(new TownCenters.Piece(1,0,0,BENCH_EAST));
            pieces.add(new TownCenters.Piece(0,0,-1,POPPY));
            pieces.add(new TownCenters.Piece(0,0,1,DANDELION));
        }else{
            int span=Math.min(1,radius-2);
            for(int x=-span;x<=span;x++){
                pieces.add(new TownCenters.Piece(x,0,-radius,BENCH_NORTH));
                pieces.add(new TownCenters.Piece(x,0,radius,BENCH_SOUTH));
            }
            int color=0;
            for(int dx:new int[]{-1,1})for(int dz:new int[]{-1,1}){
                int x=dx*(radius-1),z=dz*(radius-1);
                addPlanter(pieces,x,z,color++);
                if(radius>=3){
                    addPlanter(pieces,dx*radius,z,color++);
                    addPlanter(pieces,x,dz*radius,color++);
                }
            }
        }
        // Establish supporting moss first; dismantle in the reverse order.
        pieces.sort(Comparator.comparingInt(TownCenters.Piece::y).thenComparingInt(p->Math.abs(p.x())+Math.abs(p.z())));
        return List.copyOf(pieces);
    }
    private static void addPlanter(List<TownCenters.Piece> pieces,int x,int z,int color){
        pieces.add(new TownCenters.Piece(x,0,z,MOSS));
        pieces.add(new TownCenters.Piece(x,1,z,POPPY+Math.floorMod(color,4)));
    }
}
