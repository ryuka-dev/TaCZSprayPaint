package io.github.ryukadev.taczspray.dev;

import com.tacz.guns.client.model.bedrock.BedrockCube;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.model.bedrock.BedrockPolygon;
import com.tacz.guns.client.model.bedrock.BedrockVertex;
import com.tacz.guns.client.model.bedrock.ModelRendererWrapper;
import io.github.ryukadev.taczspray.client.DrawnFaces;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Development: the faces of a model as TaCZ has loaded it, where they are when nothing moves, for {@link DrawnFaces}.
 * Read from what TaCZ draws and not from the model's file, which is what the mod works from.
 */
final class GunFaces {
    private GunFaces() {
    }

    /** @param parts the model's parts by their bones' names ({@code BedrockModelAccess}) */
    static List<DrawnFaces.Quad> of(Map<String, ModelRendererWrapper> parts) {
        Map<BedrockPart, String> bones = new IdentityHashMap<>();
        Set<BedrockPart> under = Collections.newSetFromMap(new IdentityHashMap<>());
        parts.forEach((bone, wrapper) -> {
            BedrockPart part = wrapper.getModelRenderer();
            if (part != null) {
                bones.put(part, bone);
                under.addAll(part.children);
            }
        });
        List<DrawnFaces.Quad> out = new ArrayList<>();
        bones.keySet().forEach(part -> {
            if (!under.contains(part)) {
                walk(part, null, new Matrix4f(), bones, out);
            }
        });
        return out;
    }

    /** A cube turned on its own is a part of its own in some releases, with no name: it moves with the bone it is in. */
    private static void walk(BedrockPart part, @Nullable String above, Matrix4f from, Map<BedrockPart, String> bones,
                             List<DrawnFaces.Quad> out) {
        String bone = bones.getOrDefault(part, above);
        Matrix4f pose = new Matrix4f(from).translate(part.x, part.y, part.z)
                .rotateZYX(part.getInitRotZ(), part.getInitRotY(), part.getInitRotX());
        for (BedrockCube cube : part.cubes) {
            for (BedrockPolygon face : polygons(cube)) {
                if (face == null || face.vertices.length != 4) {
                    continue;
                }
                double[] at = new double[12];
                double[] uv = new double[8];
                for (int i = 0; i < 4; i++) {
                    BedrockVertex v = face.vertices[i];
                    Vector3f p = pose.transformPosition(new Vector3f(v.pos));
                    at[i * 3] = p.x;
                    at[i * 3 + 1] = p.y;
                    at[i * 3 + 2] = p.z;
                    uv[i * 2] = v.u;
                    uv[i * 2 + 1] = v.v;
                }
                out.add(new DrawnFaces.Quad(bone, at, uv));
            }
        }
        for (BedrockPart child : part.children) {
            walk(child, bone, pose, bones, out);
        }
    }

    /** TaCZ keeps a cube's faces to itself; both kinds of cube have them under this name in every release. */
    private static BedrockPolygon[] polygons(BedrockCube cube) {
        try {
            Field f = cube.getClass().getDeclaredField("polygons");
            f.setAccessible(true);
            return (BedrockPolygon[]) f.get(cube);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("TaCZ's " + cube.getClass().getSimpleName() + " is not as it was", e);
        }
    }
}
