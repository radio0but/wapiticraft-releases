package fr.wapiticraft.settlers;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

final class CivicFunerals {
    static void tick(ServerTickEvent.Post event){
        var server=event.getServer();
        if(server.overworld().getGameTime()%40!=0)return;
        var book=CivicBook.get(server.overworld());
        for(ServerLevel level:server.getAllLevels()){
            var dim=level.dimension().location().toString();
            var zones=book.cemeteries.values().stream().filter(z->z.dim().equals(dim)&&level.hasChunkAt(z.center())).toList();
            if(zones.isEmpty())continue;
            int examined=0;
            for(var p:book.people.reversed().values()){
                if(p.alive()||p.grave()!=null||p.cause().equals(CivicBook.ADMIN)||!p.dim().equals(dim))continue;
                if(CivicBook.day(level)-p.death()>14)continue;
                var zone=zones.stream().filter(z->z.center().closerThan(p.home(),160))
                    .min(Comparator.comparingDouble(z->z.center().distSqr(p.home()))).orElse(null);
                if(zone==null)continue;
                if(++examined>12)break;
                var g=find(level,zone);
                if(g==null)continue;
                if(level.setBlockAndUpdate(g,Settlers.GRAVE.get().defaultBlockState())&&level.getBlockEntity(g) instanceof GraveMarker.Data d){
                    d.mark(p.id(),book.epoch());
                    book.setGrave(p,g);
                    break;
                }
            }
        }
    }
    static boolean kin(CivicBook book,CivicBook.Person mourner,CivicBook.Person dead){
        UUID id=mourner.id(),other=dead.id();
        if(id.equals(other))return false;
        return id.equals(dead.partner())||other.equals(mourner.partner())||book.parentRelated(mourner,dead);
    }
    private static BlockPos find(ServerLevel l,CivicBook.Cemetery z){
        int aX=Math.min(z.a().getX(),z.b().getX()),bX=Math.max(z.a().getX(),z.b().getX());
        int aZ=Math.min(z.a().getZ(),z.b().getZ()),bZ=Math.max(z.a().getZ(),z.b().getZ());
        for(int x=aX;x<=bX;x+=2)for(int u=aZ;u<=bZ;u+=2){
            var f=new BlockPos(x,z.a().getY(),u);var p=f.above();
            if(!l.hasChunkAt(p)||!l.getBlockState(f).isFaceSturdy(l,f,Direction.UP)
                ||!l.getBlockState(p).isAir()||!l.getBlockState(p.above()).isAir())continue;
            if(l.getEntities(null,new net.minecraft.world.phys.AABB(p)).isEmpty())return p;
        }
        return null;
    }
}
