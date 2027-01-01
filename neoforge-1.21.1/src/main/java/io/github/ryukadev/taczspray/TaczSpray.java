package io.github.ryukadev.taczspray;

import io.github.ryukadev.taczspray.dev.BoardBench;
import io.github.ryukadev.taczspray.dev.CleanHud;
import io.github.ryukadev.taczspray.dev.CrashCheck;
import io.github.ryukadev.taczspray.dev.UnlockCheck;
import io.github.ryukadev.taczspray.dev.DevKit;
import io.github.ryukadev.taczspray.dev.Gallery;
import io.github.ryukadev.taczspray.dev.TextureDump;
import io.github.ryukadev.taczspray.dev.MultiplayerCheck;
import io.github.ryukadev.taczspray.dev.MultiplayerWatch;
import io.github.ryukadev.taczspray.dev.SelfTest;
import io.github.ryukadev.taczspray.dev.StudioCheck;
import io.github.ryukadev.taczspray.item.ModItems;
import io.github.ryukadev.taczspray.net.Network;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import org.slf4j.Logger;

@Mod(TaczSpray.MOD_ID)
public final class TaczSpray {
    public static final String MOD_ID = "taczspray";
    public static final Logger LOG = ModLog.LOG;

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }

    public TaczSpray(IEventBus modBus, ModContainer container) {
        // before NeoForge writes settings.toml there: the folder not being there yet is how a first start shows
        OwnerFolder.writeExamples(FinishTables.folder());
        container.registerConfig(ModConfig.Type.COMMON, Settings.SPEC, Settings.FILE);
        // the player's own, client.toml: only a game with a screen reads or writes it
        container.registerConfig(ModConfig.Type.CLIENT, PlayerSettings.SPEC, PlayerSettings.FILE);
        if (FMLEnvironment.dist == Dist.CLIENT) {
            io.github.ryukadev.taczspray.client.SettingsScreen.register(container);
        }
        ItemData.register(modBus);
        ModItems.register(modBus);
        UnlockStore.listen(UnlockSync::changed);
        modBus.addListener(Network::register);
        if (DevKit.enabled()) {
            DevKit.start();
            if (FMLEnvironment.dist == Dist.CLIENT) {
                CleanHud.start();
            }
        }
        if (FMLEnvironment.dist == Dist.CLIENT && SelfTest.enabled()) {
            modBus.addListener((FMLLoadCompleteEvent event) -> SelfTest.audit());
            SelfTest.start();
        } else if (FMLEnvironment.dist == Dist.CLIENT && Gallery.enabled()) {
            Gallery.start();
        } else if (FMLEnvironment.dist == Dist.CLIENT && TextureDump.enabled()) {
            TextureDump.start();
        } else if (FMLEnvironment.dist == Dist.CLIENT && Integer.getInteger(BoardBench.PROPERTY, 0) > 0) {
            BoardBench.start();
        } else if (FMLEnvironment.dist == Dist.CLIENT && StudioCheck.enabled()) {
            StudioCheck.start();
        } else if (FMLEnvironment.dist == Dist.CLIENT && MultiplayerWatch.enabled()) {
            MultiplayerWatch.start();
        } else if (FMLEnvironment.dist == Dist.CLIENT && io.github.ryukadev.taczspray.dev.SwapCheck.enabled()) {
            io.github.ryukadev.taczspray.dev.SwapCheck.start();
        } else if (FMLEnvironment.dist == Dist.CLIENT && io.github.ryukadev.taczspray.dev.HolderProbe.enabled()) {
            io.github.ryukadev.taczspray.dev.HolderProbe.start();
        } else if (FMLEnvironment.dist == Dist.CLIENT && io.github.ryukadev.taczspray.dev.PackGunCheck.enabled()) {
            io.github.ryukadev.taczspray.dev.PackGunCheck.start();
        } else if (FMLEnvironment.dist == Dist.CLIENT && io.github.ryukadev.taczspray.dev.PageCheck.enabled()) {
            io.github.ryukadev.taczspray.dev.PageCheck.start();
        } else if (FMLEnvironment.dist == Dist.CLIENT && io.github.ryukadev.taczspray.dev.SettingsCheck.enabled()) {
            io.github.ryukadev.taczspray.dev.SettingsCheck.start();
        } else if (FMLEnvironment.dist == Dist.CLIENT && io.github.ryukadev.taczspray.dev.ScreensCheck.enabled()) {
            io.github.ryukadev.taczspray.dev.ScreensCheck.begin();
        } else if (FMLEnvironment.dist == Dist.CLIENT && io.github.ryukadev.taczspray.dev.KeysCheck.enabled()) {
            io.github.ryukadev.taczspray.dev.KeysCheck.begin();
        } else if (FMLEnvironment.dist == Dist.CLIENT && io.github.ryukadev.taczspray.dev.RingCheck.enabled()) {
            io.github.ryukadev.taczspray.dev.RingCheck.begin();
        } else if (FMLEnvironment.dist == Dist.CLIENT && io.github.ryukadev.taczspray.dev.ChatCheck.enabled()) {
            io.github.ryukadev.taczspray.dev.ChatCheck.begin();
        } else if (FMLEnvironment.dist == Dist.CLIENT && io.github.ryukadev.taczspray.dev.FramesCheck.enabled()) {
            io.github.ryukadev.taczspray.dev.FramesCheck.begin();
        } else if (FMLEnvironment.dist == Dist.CLIENT && io.github.ryukadev.taczspray.dev.AheadCheck.enabled()) {
            io.github.ryukadev.taczspray.dev.AheadCheck.begin();
        }
        if (MultiplayerCheck.enabled()) {
            MultiplayerCheck.start();
        }
        if (io.github.ryukadev.taczspray.dev.MultiplayerUnlockCheck.enabled()) {
            io.github.ryukadev.taczspray.dev.MultiplayerUnlockCheck.start();
        }
        if (FMLEnvironment.dist == Dist.CLIENT && io.github.ryukadev.taczspray.dev.TitleCheck.enabled()) {
            io.github.ryukadev.taczspray.dev.TitleCheck.start();
        }
        if (FMLEnvironment.dist == Dist.CLIENT && io.github.ryukadev.taczspray.dev.EpochCheck.enabled()) {
            io.github.ryukadev.taczspray.dev.EpochCheck.start();
        }
        if (FMLEnvironment.dist == Dist.CLIENT && io.github.ryukadev.taczspray.dev.ComposeLife.enabled()) {
            io.github.ryukadev.taczspray.dev.ComposeLife.start();
        }
        if (FMLEnvironment.dist == Dist.CLIENT && io.github.ryukadev.taczspray.dev.BakeCheck.enabled()) {
            io.github.ryukadev.taczspray.dev.BakeCheck.start();
        }
        if (CrashCheck.run() > 0) {
            CrashCheck.start();
        }
        if (io.github.ryukadev.taczspray.dev.DrawLogCheck.run() > 0) {
            io.github.ryukadev.taczspray.dev.DrawLogCheck.start();
        }
        if (UnlockCheck.on()) {
            UnlockCheck.start();
        }
        if (io.github.ryukadev.taczspray.dev.SyncCheck.secondRun()) {
            io.github.ryukadev.taczspray.dev.SyncCheck.startSecond();
        }
    }
}
