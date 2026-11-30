package dev.relaylyrics.client.ui;

import dev.relaylyrics.client.music.LyricsEffectCache;
import dev.relaylyrics.client.music.LyricsEffectRaster;
import dev.relaylyrics.client.music.PlatformTextures;
import dev.relaylyrics.client.music.WorldLyricsSpatial.Vector;
import dev.relaylyrics.client.studio.StudioPlacementDebug;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.joml.Matrix4f;

import java.util.ArrayDeque;

/** Cached, hollow strokes for the front face of the world lyrics. */
final class WorldLyricsOutline {
    private static final ArrayDeque<Integer> FREE_SLOTS = new ArrayDeque<>();
    private static int nextSlot;
    private static boolean enabled;
    private static Identifier decorationTexture;
    private static RenderLayer decorationLayer;
    private static Identifier particleAtlasTexture;
    private static RenderLayer particleAtlasLayer;
    private static RenderLayer particleAtlasSeeThroughLayer;
    private static final LyricsEffectCache<OutlineKey, Texture> CACHE = new LyricsEffectCache<>(
            key -> {
                var mask = LyricsGlyphRasterizer.capture(key.text());
                return mask == null ? null : LyricsEffectRaster.outline(mask, key.square(), key.widthTenths() / 100.0);
            },
            mask -> {
                int slot = FREE_SLOTS.isEmpty() ? nextSlot++ : FREE_SLOTS.removeFirst();
                Identifier id = PlatformTextures.registerEffectMask("world_lyric_outline_" + slot, mask);
                return new Texture(id, WorldOutlineLayer.create(id), slot);
            },
            texture -> {
                PlatformTextures.releaseEffectMask(texture.id());
                FREE_SLOTS.addLast(texture.slot());
            },
            8 * 1024 * 1024);

    private WorldLyricsOutline() { }

    static void clear() {
        CACHE.clear();
        if (decorationTexture != null) PlatformTextures.releaseEffectMask(decorationTexture);
        if (particleAtlasTexture != null) PlatformTextures.releaseEffectMask(particleAtlasTexture);
        decorationTexture = null;
        decorationLayer = null;
        particleAtlasTexture = null;
        particleAtlasLayer = null;
        particleAtlasSeeThroughLayer = null;
        seeThroughDecorationLayer = null;
    }

    static void tick(boolean active) {
        if (enabled && !active) clear();
        enabled = active;
        CACHE.tick();
    }

    static boolean draw(Text text, Matrix4f matrix, VertexConsumerProvider buffers, float x, int rgb, double opacity, boolean square) {
        return draw(text, matrix, buffers, x, rgb, opacity, square, 0.85, false);
    }

    static boolean draw(Text text, Matrix4f matrix, VertexConsumerProvider buffers, float x, int rgb, double opacity, boolean square, double widthUnits, boolean seeThrough) {
        int alpha = (int) Math.round(255 * Math.clamp(opacity, 0, 1));
        if (alpha < 4) return false;
        int widthTenths = (int) Math.clamp(Math.round(widthUnits * 100.0), 10, 600);
        var surface = CACHE.requestExact(new OutlineKey(text, square, widthTenths), 0);
        if (surface == null) return false;

        var mask = surface.mask();
        float left = x + (float) mask.left(), top = (float) mask.top();
        float right = left + (float) (mask.width() / mask.pixelsPerUnit());
        float bottom = top + (float) (mask.height() / mask.pixelsPerUnit());
        int color = alpha << 24 | rgb;
        var vertices = buffers.getBuffer(seeThrough ? WorldOutlineLayer.seeThrough(surface.texture().id()) : surface.texture().layer());
        vertices.vertex(matrix, left, bottom, -.20f).color(color).texture(0, 1).light(LightmapTextureManager.MAX_LIGHT_COORDINATE);
        vertices.vertex(matrix, right, bottom, -.20f).color(color).texture(1, 1).light(LightmapTextureManager.MAX_LIGHT_COORDINATE);
        vertices.vertex(matrix, right, top, -.20f).color(color).texture(1, 0).light(LightmapTextureManager.MAX_LIGHT_COORDINATE);
        vertices.vertex(matrix, left, top, -.20f).color(color).texture(0, 0).light(LightmapTextureManager.MAX_LIGHT_COORDINATE);
        return true;
    }

    static void drawDecorations(dev.relaylyrics.client.studio.graphics.GraphicElements.ElementVisuals visuals,
                                Matrix4f matrix, VertexConsumerProvider buffers, double wordWidth,
                                double fontHeight, double opacity) {
        var background = visuals.background();
        if (background == null && visuals.shapes().isEmpty()) return;
        if (decorationLayer == null) {
            decorationTexture = PlatformTextures.registerEffectMask("world_lyric_decoration",
                    new LyricsEffectRaster.Mask(1, 1, 0, 0, 1, new byte[] { (byte) 255 }));
            decorationLayer = WorldOutlineLayer.create(decorationTexture);
        }
        var vertices = buffers.getBuffer(decorationLayer);
        if (background != null) {
            float halfWidth = (float) (wordWidth * 0.5 + background.paddingX() * fontHeight);
            float padding = (float) (background.paddingY() * fontHeight);
            int color = color(background.color(), opacity * background.opacity());
            quad(matrix, vertices, -halfWidth, -padding, halfWidth, (float) fontHeight + padding, -.075f, color);
        }
        for (var shape : visuals.shapes()) {
            float cx = (float) (shape.offsetX() * fontHeight);
            float cy = (float) ((0.5 - shape.offsetY()) * fontHeight);
            float w = (float) (shape.width() * fontHeight * 0.5);
            float h = (float) (shape.height() * fontHeight * 0.5);
            int argb = color(shape.fillColor(), opacity * shape.opacity());
            if (shape.kind().name().equals("CIRCLE") || shape.kind().name().equals("POLYGON")) {
                int sides = shape.kind().name().equals("CIRCLE") ? 20 : shape.sides();
                for (int i = 0; i < sides; i++) {
                    double a = i * 2 * Math.PI / sides, b = (i + 1) * 2 * Math.PI / sides;
                    vertex(matrix, vertices, cx, cy, -.0625f, argb);
                    vertex(matrix, vertices, cx + (float) Math.cos(b) * w, cy + (float) Math.sin(b) * h, -.0625f, argb);
                    vertex(matrix, vertices, cx + (float) Math.cos(a) * w, cy + (float) Math.sin(a) * h, -.0625f, argb);
                    vertex(matrix, vertices, cx, cy, -.0625f, argb);
                }
            } else {
                quad(matrix, vertices, cx - w, cy - h, cx + w, cy + h, -.0625f, argb);
            }
        }
    }

    /** Small local impact accents in a horizontal XZ plane. */
    static void drawGroundImpact(Matrix4f matrix, VertexConsumerProvider buffers, double impact,
                                 double size, int particles, int waveSegments) {
        particles=Math.clamp(particles,0,8); waveSegments=Math.clamp(waveSegments,0,20);
        if(impact<=.02 || particles==0 && waveSegments==0) return;
        if(decorationLayer==null) {
            decorationTexture=PlatformTextures.registerEffectMask("world_lyric_decoration",
                    new LyricsEffectRaster.Mask(1,1,0,0,1,new byte[]{(byte)255}));
            decorationLayer=WorldOutlineLayer.create(decorationTexture);
        }
        var v=buffers.getBuffer(decorationLayer);
        double t=1-Math.cbrt(Math.clamp(impact,0,1));
        double radius=size*(.45+1.65*t);
        int argb=color(0xEEE2FF,impact*.55);
        for(int i=0;i<waveSegments;i++) {
            double a=i*2*Math.PI/waveSegments,b=(i+1)*2*Math.PI/waveSegments,r0=Math.max(.01,radius-.035);
            vertex(matrix,v,(float)(Math.cos(a)*r0),0,(float)(Math.sin(a)*r0),argb);
            vertex(matrix,v,(float)(Math.cos(b)*r0),0,(float)(Math.sin(b)*r0),argb);
            vertex(matrix,v,(float)(Math.cos(b)*radius),0,(float)(Math.sin(b)*radius),argb);
            vertex(matrix,v,(float)(Math.cos(a)*radius),0,(float)(Math.sin(a)*radius),argb);
        }
        for(int i=0;i<particles;i++) {
            double a=i*2*Math.PI/particles+.27, r=radius*(.65+(i%3)*.13);
            float x=(float)(Math.cos(a)*r), z=(float)(Math.sin(a)*r), y=(float)(size*.75*Math.sin(t*Math.PI));
            float q=(float)(.018+size*.035);
            quad(matrix,v,x-q,y-q,x+q,y+q,z,argb);
            quad(matrix,v,x+q,y-q,x-q,y+q,z,argb);
        }
    }

    private static RenderLayer seeThroughDecorationLayer;

    /** Batched camera-facing quad renderer for {@link dev.relaylyrics.client.studio.particles.CustomParticlePool}. */
    static void drawCustomParticles(Matrix4f matrix, VertexConsumerProvider buffers,
                                    dev.relaylyrics.client.studio.particles.CustomParticlePool pool,
                                    Vector camera, Vector right, Vector up) {
        if (pool == null || pool.activeCount() <= 0) return;
        if (particleAtlasLayer == null) {
            particleAtlasTexture = PlatformTextures.registerEffectMask("world_lyric_particle_atlas", buildParticleAtlasMask());
            particleAtlasLayer = WorldOutlineLayer.create(particleAtlasTexture);
            particleAtlasSeeThroughLayer = WorldOutlineLayer.seeThrough(particleAtlasTexture);
        }
        boolean[] hasPass = new boolean[2];
        pool.forEachActive((px, py, pz, size, rotDeg, alpha, rgb, spriteId, isSeeThrough) -> {
            if (alpha > 0.01 && size > 0.002 && Double.isFinite(px) && Double.isFinite(py) && Double.isFinite(pz)) {
                hasPass[isSeeThrough ? 1 : 0] = true;
            }
        });
        if (hasPass[0]) {
            drawParticlePass(matrix, buffers.getBuffer(particleAtlasLayer), pool, camera, right, up, false);
        }
        if (hasPass[1]) {
            drawParticlePass(matrix, buffers.getBuffer(particleAtlasSeeThroughLayer), pool, camera, right, up, true);
        }
    }

    private static void drawParticlePass(Matrix4f matrix, net.minecraft.client.render.VertexConsumer v,
                                         dev.relaylyrics.client.studio.particles.CustomParticlePool pool,
                                         Vector camera, Vector right, Vector up, boolean wantSeeThrough) {
        pool.forEachActive((px, py, pz, size, rotDeg, alpha, rgb, spriteId, isSeeThrough) -> {
            if (isSeeThrough != wantSeeThrough || alpha <= 0.01 || size <= 0.002) return;
            if (!Double.isFinite(px) || !Double.isFinite(py) || !Double.isFinite(pz)
                    || !Double.isFinite(size) || !Double.isFinite(rotDeg) || !Double.isFinite(alpha)) return;
            float cx = (float) (px - camera.x());
            float cy = (float) (py - camera.y());
            float cz = (float) (pz - camera.z());
            double rad = Math.toRadians(rotDeg);
            double c = Math.cos(rad), s = Math.sin(rad);
            double rx = right.x() * c - up.x() * s;
            double ry = right.y() * c - up.y() * s;
            double rz = right.z() * c - up.z() * s;
            double ux = right.x() * s + up.x() * c;
            double uy = right.y() * s + up.y() * c;
            double uz = right.z() * s + up.z() * c;
            float hs = (float) (size * 0.5);
            String id = spriteId == null ? "" : spriteId;
            int col = switch (id) {
                case "shape:glow_dot", "shape:dot" -> 1;
                case "shape:diamond" -> 2;
                case "shape:ring" -> 3;
                case "shape:cross", "shape:petal", "shape:star_5pt" -> id.equals("shape:cross") ? 0 : (id.equals("shape:petal") ? 2 : 3);
                default -> 0; // sparkle, star_4pt
            };
            int row = (id.equals("shape:cross") || id.equals("shape:petal") || id.equals("shape:star_5pt")) ? 1 : 0;
            float u0 = col * 0.25f, v0 = row * 0.5f;
            float u1 = u0 + 0.25f, v1 = v0 + 0.5f;
            boolean hasCore = !id.equals("shape:ring") && !id.equals("shape:petal");
            float drawHalf = (row == 0 && col == 0) ? hs * 1.38f : hs * 1.18f;
            // 1. Soft colored outer bloom halo (cell 1,1)
            drawUvQuad(matrix, v, cx, cy, cz, rx, ry, rz, ux, uy, uz, drawHalf * 1.75f, drawHalf * 1.75f,
                    0.25f, 0.5f, 0.50f, 1.0f, color(rgb, alpha * 0.40));
            // 2. Crisp colored SDF silhouette
            drawUvQuad(matrix, v, cx, cy, cz, rx, ry, rz, ux, uy, uz, drawHalf, drawHalf,
                    u0, v0, u1, v1, color(rgb, alpha));
            // 3. Incandescent bright core
            if (hasCore) {
                int coreRgb = dev.relaylyrics.client.studio.particles.CustomParticlePool.lerpRgb(rgb, 0xFFFFFF, 0.78);
                drawUvQuad(matrix, v, cx, cy, cz, rx, ry, rz, ux, uy, uz, drawHalf * 0.48f, drawHalf * 0.48f,
                        u0, v0, u1, v1, color(coreRgb, Math.min(1.0, alpha * 0.92)));
            }
        });
    }

    private static LyricsEffectRaster.Mask buildParticleAtlasMask() {
        final int cell = 64;
        final int w = cell * 4, h = cell * 2;
        byte[] alpha = new byte[w * h];
        for (int row = 0; row < 2; row++) {
            for (int col = 0; col < 4; col++) {
                int cellId = row * 4 + col;
                for (int y = 0; y < cell; y++) {
                    double ny = (y + 0.5 - cell * 0.5) / (cell * 0.45);
                    for (int x = 0; x < cell; x++) {
                        double nx = (x + 0.5 - cell * 0.5) / (cell * 0.45);
                        double r = Math.hypot(nx, ny);
                        double v = switch (cellId) {
                            case 0 -> {
                                // Studio 4-point concave sparkle (r_inner=0.24, r_outer=0.92)
                                double ang = Math.atan2(ny, nx);
                                double sector = Math.abs(((ang % (Math.PI * 0.5)) + Math.PI * 0.5) % (Math.PI * 0.5) - Math.PI * 0.25);
                                double cosS = Math.cos(sector), sinS = Math.sin(sector);
                                double boundary = 0.24 / Math.max(0.18, cosS * 0.24 / 0.92 + sinS * 0.98);
                                double star = Math.clamp((boundary - r) * 6.5 + 0.5, 0.0, 1.0);
                                double core = Math.exp(-r * r * 12.0);
                                double halo = Math.exp(-r * r * 3.2) * 0.28;
                                yield Math.min(1.0, Math.max(star, core) + halo);
                            }
                            case 1 -> Math.min(1.0, Math.exp(-r * r * 11.0) * 0.75 + Math.exp(-r * r * 2.5) * 0.58); // glow_dot
                            case 2 -> {
                                // Studio elongated diamond (|x|/0.68 + |y| <= 0.92)
                                double d = Math.abs(nx) / 0.68 + Math.abs(ny);
                                double edge = Math.clamp((0.92 - d) * 6.0 + 0.5, 0.0, 1.0);
                                double halo = Math.exp(-d * d * 2.8) * 0.30;
                                yield Math.min(1.0, edge + halo);
                            }
                            case 3 -> {
                                // Crisp glowing ring
                                double dist = Math.abs(r - 0.72);
                                double ring = Math.clamp((0.095 - dist) * 14.0 + 0.5, 0.0, 1.0);
                                double halo = Math.exp(-dist * dist * 24.0) * 0.35;
                                yield Math.min(1.0, ring + halo);
                            }
                            case 4 -> {
                                // Crisp '+' cross
                                double hBar = Math.clamp((0.18 - Math.abs(ny)) * 12.0, 0.0, 1.0) * Math.clamp((0.92 - Math.abs(nx)) * 8.0, 0.0, 1.0);
                                double vBar = Math.clamp((0.18 - Math.abs(nx)) * 12.0, 0.0, 1.0) * Math.clamp((0.92 - Math.abs(ny)) * 8.0, 0.0, 1.0);
                                yield Math.min(1.0, Math.max(hBar, vBar) + Math.exp(-r * r * 3.5) * 0.25);
                            }
                            case 5 -> Math.exp(-r * r * 2.4); // soft_halo
                            case 6 -> {
                                // Curved sakura petal
                                double px = nx * 1.15;
                                double py = ny + 0.08 * (nx * nx);
                                double d = Math.hypot(px * 0.95, py * 1.35);
                                double notch = Math.exp(-Math.pow(px, 2) * 18.0) * (py < -0.35 ? 0.35 : 0.0);
                                yield Math.clamp((0.78 - d - notch) * 7.0 + 0.5, 0.0, 1.0);
                            }
                            default -> {
                                // 5-point star
                                double ang = Math.atan2(ny, nx) + Math.PI * 0.5;
                                double k = Math.PI * 2.0 / 5.0;
                                double sector = Math.abs(((ang % k) + k) % k - k * 0.5);
                                double bound = 0.38 / Math.max(0.22, Math.cos(sector) * 0.38 / 0.92 + Math.sin(sector) * 0.88);
                                yield Math.min(1.0, Math.clamp((bound - r) * 6.5 + 0.5, 0.0, 1.0) + Math.exp(-r * r * 3.5) * 0.25);
                            }
                        };
                        int a = (int) Math.round(Math.clamp(v, 0.0, 1.0) * 255.0);
                        alpha[(row * cell + y) * w + (col * cell + x)] = (byte) a;
                    }
                }
            }
        }
        return new LyricsEffectRaster.Mask(w, h, 0, 0, 1, alpha);
    }

    private static void drawUvQuad(Matrix4f matrix, net.minecraft.client.render.VertexConsumer v,
                                   float cx, float cy, float cz,
                                   double rx, double ry, double rz,
                                   double ux, double uy, double uz,
                                   float hw, float hh,
                                   float u0, float v0, float u1, float v1, int argb) {
        uvVertex(matrix, v, cx - (float) rx * hw - (float) ux * hh, cy - (float) ry * hw - (float) uy * hh, cz - (float) rz * hw - (float) uz * hh, u0, v1, argb);
        uvVertex(matrix, v, cx - (float) rx * hw + (float) ux * hh, cy - (float) ry * hw + (float) uy * hh, cz - (float) rz * hw + (float) uz * hh, u0, v0, argb);
        uvVertex(matrix, v, cx + (float) rx * hw + (float) ux * hh, cy + (float) ry * hw + (float) uy * hh, cz + (float) rz * hw + (float) uz * hh, u1, v0, argb);
        uvVertex(matrix, v, cx + (float) rx * hw - (float) ux * hh, cy + (float) ry * hw - (float) uy * hh, cz + (float) rz * hw - (float) uz * hh, u1, v1, argb);
    }

    private static void uvVertex(Matrix4f matrix, net.minecraft.client.render.VertexConsumer vertices,
                                 float x, float y, float z, float u, float v, int argb) {
        vertices.vertex(matrix, x, y, z).color(argb).texture(u, v).light(LightmapTextureManager.MAX_LIGHT_COORDINATE);
    }

    /** Camera-relative thin quads on the existing full-bright decoration layer. */
    static void drawPlacementDebug(Matrix4f matrix, VertexConsumerProvider buffers, StudioPlacementDebug debug, Vector camera) {
        var segments=debug.segments(); var regions=debug.regions();
        if(segments.isEmpty() && regions.isEmpty()) return;
        if(decorationLayer==null) {
            decorationTexture=PlatformTextures.registerEffectMask("world_lyric_decoration",
                    new LyricsEffectRaster.Mask(1,1,0,0,1,new byte[]{(byte)255}));
            decorationLayer=WorldOutlineLayer.create(decorationTexture);
        }
        var v=buffers.getBuffer(decorationLayer);
        for(var segment:segments) debugLine(matrix,v,segment.from().subtract(camera),segment.to().subtract(camera),
                segment.reason().color,.012);
        for(var region:regions) {
            var b=region.bounds();
            double[] xs={b.minX(),b.maxX()}, ys={b.minY(),b.maxY()}, zs={b.minZ(),b.maxZ()};
            int argb=region.reason().color;
            for(double y:ys) for(double z:zs) debugLine(matrix,v,new Vector(xs[0],y,z).subtract(camera),new Vector(xs[1],y,z).subtract(camera),argb,.018);
            for(double x:xs) for(double z:zs) debugLine(matrix,v,new Vector(x,ys[0],z).subtract(camera),new Vector(x,ys[1],z).subtract(camera),argb,.018);
            for(double x:xs) for(double y:ys) debugLine(matrix,v,new Vector(x,y,zs[0]).subtract(camera),new Vector(x,y,zs[1]).subtract(camera),argb,.018);
        }
    }
    private static void debugLine(Matrix4f matrix, net.minecraft.client.render.VertexConsumer vertices,Vector a,Vector b,int argb,double thickness) {
        Vector direction=b.subtract(a).normalized();
        if(direction.length()<1e-8) return;
        Vector axis=Math.abs(direction.y())<.9 ? new Vector(0,1,0) : new Vector(1,0,0);
        Vector r=direction.cross(axis).normalized().scale(thickness),u=direction.cross(r).normalized().scale(thickness);
        debugStrip(matrix,vertices,a,b,r,argb);
        debugStrip(matrix,vertices,a,b,u,argb);
    }
    private static void debugStrip(Matrix4f matrix, net.minecraft.client.render.VertexConsumer vertices,Vector a,Vector b,Vector offset,int argb) {
        debugVertex(matrix,vertices,a.add(offset),argb); debugVertex(matrix,vertices,b.add(offset),argb);
        debugVertex(matrix,vertices,b.subtract(offset),argb); debugVertex(matrix,vertices,a.subtract(offset),argb);
    }
    private static void debugVertex(Matrix4f matrix, net.minecraft.client.render.VertexConsumer vertices,Vector p,int argb) {
        vertex(matrix,vertices,(float)p.x(),(float)p.y(),(float)p.z(),argb);
    }

    private static int color(int rgb, double opacity) {
        return ((int) Math.round(255 * Math.clamp(opacity, 0, 1)) << 24) | (rgb & 0xFFFFFF);
    }

    private static void quad(Matrix4f matrix, net.minecraft.client.render.VertexConsumer vertices,
                             float l, float t, float r, float b, float z, int color) {
        vertex(matrix, vertices, l, b, z, color);
        vertex(matrix, vertices, r, b, z, color);
        vertex(matrix, vertices, r, t, z, color);
        vertex(matrix, vertices, l, t, z, color);
    }

    private static void vertex(Matrix4f matrix, net.minecraft.client.render.VertexConsumer vertices,
                               float x, float y, float z, int argb) {
        vertices.vertex(matrix, x, y, z).color(argb).texture(0.5f, 0.5f).light(LightmapTextureManager.MAX_LIGHT_COORDINATE);
    }

    private record OutlineKey(Text text, boolean square, int widthTenths) { }

    private record Texture(Identifier id, RenderLayer layer, int slot) { }
}
