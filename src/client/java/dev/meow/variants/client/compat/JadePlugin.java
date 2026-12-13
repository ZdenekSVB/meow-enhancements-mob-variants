package dev.meow.variants.client.compat;

import dev.meow.variants.MeowVariants;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Mob;
import snownee.jade.api.EntityAccessor;
import snownee.jade.api.IEntityComponentProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.WailaPlugin;
import snownee.jade.api.config.IPluginConfig;

/** Jade (entry point "jade"): the look of the mob under the crosshair. Everything is known on the client. */
@WailaPlugin(MeowVariants.MOD_ID)
public final class JadePlugin implements IWailaPlugin {
    @Override
    public void registerClient(IWailaClientRegistration registration) {
        registration.registerEntityComponent(Look.INSTANCE, Mob.class);
    }

    enum Look implements IEntityComponentProvider {
        INSTANCE;

        private static final Identifier UID = MeowVariants.id("look");

        @Override
        public void appendTooltip(ITooltip tooltip, EntityAccessor accessor, IPluginConfig config) {
            LookTooltip.lines(accessor.getEntity()).forEach(tooltip::add);
        }

        @Override
        public Identifier getUid() {
            return UID;
        }
    }
}
