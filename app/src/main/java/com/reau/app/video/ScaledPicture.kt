package com.reau.app.video

import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.Matrix
import com.reau.app.aa.AaHighRes
import com.reau.app.aa.AaVideo
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * The drawing of a picture that sits inside a larger texture ([CompositorGl.content]: Android Auto in high resolution, [AaHighRes]). The windows asked stay in the 800×480 picture; only the texture
 * coordinates are taken into the larger one, so what falls outside the picture is still black. The shrinking averages the area of each destination pixel over the texture's own pixels
 * ([ReductionFilter.Kernel.BOX], with no 800×480 in between), since the plain two-by-two average would leave stairs at more than two to one. [drawArea] and [drawAreaCopy] are for the look alone:
 * the picture averaged to 800×480 first, then read as it always was.
 *
 * Made and used on the compositor's thread; its programs and textures die with the context.
 */
internal class ScaledPicture(private val build: (String, String) -> Int, private val boxSource: String) {
    private var program = 0
    private var boxProgram = 0
    private var copyProgram = 0
    private var boxCopyProgram = 0
    private var areaFbo = 0
    private var areaTexture = 0
    private val identity = FloatArray(MATRIX).also { Matrix.setIdentityM(it, 0) }
    private val quad: FloatBuffer = ByteBuffer.allocateDirect(QUAD.size * Float.SIZE_BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
        put(QUAD)
        position(0)
    }

    /** Draws [window] of the 800×480 picture, which is [content] of [texture], into [viewport]; [filter] as the rider or the bench set it, the plain one taken for the average of the area. */
    @Suppress("LongParameterList") // one draw: what, where from, where to and how
    fun draw(texture: Int, matrix: FloatArray, window: CompositorMath.TexWindow, viewport: RectPx, content: CompositorMath.TexWindow, filter: ReductionFilter) {
        val used = filter.takeUnless { it.isCurrent } ?: AVERAGE
        val frame = AaHighRes.SIZE
        shrink(drawProgram(used), Source(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture, matrix, content, frame.width, frame.height), window, viewport, used)
    }

    /** The whole 800×480 picture, [content] of [texture], averaged into a texture of 800×480 of its own. Leaves that framebuffer bound. */
    fun drawArea(texture: Int, matrix: FloatArray, content: CompositorMath.TexWindow, filter: ReductionFilter) {
        if (areaFbo == 0) makeArea()
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, areaFbo)
        draw(texture, matrix, CompositorGl.WHOLE_PICTURE, RectPx(0, 0, AaVideo.WIDTH, AaVideo.HEIGHT), content, filter)
    }

    /** What [drawArea] left, into [viewport] of the framebuffer bound now, with [filter]: what the look reads of an 800×480 picture. */
    fun drawAreaCopy(viewport: RectPx, filter: ReductionFilter) {
        val whole = CompositorGl.WHOLE_PICTURE
        shrink(copyProgramFor(filter), Source(GLES20.GL_TEXTURE_2D, areaTexture, identity, whole, AaVideo.WIDTH, AaVideo.HEIGHT), whole, viewport, filter)
    }

    // As in [CompositorGl]: the average has a short shader of its own, and the full filters' one is compiled only if one of them is asked for.
    private fun drawProgram(filter: ReductionFilter): Int {
        if (filter.isAverage) {
            if (boxProgram == 0) boxProgram = build(VERTEX, boxSource)
            return boxProgram
        }
        if (program == 0) program = build(VERTEX, CompositorGl.FILTER_FRAGMENT_SOURCE)
        return program
    }

    private fun copyProgramFor(filter: ReductionFilter): Int {
        if (filter.isAverage) {
            if (boxCopyProgram == 0) boxCopyProgram = build(VERTEX, copyOf(boxSource))
            return boxCopyProgram
        }
        if (copyProgram == 0) copyProgram = build(VERTEX, copyOf(CompositorGl.FILTER_FRAGMENT_SOURCE))
        return copyProgram
    }

    private fun makeArea() {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        areaTexture = ids[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, areaTexture)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, AaVideo.WIDTH, AaVideo.HEIGHT, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glGenFramebuffers(1, ids, 0)
        areaFbo = ids[0]
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, areaFbo)
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, areaTexture, 0)
    }

    private class Source(val target: Int, val texture: Int, val matrix: FloatArray, val content: CompositorMath.TexWindow, val width: Int, val height: Int)

    private fun shrink(prog: Int, source: Source, window: CompositorMath.TexWindow, viewport: RectPx, filter: ReductionFilter) {
        GLES20.glViewport(viewport.x, viewport.y, viewport.w, viewport.h)
        GLES20.glUseProgram(prog)
        val position = GLES20.glGetAttribLocation(prog, "aPosition")
        val texCoord = GLES20.glGetAttribLocation(prog, "aTexCoord")
        quad.position(0)
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, STRIDE, quad)
        GLES20.glEnableVertexAttribArray(position)
        quad.position(2)
        GLES20.glVertexAttribPointer(texCoord, 2, GLES20.GL_FLOAT, false, STRIDE, quad)
        GLES20.glEnableVertexAttribArray(texCoord)

        val content = source.content
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(prog, "uTexMatrix"), 1, false, source.matrix, 0)
        GLES20.glUniform4f(GLES20.glGetUniformLocation(prog, "uWindow"), window.offsetU, window.offsetV, window.scaleU, window.scaleV)
        GLES20.glUniform4f(GLES20.glGetUniformLocation(prog, "uContent"), content.offsetU, content.offsetV, content.scaleU, content.scaleV)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(prog, "uKernel"), filter.kernel.ordinal)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(prog, "uSharpen"), filter.sharpen)
        GLES20.glUniform2f(GLES20.glGetUniformLocation(prog, "uSrcSize"), source.width.toFloat(), source.height.toFloat())
        // One destination pixel, in the texture's own 0..1 coordinates: the footprint the filter averages over.
        GLES20.glUniform2f(
            GLES20.glGetUniformLocation(prog, "uDestStep"),
            window.scaleU * content.scaleU / viewport.w * kotlin.math.abs(source.matrix[0]),
            window.scaleV * content.scaleV / viewport.h * kotlin.math.abs(source.matrix[5]),
        )
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(source.target, source.texture)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(position)
        GLES20.glDisableVertexAttribArray(texCoord)
    }

    companion object {
        private val AVERAGE = ReductionFilter(ReductionFilter.Kernel.BOX)

        private const val MATRIX = 16
        private const val STRIDE = 16

        // Full-screen quad (triangle strip): pos.xy + tex.uv interleaved.
        private val QUAD = floatArrayOf(-1f, -1f, 0f, 0f, 1f, -1f, 1f, 0f, -1f, 1f, 0f, 1f, 1f, 1f, 1f, 1f)

        /** The compositor's vertex shader with the one more step: from the picture's coordinates (which stay the ones the black is decided by) into the larger texture. */
        internal val VERTEX by lazy {
            CompositorGl.VERTEX_SOURCE
                .replace("uniform vec4 uWindow;", "uniform vec4 uWindow;\nuniform vec4 uContent;")
                .replace("vec4(u, v, 0.0, 1.0)", "vec4(uContent.xy + vec2(u, v) * uContent.zw, 0.0, 1.0)")
        }

        /** A shrinking shader [source] over a plain texture, for the copy of the 800×480 area. */
        internal fun copyOf(source: String): String = source
            .replace("#extension GL_OES_EGL_image_external : require", "")
            .replace("samplerExternalOES", "sampler2D")
    }
}
