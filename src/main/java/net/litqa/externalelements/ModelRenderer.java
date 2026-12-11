package net.litqa.externalelements;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import javax.imageio.ImageIO;

/**
 * Draws the isometric icon of a block from its blockstate, model and texture files.
 *
 * <p>A block icon in the Minecraft inventory is the block model seen from above and slightly to the front, so a single
 * texture never matches it. The renderer follows the model of the first blockstate variant, inherits the textures along
 * the parent chain, turns the elements into quads, projects them isometrically and paints them back to front. Parent
 * models of the game itself ({@code minecraft:block/cube_all} and friends) are not in the jar, so their geometry is
 * built here from the texture slots of the model.
 */
final class ModelRenderer {

    private static final Logger LOG = LogManager.getLogger("External Elements");

    private static final int SIZE = 128;
    private static final int TEXTURE_SIZE = 16;
    private static final double YAW = Math.toRadians(45);
    private static final double PITCH = Math.toRadians(30);

    /** Angles of the Minecraft face shading, so the icon has the depth of the game. */
    private static final Map<String, Float> SHADE = Map.of(
            "up", 1.0f, "down", 0.55f, "north", 0.8f, "south", 0.8f, "east", 0.65f, "west", 0.65f);

    private ModelRenderer() {
    }

    /** One textured, projected quad: four corners in model space and the texture rectangle they show. */
    private record Quad(double[][] corners, double u1, double v1, double u2, double v2, String texture,
                        String facing, double[] normal) {
    }

    private record Box(double[] from, double[] to, Map<String, String> textures, Map<String, double[]> uvs,
                       double[] rotation) {

        Box(double[] from, double[] to, Map<String, String> textures, double[] rotation) {
            this(from, to, textures, null, rotation);
        }
    }

    /**
     * Renders the icon of a block, following its blockstate.
     *
     * @return the rendered icon, or null when the block has no model the renderer understands
     */
    static BufferedImage renderBlock(JarFile jar, Map<String, JarEntry> entries, String namespace, String path,
                                     Map<String, BufferedImage> textures) {
        String blockstate = readText(jar, entries, "assets/" + namespace + "/blockstates/" + path + ".json");
        List<String> models = modelsOf(blockstate);
        if (models.isEmpty()) {
            models = List.of(namespace + ":block/" + path);
        }
        for (String model : models) {
            BufferedImage image = renderModel(jar, entries, namespace, model, textures);
            if (image != null) {
                return image;
            }
        }
        return null;
    }

    /**
     * Renders the icon of an item whose model is a block model, as it is the case for block items.
     *
     * @return the rendered icon, or null for the flat item sprites, which the caller draws on its own
     */
    static BufferedImage renderItem(JarFile jar, Map<String, JarEntry> entries, String namespace, String path,
                                    Map<String, BufferedImage> textures) {
        return renderModel(jar, entries, namespace, namespace + ":item/" + path, textures);
    }

    private static BufferedImage renderModel(JarFile jar, Map<String, JarEntry> entries, String namespace,
                                             String modelId, Map<String, BufferedImage> textures) {
        Map<String, String> textureSlots = new LinkedHashMap<>();
        List<Map<String, Object>> elements = null;
        String builtin = null;

        String current = modelId;
        for (int depth = 0; current != null && depth < 32; depth++) {
            String key = stripNamespace(current, namespace);
            Map<String, Object> model = TinyJson.object(TinyJson.parse(readModelText(jar, entries, namespace, key)));
            if (model.isEmpty()) {
                builtin = current;
                break;
            }
            for (Map.Entry<String, Object> slot : TinyJson.object(model.get("textures")).entrySet()) {
                textureSlots.putIfAbsent(slot.getKey(), TinyJson.string(slot.getValue()));
            }
            if (elements == null && model.get("elements") instanceof List<?>) {
                List<Map<String, Object>> parsed = new ArrayList<>();
                for (Object element : TinyJson.array(model.get("elements"))) {
                    parsed.add(TinyJson.object(element));
                }
                elements = parsed;
            }
            current = TinyJson.string(model.get("parent"));
        }

        List<Quad> quads = new ArrayList<>();
        if (elements != null) {
            for (Map<String, Object> element : elements) {
                addElement(quads, element, textureSlots, namespace);
            }
        }
        if (builtin != null) {
            for (Box box : builtinBoxes(builtin, textureSlots)) {
                addBox(quads, box, textureSlots, namespace);
            }
        }
        if (quads.isEmpty()) {
            return null;
        }
        return paint(jar, entries, quads, namespace, textures);
    }

    private static String readModelText(JarFile jar, Map<String, JarEntry> entries, String namespace, String model) {
        return readText(jar, entries, "assets/" + namespace + "/models/" + model + ".json");
    }

    private static String stripNamespace(String id, String namespace) {
        int colon = id.indexOf(':');
        if (colon < 0) {
            return id;
        }
        String prefix = id.substring(0, colon);
        if (!prefix.equals(namespace) && !prefix.equals("minecraft")) {
            return null;
        }
        return id.substring(colon + 1);
    }

    /** Reads the model of the first blockstate variant, and the first model of a multipart blockstate. */
    private static List<String> modelsOf(String blockstate) {
        List<String> models = new ArrayList<>();
        Map<String, Object> root = TinyJson.object(TinyJson.parse(blockstate));
        Map<String, Object> variants = TinyJson.object(root.get("variants"));
        for (Object variant : variants.values()) {
            Object first = variant instanceof List<?> list && !list.isEmpty() ? list.get(0) : variant;
            String model = TinyJson.string(TinyJson.object(first).get("model"));
            if (model != null) {
                models.add(model);
                break;
            }
        }
        if (models.isEmpty()) {
            for (Object part : TinyJson.array(root.get("multipart"))) {
                Object apply = TinyJson.object(part).get("apply");
                Object first = apply instanceof List<?> list && !list.isEmpty() ? list.get(0) : apply;
                String model = TinyJson.string(TinyJson.object(first).get("model"));
                if (model != null) {
                    models.add(model);
                    break;
                }
            }
        }
        return models;
    }

    private static void addElement(List<Quad> quads, Map<String, Object> element, Map<String, String> slots,
                                   String namespace) {
        List<Double> from = TinyJson.numbers(element.get("from"));
        List<Double> to = TinyJson.numbers(element.get("to"));
        if (from.size() < 3 || to.size() < 3) {
            return;
        }
        Map<String, String> textures = new LinkedHashMap<>();
        Map<String, double[]> uvs = new LinkedHashMap<>();
        for (Map.Entry<String, Object> face : TinyJson.object(element.get("faces")).entrySet()) {
            Map<String, Object> data = TinyJson.object(face.getValue());
            textures.put(face.getKey(), TinyJson.string(data.get("texture")));
            // Models may pin the texture area explicitly; only fall back to the automatic one when absent.
            List<Double> uv = TinyJson.numbers(data.get("uv"));
            if (uv.size() == 4) {
                uvs.put(face.getKey(), new double[]{uv.get(0), uv.get(1), uv.get(2), uv.get(3)});
            }
        }
        double[] rotation = rotationOf(element);
        Box box = new Box(new double[]{from.get(0), from.get(1), from.get(2)},
                new double[]{to.get(0), to.get(1), to.get(2)}, textures, uvs.isEmpty() ? null : uvs, rotation);
        addBox(quads, box, slots, namespace);
    }

    private static double[] rotationOf(Map<String, Object> element) {
        Map<String, Object> rotation = TinyJson.object(element.get("rotation"));
        if (rotation.isEmpty()) {
            return null;
        }
        String axis = TinyJson.string(rotation.get("axis"));
        List<Double> origin = TinyJson.numbers(rotation.get("origin"));
        double angle = TinyJson.number(rotation.get("angle"), 0);
        if (axis == null || origin.size() < 3 || angle == 0) {
            return null;
        }
        return new double[]{"x".equals(axis) ? 0 : "y".equals(axis) ? 1 : 2, Math.toRadians(angle),
                origin.get(0), origin.get(1), origin.get(2)};
    }

    private static void addBox(List<Quad> quads, Box box, Map<String, String> slots, String namespace) {
        double x1 = box.from()[0], y1 = box.from()[1], z1 = box.from()[2];
        double x2 = box.to()[0], y2 = box.to()[1], z2 = box.to()[2];
        addFace(quads, box, slots, namespace, "up", new double[][]{
                {x1, y2, z1}, {x2, y2, z1}, {x2, y2, z2}, {x1, y2, z2}});
        addFace(quads, box, slots, namespace, "down", new double[][]{
                {x1, y1, z1}, {x1, y1, z2}, {x2, y1, z2}, {x2, y1, z1}});
        addFace(quads, box, slots, namespace, "north", new double[][]{
                {x1, y2, z1}, {x2, y2, z1}, {x2, y1, z1}, {x1, y1, z1}});
        addFace(quads, box, slots, namespace, "south", new double[][]{
                {x2, y2, z2}, {x1, y2, z2}, {x1, y1, z2}, {x2, y1, z2}});
        addFace(quads, box, slots, namespace, "east", new double[][]{
                {x2, y2, z1}, {x2, y2, z2}, {x2, y1, z2}, {x2, y1, z1}});
        addFace(quads, box, slots, namespace, "west", new double[][]{
                {x1, y2, z2}, {x1, y2, z1}, {x1, y1, z1}, {x1, y1, z2}});
    }

    private static void addFace(List<Quad> quads, Box box, Map<String, String> slots, String namespace, String facing,
                                double[][] corners) {
        String reference = box.textures().get(facing);
        if (reference == null) {
            return;
        }
        String texture = resolveTexture(reference, slots, namespace, 0);
        if (texture == null) {
            return;
        }
        double[] explicit = box.uvs() == null ? null : box.uvs().get(facing);
        double[] uv = explicit != null ? explicit : autoUv(facing, box);
        double[][] rotated = rotate(corners, box.rotation());
        quads.add(new Quad(rotated, uv[0], uv[1], uv[2], uv[3], texture, facing,
                rotatedNormal(facing, box.rotation())));
    }

    private static double[] autoUv(String facing, Box box) {
        double x1 = box.from()[0], y1 = box.from()[1], z1 = box.from()[2];
        double x2 = box.to()[0], y2 = box.to()[1], z2 = box.to()[2];
        return switch (facing) {
            case "up", "down" -> new double[]{x1, z1, x2, z2};
            case "north", "south" -> new double[]{x1, TEXTURE_SIZE - y2, x2, TEXTURE_SIZE - y1};
            default -> new double[]{z1, TEXTURE_SIZE - y2, z2, TEXTURE_SIZE - y1};
        };
    }

    /** Outward normal of a face, rotated the same way the face corners are. */
    private static double[] rotatedNormal(String facing, double[] rotation) {
        double[] normal = switch (facing) {
            case "up" -> new double[]{0, 1, 0};
            case "down" -> new double[]{0, -1, 0};
            case "north" -> new double[]{0, 0, -1};
            case "south" -> new double[]{0, 0, 1};
            case "east" -> new double[]{1, 0, 0};
            default -> new double[]{-1, 0, 0};
        };
        if (rotation == null) {
            return normal;
        }
        double ox = rotation[2], oy = rotation[3], oz = rotation[4];
        double[][] rotated = rotate(new double[][]{
                {ox, oy, oz}, {ox + normal[0], oy + normal[1], oz + normal[2]}}, rotation);
        return new double[]{rotated[1][0] - rotated[0][0], rotated[1][1] - rotated[0][1],
                rotated[1][2] - rotated[0][2]};
    }

    private static double[][] rotate(double[][] corners, double[] rotation) {
        if (rotation == null) {
            return corners;
        }
        int axis = (int) rotation[0];
        double angle = rotation[1];
        double[] origin = {rotation[2], rotation[3], rotation[4]};
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);
        double[][] result = new double[corners.length][];
        for (int i = 0; i < corners.length; i++) {
            double[] point = {corners[i][0] - origin[0], corners[i][1] - origin[1], corners[i][2] - origin[2]};
            double[] rotated = switch (axis) {
                case 0 -> new double[]{point[0], point[1] * cos - point[2] * sin, point[1] * sin + point[2] * cos};
                case 1 -> new double[]{point[0] * cos + point[2] * sin, point[1], -point[0] * sin + point[2] * cos};
                default -> new double[]{point[0] * cos - point[1] * sin, point[0] * sin + point[1] * cos, point[2]};
            };
            result[i] = new double[]{rotated[0] + origin[0], rotated[1] + origin[1], rotated[2] + origin[2]};
        }
        return result;
    }

    /** Resolves {@code #slot} references down to {@code namespace:path} texture names. */
    private static String resolveTexture(String reference, Map<String, String> slots, String namespace, int depth) {
        if (reference == null || depth > 8) {
            return null;
        }
        if (reference.startsWith("#")) {
            return resolveTexture(slots.get(reference.substring(1)), slots, namespace, depth + 1);
        }
        return reference;
    }

    /** Geometry of the game's own parent models, which are not part of the jar. */
    private static List<Box> builtinBoxes(String parent, Map<String, String> slots) {
        String name = parent.contains(":") ? parent.substring(parent.indexOf(':') + 1) : parent;
        if (name.startsWith("item/")) {
            return List.of();
        }
        String key = name.startsWith("block/") ? name.substring("block/".length()) : name;
        if (key.startsWith("template_")) {
            key = key.substring("template_".length());
        }
        double[] air = {0, 0, 0};
        if (key.equals("air")) {
            return List.of();
        }
        if (key.equals("cross") || key.equals("tinted_cross") || key.equals("crop")) {
            String texture = slots.containsKey("cross") ? "#cross" : "#crop";
            double[] rotation = {1, Math.toRadians(45), 8, 8, 8};
            return List.of(
                    new Box(new double[]{0.8, 0, 8}, new double[]{15.2, 16, 8},
                            Map.of("north", texture, "south", texture), rotation),
                    new Box(new double[]{8, 0, 0.8}, new double[]{8, 16, 15.2},
                            Map.of("east", texture, "west", texture), rotation));
        }
        if (key.equals("slab")) {
            return List.of(column(0, 8, slots, "slab"));
        }
        if (key.equals("slab_top")) {
            return List.of(column(8, 16, slots, "slab"));
        }
        if (key.startsWith("stairs")) {
            return List.of(column(0, 8, slots, "stairs"), new Box(
                    new double[]{8, 8, 0}, new double[]{16, 16, 16},
                    sides("#top", "#top", "#side", "#side", "#side", "#side"), null));
        }
        if (key.equals("carpet")) {
            return List.of(flatBox(0, 1, "wool"));
        }
        if (key.startsWith("snow_height")) {
            return List.of(flatBox(0, 2, "texture"));
        }
        if (key.equals("fence_post")) {
            return List.of(new Box(new double[]{6, 0, 6}, new double[]{10, 16, 10},
                    all("#texture"), null));
        }
        if (key.equals("fence_side")) {
            return List.of(new Box(new double[]{7, 6, 0}, new double[]{9, 15, 6},
                    all("#texture"), null));
        }
        if (key.equals("fence_inventory") || key.equals("fence")) {
            return List.of(new Box(new double[]{6, 0, 6}, new double[]{10, 16, 10}, all("#texture"), null),
                    new Box(new double[]{7, 6, 0}, new double[]{9, 15, 6}, all("#texture"), null),
                    new Box(new double[]{7, 6, 10}, new double[]{9, 15, 16}, all("#texture"), null));
        }
        if (key.equals("wall_post")) {
            return List.of(new Box(new double[]{4, 0, 4}, new double[]{12, 16, 12}, all("#wall"), null));
        }
        if (key.equals("wall_side")) {
            return List.of(new Box(new double[]{5, 0, 0}, new double[]{11, 14, 8}, all("#wall"), null));
        }
        if (key.equals("wall_inventory") || key.equals("wall")) {
            return List.of(new Box(new double[]{4, 0, 4}, new double[]{12, 16, 12}, all("#wall"), null),
                    new Box(new double[]{5, 0, 0}, new double[]{11, 14, 8}, all("#wall"), null));
        }
        if (key.equals("torch") || key.equals("template_torch")) {
            String texture = slots.containsKey("torch") ? "#torch" : "#texture";
            return List.of(new Box(new double[]{7, 0, 7}, new double[]{9, 10, 9},
                    Map.of("up", texture, "down", texture, "north", texture, "south", texture, "east", texture,
                            "west", texture), null));
        }
        if (key.equals("pane_post")) {
            return List.of(new Box(new double[]{7, 0, 7}, new double[]{9, 16, 9}, all("#pane"), null));
        }
        if (key.equals("pane_side")) {
            return List.of(new Box(new double[]{7, 0, 0}, new double[]{9, 16, 7}, all("#pane"), null));
        }
        if (key.equals("button") || key.equals("button_inventory")) {
            return List.of(flatBox(2, 2, "texture"));
        }
        if (key.startsWith("pressure_plate")) {
            return List.of(flatBox(1, 1, "texture"));
        }
        if (key.equals("ladder")) {
            return List.of(new Box(new double[]{5, 0, 0}, new double[]{11, 16, 1}, all("#texture"), null));
        }
        if (key.equals("rail") || key.equals("flat_rail")) {
            return List.of(new Box(new double[]{0, 0, 0}, new double[]{16, 1, 16}, all("#texture"), null));
        }
        return List.of(cubeLike(key, slots));
    }

    /** A full cube, with the texture slots the given vanilla parent uses. */
    private static Box cubeLike(String key, Map<String, String> slots) {
        double[] from = {0, 0, 0};
        double[] to = {16, 16, 16};
        if (key.contains("cube_all") || key.contains("leaves") || key.equals("cube")) {
            return key.equals("cube")
                    ? new Box(from, to, sides("#up", "#down", "#north", "#south", "#east", "#west"), null)
                    : new Box(from, to, all("#all"), null);
        }
        if (key.contains("column")) {
            return new Box(from, to, sides("#end", "#end", "#side", "#side", "#side", "#side"), null);
        }
        if (key.contains("bottom_top")) {
            return new Box(from, to, sides("#top", "#bottom", "#side", "#side", "#side", "#side"), null);
        }
        if (key.contains("top")) {
            return new Box(from, to, sides("#top", "#top", "#side", "#side", "#side", "#side"), null);
        }
        if (key.contains("orientable") || key.contains("inner")) {
            return new Box(from, to, sides("#top", "#top", "#front", "#side", "#side", "#side"), null);
        }
        // Unknown parents, but the slots still tell which shape the mod meant.
        if (slots.containsKey("all")) {
            return new Box(from, to, all("#all"), null);
        }
        if (slots.containsKey("cross")) {
            return new Box(new double[]{0.8, 0, 8}, new double[]{15.2, 16, 8},
                    Map.of("north", "#cross", "south", "#cross"), null);
        }
        return new Box(from, to, sides("#top", "#bottom", "#side", "#side", "#side", "#side"), null);
    }

    private static Box column(double bottom, double top, Map<String, String> slots, String unused) {
        return new Box(new double[]{0, bottom, 0}, new double[]{16, top, 16},
                sides("#top", "#bottom", "#side", "#side", "#side", "#side"), null);
    }

    private static Box flatBox(double bottom, double height, String slot) {
        return new Box(new double[]{0, bottom, 0}, new double[]{16, bottom + height, 16}, all("#" + slot), null);
    }

    private static Map<String, String> all(String slot) {
        return sides(slot, slot, slot, slot, slot, slot);
    }

    private static Map<String, String> sides(String up, String down, String north, String south, String east,
                                             String west) {
        Map<String, String> faces = new LinkedHashMap<>();
        faces.put("up", up);
        faces.put("down", down);
        faces.put("north", north);
        faces.put("south", south);
        faces.put("east", east);
        faces.put("west", west);
        return faces;
    }

    private static BufferedImage paint(JarFile jar, Map<String, JarEntry> entries, List<Quad> quads,
                                       String namespace, Map<String, BufferedImage> textures) {
        BufferedImage image = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
        double cosYaw = Math.cos(YAW);
        double sinYaw = Math.sin(YAW);
        double cosPitch = Math.cos(PITCH);
        double sinPitch = Math.sin(PITCH);
        double[] view = {-sinYaw * cosPitch, -sinPitch, -cosYaw * cosPitch};

        List<double[][]> projected = new ArrayList<>();
        List<Double> depths = new ArrayList<>();
        List<Quad> visible = new ArrayList<>();
        double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE;
        double minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (Quad quad : quads) {
            double[] normal = quad.normal();
            if (normal[0] * view[0] + normal[1] * view[1] + normal[2] * view[2] >= 0) {
                continue;
            }
            double[][] screen = new double[4][];
            double depth = 0;
            for (int i = 0; i < 4; i++) {
                double x = quad.corners()[i][0];
                double y = quad.corners()[i][1];
                double z = quad.corners()[i][2];
                double x1 = x * cosYaw - z * sinYaw;
                double z1 = x * sinYaw + z * cosYaw;
                double sy = -(y * cosPitch - z1 * sinPitch);
                screen[i] = new double[]{x1, sy};
                depth += y * sinPitch + z1 * cosPitch;
                minX = Math.min(minX, x1);
                maxX = Math.max(maxX, x1);
                minY = Math.min(minY, sy);
                maxY = Math.max(maxY, sy);
            }
            projected.add(screen);
            depths.add(depth / 4);
            visible.add(quad);
        }
        if (visible.isEmpty()) {
            return image;
        }

        double width = Math.max(1e-6, maxX - minX);
        double height = Math.max(1e-6, maxY - minY);
        double scale = SIZE * 0.92 / Math.max(width, height);
        double offsetX = (SIZE - width * scale) / 2 - minX * scale;
        double offsetY = (SIZE - height * scale) / 2 - minY * scale;

        Integer[] order = new Integer[visible.size()];
        for (int i = 0; i < order.length; i++) {
            order[i] = i;
        }
        // Back to front: the largest camera distance is the face the camera looks through.
        Arrays.sort(order, Comparator.comparingDouble(i -> -depths.get(i)));

        int[] pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
        for (int index : order) {
            BufferedImage texture = texture(jar, entries, visible.get(index).texture(), namespace, textures);
            if (texture == null) {
                continue;
            }
            drawQuad(pixels, SIZE, SIZE, visible.get(index), projected.get(index), scale, offsetX, offsetY, texture);
        }
        return image;
    }

    /** Rasterises one textured quad with a nearest neighbour sampler, source over the existing pixels. */
    private static void drawQuad(int[] pixels, int width, int height, Quad quad, double[][] screen, double scale,
                                 double offsetX, double offsetY, BufferedImage texture) {
        double[] xs = new double[4];
        double[] ys = new double[4];
        for (int i = 0; i < 4; i++) {
            xs[i] = screen[i][0] * scale + offsetX;
            ys[i] = screen[i][1] * scale + offsetY;
        }
        double du = quad.u2() - quad.u1();
        double dv = quad.v2() - quad.v1();
        if (Math.abs(du) < 1e-6 || Math.abs(dv) < 1e-6) {
            return;
        }
        // Texture space maps to screen space as p = p0 + (u - u1) * a + (v - v1) * b.
        double ax = (xs[1] - xs[0]) / du;
        double ay = (ys[1] - ys[0]) / du;
        double bx = (xs[3] - xs[0]) / dv;
        double by = (ys[3] - ys[0]) / dv;
        double determinant = ax * by - ay * bx;
        if (Math.abs(determinant) < 1e-9) {
            return;
        }
        int left = Math.max(0, (int) Math.floor(minOf(xs)));
        int right = Math.min(width - 1, (int) Math.ceil(maxOf(xs)));
        int top = Math.max(0, (int) Math.floor(minOf(ys)));
        int bottom = Math.min(height - 1, (int) Math.ceil(maxOf(ys)));
        float shade = SHADE.getOrDefault(quad.facing(), 1.0f);
        int textureWidth = texture.getWidth();
        int textureHeight = texture.getHeight();
        for (int y = top; y <= bottom; y++) {
            double py = y + 0.5;
            for (int x = left; x <= right; x++) {
                double px = x + 0.5;
                if (!inside(xs, ys, px, py)) {
                    continue;
                }
                double dx = px - xs[0];
                double dy = py - ys[0];
                double u = quad.u1() + (dx * by - dy * bx) / determinant;
                double v = quad.v1() + (dy * ax - dx * ay) / determinant;
                int tx = (int) Math.floor(u / TEXTURE_SIZE * textureWidth);
                int ty = (int) Math.floor(v / TEXTURE_SIZE * textureHeight);
                if (tx < 0 || ty < 0 || tx >= textureWidth || ty >= textureHeight) {
                    continue;
                }
                int argb = texture.getRGB(tx, ty);
                int alpha = (argb >>> 24) & 0xFF;
                if (alpha == 0) {
                    continue;
                }
                int sourceRed = (int) (((argb >> 16) & 0xFF) * shade);
                int sourceGreen = (int) (((argb >> 8) & 0xFF) * shade);
                int sourceBlue = (int) ((argb & 0xFF) * shade);
                int target = y * width + x;
                int destination = pixels[target];
                int destinationAlpha = (destination >>> 24) & 0xFF;
                double sourceWeight = alpha / 255.0;
                double destinationWeight = destinationAlpha / 255.0 * (1 - sourceWeight);
                double outAlpha = sourceWeight + destinationWeight;
                if (outAlpha <= 0) {
                    continue;
                }
                int red = (int) ((sourceRed * sourceWeight + ((destination >> 16) & 0xFF) * destinationWeight)
                        / outAlpha);
                int green = (int) ((sourceGreen * sourceWeight + ((destination >> 8) & 0xFF) * destinationWeight)
                        / outAlpha);
                int blue = (int) ((sourceBlue * sourceWeight + (destination & 0xFF) * destinationWeight) / outAlpha);
                pixels[target] = ((int) Math.min(255, outAlpha * 255) << 24) | (red << 16) | (green << 8) | blue;
            }
        }
    }

    /** Point in quad test that does not care about the winding order of the corners. */
    private static boolean inside(double[] xs, double[] ys, double px, double py) {
        boolean positive = false;
        boolean negative = false;
        for (int i = 0; i < 4; i++) {
            int next = (i + 1) % 4;
            double cross = (xs[next] - xs[i]) * (py - ys[i]) - (ys[next] - ys[i]) * (px - xs[i]);
            if (cross > 1e-9) {
                positive = true;
            } else if (cross < -1e-9) {
                negative = true;
            }
            if (positive && negative) {
                return false;
            }
        }
        return true;
    }

    private static double minOf(double[] values) {
        double result = Double.MAX_VALUE;
        for (double value : values) {
            result = Math.min(result, value);
        }
        return result;
    }

    private static double maxOf(double[] values) {
        double result = -Double.MAX_VALUE;
        for (double value : values) {
            result = Math.max(result, value);
        }
        return result;
    }

    private static BufferedImage texture(JarFile jar, Map<String, JarEntry> entries, String reference,
                                         String namespace, Map<String, BufferedImage> cache) {
        if (reference == null) {
            return null;
        }
        BufferedImage cached = cache.get(reference);
        if (cached != null) {
            return cached;
        }
        String id = reference;
        int colon = id.indexOf(':');
        String owner = colon < 0 ? namespace : id.substring(0, colon);
        String path = colon < 0 ? id : id.substring(colon + 1);
        JarEntry entry = entries.get("assets/" + owner + "/textures/" + path + ".png");
        if (entry == null) {
            // A face painted with a texture of the game itself is not in the jar, so it comes from the game.
            if (colon < 0 || "minecraft".equals(owner)) {
                BufferedImage vanilla = VanillaTextures.get(path);
                if (vanilla != null) {
                    cache.put(reference, vanilla);
                }
                return vanilla;
            }
            return null;
        }
        try (InputStream input = jar.getInputStream(entry)) {
            BufferedImage texture = ImageIO.read(input);
            if (texture != null) {
                cache.put(reference, texture);
            }
            return texture;
        } catch (IOException | RuntimeException exception) {
            LOG.debug("Texture {} could not be read", reference, exception);
            return null;
        }
    }

    private static String readText(JarFile jar, Map<String, JarEntry> entries, String name) {
        JarEntry entry = entries.get(name);
        if (entry == null || entry.getSize() > 4L * 1024 * 1024) {
            return null;
        }
        try (InputStream input = jar.getInputStream(entry)) {
            return new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException exception) {
            LOG.debug("Entry {} could not be read", name, exception);
            return null;
        }
    }
}



