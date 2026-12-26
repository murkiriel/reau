package com.reau.app.card.motion

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import androidx.core.graphics.createBitmap
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/**
 * A surface for a video decoder, off screen: the graphics chip turns whatever colour layout the decoder writes into ARGB, already at the kept size, upright and cropped. Made, used and
 * closed on one thread.
 */
internal class GlPictures : Closeable {
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var surfaceNow: EGLSurface = EGL14.EGL_NO_SURFACE
    private var config: EGLConfig? = null
    private var texture: SurfaceTexture? = null
    private var thread: HandlerThread? = null
    private val arrived = Semaphore(0)
    private val transform = FloatArray(16)
    private var program = 0
    private var name = 0
    private var width = 0
    private var height = 0
    private var turns = 0

    /** What the decoder is given. */
    var surface: Surface? = null
        private set

    fun open() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "off-screen drawing: initialize" }
        val wanted = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        check(EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, count, 0) && count[0] > 0) { "off-screen drawing: config" }
        config = configs[0]
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        check(context != EGL14.EGL_NO_CONTEXT) { "off-screen drawing: context" }
        current(1, 1)
        program = build()
        name = externalTexture()
        val listening = HandlerThread("wallpaper-video").apply { start() }
        thread = listening
        val made = SurfaceTexture(name)
        made.setOnFrameAvailableListener({ arrived.release() }, Handler(listening.looper))
        texture = made
        surface = Surface(made)
    }

    /** The pictures read from now on are [w]×[h], the decoder's turned [quarters] quarter turns clockwise. */
    fun sizeTo(w: Int, h: Int, quarters: Int) {
        width = w
        height = h
        turns = quarters
        current(w, h)
    }

    /** Takes the picture the decoder was just told to draw; false when it does not arrive in [ms]. */
    fun awaitPicture(ms: Long): Boolean {
        if (!arrived.tryAcquire(ms, TimeUnit.MILLISECONDS)) return false
        checkNotNull(texture).updateTexImage()
        return true
    }

    /** The last picture taken, of [storedW]×[storedH] as the decoder made it, as a bitmap of the size asked for. */
    fun read(storedW: Int, storedH: Int): Bitmap {
        checkNotNull(texture).getTransformMatrix(transform)
        GLES20.glViewport(0, 0, width, height)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, name)
        attribute("position", CORNERS)
        attribute("where", CORNERS_READ[turns])
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "transform"), 1, false, transform, 0)
        // Reduced more than the filter covers: each pixel is the average of a grid of taps over the area it stands for.
        val across = if (turns % 2 == 1) height else width
        val down = if (turns % 2 == 1) width else height
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "taps"), MotionGeometry.taps(storedW, storedH, across, down))
        GLES20.glUniform2f(GLES20.glGetUniformLocation(program, "pixel"), 1f / across, 1f / down)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        val pixels = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder())
        GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
        check(GLES20.glGetError() == GLES20.GL_NO_ERROR) { "off-screen drawing: drawing" }
        pixels.rewind()
        return createBitmap(width, height).apply { copyPixelsFromBuffer(pixels) }
    }

    private fun attribute(of: String, values: FloatArray) {
        val at = GLES20.glGetAttribLocation(program, of)
        GLES20.glVertexAttribPointer(at, 2, GLES20.GL_FLOAT, false, 0, floats(values))
        GLES20.glEnableVertexAttribArray(at)
    }

    private fun current(w: Int, h: Int) {
        val next = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, w, EGL14.EGL_HEIGHT, h, EGL14.EGL_NONE), 0)
        check(next != EGL14.EGL_NO_SURFACE) { "off-screen drawing: surface" }
        check(EGL14.eglMakeCurrent(display, next, next, context)) { "off-screen drawing: current" }
        if (surfaceNow != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surfaceNow)
        surfaceNow = next
    }

    private fun externalTexture(): Int {
        val names = IntArray(1)
        GLES20.glGenTextures(1, names, 0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, names[0])
        for (p in intArrayOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER)) {
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, p, GLES20.GL_LINEAR)
        }
        for (p in intArrayOf(GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T)) {
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, p, GLES20.GL_CLAMP_TO_EDGE)
        }
        return names[0]
    }

    private fun build(): Int {
        val made = GLES20.glCreateProgram()
        for ((type, code) in listOf(GLES20.GL_VERTEX_SHADER to VERTEX, GLES20.GL_FRAGMENT_SHADER to FRAGMENT)) {
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, code)
            GLES20.glCompileShader(shader)
            GLES20.glAttachShader(made, shader)
            GLES20.glDeleteShader(shader)
        }
        GLES20.glLinkProgram(made)
        val linked = IntArray(1)
        GLES20.glGetProgramiv(made, GLES20.GL_LINK_STATUS, linked, 0)
        check(linked[0] == GLES20.GL_TRUE) { "off-screen drawing: program" }
        return made
    }

    private fun floats(values: FloatArray): FloatBuffer =
        ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(values)
            rewind()
        }

    override fun close() {
        surface?.release()
        texture?.release()
        thread?.quitSafely()
        if (display == EGL14.EGL_NO_DISPLAY) return
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        if (surfaceNow != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surfaceNow)
        if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
        EGL14.eglReleaseThread()
        EGL14.eglTerminate(display)
    }

    private companion object {
        val CORNERS = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)

        /**
         * Where in the decoder's picture (0,0 at its bottom left, as a texture has it) each of [CORNERS] reads, for 0 to 3 quarter turns clockwise. The rows come back from the bottom
         * one up, so the picture is drawn upside down: the first row read is its top one.
         */
        val CORNERS_READ = arrayOf(
            floatArrayOf(0f, 1f, 1f, 1f, 0f, 0f, 1f, 0f),
            floatArrayOf(0f, 0f, 0f, 1f, 1f, 0f, 1f, 1f),
            floatArrayOf(1f, 0f, 0f, 0f, 1f, 1f, 0f, 1f),
            floatArrayOf(1f, 1f, 1f, 0f, 0f, 1f, 0f, 0f),
        )

        const val VERTEX = """
            attribute vec2 position;
            attribute vec2 where;
            varying vec2 at;
            void main() {
                gl_Position = vec4(position, 0.0, 1.0);
                at = where;
            }
        """
        const val FRAGMENT = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES picture;
            uniform mat4 transform;
            uniform vec2 pixel;
            uniform int taps;
            varying vec2 at;
            void main() {
                vec3 sum = vec3(0.0);
                float n = float(taps);
                for (int i = 0; i < 4; i++) {
                    if (i >= taps) break;
                    for (int j = 0; j < 4; j++) {
                        if (j >= taps) break;
                        vec2 p = at + pixel * ((vec2(float(i), float(j)) + 0.5) / n - 0.5);
                        sum += texture2D(picture, (transform * vec4(p, 0.0, 1.0)).xy).rgb;
                    }
                }
                gl_FragColor = vec4(sum / (n * n), 1.0);
            }
        """
    }
}
