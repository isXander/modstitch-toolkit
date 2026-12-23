package dev.isxander.testmod.neoforge;

import dev.isxander.testmod.TestCommon;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

@Mod(value = "testmod", dist = Dist.CLIENT)
public class TestNeoforge {
    public TestNeoforge(IEventBus modBus) {
        modBus.addListener(FMLClientSetupEvent.class, event -> TestCommon.init());
    }
}
