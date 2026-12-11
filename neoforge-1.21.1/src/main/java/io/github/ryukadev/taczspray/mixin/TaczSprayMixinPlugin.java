package io.github.ryukadev.taczspray.mixin;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

import java.util.List;
import java.util.Set;

/** Leaves out the mixins whose TaCZ class does not exist in the installed TaCZ version. */
public final class TaczSprayMixinPlugin implements IMixinConfigPlugin {
    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.endsWith(".ExternalGunItemVboRendererMixin")) {
            return classExists(targetClassName);
        }
        if (mixinClassName.endsWith(".DisplayGunMeshGroupMixin")) {
            return displaysAsExpected(targetClassName);
        }
        return true;
    }

    /** How TaCZ's display blocks (1.2.0) ask whether a gun is drawn from a cached mesh. */
    private static final String DISPLAY_TRY_RENDER = "(Lcom/tacz/guns/block/entity/GunDisplayBlockEntity;IILcom/tacz/guns/client/renderer/block/DisplayGunMeshGroup$MovingDisplay;)Z";

    /**
     * Whether TaCZ has display blocks, asking as the mixin expects. A TaCZ without them (before 1.2.0) is passed over
     * in silence; one that asks otherwise is logged, and its display blocks show guns plain rather than the game
     * failing to start.
     */
    private static boolean displaysAsExpected(String meshGroup) {
        ClassNode node;
        try {
            node = MixinService.getService().getBytecodeProvider().getClassNode(meshGroup.replace('.', '/'));
        } catch (ClassNotFoundException | java.io.IOException e) {
            return false;
        }
        if (node.methods.stream().anyMatch(m -> m.name.equals("tryRender") && m.desc.equals(DISPLAY_TRY_RENDER))) {
            return true;
        }
        org.apache.logging.log4j.LogManager.getLogger("taczspray").warn("This TaCZ draws guns on its display blocks"
                + " in a way TaCZ Spray Paint does not know: painted guns on pegboards and display cases show plain");
        return false;
    }

    private static boolean classExists(String name) {
        try {
            MixinService.getService().getBytecodeProvider().getClassNode(name.replace('.', '/'));
            return true;
        } catch (ClassNotFoundException | java.io.IOException e) {
            return false;
        }
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
