package fr.wapiticraft.settlers;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import fr.wapiticraft.settlers.domain.YuleFootprint;
final class YuleSitePlan extends Item {
    private static final WeakHashMap<Player,GlobalPos> CORNERS=new WeakHashMap<>();
    YuleSitePlan(Properties p) { super(p); }
    @Override public InteractionResult useOn(UseOnContext c) {
        var player=c.getPlayer();
        if(player==null) return InteractionResult.PASS;
        if(c.getLevel() instanceof ServerLevel level){
            if(YuleSeason.current(level.getServer()).isEmpty()){
                CORNERS.remove(player);
                player.displayClientMessage(Component.translatable("settlers.yule.inactive"),true);return InteractionResult.FAIL;
            }
            if(c.getClickedFace()!=net.minecraft.core.Direction.UP)return InteractionResult.PASS;
            var at=c.getClickedPos().above();
            if(!level.mayInteract(player,at)||!player.mayUseItemAt(at,c.getClickedFace(),c.getItemInHand()))return InteractionResult.FAIL;
            var first=CORNERS.get(player);
            if(first==null||player.isShiftKeyDown()||!first.dimension().equals(level.dimension())){
                CORNERS.put(player,GlobalPos.of(level.dimension(),at));
                level.sendParticles(net.minecraft.core.particles.ParticleTypes.END_ROD,at.getX()+.5,at.getY()+.15,at.getZ()+.5,9,.24,.02,.24,.01);
                player.displayClientMessage(Component.translatable("settlers.yule.first_corner"),true);return InteractionResult.SUCCESS;
            }
            if(first.pos().getY()!=at.getY()||first.pos().distManhattan(at)>96){
                player.displayClientMessage(Component.translatable("settlers.yule.site_level"),true);return InteractionResult.FAIL;
            }
            var area=YuleFootprint.between(first.pos().getX(),first.pos().getZ(),at.getX(),at.getZ());
            YuleTrees trees=YuleTrees.get(level);
            String result=trees.designate(level,at.getY(),area,p->level.mayInteract(player,p)&&player.mayUseItemAt(p,c.getClickedFace(),c.getItemInHand()));
            player.displayClientMessage(Component.translatable("settlers.yule."+result,area.width(),area.width()),true);
            if(result.equals("site_saved")){
                CORNERS.remove(player);return InteractionResult.SUCCESS;
            }
            return InteractionResult.FAIL;
        }
        return InteractionResult.SUCCESS;
    }
}
