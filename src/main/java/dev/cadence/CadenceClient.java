package dev.cadence;

import com.mojang.blaze3d.platform.InputConstants;
import dev.cadence.audio.Playback;
import dev.cadence.gui.MusicScreen;
import dev.cadence.library.Library;
import dev.cadence.library.Stats;
import dev.cadence.net.Audius;
import dev.cadence.recommend.Recommender;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

import java.nio.file.Path;

public final class CadenceClient implements ClientModInitializer {
    public static Audius audius;
    public static Library library;
    public static Stats stats;
    public static Recommender recommender;
    public static Playback playback;

    private static KeyMapping openKey;

    @Override
    public void onInitializeClient() {
        Path dir = FabricLoader.getInstance().getGameDir().resolve("cadence");
        audius = new Audius();
        library = new Library(dir);
        stats = new Stats(dir.resolve("stats.json"));
        recommender = new Recommender(library, stats, audius);
        playback = new Playback(library, stats, recommender, audius);

        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath("cadence", "main"));
        openKey = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.cadence.open", InputConstants.Type.KEYBOARD, InputConstants.KEY_M, category));

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (openKey.consumeClick()) {
                mc.gui.setScreen(new MusicScreen());
            }
        });

        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> playback.audio.stop());
    }
}
