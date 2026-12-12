package dev.meow.variants;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.function.Function;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.ResourceArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Mob;

/**
 * {@code /meow_variants set <targets> <variant>}, {@code reset <targets>} (ordinary look) and
 * {@code reroll <targets>} (choose again for the place the mob stands at). For trying looks out.
 */
final class VariantCommand {
    private VariantCommand() {
    }

    static void register(CommandDispatcher<CommandSourceStack> dispatcher, CommandBuildContext context) {
        dispatcher.register(Commands.literal(MeowVariants.MOD_ID)
            .requires(Commands.hasPermission(net.minecraft.commands.CommandPermissionLevels.LEVEL_GAMEMASTERS))
            .then(Commands.literal("set").then(Commands.argument("targets", EntityArgument.entities())
                .then(Commands.argument("variant", ResourceArgument.resource(MeowVariants.VARIANTS))
                    .executes(command -> {
                        var variant = ResourceArgument.getResource(command, "variant", MeowVariants.VARIANTS);
                        return apply(command, mob -> {
                            if (!variant.value().entities().contains(mob.typeHolder())) return null;
                            mob.setAttached(MeowVariants.VARIANT, variant.key().identifier());
                            return variant.key().identifier();
                        });
                    }))))
            .then(Commands.literal("reset").then(Commands.argument("targets", EntityArgument.entities())
                .executes(command -> apply(command, mob -> {
                    mob.setAttached(MeowVariants.VARIANT, MeowVariants.NONE);
                    return MeowVariants.NONE;
                }))))
            .then(Commands.literal("reroll").then(Commands.argument("targets", EntityArgument.entities())
                .executes(command -> apply(command, mob -> {
                    var chosen = VariantPicker.reroll(mob, command.getSource().getLevel());
                    return chosen == null ? MeowVariants.NONE : chosen;
                })))));
    }

    /** Runs the change on every targeted mob; a null result means the mob was skipped. */
    private static int apply(CommandContext<CommandSourceStack> command, Function<Mob, Identifier> change)
        throws CommandSyntaxException {
        int changed = 0;
        Identifier last = MeowVariants.NONE;
        for (var entity : EntityArgument.getEntities(command, "targets")) {
            if (!(entity instanceof Mob mob)) continue;
            var result = change.apply(mob);
            if (result == null) continue;
            last = result;
            changed++;
        }
        if (changed == 0) {
            command.getSource().sendFailure(Component.translatable("commands.meow_variants.none"));
            return 0;
        }
        int count = changed;
        var look = Component.literal(last.toString());
        command.getSource().sendSuccess(() -> Component.translatable("commands.meow_variants.changed", count, look), true);
        return changed;
    }
}
