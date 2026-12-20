package com.snapshort.editor.editor

import android.content.Context
import android.graphics.Color
import android.opengl.GLES20
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram

/** Green/blue screen: replaces pixels close to the key colour with a solid colour. */
class ChromaKeyEffect(
    private val keyR: Float,
    private val keyG: Float,
    private val keyB: Float,
    private val threshold: Float,
    private val replaceColor: Int,
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        ChromaKeyShaderProgram(useHdr, this)

    private class ChromaKeyShaderProgram(useHdr: Boolean, private val effect: ChromaKeyEffect) :
        BaseGlShaderProgram(useHdr, /* texturePoolCapacity= */ 1) {

        private val glProgram: GlProgram = try {
            GlProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }

        init {
            glProgram.setBufferAttribute(
                "aFramePosition",
                GlUtil.getNormalizedCoordinateBounds(),
                GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
            )
            glProgram.setFloatsUniform("uKeyColor", floatArrayOf(effect.keyR, effect.keyG, effect.keyB))
            glProgram.setFloatsUniform("uThreshold", floatArrayOf(effect.threshold))
            glProgram.setFloatsUniform(
                "uReplace",
                floatArrayOf(
                    Color.red(effect.replaceColor) / 255f,
                    Color.green(effect.replaceColor) / 255f,
                    Color.blue(effect.replaceColor) / 255f,
                ),
            )
        }

        override fun configure(inputWidth: Int, inputHeight: Int): Size = Size(inputWidth, inputHeight)

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            try {
                glProgram.use()
                glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, /* texUnitIndex= */ 0)
                glProgram.bindAttributesAndUniforms()
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            } catch (e: GlUtil.GlException) {
                throw VideoFrameProcessingException(e, presentationTimeUs)
            }
        }

        override fun release() {
            super.release()
            try {
                glProgram.delete()
            } catch (e: GlUtil.GlException) {
                throw VideoFrameProcessingException(e)
            }
        }
    }

    private companion object {
        const val VERTEX_SHADER = """
attribute vec4 aFramePosition;
varying vec2 vTexSamplingCoord;
void main() {
  gl_Position = aFramePosition;
  vTexSamplingCoord = vec2(aFramePosition.x * 0.5 + 0.5, aFramePosition.y * 0.5 + 0.5);
}
"""

        const val FRAGMENT_SHADER = """
precision mediump float;
uniform sampler2D uTexSampler;
uniform vec3 uKeyColor;
uniform float uThreshold;
uniform vec3 uReplace;
varying vec2 vTexSamplingCoord;

vec2 chroma(vec3 c) {
  float y = 0.299 * c.r + 0.587 * c.g + 0.114 * c.b;
  return vec2((c.b - y) * 0.565, (c.r - y) * 0.713);
}

void main() {
  vec4 color = texture2D(uTexSampler, vTexSamplingCoord);
  float d = distance(chroma(color.rgb), chroma(uKeyColor));
  float keep = smoothstep(uThreshold, uThreshold + 0.08, d);
  gl_FragColor = vec4(mix(uReplace, color.rgb, keep), 1.0);
}
"""
    }
}
