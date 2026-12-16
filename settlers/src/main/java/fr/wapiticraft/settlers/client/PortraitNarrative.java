package fr.wapiticraft.settlers.client;

import fr.wapiticraft.settlers.CivicNetwork;
import java.util.*;
import java.util.stream.Stream;
import net.minecraft.network.chat.Component;

/** Compose a short biography from saved facts; unknown dates or feelings are never filled in. */
final class PortraitNarrative {
    private record Moment(long day,int order,Component text){}
    private static Component k(String key,Object...args){return CivicScreen.k("story_"+key,args);}
    static Component name(CivicNetwork.Memory entry){
        var label=entry.translation();
        var text=label.isBlank()?Component.literal(entry.name()):Component.translatable(label);
        if(label.startsWith("item.minecraft.music_disc_")){
            var song=label.substring("item.minecraft.music_disc_".length()).replace('_',' ');
            if(!song.isEmpty())text.append(" · ").append(Component.literal(Character.toUpperCase(song.charAt(0))+song.substring(1)));
        }
        return text;
    }
    private static Stream<CivicNetwork.Memory> kind(CivicNetwork.Portrait data,String kind){
        return data.memories().stream().filter(m->m.kind().equals(kind));
    }
    static List<Component> prose(CivicNetwork.Portrait data){
        var parts=new ArrayList<Component>();
        var who=data.person().name();
        var events=new ArrayList<Moment>();
        if(data.person().birth()>=0)parts.add(k("born",who,data.person().birth()+1));
        else if(data.since()>=0)parts.add(k("begins",who,data.since()+1));
        if(!data.love().isBlank())events.add(new Moment(data.loveDay(),0,k("first_union",who,data.love())));
        kind(data,"FAMILY").filter(f->f.translation().equals("union"))
            .filter(f->!(f.name().equals(data.love())&&f.day()==data.loveDay()))
            .limit(2).forEach(f->events.add(new Moment(f.day(),3,k("union",who,f.name()))));
        for(String family:List.of("birth","adopt")){
            var days=new TreeMap<Long,List<String>>();
            kind(data,"FAMILY").filter(f->f.translation().equals(family)).limit(4)
                .forEach(f->days.computeIfAbsent(f.day(),d->new ArrayList<>()).add(f.name()));
            days.forEach((when,names)->events.add(new Moment(when,4,k(family.equals("birth")&&names.size()>1?"births":family,who,join(names)))));
        }
        kind(data,"LOSS").limit(3).forEach(e->events.add(new Moment(e.day(),1,k("loss",who,e.name()))));
        kind(data,"MOURN").limit(3).forEach(e->events.add(new Moment(e.day(),2,k("mourning",who,e.name()))));
        kind(data,"SHOP").max(Comparator.comparingInt(CivicNetwork.Memory::count))
            .ifPresent(e->events.add(new Moment(e.day(),5,k(e.count()>1?"shop_often":"shop",who,e.name()))));
        kind(data,"OBJECT").max(Comparator.comparingLong(CivicNetwork.Memory::day))
            .ifPresent(e->events.add(new Moment(e.day(),6,k("collection",name(e),who))));
        kind(data,"SHOW").max(Comparator.comparingLong(CivicNetwork.Memory::day))
            .ifPresent(e->events.add(new Moment(e.day(),7,k("show",who,e.name()))));
        events.sort(Comparator.comparingLong((Moment m)->m.day()<0?Long.MIN_VALUE:m.day())
            .thenComparingInt(Moment::order));
        // Dated groups form paragraphs. Within a day no finer ordering is asserted.
        var paragraph=Component.empty();
        long previous=Long.MIN_VALUE;
        int sentences=0;
        for(var event:events){
            if(sentences>0&&(event.day()!=previous||sentences==3)){
                parts.add(paragraph);paragraph=Component.empty();sentences=0;
            }
            if(sentences==0&&event.day()>=0&&previous!=event.day())
                paragraph.append(k("dated",event.day()+1,event.text()));
            else {
                if(sentences>0)paragraph.append(" ");
                paragraph.append(event.text());
            }
            previous=event.day();sentences++;
        }
        if(sentences>0)parts.add(paragraph);
        if(!data.artists().isEmpty())parts.add(k(data.artists().size()==1?"artist":"artists",join(data.artists()),who));
        if(events.isEmpty()&&data.artists().isEmpty())parts.add(CivicScreen.k("portrait_empty"));
        if(data.person().death()>=0)parts.add(k("ends",who,data.person().death()+1));
        return List.copyOf(parts);
    }
    private static Component join(List<String> names){
        if(names.size()<2)return Component.literal(names.isEmpty()?"":names.getFirst());
        return k("and",String.join(", ",names.subList(0,names.size()-1)),names.getLast());
    }
}
