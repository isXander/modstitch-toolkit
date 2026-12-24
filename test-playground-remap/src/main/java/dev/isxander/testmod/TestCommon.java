package dev.isxander.testmod;

import com.mojang.logging.LogUtils;
import dev.isxander.testmod.mixin.MinecraftAccessor;
import dev.isxander.yacl3.api.ConfigCategory;
import dev.isxander.yacl3.api.YetAnotherConfigLib;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.quiltmc.parsers.json.JsonReader;
import org.slf4j.Logger;

import java.io.StringReader;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Exercises everything that has to be remapped, and records which parts worked.
 * With {@code -Dtestmod.selfTest=true} the client reports the results and exits by itself.
 */
public final class TestCommon {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Set<String> EXPECTED = Set.of(
            "main entrypoint", "main mixin", "main mixinextras", "main accessor", "main invoker",
            "access widener", "nested library", "mixin into mod", "loader mixin");
    private static final Set<String> PASSED = ConcurrentHashMap.newKeySet();
    private static int ticks;

    public static void pass(String check) {
        if (PASSED.add(check)) LOGGER.info("[testmod] PASS {}", check);
    }

    public static void init() {
        pass("main entrypoint");
        try (JsonReader reader = JsonReader.json(new StringReader("{\"a\": 1}"))) {
            reader.beginObject();
            if (reader.nextName().equals("a")) pass("nested library");
        } catch (Exception e) {
            LOGGER.error("[testmod] nested library", e);
        }
    }

    public static void onTick(Minecraft minecraft, int rightClickDelay) {
        if (++ticks == 20) {
            MinecraftAccessor accessor = (MinecraftAccessor) minecraft;
            if (accessor.testmod$getRightClickDelay() == rightClickDelay) pass("main accessor");
            if (accessor.testmod$allowsTelemetry() == minecraft.allowsTelemetry()) pass("main invoker");
            // both private in vanilla
            minecraft.missTime = 0;
            if (!minecraft.createTitle().isEmpty()) pass("access widener");
            minecraft.setScreen(createScreen(minecraft.screen));
        }
        if (ticks == 40 && Boolean.getBoolean("testmod.selfTest")) {
            LOGGER.info("[testmod] RESULT {}/{} missing={}", PASSED.size(), EXPECTED.size(),
                    EXPECTED.stream().filter(check -> !PASSED.contains(check)).sorted().toList());
            minecraft.stop();
        }
    }

    private static Screen createScreen(Screen parent) {
        return YetAnotherConfigLib.createBuilder()
                .title(Component.literal("Test"))
                .category(ConfigCategory.createBuilder().name(Component.literal("Category")).build())
                .build()
                .generateScreen(parent);
    }
}
