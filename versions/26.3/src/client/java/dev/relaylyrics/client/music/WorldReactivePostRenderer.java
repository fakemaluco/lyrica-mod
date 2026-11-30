package dev.relaylyrics.client.music;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.relaylyrics.client.CompatibilityManager;
import dev.relaylyrics.client.studio.reactive.WorldReactiveRuntime;
import dev.relaylyrics.client.studio.reactive.WorldReactiveState;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Optional;

/**
 * Full-screen post-processing pass for World Reactive Engine on Minecraft 26.3 (renderpearl).
 */
public final class WorldReactivePostRenderer {
    private static final String SHADER_HEADER = "#version 330\n#extension GL_ARB_separate_shader_objects : require\n";
    private static CompiledRenderPipeline pipeline;
    private static GpuTexture copy;
    private static GpuTextureView copyView;
    private static GpuBuffer uniforms;
    private static boolean failed;

    private static final String VERT_GLSL = SHADER_HEADER + """
            layout(location = 0) out vec2 texCoord;
            void main() {
                vec2 p = vec2((gl_VertexIndex << 1) & 2, gl_VertexIndex & 2);
                texCoord = p;
                gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
            }
            """;

    private static final String FRAG_GLSL = SHADER_HEADER + """
            uniform sampler2D SceneSampler;
            uniform sampler2D DepthSampler;
            layout(std140) uniform ReactiveWorld {
                vec4 params0;
                vec4 params1;
                vec4 tint;
                vec4 sky;
                vec4 fog;
                vec4 fogParams;
                vec4 highlight;
                vec4 lightWave;
            };
            layout(location = 0) in vec2 texCoord;
            layout(location = 0) out vec4 fragColor;

            void main() {
                vec2 uv = texCoord;
                if (params0.w > 0.001) {
                    vec2 d = uv - 0.5;
                    uv += d * (dot(d, d) * params0.w * 0.25);
                    uv = clamp(uv, 0.001, 0.999);
                }
                vec3 col;
                if (params0.z > 0.001) {
                    vec2 shift = (uv - 0.5) * params0.z * 0.018;
                    col.r = texture(SceneSampler, clamp(uv + shift, 0.001, 0.999)).r;
                    col.g = texture(SceneSampler, uv).g;
                    col.b = texture(SceneSampler, clamp(uv - shift, 0.001, 0.999)).b;
                } else {
                    col = texture(SceneSampler, uv).rgb;
                }
                float depth = texture(DepthSampler, uv).r;
                if (depth >= 0.9998) {
                    if (sky.a > 0.005 || params1.w > 0.005) {
                        col = mix(col, sky.rgb, clamp(sky.a, 0.0, 0.85));
                        col += sky.rgb * params1.w;
                    }
                } else {
                    float nearZ = 0.05;
                    float farZ = 256.0;
                    float linDepth = (2.0 * nearZ * farZ) / max(0.001, farZ + nearZ - (depth * 2.0 - 1.0) * (farZ - nearZ));
                    if (fogParams.z > 0.005) {
                        float cdist = length(col - highlight.rgb);
                        float matchMask = 1.0 - smoothstep(max(0.01, fogParams.w * 0.4), max(0.03, fogParams.w), cdist);
                        col += col * matchMask * fogParams.z * 1.35;
                    }
                    if (highlight.a > 0.005 && lightWave.a > 0.005) {
                        float waveDist = lightWave.a * 64.0;
                        float band = exp(-pow((linDepth - waveDist) / 4.5, 2.0));
                        col += lightWave.rgb * band * highlight.a * 0.65;
                    }
                    if (fog.a > 0.005 || fogParams.x > 0.005) {
                        float fogEnd = max(8.0, fogParams.y > 1.0 ? fogParams.y : 64.0);
                        float fogFactor = clamp((linDepth / fogEnd) * max(fog.a, fogParams.x), 0.0, 0.88);
                        col = mix(col, fog.rgb, fogFactor);
                    }
                }
                if (params0.x > 0.005) {
                    float lum = dot(col, vec3(0.2126, 0.7152, 0.0722));
                    col += col * max(0.0, lum - 0.55) * params0.x * 1.4;
                }
                col *= params1.z;
                float luma = dot(col, vec3(0.2126, 0.7152, 0.0722));
                col = mix(vec3(luma), col, params1.x);
                col = (col - 0.5) * params1.y + 0.5;
                if (tint.a > 0.005) col = mix(col, col * tint.rgb, tint.a);
                if (params0.y > 0.005) {
                    float dist = length(uv - 0.5) * 1.414;
                    col *= 1.0 - smoothstep(0.35, 1.05, dist) * params0.y;
                }
                fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
            }
            """;

    private WorldReactivePostRenderer() { }

    public static void render() {
        if (failed || CompatibilityManager.worldShadowPass() || !WorldReactiveRuntime.postPassActive()) {
            if (!WorldReactiveRuntime.postPassActive()) close();
            return;
        }
        var client = Minecraft.getInstance();
        if (client.level == null) { close(); return; }
        var target = client.gameRenderer.mainRenderTarget();
        var color = target.getColorTexture();
        if (color == null || target.getDepthTextureView() == null) return;
        try {
            var device = RenderSystem.getDevice();
            if (pipeline == null) {
                var id = Identifier.fromNamespaceAndPath("relaylyrics", "world_reactive_post");
                var layout = BindGroupLayout.builder()
                        .withUniform("SceneSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                        .withUniform("DepthSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                        .withUniform("ReactiveWorld", UniformType.UNIFORM_BUFFER)
                        .build();
                var desc = RenderPipeline.builder()
                        .withLocation(id)
                        .withVertexShader(id)
                        .withFragmentShader(id)
                        .withBindGroupLayout(layout)
                        .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                        .withCull(false)
                        .withColorTargetState(new ColorTargetState(Optional.empty(), color.getFormat(), ColorTargetState.WRITE_ALL))
                        .build();
                var compiled = device.compilePipeline(desc, new ShaderSource() {
                    @Override public String getShader(Identifier name, ShaderType type) {
                        return type == ShaderType.VERTEX ? VERT_GLSL : FRAG_GLSL;
                    }
                    @Override public CachedIncludeSource getInclude(Identifier name) { return null; }
                    @Override public void close() { }
                }, Runnable::run).join().finishCompile();
                if (compiled == null) { failed = true; close(); return; }
                pipeline = compiled;
            }
            int w = color.getWidth(0), h = color.getHeight(0);
            if (copy == null || copy.getWidth(0) != w || copy.getHeight(0) != h || copy.getFormat() != color.getFormat()) {
                if (copyView != null) copyView.close();
                if (copy != null) copy.close();
                copy = device.createTexture("Lyrica reactive world",
                        GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING, color.getFormat(), w, h, 1, 1);
                copyView = device.createTextureView(copy);
            }
            if (uniforms == null) {
                uniforms = device.createBuffer(() -> "Lyrica reactive uniforms",
                        GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, 128L);
            }
            ByteBuffer buf = ByteBuffer.allocateDirect(128).order(ByteOrder.nativeOrder());
            WorldReactiveState s = WorldReactiveRuntime.state();
            buf.putFloat((float) s.bloom).putFloat((float) s.vignette).putFloat((float) s.chromatic).putFloat((float) s.distortion);
            buf.putFloat((float) s.saturation).putFloat((float) s.contrast).putFloat((float) s.exposure).putFloat((float) s.skyPulse);
            buf.putFloat(((s.tintColor >> 16) & 0xFF) / 255f).putFloat(((s.tintColor >> 8) & 0xFF) / 255f)
                    .putFloat((s.tintColor & 0xFF) / 255f).putFloat((float) s.tintMix);
            buf.putFloat(((s.skyColor >> 16) & 0xFF) / 255f).putFloat(((s.skyColor >> 8) & 0xFF) / 255f)
                    .putFloat((s.skyColor & 0xFF) / 255f).putFloat((float) s.skyMix);
            buf.putFloat(((s.fogColor >> 16) & 0xFF) / 255f).putFloat(((s.fogColor >> 8) & 0xFF) / 255f)
                    .putFloat((s.fogColor & 0xFF) / 255f).putFloat((float) s.fogMix);
            buf.putFloat((float) s.fogDensity).putFloat((float) s.fogDistance)
                    .putFloat((float) s.highlightGlow).putFloat((float) s.highlightTolerance);
            buf.putFloat(((s.highlightColor >> 16) & 0xFF) / 255f).putFloat(((s.highlightColor >> 8) & 0xFF) / 255f)
                    .putFloat((s.highlightColor & 0xFF) / 255f).putFloat((float) s.lightWaveIntensity);
            buf.putFloat(((s.lightWaveColor >> 16) & 0xFF) / 255f).putFloat(((s.lightWaveColor >> 8) & 0xFF) / 255f)
                    .putFloat((s.lightWaveColor & 0xFF) / 255f).putFloat((float) s.lightWaveProgress);
            buf.flip();

            var encoder = device.createCommandEncoder();
            encoder.copyTextureToTexture(color, copy, 0, 0, 0, 0, 0, w, h);
            encoder.writeToBuffer(uniforms.slice(), buf);
            try (var pass = encoder.createRenderPass(() -> "Lyrica World Reactive", target.getColorTextureView(), Optional.empty())) {
                pass.setPipeline(pipeline);
                pass.setUniform("ReactiveWorld", uniforms);
                var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
                pass.setUniform("SceneSampler", copyView, sampler);
                pass.setUniform("DepthSampler", target.getDepthTextureView(), sampler);
                pass.draw(3, 1, 0, 0);
            }
            encoder.submit();
        } catch (RuntimeException failure) {
            failed = true;
            close();
        }
    }

    public static void close() {
        if (copyView != null) copyView.close();
        if (copy != null) copy.close();
        if (uniforms != null) uniforms.close();
        if (pipeline != null) pipeline.close();
        copyView = null;
        copy = null;
        uniforms = null;
        pipeline = null;
    }
}
