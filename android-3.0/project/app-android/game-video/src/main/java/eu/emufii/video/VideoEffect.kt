package eu.emufii.video

import android.annotation.TargetApi
import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.drawable.GradientDrawable
import android.util.Log
import android.view.View
import kotlin.math.roundToInt

class VideoEffect(private val settings: VideoSettings) {
    private val effect = if (settings.hasEffects) runCatching { Shader() }
        .onFailure { Log.w("GameVideo", "Video shader unavailable", it) }.getOrNull() else null

    val available: Boolean get() = effect != null

    fun apply(
        view: View, width: Float, height: Float, sourceWidth: Int, sourceHeight: Int,
        left: Float = 0f, top: Float = 0f,
    ) {
        renderEffect(width, height, sourceWidth, sourceHeight, left, top)?.let(view::setRenderEffect)
    }

    internal fun renderEffect(
        width: Float, height: Float, sourceWidth: Int, sourceHeight: Int,
        left: Float = 0f, top: Float = 0f,
    ): RenderEffect? = if (width > 0f && height > 0f) {
        effect?.create(left, top, width, height, sourceWidth, sourceHeight, settings)
    } else null

    @TargetApi(33)
    private class Shader {
        private val shader = RuntimeShader(PROGRAM)

        fun create(
            left: Float, top: Float, width: Float, height: Float,
            sourceWidth: Int, sourceHeight: Int, settings: VideoSettings,
        ): RenderEffect {
            shader.setFloatUniform("origin", left, top)
            shader.setFloatUniform("extent", width, height)
            shader.setFloatUniform(
                "texel", if (sourceWidth > 0) width / sourceWidth else 1f,
                if (sourceHeight > 0) height / sourceHeight else 1f,
            )
            shader.setFloatUniform("scaling", settings.scaling.ordinal.toFloat())
            shader.setFloatUniform("filterMode", settings.filter.ordinal.toFloat())
            shader.setFloatUniform("strength", settings.filterStrength.coerceIn(0, 100) / 100f)
            return RenderEffect.createRuntimeShaderEffect(shader, "image")
        }
    }
}

fun VideoBorder.decorate(view: View) {
    matte?.let { view.setBackgroundColor(it) }
    val color = frame ?: return
    view.foreground = GradientDrawable().apply {
        setColor(Color.TRANSPARENT)
        setStroke((view.resources.displayMetrics.density * 2f).roundToInt().coerceAtLeast(1), color)
    }
}

private const val PROGRAM = """
uniform shader image;
uniform float2 origin;
uniform float2 extent;
uniform float2 texel;
uniform float scaling;
uniform float filterMode;
uniform float strength;

half4 sampleImage(float2 p) {
    return image.eval(clamp(p, origin + 0.5, origin + max(extent - 0.5, float2(0.5))));
}

half luma(half4 c) {
    return dot(c.rgb, half3(0.299, 0.587, 0.114));
}

half4 main(float2 p) {
    float2 local = p - origin;
    if (local.x < 0.0 || local.y < 0.0 || local.x >= extent.x || local.y >= extent.y) return image.eval(p);
    half4 color = image.eval(p);
    if (scaling == 1.0) {
        color = sampleImage(origin + (floor(local / texel) + 0.5) * texel);
    } else if (scaling == 2.0 && max(texel.x, texel.y) > 1.0) {
        float2 at = local / texel - 0.5;
        float2 base = origin + (floor(at) + 0.5) * texel;
        half4 a = sampleImage(base);
        half4 b = sampleImage(base + float2(texel.x, 0.0));
        half4 c = sampleImage(base + float2(0.0, texel.y));
        half4 d = sampleImage(base + texel);
        float2 t = fract(at);
        float2 edge = float2(max(abs(luma(a) - luma(b)), abs(luma(c) - luma(d))),
                             max(abs(luma(a) - luma(c)), abs(luma(b) - luma(d))));
        t = mix(t, smoothstep(0.18, 0.82, t), smoothstep(0.04, 0.35, edge));
        color = mix(mix(a, b, half(t.x)), mix(c, d, half(t.x)), half(t.y));
    }
    float2 grid = fract(local / max(texel, float2(2.0)));
    float scan = smoothstep(0.53, 0.96, grid.y);
    if (filterMode == 1.0) {
        color.rgb *= half(1.0 - 0.40 * strength * scan);
    } else if (filterMode == 2.0) {
        float2 edge = abs(grid - 0.5);
        color.rgb *= half(1.0 - 0.32 * strength * smoothstep(0.28, 0.49, max(edge.x, edge.y)));
    } else if (filterMode == 3.0) {
        float stripe = mod(floor(local.x), 3.0);
        half3 mask = stripe < 1.0 ? half3(1.0, 0.72, 0.72)
                   : stripe < 2.0 ? half3(0.72, 1.0, 0.72) : half3(0.72, 0.72, 1.0);
        color.rgb *= mix(half3(1.0), mask, half(strength))
                   * half(1.0 - 0.40 * strength * scan);
    }
    return color;
}
"""
