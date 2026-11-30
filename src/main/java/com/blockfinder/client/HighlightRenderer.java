package com.blockfinder.client;

import com.blockfinder.BlockFinder;
import com.blockfinder.BlockFinderConfig;
import com.blockfinder.search.EntitySearchManager;
import com.blockfinder.search.SearchManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

import java.util.List;

/**
 * Draws block outlines / shells and entity boxes, plus rank + distance labels.
 *
 * <p>Depth handling note: vanilla's "always" depth shard is a no-op — it assumes the caller
 * already disabled depth testing. So the x-ray batches explicitly call
 * {@link RenderSystem#disableDepthTest()} before flushing, and the solid ones re-enable it.</p>
 */
@Mod.EventBusSubscriber(modid = BlockFinder.MODID, value = Dist.CLIENT)
public final class HighlightRenderer {

    private static final RenderType FILL_XRAY = createFill("blockfinder_fill_xray", false);
    private static final RenderType FILL_SOLID = createFill("blockfinder_fill_solid", true);
    private static final RenderType LINES_XRAY = createLines("blockfinder_lines_xray", false);
    private static final RenderType LINES_SOLID = createLines("blockfinder_lines_solid", true);

    /** Labels get unreadable past this many; the nearest ones win. */
    private static final int LABEL_LIMIT = 28;

    private HighlightRenderer() {
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        if (!ClientEvents.areHighlightsVisible()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            return;
        }
        List<SearchManager.BlockHit> allBlocks = SearchManager.INSTANCE.getHighlights();
        List<SearchManager.BlockHit> blocks = allBlocks;
        List<EntitySearchManager.Hit> entities = EntitySearchManager.INSTANCE.getHits();
        List<EntitySearchManager.Hit> rawEntities = entities;
        Frustum frustum = event.getFrustum();
        if (frustum != null) {
            List<SearchManager.BlockHit> culledBlocks = new java.util.ArrayList<>(blocks.size());
            for (SearchManager.BlockHit hit : blocks) {
                if (frustum.isVisible(hit.box())) {
                    culledBlocks.add(hit);
                }
            }
            blocks = culledBlocks;
            List<EntitySearchManager.Hit> culledEntities = new java.util.ArrayList<>(entities.size());
            for (EntitySearchManager.Hit hit : entities) {
                if (frustum.isVisible(hit.box)) {
                    culledEntities.add(hit);
                }
            }
            entities = culledEntities;
        }



        AABB tracked = EntityTracker.INSTANCE.getBox();
        // Navigation still has to draw when every highlight is off screen, so use the raw lists.
        if (allBlocks.isEmpty() && rawEntities.isEmpty() && tracked == null) {
            return;
        }

        BlockFinderConfig config = BlockFinder.CONFIG;
        float[] blockColor = colorOf(config.colorRgb);
        float[] entityColor = colorOf(config.entityColorRgb);

        float phase = (minecraft.level.getGameTime() + event.getPartialTick()) * 0.11F;
        float pulse = 0.75F + 0.25F * (float) Math.sin(phase);

        Camera camera = event.getCamera();
        PoseStack pose = event.getPoseStack();
        Vec3 cameraPos = camera.getPosition();
        // Distance culling: everything past the configured range is skipped entirely.
        int renderDistance = Math.max(16, com.blockfinder.BlockFinder.CONFIG.renderDistance);
        double rangeSq = (double) renderDistance * renderDistance;
        List<SearchManager.BlockHit> rangedBlocks = new java.util.ArrayList<>(blocks.size());
        for (SearchManager.BlockHit hit : blocks) {
            BlockPos pos = hit.pos();
            double dx = pos.getX() + 0.5 - cameraPos.x;
            double dy = pos.getY() + 0.5 - cameraPos.y;
            double dz = pos.getZ() + 0.5 - cameraPos.z;
            if (dx * dx + dy * dy + dz * dz <= rangeSq) {
                rangedBlocks.add(hit);
            }
        }
        blocks = rangedBlocks;
        List<EntitySearchManager.Hit> rangedEntities = new java.util.ArrayList<>(entities.size());
        for (EntitySearchManager.Hit hit : entities) {
            double dx = (hit.box.minX + hit.box.maxX) / 2.0 - cameraPos.x;
            double dy = (hit.box.minY + hit.box.maxY) / 2.0 - cameraPos.y;
            double dz = (hit.box.minZ + hit.box.maxZ) / 2.0 - cameraPos.z;
            if (dx * dx + dy * dy + dz * dz <= rangeSq) {
                rangedEntities.add(hit);
            }
        }
        entities = rangedEntities;
        pose.pushPose();
        pose.translate(-cameraPos.x, -cameraPos.y, -cameraPos.z);

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();

        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();

        // ------------------------------------------------------------- blocks
        if (!blocks.isEmpty()) {
            if (config.filled) {
                RenderType fill = config.fillThroughWalls ? FILL_XRAY : FILL_SOLID;
                setDepth(config.fillThroughWalls);
                VertexConsumer consumer = buffers.getBuffer(fill);
                Matrix4f matrix = pose.last().pose();
                float alpha = (config.fillThroughWalls ? 0.30F : 0.22F) * pulse;
                int fillCount = Math.min(blocks.size(), 800);
                double fillRangeSq = rangeSq * 0.25;
                for (int i = 0; i < fillCount; i++) {
                    SearchManager.BlockHit hit = blocks.get(i);
                    BlockPos pos = hit.pos();
                    double dx = pos.getX() + 0.5 - cameraPos.x;
                    double dy = pos.getY() + 0.5 - cameraPos.y;
                    double dz = pos.getZ() + 0.5 - cameraPos.z;
                    if (dx * dx + dy * dy + dz * dz > fillRangeSq) {
                        continue;
                    }
                    colorTo(hit.color(), TMP_COLOR);
                    fillBlock(consumer, matrix, pos, TMP_COLOR[0], TMP_COLOR[1], TMP_COLOR[2], alpha);
                }
                buffers.endBatch(fill);
            }

            RenderType lines = config.lineThroughWalls ? LINES_XRAY : LINES_SOLID;
            setDepth(config.lineThroughWalls);
            VertexConsumer consumer = buffers.getBuffer(lines);
            RenderSystem.lineWidth(Math.max(1.0F, config.lineWidth));
            for (SearchManager.BlockHit hit : blocks) {
                colorTo(hit.color(), TMP_COLOR);
                LevelRenderer.renderLineBox(pose, consumer, hit.outline(),
                        TMP_COLOR[0], TMP_COLOR[1], TMP_COLOR[2], 1.0F);
            }
            buffers.endBatch(lines);
            RenderSystem.lineWidth(1.0F);

            // glLineWidth is ignored on core profiles, so thick outlines are drawn as ribbons
            // (only for the nearest ones, otherwise the vertex count explodes).
            if (config.lineWidth >= 1.5F) {
                RenderType thickType = config.lineThroughWalls ? FILL_XRAY : FILL_SOLID;
                setDepth(config.lineThroughWalls);
                VertexConsumer thick = buffers.getBuffer(thickType);
                Matrix4f matrix = pose.last().pose();
                float widthScale = config.lineWidth * 0.6F;
                int count = Math.min(blocks.size(), 250);
                for (int i = 0; i < count; i++) {
                    SearchManager.BlockHit hit = blocks.get(i);
                    colorTo(hit.color(), TMP_COLOR);
                    blockEdges(thick, matrix, hit.pos(), cameraPos, widthScale, TMP_COLOR, 0.9F);
                }
                buffers.endBatch(thickType);
            }
        }

        // ------------------------------------------------------------- beams
        if (config.beams && !blocks.isEmpty()) {
            setDepth(true);
            VertexConsumer beam = buffers.getBuffer(FILL_XRAY);
            Matrix4f matrix = pose.last().pose();
            int beams = Math.min(blocks.size(), 12);
            for (int i = 0; i < beams; i++) {
                SearchManager.BlockHit hit = blocks.get(i);
                BlockPos pos = hit.pos();
                Vec3 bottom = new Vec3(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5);
                Vec3 top = new Vec3(bottom.x, bottom.y + 20.0, bottom.z);
                colorTo(hit.color(), TMP_COLOR);
                ribbon(beam, matrix, bottom, top, cameraPos, 2.5F, 0.45F, TMP_COLOR);
            }
            buffers.endBatch(FILL_XRAY);
        }

        // --------------------------------------------------------------- entities
        if (!entities.isEmpty()) {
            RenderType entityFill = config.fillThroughWalls ? FILL_XRAY : FILL_SOLID;
            setDepth(config.fillThroughWalls);
            VertexConsumer consumer = buffers.getBuffer(entityFill);
            Matrix4f matrix = pose.last().pose();
            for (EntitySearchManager.Hit hit : entities) {
                colorTo(hit.color, TMP_COLOR);
                fillBox(consumer, matrix, hit.box, TMP_COLOR[0], TMP_COLOR[1], TMP_COLOR[2], 0.26F * pulse);
            }
            buffers.endBatch(entityFill);

            RenderType entityLines = config.lineThroughWalls ? LINES_XRAY : LINES_SOLID;
            setDepth(config.lineThroughWalls);
            VertexConsumer lineConsumer = buffers.getBuffer(entityLines);
            for (EntitySearchManager.Hit hit : entities) {
                colorTo(hit.color, TMP_COLOR);
                LevelRenderer.renderLineBox(pose, lineConsumer, hit.box,
                        TMP_COLOR[0], TMP_COLOR[1], TMP_COLOR[2], 1.0F);
            }
            buffers.endBatch(entityLines);
        }

        // ----------------------------------------------------------- navigation
        // 0 = off, 1 = straight to the nearest target, 2 = elbow (horizontal, then vertical).
        if (config.navMode > 0 && !allBlocks.isEmpty()) {
            setDepth(true);
            VertexConsumer consumer = buffers.getBuffer(FILL_XRAY);
            // Start at the feet so the line does not sit in the middle of the view.
            Vec3 start = minecraft.player.position().add(0.0, 0.15, 0.0);
            // Always guide to the true nearest target, even when it is behind the camera or out of range.
            SearchManager.BlockHit nearest = allBlocks.get(0);
            BlockPos pos = nearest.pos();
            colorTo(nearest.color(), TMP_COLOR);
            Vec3 target = new Vec3(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
            Matrix4f matrix = pose.last().pose();
            if (config.navMode == 1) {
                ribbon(consumer, matrix, start, target, cameraPos, config.navWidth, 0.6F, TMP_COLOR);
            } else {
                Vec3 elbow = new Vec3(target.x, start.y, target.z);
                ribbon(consumer, matrix, start, elbow, cameraPos, config.navWidth, 0.5F, TMP_COLOR);
                ribbon(consumer, matrix, elbow, target, cameraPos, config.navWidth, 0.6F, TMP_COLOR);
            }
            buffers.endBatch(FILL_XRAY);
        }

        // --------------------------------------------------------- tracked entity
        if (tracked != null) {
            setDepth(true);
            VertexConsumer fill = buffers.getBuffer(FILL_XRAY);
            fillBox(fill, pose.last().pose(), tracked, 0.35F, 0.88F, 1.0F, 0.22F);
            buffers.endBatch(FILL_XRAY);
            VertexConsumer lines = buffers.getBuffer(LINES_XRAY);
            LevelRenderer.renderLineBox(pose, lines, tracked.inflate(0.01), 0.35F, 0.88F, 1.0F, 1.0F);
            buffers.endBatch(LINES_XRAY);
        }

        // ------------------------------------------------------------- labels
        if (config.showRank || config.showDistance || config.showBlockName || config.showEntityName) {
            drawLabels(pose, buffers, minecraft.font, camera.rotation(), cameraPos, blocks, entities, config);
            buffers.endBatch();
        }
        if (tracked != null) {
            String text = "◎ " + EntityTracker.INSTANCE.getName() + "  "
                    + Math.round(EntityTracker.INSTANCE.getDistance()) + "m";
            double x = (tracked.minX + tracked.maxX) / 2.0;
            double y = tracked.maxY + 0.55;
            double z = (tracked.minZ + tracked.maxZ) / 2.0;
            drawText(pose, buffers, minecraft.font, camera.rotation(), text, x, y, z,
                    0xCC66E0FF, scaleFor(cameraPos, x, y, z) * config.labelScale);
            buffers.endBatch();
        }

        RenderSystem.enableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        pose.popPose();
    }

    private static void setDepth(boolean xray) {
        if (xray) {
            RenderSystem.disableDepthTest();
        } else {
            RenderSystem.enableDepthTest();
        }
    }

    private static final java.util.Map<net.minecraft.world.level.block.Block, String> BLOCK_NAMES =
            new java.util.HashMap<>();

    /** Name lookup allocates a Component each call; cache it per block. */
    private static String blockName(net.minecraft.world.level.block.Block block) {
        String cached = BLOCK_NAMES.get(block);
        if (cached == null) {
            cached = block.getName().getString();
            BLOCK_NAMES.put(block, cached);
        }
        return cached;
    }

    /** Scratch colour reused by the hot render loops; never keep a reference to it. */
    private static final float[] TMP_COLOR = new float[3];

    /** Writes the colour into an existing array so the per-block loops do not allocate. */
    private static void colorTo(int rgb, float[] out) {
        out[0] = ((rgb >> 16) & 0xFF) / 255.0F;
        out[1] = ((rgb >> 8) & 0xFF) / 255.0F;
        out[2] = (rgb & 0xFF) / 255.0F;
    }

    private static float[] colorOf(int rgb) {
        return new float[]{
                ((rgb >> 16) & 0xFF) / 255.0F,
                ((rgb >> 8) & 0xFF) / 255.0F,
                (rgb & 0xFF) / 255.0F
        };
    }

    /** All twelve cube edges as ribbons, used when the user asks for thicker outlines. */
    private static void blockEdges(VertexConsumer consumer, Matrix4f matrix, BlockPos pos, Vec3 camera,
                                   float widthScale, float[] color, float alpha) {
        double x0 = pos.getX() + 0.01;
        double y0 = pos.getY() + 0.01;
        double z0 = pos.getZ() + 0.01;
        double x1 = pos.getX() + 0.99;
        double y1 = pos.getY() + 0.99;
        double z1 = pos.getZ() + 0.99;

        ribbon(consumer, matrix, new Vec3(x0, y0, z0), new Vec3(x0, y1, z0), camera, widthScale, alpha, color);
        ribbon(consumer, matrix, new Vec3(x1, y0, z0), new Vec3(x1, y1, z0), camera, widthScale, alpha, color);
        ribbon(consumer, matrix, new Vec3(x0, y0, z1), new Vec3(x0, y1, z1), camera, widthScale, alpha, color);
        ribbon(consumer, matrix, new Vec3(x1, y0, z1), new Vec3(x1, y1, z1), camera, widthScale, alpha, color);

        ribbon(consumer, matrix, new Vec3(x0, y0, z0), new Vec3(x1, y0, z0), camera, widthScale, alpha, color);
        ribbon(consumer, matrix, new Vec3(x1, y0, z0), new Vec3(x1, y0, z1), camera, widthScale, alpha, color);
        ribbon(consumer, matrix, new Vec3(x1, y0, z1), new Vec3(x0, y0, z1), camera, widthScale, alpha, color);
        ribbon(consumer, matrix, new Vec3(x0, y0, z1), new Vec3(x0, y0, z0), camera, widthScale, alpha, color);

        ribbon(consumer, matrix, new Vec3(x0, y1, z0), new Vec3(x1, y1, z0), camera, widthScale, alpha, color);
        ribbon(consumer, matrix, new Vec3(x1, y1, z0), new Vec3(x1, y1, z1), camera, widthScale, alpha, color);
        ribbon(consumer, matrix, new Vec3(x1, y1, z1), new Vec3(x0, y1, z1), camera, widthScale, alpha, color);
        ribbon(consumer, matrix, new Vec3(x0, y1, z1), new Vec3(x0, y1, z0), camera, widthScale, alpha, color);
    }
    /** Camera-facing ribbon between two points; width follows the distance so it stays readable. */
    private static void ribbon(VertexConsumer consumer, Matrix4f matrix, Vec3 from, Vec3 to, Vec3 camera,
                               float widthScale, float alpha, float[] color) {
        Vec3 delta = to.subtract(from);
        double length = delta.length();
        if (length < 1.0E-4) {
            return;
        }
        Vec3 direction = delta.scale(1.0 / length);
        Vec3 middle = from.add(to).scale(0.5);
        Vec3 side = direction.cross(camera.subtract(middle));
        if (side.lengthSqr() < 1.0E-8) {
            side = direction.cross(new Vec3(0.0, 1.0, 0.0));
        }
        if (side.lengthSqr() < 1.0E-8) {
            return;
        }
        side = side.normalize();
        double distance = camera.distanceTo(middle);
        float half = (float) Math.max(0.015, 0.0035 * distance * widthScale);
        Vec3 a = from.add(side.scale(half));
        Vec3 b = from.subtract(side.scale(half));
        Vec3 c = to.subtract(side.scale(half));
        Vec3 d = to.add(side.scale(half));
        vertex(consumer, matrix, a, color, alpha);
        vertex(consumer, matrix, b, color, alpha);
        vertex(consumer, matrix, c, color, alpha);
        vertex(consumer, matrix, d, color, alpha);
        vertex(consumer, matrix, d, color, alpha);
        vertex(consumer, matrix, c, color, alpha);
        vertex(consumer, matrix, b, color, alpha);
        vertex(consumer, matrix, a, color, alpha);
    }

    private static void vertex(VertexConsumer consumer, Matrix4f matrix, Vec3 position, float[] color, float alpha) {
        consumer.vertex(matrix, (float) position.x, (float) position.y, (float) position.z)
                .color(color[0], color[1], color[2], alpha)
                .endVertex();
    }

    // -------------------------------------------------------------------- labels

    private static void drawLabels(PoseStack pose, MultiBufferSource buffers, Font font, Quaternionf rotation,
                                   Vec3 cameraPos, List<SearchManager.BlockHit> blocks, List<EntitySearchManager.Hit> entities,
                                   BlockFinderConfig config) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            return;
        }
        Vec3 eye = minecraft.player.position();

        int blockLabels = Math.min(blocks.size(), LABEL_LIMIT);
        for (int i = 0; i < blockLabels; i++) {
            SearchManager.BlockHit hit = blocks.get(i);
            BlockPos pos = hit.pos();
            double x = pos.getX() + 0.5;
            double y = pos.getY() + 1.35;
            double z = pos.getZ() + 0.5;
            double distance = Math.sqrt(eye.distanceToSqr(x, y, z));
            String name = config.showBlockName
                    ? blockName(minecraft.level.getBlockState(pos).getBlock())
                    : null;
            String text = label(config, i, distance, name);
            if (text.isEmpty()) {
                continue;
            }
            drawText(pose, buffers, font, rotation, text, x, y, z, 0xFF000000 | hit.color(),
                    scaleFor(cameraPos, x, y, z) * config.labelScale);
        }

        int entityLabels = Math.min(entities.size(), LABEL_LIMIT);
        for (int i = 0; i < entityLabels; i++) {
            EntitySearchManager.Hit hit = entities.get(i);
            double distance = Math.sqrt(hit.distanceSq);
            String text = label(config, i, distance, config.showEntityName ? hit.name : null);
            if (text.isEmpty()) {
                continue;
            }
            AABB box = hit.box;
            double x = (box.minX + box.maxX) / 2.0;
            double y = box.maxY + 0.55;
            double z = (box.minZ + box.maxZ) / 2.0;
            drawText(pose, buffers, font, rotation, text, x, y, z, 0xFF000000 | hit.color,
                    scaleFor(cameraPos, x, y, z) * config.labelScale);
        }
    }

    /**
     * Labels keep a constant size on screen: the world scale grows with the distance to the
     * camera, which cancels the perspective shrink.
     */
    private static float scaleFor(Vec3 cameraPos, double x, double y, double z) {
        double distance = cameraPos.distanceTo(new Vec3(x, y, z));
        float scale = (float) (distance * 0.0125);
        return Math.max(0.005F, Math.min(4.0F, scale));
    }

    private static String label(BlockFinderConfig config, int index, double distance, String name) {
        StringBuilder builder = new StringBuilder();
        if (config.showRank) {
            builder.append('#').append(index + 1);
        }
        if (name != null && !name.isEmpty()) {
            if (builder.length() > 0) {
                builder.append(' ');
            }
            builder.append(name);
        }
        if (config.showDistance) {
            if (builder.length() > 0) {
                builder.append(' ');
            }
            builder.append(Math.round(distance)).append('m');
        }
        return builder.toString();
    }

    private static void drawText(PoseStack pose, MultiBufferSource buffers, Font font, Quaternionf rotation,
                                 String text, double x, double y, double z, int color, float scale) {
        pose.pushPose();
        pose.translate(x, y, z);
        pose.mulPose(rotation);
        pose.scale(-scale, -scale, scale);
        font.drawInBatch(text, -font.width(text) / 2.0F, 0.0F, color, true, pose.last().pose(),
                buffers, Font.DisplayMode.SEE_THROUGH, 0, 0xF000F0);
        pose.popPose();
    }

    // -------------------------------------------------------------------- shapes

    /** Six faces, emitted twice with opposite winding so culling can never hide them. */
    private static void fillBlock(VertexConsumer consumer, Matrix4f matrix, BlockPos pos,
                                  float red, float green, float blue, float alpha) {
        float x0 = pos.getX() + 0.002F;
        float y0 = pos.getY() + 0.002F;
        float z0 = pos.getZ() + 0.002F;
        float x1 = pos.getX() + 0.998F;
        float y1 = pos.getY() + 0.998F;
        float z1 = pos.getZ() + 0.998F;

        quad(consumer, matrix, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, red, green, blue, alpha);
        quad(consumer, matrix, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, red, green, blue, alpha);
        quad(consumer, matrix, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0, red, green, blue, alpha);
        quad(consumer, matrix, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, red, green, blue, alpha);
        quad(consumer, matrix, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, red, green, blue, alpha);
        quad(consumer, matrix, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1, red, green, blue, alpha);

        quad(consumer, matrix, x0, y0, z1, x1, y0, z1, x1, y0, z0, x0, y0, z0, red, green, blue, alpha);
        quad(consumer, matrix, x1, y1, z0, x1, y1, z1, x0, y1, z1, x0, y1, z0, red, green, blue, alpha);
        quad(consumer, matrix, x1, y0, z0, x1, y1, z0, x0, y1, z0, x0, y0, z0, red, green, blue, alpha);
        quad(consumer, matrix, x0, y1, z1, x1, y1, z1, x1, y0, z1, x0, y0, z1, red, green, blue, alpha);
        quad(consumer, matrix, x0, y1, z0, x0, y1, z1, x0, y0, z1, x0, y0, z0, red, green, blue, alpha);
        quad(consumer, matrix, x1, y0, z1, x1, y1, z1, x1, y1, z0, x1, y0, z0, red, green, blue, alpha);
    }

    private static void fillBox(VertexConsumer consumer, Matrix4f matrix, AABB box,
                                float red, float green, float blue, float alpha) {
        float x0 = (float) box.minX;
        float y0 = (float) box.minY;
        float z0 = (float) box.minZ;
        float x1 = (float) box.maxX;
        float y1 = (float) box.maxY;
        float z1 = (float) box.maxZ;

        quad(consumer, matrix, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, red, green, blue, alpha);
        quad(consumer, matrix, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, red, green, blue, alpha);
        quad(consumer, matrix, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0, red, green, blue, alpha);
        quad(consumer, matrix, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, red, green, blue, alpha);
        quad(consumer, matrix, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, red, green, blue, alpha);
        quad(consumer, matrix, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1, red, green, blue, alpha);

        quad(consumer, matrix, x0, y0, z1, x1, y0, z1, x1, y0, z0, x0, y0, z0, red, green, blue, alpha);
        quad(consumer, matrix, x1, y1, z0, x1, y1, z1, x0, y1, z1, x0, y1, z0, red, green, blue, alpha);
        quad(consumer, matrix, x1, y0, z0, x1, y1, z0, x0, y1, z0, x0, y0, z0, red, green, blue, alpha);
        quad(consumer, matrix, x0, y1, z1, x1, y1, z1, x1, y0, z1, x0, y0, z1, red, green, blue, alpha);
        quad(consumer, matrix, x0, y1, z0, x0, y1, z1, x0, y0, z1, x0, y0, z0, red, green, blue, alpha);
        quad(consumer, matrix, x1, y0, z1, x1, y1, z1, x1, y1, z0, x1, y0, z0, red, green, blue, alpha);
    }

    private static void quad(VertexConsumer consumer, Matrix4f matrix,
                             float x0, float y0, float z0, float x1, float y1, float z1,
                             float x2, float y2, float z2, float x3, float y3, float z3,
                             float red, float green, float blue, float alpha) {
        consumer.vertex(matrix, x0, y0, z0).color(red, green, blue, alpha).endVertex();
        consumer.vertex(matrix, x1, y1, z1).color(red, green, blue, alpha).endVertex();
        consumer.vertex(matrix, x2, y2, z2).color(red, green, blue, alpha).endVertex();
        consumer.vertex(matrix, x3, y3, z3).color(red, green, blue, alpha).endVertex();
    }

    // --------------------------------------------------------- render types

    private static RenderType createFill(String name, boolean depthTest) {
        return RenderType.create(name,
                DefaultVertexFormat.POSITION_COLOR,
                VertexFormat.Mode.QUADS,
                2097152,
                false,
                true,
                RenderType.CompositeState.builder()
                        .setShaderState(new RenderStateShard.ShaderStateShard(GameRenderer::getPositionColorShader))
                        .setTransparencyState(new RenderStateShard.TransparencyStateShard(name + "_translucent",
                                () -> {
                                    RenderSystem.enableBlend();
                                    RenderSystem.defaultBlendFunc();
                                },
                                () -> RenderSystem.disableBlend()))
                        .setCullState(new RenderStateShard.CullStateShard(false))
                        .setDepthTestState(depthTestState(depthTest))
                        .setWriteMaskState(new RenderStateShard.WriteMaskStateShard(true, false))
                        .setLightmapState(new RenderStateShard.LightmapStateShard(false))
                        .createCompositeState(false));
    }

    private static RenderType createLines(String name, boolean depthTest) {
        return RenderType.create(name,
                DefaultVertexFormat.POSITION_COLOR_NORMAL,
                VertexFormat.Mode.LINES,
                2097152,
                false,
                true,
                RenderType.CompositeState.builder()
                        .setShaderState(new RenderStateShard.ShaderStateShard(GameRenderer::getRendertypeLinesShader))
                        .setTransparencyState(new RenderStateShard.TransparencyStateShard(name + "_translucent",
                                () -> {
                                    RenderSystem.enableBlend();
                                    RenderSystem.defaultBlendFunc();
                                },
                                () -> RenderSystem.disableBlend()))
                        .setCullState(new RenderStateShard.CullStateShard(false))
                        .setDepthTestState(depthTestState(depthTest))
                        .setWriteMaskState(new RenderStateShard.WriteMaskStateShard(true, false))
                        .setLightmapState(new RenderStateShard.LightmapStateShard(false))
                        .createCompositeState(false));
    }

    private static RenderStateShard.DepthTestStateShard depthTestState(boolean depthTest) {
        return new RenderStateShard.DepthTestStateShard(depthTest ? "<=" : "always", depthTest ? 515 : 519);
    }
}
