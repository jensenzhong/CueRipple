package com.starwish.teleprompter.camera

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect

/** One GPU pass on the shared camera stream, before the preview/recording split. */
@UnstableApi
internal class SoftSkin(private val amount: Float) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): BaseGlShaderProgram = try {
        Program(useHdr, amount)
    } catch (e: GlUtil.GlException) {
        throw VideoFrameProcessingException(e)
    }

    private class Program(hdr: Boolean, amount: Float) : BaseGlShaderProgram(hdr, 1) {
        private val program = GlProgram(VERTEX, FRAGMENT).apply {
            setBufferAttribute("position", floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f), 2)
            setFloatUniform("amount", amount.coerceIn(0f, 1f))
        }

        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            val radius = (minOf(inputWidth, inputHeight) / 600f).coerceIn(1f, 3f)
            program.setFloatsUniform("stepUV", floatArrayOf(radius / inputWidth, radius / inputHeight))
            return Size(inputWidth, inputHeight)
        }

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            try {
                program.use()
                program.setSamplerTexIdUniform("frame", inputTexId, 0)
                program.bindAttributesAndUniforms()
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                GlUtil.checkGlError()
            } catch (e: GlUtil.GlException) {
                throw VideoFrameProcessingException(e, presentationTimeUs)
            }
        }

        override fun release() {
            try { program.delete() }
            catch (e: GlUtil.GlException) { throw VideoFrameProcessingException(e) }
            finally { super.release() }
        }
    }

    private companion object {
        const val VERTEX = """
            attribute vec2 position;
            varying vec2 uv;
            void main() {
                gl_Position = vec4(position, 0.0, 1.0);
                uv = 0.5 * (position + 1.0);
            }
        """
        const val FRAGMENT = """
            precision highp float;
            uniform sampler2D frame;
            uniform vec2 stepUV;
            uniform float amount;
            varying vec2 uv;
            vec4 sampleNear(vec2 shift, vec3 center) {
                vec3 c = texture2D(frame, uv + shift * stepUV).rgb;
                vec3 d = c - center;
                float w = 1.0 / (1.0 + 95.0 * dot(d, d));
                return vec4(c * w, w);
            }
            void main() {
                vec3 c = texture2D(frame, uv).rgb;
                vec3 norm = c / (c.r + c.g + c.b + 0.001);
                float mask = smoothstep(0.01, 0.12, norm.r - norm.b)
                    * (1.0 - smoothstep(0.48, 0.72, norm.r))
                    * smoothstep(0.01, 0.09, c.g);
                vec4 sum = vec4(c, 1.0);
                sum += sampleNear(vec2(-1.0, -1.0), c);
                sum += sampleNear(vec2(1.0, -1.0), c);
                sum += sampleNear(vec2(-1.0, 1.0), c);
                sum += sampleNear(vec2(1.0, 1.0), c);
                sum += sampleNear(vec2(-1.5, 0.0), c);
                sum += sampleNear(vec2(1.5, 0.0), c);
                sum += sampleNear(vec2(0.0, -1.5), c);
                sum += sampleNear(vec2(0.0, 1.5), c);
                vec3 soft = sum.rgb / sum.a;
                soft += 0.12 * soft * (1.0 - soft);
                gl_FragColor = vec4(mix(c, soft, amount * mask), 1.0);
            }
        """
    }
}
