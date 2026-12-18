package com.glitchbeat

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.util.Size
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import kotlin.math.exp
import kotlin.math.max

data class Grade(val exp: Float = 0f, val con: Float = 1f, val sat: Float = 1f,
                 val r: Float = 1f, val g: Float = 1f, val b: Float = 1f) {
    companion object {
        val presets = mapOf(
            "Нейтрал" to Grade(),
            "Cold cinematic" to Grade(-0.03f, 1.15f, 0.8f, 0.85f, 0.98f, 1.15f),
            "Dark fantasy" to Grade(-0.08f, 1.3f, 0.7f, 1.2f, 0.85f, 0.85f),
            "Neon" to Grade(0f, 1.2f, 1.6f, 1.0f, 0.9f, 1.2f),
            "VHS" to Grade(0.02f, 0.9f, 0.85f, 1.05f, 1f, 0.95f))
    }
}

class GlitchEffect(private val fx: Fx, private val grade: Grade) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = Prog(fx, grade)

    private class Prog(val fx: Fx, val g: Grade) : BaseGlShaderProgram(false, 1) {
        private val gl = GlProgram(VS, FS).also {
            it.setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
        }
        override fun configure(w: Int, h: Int) = Size(w, h)
        override fun drawFrame(tex: Int, pts: Long) {
            try {
                val t = pts / 1e6f
                // hit on the cut + pulse on every beat inside the clip
                val k = fx.strength * max(exp(-7f * t), 0.6f * exp(-6f * ((t / fx.beatSec) % 1f)))
                gl.use(); gl.setSamplerTexIdUniform("uTexSampler", tex, 0)
                fun u(n: String, v: Float) = gl.setFloatUniform(n, v)
                u("uT", t)
                u("uGl", if (fx.type == FxType.GLITCH) k else 0f)
                u("uPu", if (fx.type == FxType.PUNCH) k else 0f)
                u("uFl", if (fx.type == FxType.FLASH) 0.8f * k else 0f)
                u("uInv", if (fx.type == FxType.INVERT && k > 0.4f) 1f else 0f)
                u("uVhs", if (fx.type == FxType.VHS) fx.strength else 0f)
                u("uExp", g.exp); u("uCon", g.con); u("uSat", g.sat)
                gl.setFloatsUniform("uTint", floatArrayOf(g.r, g.g, g.b))
                gl.bindAttributesAndUniforms()
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            } catch (e: GlUtil.GlException) { throw VideoFrameProcessingException(e) }
        }
        override fun release() { super.release(); try { gl.delete() } catch (e: GlUtil.GlException) { throw VideoFrameProcessingException(e) } }
    }

    companion object {
        const val VS = """
attribute vec4 aFramePosition;
varying vec2 vT;
void main(){ gl_Position = aFramePosition; vT = aFramePosition.xy * 0.5 + 0.5; }"""
        const val FS = """
precision highp float;
uniform sampler2D uTexSampler;
uniform float uT, uGl, uPu, uFl, uInv, uVhs, uExp, uCon, uSat;
uniform vec3 uTint;
varying vec2 vT;
float h(vec2 p){ return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453); }
void main(){
  vec2 uv = (vT - 0.5) / (1.0 + 0.18 * uPu) + 0.5;              // zoom punch
  float row = floor(uv.y * 24.0);
  float blk = step(0.65, h(vec2(row, floor(uT * 18.0)))) * uGl;   // block displacement
  uv.x += (h(vec2(row, floor(uT * 30.0))) - 0.5) * 0.12 * blk;
  uv.x += uVhs * 0.004 * sin(uv.y * 60.0 + uT * 8.0);             // VHS wobble
  float s = 0.025 * uGl + 0.004 * uVhs;                            // RGB split
  vec3 c = vec3(texture2D(uTexSampler, uv + vec2(s, 0.0)).r,
                texture2D(uTexSampler, uv).g,
                texture2D(uTexSampler, uv - vec2(s, 0.0)).b);
  c += uVhs * (h(uv * 400.0 + uT) - 0.5) * 0.18;                   // grain
  c *= 1.0 - uVhs * 0.15 * step(0.5, fract(uv.y * 240.0));         // scanlines
  c = mix(c, 1.0 - c, uInv);
  c += uFl;
  c = ((c - 0.5) * uCon + 0.5 + uExp) * uTint;
  float l = dot(c, vec3(0.299, 0.587, 0.114));
  c = mix(vec3(l), c, uSat);
  c *= 1.0 - 0.9 * dot(vT - 0.5, vT - 0.5);                        // vignette
  gl_FragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}"""
    }
}
