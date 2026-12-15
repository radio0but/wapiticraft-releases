package fr.wapiticraft.settlers;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

final class VenueDirectory {
    private static final Map<ServerLevel,VenueDirectory> INDEX=new WeakHashMap<>();
    private final Set<BlockPos> seats=new HashSet<>();
    private final Map<BlockPos,Lease> leases=new HashMap<>();
    private final Map<BlockPos,Long> lastClap=new java.util.LinkedHashMap<>();
    boolean allowClap(BlockPos hall,long now){
        lastClap.values().removeIf(t->now-t>20);
        Long last=lastClap.get(hall);
        if(last!=null&&now-last<4)return false;
        lastClap.put(hall.immutable(),now);
        return true;
    }
    private record Lease(UUID holder,long end){}
    static VenueDirectory get(ServerLevel level){return INDEX.computeIfAbsent(level,ignored->new VenueDirectory());}
    void add(BlockPos pos){seats.add(pos.immutable());}
    void remove(BlockPos pos){seats.remove(pos);leases.remove(pos);}
    boolean reserved(BlockPos pos,long now){
        var lease=leases.get(pos);
        if(lease==null)return false;
        if(lease.end>=now)return true;
        leases.remove(pos);
        return false;
    }
    boolean reservedByOther(BlockPos pos,UUID holder,long now){
        return reserved(pos,now)&&!leases.get(pos).holder.equals(holder);
    }
    boolean reserve(BlockPos pos,UUID holder,long now){
        if(reserved(pos,now)&&!leases.get(pos).holder.equals(holder))return false;
        leases.put(pos.immutable(),new Lease(holder,now+80));
        return true;
    }
    void release(BlockPos pos,UUID holder){leases.computeIfPresent(pos,(p,l)->l.holder.equals(holder)?null:l);}
    List<BlockPos> seats(ServerLevel level,ShopMarker shop,BlockPos from,boolean concert){
        return seats.stream().filter(shop::inside).filter(p->exists(level,p,concert)&&!approaches(level,shop,p).isEmpty())
            .sorted(Comparator.comparingDouble((BlockPos p)->p.distSqr(from)).thenComparing(BlockPos::compareTo)).toList();
    }
    static boolean exists(ServerLevel level,BlockPos pos,boolean concert){
        return level.hasChunkAt(pos)&&level.getBlockState(pos).is(concert?Settlers.CONCERT_SEAT.get():Settlers.RESTAURANT_SEAT.get())
            &&level.getFluidState(pos).isEmpty()&&level.getBlockState(pos.above()).getCollisionShape(level,pos.above()).isEmpty();
    }
    static Set<BlockPos> approaches(ServerLevel level,ShopMarker shop,BlockPos seat){
        var spots=new HashSet<BlockPos>();
        var back=level.getBlockState(seat).getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING).getOpposite();
        for(var side:Direction.Plane.HORIZONTAL){
            if(side==back)continue;
            var p=seat.relative(side);
            if(!shop.inside(p)||!level.hasChunkAt(p)||!level.getFluidState(p).isEmpty())continue;
            if(level.getBlockState(p.below()).isFaceSturdy(level,p.below(),Direction.UP)
                &&level.getBlockState(p).getCollisionShape(level,p).isEmpty()
                &&level.getBlockState(p.above()).getCollisionShape(level,p.above()).isEmpty())spots.add(p);
        }
        return spots;
    }
    static boolean close(Resident r,BlockPos p){return r.position().distanceToSqr(Vec3.atBottomCenterOf(p))<1.25;}
}
