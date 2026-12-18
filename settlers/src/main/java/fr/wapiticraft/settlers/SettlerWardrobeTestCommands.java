package fr.wapiticraft.settlers;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.item.ItemArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** Local QA only: the ordinary wardrobe stays read-only. */
final class SettlerWardrobeTestCommands {
    private SettlerWardrobeTestCommands() {}

    static void register(RegisterCommandsEvent event) {
        if(!Boolean.getBoolean("wapiticraft.test.wardrobe"))return;
        event.getDispatcher().register(Commands.literal("settlers").requires(s->s.hasPermission(2))
            .then(Commands.literal("test").requires(s->s.hasPermission(4))
                .then(Commands.literal("wardrobe")
                    .then(Commands.argument("resident",EntityArgument.entity())
                        .then(Commands.argument("item",ItemArgument.item(event.getBuildContext()))
                            .executes(c->deposit(c.getSource(),EntityArgument.getEntity(c,"resident"),
                                ItemArgument.getItem(c,"item").createItemStack(1,false))))))));
    }

    private static int deposit(CommandSourceStack source,Entity target,ItemStack item) {
        if(!(target instanceof Resident resident)||!(resident.level() instanceof ServerLevel level)||!resident.isAlive()){
            source.sendFailure(Component.literal("Choisis un Settler vivant et chargé."));return 0;
        }
        var wardrobe=resident.homeLife().wardrobe(level,resident);
        if(wardrobe==null||wardrobe.fridge()||!wardrobe.accepts(level,resident)){
            source.sendFailure(Component.literal(resident.getName().getString()+" n’a pas de garde-robe attribuée."));return 0;
        }
        if(!wardrobe.catalogue(resident.getUUID(),resident.getName().getString(),item,false)){
            source.sendFailure(Component.literal("Objet déjà présent ou garde-robe pleine."));return 0;
        }
        source.sendSuccess(()->Component.literal("[Test] "+item.getHoverName().getString()+" ajouté à la garde-robe de ")
            .append(resident.getName()).append(" ("+wardrobe.getBlockPos().toShortString()+")."),false);
        return 1;
    }
}
