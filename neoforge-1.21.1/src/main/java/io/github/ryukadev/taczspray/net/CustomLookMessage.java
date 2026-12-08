package io.github.ryukadev.taczspray.net;

import io.github.ryukadev.taczspray.Anim;
import io.github.ryukadev.taczspray.CustomLook;
import io.github.ryukadev.taczspray.Icon;
import io.github.ryukadev.taczspray.Inside;
import io.github.ryukadev.taczspray.Moment;
import io.github.ryukadev.taczspray.Picture;
import io.github.ryukadev.taczspray.Reactions;
import io.github.ryukadev.taczspray.Timeline;
import io.github.ryukadev.taczspray.TaczSpray;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Server to client, after a {@link CatalogMessage} that lists it: one of the server owner's own finishes, its pattern's
 * pixels with it, so that players need no resource pack. Everything read back is checked as the server checked it
 * ({@link CustomLook}); at most 128 by 128 pixels, about 55 kB a message without an {@link Icon}, which is at most
 * 256 kB more.
 *
 * <p>A finish painted by hand has a {@link Picture} too large for one message: this one carries the rest of the finish
 * (with a swatch for its pattern) and says what picture is to come, and the picture's packed pixels follow in
 * {@link PicturePartMessage}s, those of its picture for the far model, when it has one, after them. The client has
 * the finish once the last of them is in.
 *
 * @param look the finish, without its pictures
 * @param head the picture that follows, or null for a pattern
 * @param far  the picture for the far model that follows it, or null
 */
public record CustomLookMessage(CustomLook look, @Nullable Picture.Head head, @Nullable Picture.Head far)
        implements CustomPacketPayload {
    public CustomLookMessage {
        if (look.picture() != null || look.far() != null) {
            throw new IllegalArgumentException("the pictures travel in parts, not with the finish");
        }
        if (far != null && head == null) {
            throw new IllegalArgumentException("a picture for the far model goes with one for the gun");
        }
    }

    /** The message for a finish; its pictures, when it has any, are to be sent after it in parts. */
    public static CustomLookMessage of(CustomLook look) {
        Picture p = look.picture();
        Picture f = look.far();
        return new CustomLookMessage(look.withPictures(null, null), p == null ? null : Picture.Head.of(p),
                f == null ? null : Picture.Head.of(f));
    }

    private static final int MAX_LAYOUT = 64;
    public static final Type<CustomLookMessage> TYPE = new Type<>(TaczSpray.id("custom_look"));
    static final StreamCodec<FriendlyByteBuf, CustomLookMessage> CODEC = StreamCodec.ofMember(CustomLookMessage::encode, CustomLookMessage::decode);

    private static final int MAX_ID = 64;
    private static final int MAX_LANGUAGE = 8;
    private static final int MAX_NAME = 64;
    private static final int MAX_TYPE = 8;

    void encode(FriendlyByteBuf buf) {
        CustomLook l = look;
        buf.writeUtf(l.look(), MAX_ID);
        buf.writeVarInt(l.names().size());
        l.names().forEach((language, name) -> {
            buf.writeUtf(language, MAX_LANGUAGE);
            buf.writeUtf(name, MAX_NAME);
        });
        buf.writeBoolean(l.full());
        buf.writeBoolean(l.side());
        buf.writeDouble(l.pixel());
        buf.writeVarInt(l.anim().size());
        for (Anim a : l.anim()) {
            buf.writeUtf(a.type(), MAX_TYPE);
            buf.writeDouble(a.speed());
            buf.writeDouble(a.period());
            buf.writeDouble(a.amount());
            buf.writeDouble(a.degrees());
            buf.writeDouble(a.width());
            buf.writeDouble(a.strength());
        }
        buf.writeBoolean(l.material() != null);
        if (l.material() != null) {
            buf.writeDouble(l.material().smoothness());
            buf.writeBoolean(l.material().metal());
        }
        buf.writeVarInt(l.size());
        for (int y = 0; y < l.size(); y++) {
            for (int x = 0; x < l.size(); x++) {
                buf.writeMedium(l.at(x, y));
            }
        }
        buf.writeByte(l.glass());
        buf.writeByte(l.inside().size());
        for (Inside in : l.inside()) {
            buf.writeUtf(in.item(), Inside.MAX_ITEM);
            buf.writeDouble(in.x());
            buf.writeDouble(in.y());
            buf.writeDouble(in.z());
            buf.writeDouble(in.size());
            buf.writeDouble(in.turn());
            buf.writeDouble(in.spin());
            buf.writeUtf(in.bone(), Inside.MAX_BONE);
            buf.writeDouble(in.drift().tilt());
            buf.writeDouble(in.drift().roll());
            buf.writeDouble(in.drift().bob());
            buf.writeDouble(in.drift().bobSeconds());
            buf.writeDouble(in.drift().sway());
            buf.writeDouble(in.drift().swaySeconds());
            Inside.Seated seated = in.seated();
            buf.writeBoolean(seated != null);
            if (seated != null) {
                buf.writeUtf(seated.bone(), Inside.MAX_BONE);
                buf.writeDouble(seated.twist());
            }
        }
        write(buf, head);
        write(buf, far);
        // how far it is lit first: its time lines are checked against it as they are put together
        buf.writeDouble(l.reactions().lit());
        for (Moment m : Moment.values()) {
            write(buf, l.reactions().on(m));
        }
        write(buf, l.icon());
    }

    private static void write(FriendlyByteBuf buf, Timeline timeline) {
        buf.writeVarInt(timeline.frames().size());
        for (Timeline.Frame f : timeline.frames()) {
            buf.writeDouble(f.t());
            buf.writeByte(f.ease().ordinal());
            double[] values = f.values();
            int named = 0;
            for (int c = 0; c < values.length; c++) {
                named |= Double.isNaN(values[c]) ? 0 : 1 << c;
            }
            buf.writeByte(named);
            for (double v : values) {
                if (!Double.isNaN(v)) {
                    buf.writeDouble(v);
                }
            }
        }
    }

    /** Checked again as it is put together: {@link Timeline} refuses what a finish's own file could not say. */
    private static Timeline readTimeline(FriendlyByteBuf buf, Moment moment, double lit) {
        int count = buf.readVarInt();
        if (count < 0 || count > Timeline.MAX_FRAMES) {
            throw new IllegalArgumentException("bad frame count " + count);
        }
        Timeline.Channel[] channels = Timeline.Channel.values();
        Timeline.Ease[] eases = Timeline.Ease.values();
        List<Timeline.Frame> frames = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            double t = buf.readDouble();
            int ease = buf.readUnsignedByte();
            int named = buf.readUnsignedByte();
            if (ease >= eases.length || named >>> channels.length != 0) {
                throw new IllegalArgumentException("bad frame");
            }
            double[] values = new double[channels.length];
            for (int c = 0; c < values.length; c++) {
                values[c] = (named & 1 << c) != 0 ? buf.readDouble() : Double.NaN;
                if ((named & 1 << c) != 0 && Double.isNaN(values[c])) {
                    throw new IllegalArgumentException("bad frame value");
                }
            }
            frames.add(new Timeline.Frame(t, eases[ease], values));
        }
        return new Timeline(frames, moment.key, lit);
    }

    private static void write(FriendlyByteBuf buf, @Nullable Icon icon) {
        buf.writeBoolean(icon != null);
        if (icon != null) {
            buf.writeVarInt(icon.size());
            buf.writeVarInt(icon.frames().size());
            for (int i = 0; i < icon.frames().size(); i++) {
                buf.writeVarInt(icon.millis()[i]);
                for (int argb : icon.frames().get(i)) {
                    buf.writeInt(argb);
                }
            }
        }
    }

    /** Nothing is made room for before its size is known to be an icon's. */
    @Nullable
    private static Icon readIcon(FriendlyByteBuf buf) {
        if (!buf.readBoolean()) {
            return null;
        }
        int size = buf.readVarInt();
        int count = buf.readVarInt();
        if (size < Icon.MIN_SIZE || size > Icon.MAX_SIZE || count < 1 || count > Icon.MAX_FRAMES
                || (long) count * size * size > Icon.MAX_PIXELS) {
            throw new IllegalArgumentException("bad icon: " + count + " frames of " + size);
        }
        List<int[]> frames = new ArrayList<>();
        int[] millis = new int[count];
        for (int i = 0; i < count; i++) {
            millis[i] = buf.readVarInt();
            int[] argb = new int[size * size];
            for (int k = 0; k < argb.length; k++) {
                argb[k] = buf.readInt();
            }
            frames.add(argb);
        }
        return new Icon(size, frames, millis);
    }

    private static void write(FriendlyByteBuf buf, @Nullable Picture.Head head) {
        buf.writeBoolean(head != null);
        if (head != null) {
            buf.writeUtf(head.layout(), MAX_LAYOUT);
            buf.writeVarInt(head.width());
            buf.writeVarInt(head.height());
            buf.writeVarInt(head.packed());
        }
    }

    @Nullable
    private static Picture.Head readHead(FriendlyByteBuf buf) {
        return buf.readBoolean()
                ? new Picture.Head(buf.readUtf(MAX_LAYOUT), buf.readVarInt(), buf.readVarInt(), buf.readVarInt()) : null;
    }

    static CustomLookMessage decode(FriendlyByteBuf buf) {
        String look = buf.readUtf(MAX_ID);
        int languages = buf.readVarInt();
        if (languages < 0 || languages > CatalogMessage.MAX_LANGUAGES) {
            throw new IllegalArgumentException("bad language count " + languages);
        }
        Map<String, String> names = new LinkedHashMap<>();
        for (int i = 0; i < languages; i++) {
            names.put(buf.readUtf(MAX_LANGUAGE), buf.readUtf(MAX_NAME));
        }
        boolean full = buf.readBoolean();
        boolean side = buf.readBoolean();
        double pixel = buf.readDouble();
        int effects = buf.readVarInt();
        if (effects < 0 || effects > Anim.MAX) {
            throw new IllegalArgumentException("bad effect count " + effects);
        }
        List<Anim> anim = new ArrayList<>();
        for (int i = 0; i < effects; i++) {
            anim.add(new Anim(buf.readUtf(MAX_TYPE), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble()));
        }
        CustomLook.Material material = buf.readBoolean()
                ? new CustomLook.Material(buf.readDouble(), buf.readBoolean()) : null;
        int size = buf.readVarInt();
        if (size < CustomLook.MIN_SIZE || size > CustomLook.MAX_SIZE) {
            throw new IllegalArgumentException("bad pattern size " + size);
        }
        int[] rgb = new int[size * size];
        for (int i = 0; i < rgb.length; i++) {
            rgb[i] = buf.readUnsignedMedium();
        }
        int glass = buf.readUnsignedByte();
        int items = buf.readUnsignedByte();
        if (items > Inside.MAX) {
            throw new IllegalArgumentException("bad item count " + items);
        }
        List<Inside> inside = new ArrayList<>();
        for (int i = 0; i < items; i++) {
            inside.add(new Inside(buf.readUtf(Inside.MAX_ITEM), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readUtf(Inside.MAX_BONE), new Inside.Drift(buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble()),
                    buf.readBoolean() ? new Inside.Seated(buf.readUtf(Inside.MAX_BONE), buf.readDouble()) : null));
        }
        Picture.Head head = readHead(buf);
        Picture.Head far = readHead(buf);
        double lit = buf.readDouble();
        Map<Moment, Timeline> timelines = new EnumMap<>(Moment.class);
        for (Moment m : Moment.values()) {
            timelines.put(m, readTimeline(buf, m, lit));
        }
        Icon icon = readIcon(buf);
        return new CustomLookMessage(new CustomLook(look, names, full, side, pixel, anim, material, size, rgb, null,
                null, inside, glass, new Reactions(lit, timelines), icon), head, far);
    }

    @Override
    public Type<CustomLookMessage> type() {
        return TYPE;
    }
}
