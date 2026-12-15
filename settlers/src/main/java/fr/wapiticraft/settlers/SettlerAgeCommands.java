package fr.wapiticraft.settlers;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import fr.wapiticraft.settlers.domain.ResidentAge;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

final class SettlerAgeCommands {
    private static final String T="settlers.age.";
    private static final SimpleCommandExceptionType NOT_SETTLER=new SimpleCommandExceptionType(Component.translatable(T+"target"));

    static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("settlers")
            .requires(s->s.hasPermission(2))
            .then(Commands.literal("age")
                .then(Commands.literal("inspect")
                    .then(Commands.argument("settler",EntityArgument.entity())
                        .executes(c->report(c.getSource(),requireResident(EntityArgument.getEntity(c,"settler"))))))
                .then(Commands.literal("advance")
                    .then(Commands.argument("settler",EntityArgument.entity())
                        .then(Commands.argument("days",IntegerArgumentType.integer(1,54))
                            .executes(c->{
                                Resident r=requireResident(EntityArgument.getEntity(c,"settler"));
                                r.advanceAge((long)IntegerArgumentType.getInteger(c,"days")*ResidentAge.DAY);
                                return report(c.getSource(),r);
                            }))))));
    }

    private static Resident requireResident(net.minecraft.world.entity.Entity entity)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        if(entity instanceof Resident r&&r.isAlive()) return r;
        throw NOT_SETTLER.create();
    }

    private static int report(CommandSourceStack from,Resident r) {
        ResidentAge age=r.age();
        from.sendSuccess(()->Component.translatable(T+"inspect",r.getName(),age.days(),
            age.ticks()%ResidentAge.DAY,age.cradleDays(),age.fertilityEndDays(),age.lifespanDays()),false);
        return age.days();
    }
}
