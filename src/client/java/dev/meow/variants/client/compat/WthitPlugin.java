package dev.meow.variants.client.compat;

import mcp.mobius.waila.api.IClientRegistrar;
import mcp.mobius.waila.api.IEntityAccessor;
import mcp.mobius.waila.api.IEntityComponentProvider;
import mcp.mobius.waila.api.IPluginConfig;
import mcp.mobius.waila.api.ITooltip;
import mcp.mobius.waila.api.IWailaClientPlugin;
import net.minecraft.world.entity.Mob;

/** WTHIT (listed in waila_plugins.json): the look of the mob under the crosshair. */
public final class WthitPlugin implements IWailaClientPlugin {
    @Override
    public void register(IClientRegistrar registrar) {
        registrar.body(Look.INSTANCE, Mob.class);
    }

    enum Look implements IEntityComponentProvider {
        INSTANCE;

        @Override
        public void appendBody(ITooltip tooltip, IEntityAccessor accessor, IPluginConfig config) {
            LookTooltip.lines(accessor.getEntity()).forEach(tooltip::addLine);
        }
    }
}
