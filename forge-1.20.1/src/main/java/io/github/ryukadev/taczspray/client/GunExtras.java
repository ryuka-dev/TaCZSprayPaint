package io.github.ryukadev.taczspray.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.tacz.guns.client.model.FunctionalBedrockPart;
import com.tacz.guns.client.model.IFunctionalRenderer;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.model.bedrock.ModelRendererWrapper;
import io.github.ryukadev.taczspray.Inside;
import io.github.ryukadev.taczspray.Reactions;
import io.github.ryukadev.taczspray.Seating;
import io.github.ryukadev.taczspray.Timeline;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.mixin.BedrockModelAccess;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.ForgeRegistries;
import org.joml.Quaternionf;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What a finish draws besides the gun's texture, once TaCZ has drawn the gun: an item inside it, the shapes it adds
 * ({@link GunShapes}), and then its glass, blended over everything drawn so far.
 *
 * <p>The glass is the gun's own parts drawn a second time with the texture that holds only the glass texels
 * ({@link GunTextures.Glass}), the parts walked here by what every supported TaCZ release has of them: whether a part
 * shows, its cubes, its children, and for a part TaCZ draws by a renderer of its own, whether it has one now. Those
 * (the hands, muzzle flash, shells, attachments) are not the gun's texture and are left out; only the magazine held
 * in the hand during a reload is the gun's, and its renderer is run again for the glass.
 *
 * <p>Whatever goes wrong here costs the glass and the items, not the guns: it is logged once and they are drawn no
 * more until restart. Render thread only.
 */
public final class GunExtras {
    /** The bone TaCZ draws the magazine held during a reload by. */
    private static final String SPARE_MAGAZINE = "additional_magazine";
    /** The model's height in model units: its files count y upwards from the ground, the drawn model downwards. */
    private static final float TOP = 24f;
    /** Turns an item's flat face from looking along the gun to looking out of its side. */
    private static final float SIDEWAYS = 90f;

    private static final GlassQuads QUADS = new GlassQuads();
    /** The item's own buffers: it is drawn at once and whole, without ending anything of anyone else's. */
    @Nullable
    private static MultiBufferSource.BufferSource itemBuffers;
    private static final Map<String, ItemStack> ITEMS = new HashMap<>();
    private static final Set<String> REPORTED = new HashSet<>();
    private static boolean broken;

    private GunExtras() {
    }

    /**
     * After TaCZ has drawn a gun's model: what the finish of the gun being drawn adds to it.
     *
     * @param model   the model just drawn, a TaCZ gun model
     * @param pose    as the model was drawn with
     * @param alpha   how opaque TaCZ drew it; less than 1 is a preview, whose glass is as faint and which has no
     *                item inside
     * @param buffers the buffers TaCZ drew the model into
     */
    public static void after(Object model, PoseStack pose, ItemDisplayContext context, int light, int overlay,
                             float alpha, MultiBufferSource buffers) {
        GunTextures.Drawn drawn = GunTextures.drawn();
        if (broken || drawn == null || !drawn.layered() || GunModel.measuring()
                || !(model instanceof BedrockModelAccess)) {
            return;
        }
        BedrockModelAccess parts = (BedrockModelAccess) model;
        try {
            if (!drawn.inside().isEmpty() && alpha >= 1f) {
                // what a finish answers is the player's own doing, with the gun in the hand: only there do the
                // items play it
                Reactions.Playing playing = context.firstPerson() && drawn.reactions().movesItem()
                        ? Moments.playing(GunTextures.gun(), GunTextures.heldAs(GunTextures.gun()))
                        : Reactions.Playing.NOTHING;
                for (Inside inside : drawn.inside()) {
                    inside(inside, drawn.reactions(), playing, parts, pose, light);
                }
            }
            // a preview drawn faint has none: they are as solid as the items
            if (drawn.shapes() != null && alpha >= 1f) {
                drawn.shapes().draw(parts, pose, light, GunExtras::report);
            }
            if (drawn.glass() != null) {
                glass(drawn.glass(), parts, pose, context, light, overlay, alpha, buffers);
            }
        } catch (RuntimeException | LinkageError e) {
            // from here on finishes are made with their glass as solid paint, see FinishTextures
            broken = true;
            TaczSpray.LOG.error("Drawing a gun's glass, the item inside it or a shape it adds failed; until restart "
                    + "glass is drawn as paint and no item or shape is drawn", e);
        }
    }

    /** Whether drawing what is added to a gun has failed: glass has to be solid paint then, or it would be a hole. */
    public static boolean broken() {
        return broken;
    }

    private static void glass(GunTextures.Glass glass, BedrockModelAccess parts, PoseStack pose,
                              ItemDisplayContext context, int light, int overlay, float alpha,
                              MultiBufferSource buffers) {
        // back faces left out as TaCZ leaves them out of the gun; the game sorts the faces by distance as it draws
        RenderType type = RenderType.entityTranslucentCull(glass.texture());
        VertexConsumer out = QUADS.into(buffers.getBuffer(type), glass.map());
        for (BedrockPart part : parts.taczspray$shouldRender()) {
            walk(part, pose, out, context, light, overlay, alpha);
        }
        // now, where the buffers do as asked: while the gun's sight still masks what lies behind its lens
        if (buffers instanceof MultiBufferSource.BufferSource source) {
            source.endBatch(type);
        }
    }

    private static void walk(BedrockPart part, PoseStack pose, VertexConsumer out, ItemDisplayContext context,
                             int light, int overlay, float alpha) {
        int lit = part.illuminated ? LightTexture.pack(15, 15) : light;
        pose.pushPose();
        try {
            part.translateAndRotateAndScale(pose);
            IFunctionalRenderer own = null;
            if (part instanceof FunctionalBedrockPart functional && functional.functionalRenderer != null) {
                // as TaCZ asks it for every frame: it only says whether the part shows, and how it is drawn
                own = functional.functionalRenderer.apply(part);
            }
            if (own != null) {
                if (SPARE_MAGAZINE.equals(part.name)) {
                    own.render(pose, out, context, lit, overlay);
                }
            } else if (part.visible) {
                part.compile(pose.last(), out, lit, overlay, 1f, 1f, 1f, alpha);
                for (BedrockPart child : part.children) {
                    walk(child, pose, out, context, lit, overlay, alpha);
                }
            }
        } finally {
            pose.popPose();
        }
    }

    /**
     * @param reactions what the finish does of its own
     * @param playing   which of its time lines play here, and how far each is
     */
    private static void inside(Inside inside, Reactions reactions, Reactions.Playing playing,
                               BedrockModelAccess parts, PoseStack gunPose, int light) {
        ItemStack stack = item(inside.item());
        if (stack.isEmpty()) {
            return;
        }
        ModelRendererWrapper wrapper = parts.taczspray$modelMap().get(inside.bone());
        BedrockPart bone = wrapper == null ? null : wrapper.getModelRenderer();
        if (bone == null) {
            report(inside.bone(), "this gun's model has no bone " + inside.bone() + "; the item inside is not drawn");
            return;
        }
        // from the bone up to the one everything hangs on
        List<BedrockPart> chain = new ArrayList<>();
        float x = 0;
        float y = 0;
        float z = 0;
        for (BedrockPart p = bone; p != null && chain.size() < Parents.DEEPEST; p = GunBones.parent(parts, p)) {
            if (!p.visible) {
                return;
            }
            chain.add(p);
            x += p.x;
            y += p.y;
            z += p.z;
        }
        Minecraft mc = Minecraft.getInstance();
        ItemRenderer renderer = mc.getItemRenderer();
        BakedModel baked = renderer.getModel(stack, mc.level, null, 0);
        if (baked.isCustomRenderer()) {
            report(inside.item(), inside.item() + " is drawn by a renderer of its own and cannot be put inside a "
                    + "gun; the finish is drawn without it");
            return;
        }
        // on a stack of its own: an item's model that throws half way leaves the gun's as it was
        PoseStack pose = new PoseStack();
        pose.last().pose().set(gunPose.last().pose());
        pose.last().normal().set(gunPose.last().normal());
        for (int i = chain.size() - 1; i >= 0; i--) {
            chain.get(i).translateAndRotateAndScale(pose);
        }
        // the place as the model file has it, in the bone's own frame: a part's cubes lie about its pivot, and
        // the pivots along the chain add up to where the bone is
        long now = Util.getMillis();
        pose.translate(((float) inside.fileX() - x) / 16f,
                (TOP - (float) (inside.y() + inside.drift().lifted(now)
                        + reactions.at(Timeline.Channel.LIFT, playing)) - y) / 16f, ((float) inside.z() - z) / 16f);
        // in a round's place it sits as its finish says, however an animation left the round's bone turned
        Seating.Turn seat = seat(inside, chain);
        if (seat.degrees() != 0) {
            pose.mulPose(new Quaternionf().fromAxisAngleDeg((float) seat.axisX(), (float) seat.axisY(),
                    (float) seat.axisZ(), (float) seat.degrees()));
        }
        // afloat, it leans about its middle: its ends go round
        float[] sway = inside.drift().swayed(now);
        pose.mulPose(Axis.XP.rotationDegrees(sway[0]));
        pose.mulPose(Axis.YP.rotationDegrees(sway[1]));
        // the drawn model hangs upside down; the item stands upright in it. An item's flat face looks along the
        // gun as the game makes it, a quarter turn from where a finish counts from
        pose.mulPose(Axis.ZP.rotationDegrees(180));
        pose.mulPose(Axis.YP.rotationDegrees(SIDEWAYS + inside.turned(now)
                + (float) (reactions.at(Timeline.Channel.SPIN, playing) % 360)));
        // about the line the item lies along once leaned: its two ends stay where they are
        pose.mulPose(Axis.XP.rotationDegrees((float) ((inside.drift().roll()
                + reactions.at(Timeline.Channel.ROLL, playing)) % 360)));
        pose.mulPose(Axis.ZP.rotationDegrees((float) (inside.drift().tilt()
                + reactions.at(Timeline.Channel.TILT, playing))));
        float size = (float) (inside.size() * reactions.at(Timeline.Channel.SIZE, playing)) / 16f;
        pose.scale(size, size, size);
        MultiBufferSource.BufferSource buffers = itemBuffers();
        renderer.render(stack, ItemDisplayContext.NONE, false, pose, buffers, light, OverlayTexture.NO_OVERLAY,
                baked);
        buffers.endBatch();
    }

    /**
     * How far an item in a round's place is turned about the barrel just now ({@link Seating}), from how the bones
     * it hangs on stand at this moment.
     *
     * @param chain the item's bone, then each bone that one hangs on, up to the one everything hangs on
     */
    private static Seating.Turn seat(Inside inside, List<BedrockPart> chain) {
        Inside.Seated seated = inside.seated();
        if (seated == null) {
            return Seating.Turn.NONE;
        }
        int body = -1;
        for (int i = 1; i < chain.size() && body < 0; i++) {
            if (seated.bone().equals(chain.get(i).name)) {
                body = i;
            }
        }
        if (body < 0) {
            report(inside.bone() + " seated in " + seated.bone(), "\"seated\": " + seated.bone() + " is no bone that "
                    + inside.bone() + " hangs on in this gun's model; the item goes with its bone as if not seated");
            return Seating.Turn.NONE;
        }
        int bones = chain.size();
        double[][] bind = new double[bones][];
        double[][] added = new double[bones][];
        double[][] aside = new double[bones][];
        for (int i = 0; i < bones; i++) {
            BedrockPart part = chain.get(bones - 1 - i);
            bind[i] = Seating.bind(part.xRot, part.yRot, part.zRot);
            Quaternionf turned = part.additionalQuaternion;
            added[i] = new double[]{turned.x, turned.y, turned.z, turned.w};
            aside[i] = new double[]{part.offsetX * 16, part.offsetY * 16, part.offsetZ * 16};
        }
        return Seating.of(seated.twist(), bind, added, aside, bones - body);
    }

    /** The item of that id as a stack; empty when the game has none, or it is air. */
    private static ItemStack item(String id) {
        return ITEMS.computeIfAbsent(id, key -> {
            ResourceLocation name = ResourceLocation.tryParse(key);
            Item item = name != null && ForgeRegistries.ITEMS.containsKey(name) ? ForgeRegistries.ITEMS.getValue(name)
                    : null;
            if (item == null || item == Items.AIR) {
                report(key, "there is no item " + key + " in this game; the finish is drawn without it");
                return ItemStack.EMPTY;
            }
            return new ItemStack(item);
        });
    }

    /**
     * Buffers of this mod's own, drawn from at once and whole, without ending anything of anyone else's: for TaCZ
     * releases that draw a gun into the game's shared buffers, the glass of the gun in the hand goes into these. A
     * shader pack draws the hand from buffers of its own, where the shared ones' glass would not be drawn.
     */
    public static MultiBufferSource ownBuffers() {
        return itemBuffers();
    }

    private static MultiBufferSource.BufferSource itemBuffers() {
        if (itemBuffers == null) {
            // an item with a glint is drawn into two buffers at once, which then cannot be the same one
            Map<RenderType, BufferBuilder> glints = new LinkedHashMap<>();
            for (RenderType type : List.of(RenderType.glint(), RenderType.glintDirect(), RenderType.glintTranslucent(),
                    RenderType.entityGlint(), RenderType.entityGlintDirect())) {
                glints.put(type, new BufferBuilder(type.bufferSize()));
            }
            itemBuffers = MultiBufferSource.immediateWithBuffers(glints, new BufferBuilder(1536));
        }
        return itemBuffers;
    }

    private static void report(String what, String why) {
        if (REPORTED.add(what)) {
            TaczSpray.LOG.warn("Custom finish: {}", why);
        }
    }

    /** The finishes changed: what was said of an item or a bone may be said again. */
    static void forget() {
        REPORTED.clear();
        ITEMS.clear();
    }
}
