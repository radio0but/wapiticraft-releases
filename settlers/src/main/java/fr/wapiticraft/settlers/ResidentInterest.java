package fr.wapiticraft.settlers;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

final class ResidentInterest {
    private int score=75,elapsed,unhappy;
    private long nextMeal;
    private BlockPos departure,exitSign;
    private boolean returningHome;
    private int heading;
    private ShowTickets.Ticket ticket;
    private String lastOuting="",kind="";
    int score(){return score;}
    boolean low(){return score<=32;}
    boolean migrant(){return departure!=null;}
    BlockPos departure(){return departure;}
    int heading(){return heading;}
    void heading(int value){heading=Math.floorMod(value,8);}
    long nextMeal(){return nextMeal;}
    ShowTickets.Ticket ticket(){return ticket;}
    boolean showSoon(ServerLevel level){
        if(ticket==null)return false;
        var show=ticket.show(level);
        return show!=null&&show.admission(level)&&ShowTickets.get(level).valid(ticket);
    }
    void ticket(ShowTickets.Ticket newTicket){ticket=newTicket;}
    boolean returningHome(){return returningHome;}
    BlockPos exitSign(){return exitSign;}
    void returnFrom(ShopMarker hall){
        returningHome=true;
        exitSign=hall.getBlockPos().immutable();
    }
    void leftVenue(){exitSign=null;}
    void arrivedHome(){returningHome=false;exitSign=null;}
    void recoverConcertReturn(ServerLevel level,Resident r){
        if(returningHome||r.isBaby()||level!=level.getServer().overworld())return;
        var vehicle=r.getVehicle();
        boolean seated=vehicle instanceof com.simibubi.create.content.contraptions.actors.seat.SeatEntity
            &&level.getBlockState(vehicle.blockPosition()).getBlock() instanceof VenueSeat seat&&seat.concert;
        if(!seated&&!(kind.equals("show")||kind.equals("short_show")))return;
        var hall=ShopDirectory.get(level).at(level,r.blockPosition());
        if(hall!=null&&hall.category()==ShopCategory.CONCERT_HALL&&(seated||hall.name().equals(lastOuting)))returnFrom(hall);
    }
    void yuleCheer(int points){score=Math.min(100,score+points);if(!low())unhappy=0;}
    boolean yuleGift(){
        if(score>=100)return false;
        score=Math.min(100,score+18);if(!low())unhappy=0;return true;
    }
    void noticedMusician(){score=Math.max(score,90);unhappy=0;}
    void storeVisit(){score=Math.min(100,score+18);if(!low())unhappy=0;}
    void outing(String kind,String venue,int points){
        this.kind=kind;lastOuting=venue;score=points>=100?100:Math.min(100,score+points);
        if(!low())unhappy=0;
    }
    void restaurant(ServerLevel level,String name){nextMeal=level.getGameTime()+1600;outing("restaurant",name,100);}
    void startJourney(Resident r,ServerLevel level){
        departure=r.blockPosition().immutable();heading=Math.floorMod(r.getUUID().hashCode(),8);
        SettlerBeds.get(level).release(r.getUUID());r.homeLife().invalidate();
    }
    void finishJourney(){departure=null;unhappy=0;score=Math.max(45,score);}
    static boolean hasStock(ServerLevel level,ShopMarker shop,ShopCategory wanted){
        if(shop.category()!=wanted&&shop.category()!=ShopCategory.GENERAL)return false;
        for(var stock:ShopDirectory.get(level).shelves(level,shop,shop.entry()))
            if(stock.stocks(wanted::desired))return true;
        return false;
    }
    private String absence(Resident r,ServerLevel level){
        var wanted=r.shopLife().interest(r);
        var shops=ShopDirectory.get(level).nearby(level,r.blockPosition(),SettlerTravel.RADIUS);
        return absence(level,wanted,shops);
    }
    static String absence(ServerLevel level,ShopCategory wanted,java.util.List<ShopMarker> shops){
        boolean sign=false;
        for(var shop:shops){
            if(shop.category()==wanted)sign=true;
            if(hasStock(level,shop,wanted))return "";
        }
        return sign?"empty":"missing";
    }
    static boolean willing(Resident r,ServerLevel level){
        return !r.isBaby()&&r.profile().personality().curiosity()>=62
            &&SettlerCouples.get(level).partner(r.getUUID())==null
            &&!SettlerFamilies.get(level).hasDependent(level,r.getUUID());
    }
    boolean ready(Resident r,ServerLevel level){return !returningHome&&unhappy>=24000&&score<=18&&willing(r,level)&&!absence(r,level).isEmpty();}
    void tick(Resident r,ServerLevel level){
        if(r.isBaby())return;
        if(++elapsed>=1200){
            elapsed=0;
            int curiosity=r.profile().personality().curiosity();
            score=Math.max(0,score-(curiosity>=65?4:curiosity>=35?3:2));
        }
        if(low())unhappy=Math.min(72000,unhappy+1);else unhappy=0;
        if(ticket!=null&&(level.getGameTime()+r.getId())%80==0){
            var show=ticket.show(level);
            if(show==null||!show.scheduled()&&!show.started()||!ShowTickets.get(level).valid(ticket))ticket=null;
        }
    }
    Component preferred(Resident r){return Component.translatable("settlers.conversation.interest."+r.shopLife().interest(r).key());}
    Component describe(Resident r,ServerLevel level,UUID viewer){
        if(migrant())return r.dialogue().line(r,viewer,"moving",preferred(r));
        String absent=absence(r,level);
        if(low()&&!absent.isEmpty())return r.dialogue().line(r,viewer,absent.equals("empty")?"interest_empty":"interest_missing",preferred(r));
        if(!lastOuting.isBlank())return r.dialogue().line(r,viewer,"outing_"+kind,lastOuting);
        if(!absent.isEmpty())return r.dialogue().line(r,viewer,absent.equals("empty")?"interest_empty":"interest_missing",preferred(r));
        return r.dialogue().line(r,viewer,"interest_content",preferred(r));
    }
    CompoundTag save(){
        var tag=new CompoundTag();tag.putInt("Score",score);tag.putInt("Elapsed",elapsed);tag.putInt("Unhappy",unhappy);
        tag.putLong("NextRestaurant",nextMeal);
        if(departure!=null){tag.putLong("Departure",departure.asLong());tag.putInt("Heading",heading);}
        if(ticket!=null)tag.put("Ticket",ticket.encode());
        if(returningHome){
            tag.putBoolean("ReturningHome",true);
            if(exitSign!=null)tag.putLong("ExitSign",exitSign.asLong());
        }
        if(!lastOuting.isBlank()){tag.putString("LastOuting",lastOuting);tag.putString("OutingKind",kind);}
        return tag;
    }
    void load(CompoundTag tag){
        score=tag.contains("Score",Tag.TAG_INT)?Math.clamp(tag.getInt("Score"),0,100):75;
        elapsed=Math.clamp(tag.getInt("Elapsed"),0,1199);unhappy=Math.clamp(tag.getInt("Unhappy"),0,72000);
        departure=tag.contains("Departure",Tag.TAG_LONG)?BlockPos.of(tag.getLong("Departure")):null;
        heading(tag.getInt("Heading"));nextMeal=tag.getLong("NextRestaurant");
        ticket=ShowTickets.Ticket.decode(tag.getCompound("Ticket"));kind=tag.getString("OutingKind");
        returningHome=tag.getBoolean("ReturningHome");
        exitSign=returningHome&&tag.contains("ExitSign",Tag.TAG_LONG)?BlockPos.of(tag.getLong("ExitSign")):null;
        lastOuting=java.util.Set.of("restaurant","show","short_show").contains(kind)?ShopMarker.trimName(tag.getString("LastOuting")):"";
    }
}
