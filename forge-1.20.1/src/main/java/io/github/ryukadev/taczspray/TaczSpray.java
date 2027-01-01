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
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.event.lifecycle.FMLLoadCompleteEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
import org.slf4j.Logger;

@Mod(TaczSpray.MOD_ID)
public final class TaczSpray {
    public static final String MOD_ID = "taczspray";
    public static final Logger LOG = ModLog.LOG;

    public static ResourceLocation id(String path) {
        return ResourceLocation.tryBuild(MOD_ID, path);
    }

    // FMLJavaModLoadingContext.get() is deprecated in late Forge 47 builds but is the one form every 47.x accepts
    @SuppressWarnings("removal")
    public TaczSpray() {
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        // before Forge writes settings.toml there: the folder not being there yet is how a first start shows
        OwnerFolder.writeExamples(FinishTables.folder());
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, Settings.SPEC, Settings.FILE);
        // the player's own, client.toml: only a game with a screen reads or writes it
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, PlayerSettings.SPEC, PlayerSettings.FILE);
        if (FMLEnvironment.dist == Dist.CLIENT) {
            io.github.ryukadev.taczspray.client.SettingsScreen.register();
        }
        ModItems.register(modBus);
        modBus.addListener((ModConfigEvent.Loading event) -> keep(event.getConfig()));
        modBus.addListener((ModConfigEvent.Reloading event) -> keep(event.getConfig()));
        UnlockStore.listen(UnlockSync::changed);
        modBus.addListener((FMLCommonSetupEvent event) -> event.enqueueWork(Network::register));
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
        if (FMLEnvironment.dist == Dist.CLIENT && io.github.ryukadev.taczspray.dev.CloseCheck.enabled()) {
            io.github.ryukadev.taczspray.dev.CloseCheck.start();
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

    private static void keep(ModConfig config) {
        if (config.getSpec() instanceof ForgeConfigSpec spec) {
            SettingsFile.keep(spec);
        }
    }
}
