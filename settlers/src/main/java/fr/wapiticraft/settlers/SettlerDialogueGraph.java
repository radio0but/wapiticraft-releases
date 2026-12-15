package fr.wapiticraft.settlers;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Editable graph; its condition vocabulary is explicit and evaluated on the server. */
final class SettlerDialogueGraph {
    enum Node { ROOT, VISIT, HERE, TASTES, FEELING, NEXT, PARTNER, OTHER_TASTE, INTEREST, MUSICIAN, BOOK_ARTIST, FOOD_REQUEST, COLLECTION_REQUEST }
    enum When { ALWAYS, HAS_VISIT, HERE, NOT_HERE, TOOK, EMPTY, UNREACHABLE, ENTERED, HAS_PARTNER, MUSICIAN_SEEN, BOOKING_AVAILABLE }
    record Choice(Node target,String key,When when) {}
    private static final Map<Node,List<Choice>> PAGES=load();

    static List<Choice> choices(Node node,ResidentShopLife.Observation observed) {
        return PAGES.getOrDefault(node,List.of()).stream().filter(choice -> allows(choice.when,observed)).toList();
    }

    private static boolean allows(When when,ResidentShopLife.Observation observed) {
        var visit=observed.visit();
        return switch(when) {
            case ALWAYS -> true;
            case HERE -> !observed.here().isEmpty();
            case NOT_HERE -> observed.here().isEmpty();
            case HAS_VISIT -> visit!=null;
            case MUSICIAN_SEEN -> observed.musicianSeen();
            case BOOKING_AVAILABLE -> observed.canRequestBooking();
            case HAS_PARTNER -> !observed.partner().isEmpty();
            case TOOK -> visit!=null && visit.outcome()==ResidentShopLife.Outcome.TOOK;
            case EMPTY -> visit!=null && visit.outcome()==ResidentShopLife.Outcome.EMPTY;
            case UNREACHABLE -> visit!=null && visit.outcome()==ResidentShopLife.Outcome.UNREACHABLE;
            case ENTERED -> visit!=null && visit.outcome()==ResidentShopLife.Outcome.ENTERED;
        };
    }

    private static Map<Node,List<Choice>> load() {
        try (var reader=new InputStreamReader(SettlerDialogueGraph.class.getResourceAsStream(
                 "/data/wapiticraft_settlers/conversations/shops.json"),StandardCharsets.UTF_8)) {
            var pages=new EnumMap<Node,List<Choice>>(Node.class);
            for (var page:JsonParser.parseReader(reader).getAsJsonObject().entrySet()) {
                var list=new ArrayList<Choice>();
                for (var value:page.getValue().getAsJsonArray()) {
                    var row=value.getAsJsonObject();
                    list.add(new Choice(parse(Node.class,row.get("to").getAsString()),
                        "settlers.conversation.choice."+row.get("label").getAsString(),
                        parse(When.class,row.get("when").getAsString())));
                }
                pages.put(parse(Node.class,page.getKey()),List.copyOf(list));
            }
            return Map.copyOf(pages);
        } catch (Exception error) {
            throw new IllegalStateException("Invalid Settlers conversation graph",error);
        }
    }

    private static <T extends Enum<T>> T parse(Class<T> kind,String key) {
        return Enum.valueOf(kind,key.toUpperCase(Locale.ROOT));
    }
}
