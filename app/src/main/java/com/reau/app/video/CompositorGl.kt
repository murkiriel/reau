// Derived from OpenCfMoto (AGPL-3.0): app/src/main/java/dev/zanderp/opencfmoto/AaCompositor.kt, commit 0abbe2a.
// Kept from it: the EGL setup (recordable RGBA8888 config, ES2 context, a 1x1 pbuffer to stay current before there
// is an output), the external-texture SurfaceTexture input, the quad, the shader program and its build helper.
// Changes: split from the compositor's thread and clock (DashCompositor.kt); the shader samples a free window of
// the source (uWindow) instead of a centred crop (uCrop); one output only (the phone preview target is cut); the
// presentation time is given by the caller instead of System.nanoTime(); failures throw instead of being ignored;
// the phone preview came back, drawn after the encoder's frame with no vsync wait;
// eglTerminate is not called (the display is shared by the whole process).
package com.reau.app.video

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Handler
import android.view.Surface
import com.reau.app.dash.DashConfig
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * The OpenGL side of [DashCompositor]: an EGL context, the texture Android Auto's decoder renders into, and one
 * output surface (the encoder's) to draw a window of that texture on. The standard SurfaceTexture→encoder pattern
 * (Grafika), by way of OpenCfMoto's AaCompositor.
 *
 * No thread of its own: every method must be called on the one thread that called [start].
 */
// One function per OpenGL step (EGL setup, program, input, the dash's output, the phone's preview, release): split
// further, they would only pass the same EGL handles around.
@Suppress("TooManyFunctions")
internal class CompositorGl(
    /** The shader that shrinks by average ([ReductionFilter.isAverage]), what the look reads with. A test hands the full filters' one, to compare the bytes of the two. */
    private val boxSource: String = BOX_FRAGMENT_SOURCE,
) {

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglConfig: EGLConfig? = null
    private var pbuffer: EGLSurface = EGL14.EGL_NO_SURFACE // keeps a current surface before output exists
    private var windowSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var previewSurface: EGLSurface = EGL14.EGL_NO_SURFACE // the phone's own screen, while it shows Android Auto
    private var webSurface: EGLSurface = EGL14.EGL_NO_SURFACE // the web viewers' encoder, while a browser watches

    // The surface of the next output, made while the one that is there goes on ([reserveOutput]).
    private val nextOutput = MadeAhead<Surface, EGLSurface>(::outputSurfaceOf) { EGL14.eglDestroySurface(eglDisplay, it) }

    private var program = 0
    private var textureId = 0
    private var surfaceTexture: SurfaceTexture? = null

    /** How the picture is shrunk. The stream only uses the default; the others are for the bench. */
    var reductionFilter: ReductionFilter = ReductionFilter.CURRENT

    /**
     * Where the picture the windows are written in sits inside the texture Android Auto's decoder renders into ([com.reau.app.aa.AaHighRes.windowFor]); null (as always): the picture is the whole
     * texture, and nothing here changes. With one, [ScaledPicture] draws every window, the picture for [look] taken to 800×480 by average first.
     */
    var content: CompositorMath.TexWindow? = null
    private val scaled = ScaledPicture(::buildProgram, boxSource)

    // The variants of the reduction filter: one more program, built the first time one is asked for.
    private var filterProgram = 0

    // The average alone ([boxSource]), a program of its own: inside the full filters' one a Moto G Play took up to 19 s to compile it (bench of 30/12/2026).
    private var boxProgram = 0
    private var inputW = 1
    private var inputH = 1

    // The stats text over the dash's frame (StatsOverlay): its own small program and a plain 2-D texture.
    private var overlayProgram = 0
    private var overlayPosition = 0
    private var overlayTexCoord = 0
    private var overlayTexture = 0
    private var overlayW = 0
    private var overlayH = 0

    // The "picture stuck" badge (StaleBadgeInk): the same program, a texture of its own.
    private var badgeTexture = 0
    private var buttonTexture = 0
    private var buttonW = 0
    private var buttonH = 0
    private var badgeW = 0
    private var badgeH = 0

    // The joystick's legend (LegendInk): the same program, a texture of its own.
    private var legendTexture = 0
    private var legendW = 0
    private var legendH = 0

    // The volume card (VolumeCardInk): the same program, a texture of its own.
    private var volumeTexture = 0
    private var volumeW = 0
    private var volumeH = 0

    // The call card (CallCardInk): the same program, a texture of its own.
    private var callTexture = 0
    private var callW = 0
    private var callH = 0

    // The info ring (InfoRingInk): the same program, a texture of its own.
    private var ringTexture = 0
    private var ringW = 0
    private var ringH = 0

    // The FPS test card (FpsTestCardInk): the same program, a texture of its own that is written again for every frame, from one bitmap that is kept.
    private var testTexture = 0
    private var testW = 0
    private var testH = 0
    // The millisecond clock (MsClockInk): a texture made only when the clock is first drawn, so with it off nothing here changes.
    private var clockTexture = 0
    private var clockW = 0
    private var clockH = 0
    private val overlayQuad: FloatBuffer = ByteBuffer.allocateDirect(4 * 4 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private var inputSurface: Surface? = null
    private val texMatrix = FloatArray(16)

    val hasOutput: Boolean get() = windowSurface != EGL14.EGL_NO_SURFACE

    // The size of the output surface (the encoder's), which is also the area everything is composed in, 1:1: the picture's rectangle, the black bands and the
    // overlays are all in its pixels, the overlays at the same pixels from the top left as in the dash's own 526x300 frame (nothing is scaled; the
    // 528x304 only has 2 columns and 4 rows more, to the right and below). Only the dash's output has it: the preview, the web viewers' output and the
    // small copies of the picture are drawn at their own sizes.
    private var outputW = DashGlass.FRAME_W
    private var outputH = DashGlass.FRAME_H

    // Full-screen quad (triangle strip): pos.xy + tex.uv interleaved.
    private val quad: FloatBuffer = ByteBuffer
        .allocateDirect(4 * 4 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(
                floatArrayOf(
                    -1f, -1f, 0f, 0f,
                    1f, -1f, 1f, 0f,
                    -1f, 1f, 0f, 1f,
                    1f, 1f, 1f, 1f,
                ),
            )
            position(0)
        }

    /** Brings up EGL and the shader. Throws [IllegalStateException] with the step that failed. */
    fun start() {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        check(EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) { "eglInitialize failed" }
        val cfgAttrs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGLExt.EGL_RECORDABLE_ANDROID, 1,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfig = IntArray(1)
        check(EGL14.eglChooseConfig(eglDisplay, cfgAttrs, 0, configs, 0, 1, numConfig, 0) && numConfig[0] > 0) {
            "no recordable EGL config"
        }
        eglConfig = configs[0]
        val ctxAttrs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
        eglContext = EGL14.eglCreateContext(eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT, ctxAttrs, 0)
        check(eglContext != EGL14.EGL_NO_CONTEXT) { "eglCreateContext failed" }
        // 1x1 pbuffer so the context can be current before we have an output window surface.
        pbuffer = EGL14.eglCreatePbufferSurface(
            eglDisplay, eglConfig, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0,
        )
        check(EGL14.eglMakeCurrent(eglDisplay, pbuffer, pbuffer, eglContext)) { "eglMakeCurrent failed" }
        initProgram()
    }

    private fun initProgram() {
        val vs = VERTEX_SOURCE
        val fs = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTexCoord;
            varying vec2 vPicture;
            uniform samplerExternalOES sTexture;
            void main() {
                // A window past the picture's edge shows black there, not the edge's pixels smeared
                if (vPicture.x < 0.0 || vPicture.x > 1.0 || vPicture.y < 0.0 || vPicture.y > 1.0) {
                    gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0);
                } else {
                    gl_FragColor = texture2D(sTexture, vTexCoord);
                }
            }
        """.trimIndent()
        program = buildProgram(vs, fs)
        Matrix.setIdentityM(texMatrix, 0)

        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        textureId = ids[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    }

    private fun buildProgram(vsSrc: String, fsSrc: String): Int {
        fun compile(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src)
            GLES20.glCompileShader(s)
            val status = IntArray(1)
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, status, 0)
            check(status[0] == GLES20.GL_TRUE) { "shader compile failed: ${GLES20.glGetShaderInfoLog(s)}" }
            return s
        }
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, compile(GLES20.GL_VERTEX_SHADER, vsSrc))
        GLES20.glAttachShader(p, compile(GLES20.GL_FRAGMENT_SHADER, fsSrc))
        GLES20.glLinkProgram(p)
        val status = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, status, 0)
        check(status[0] == GLES20.GL_TRUE) { "program link failed: ${GLES20.glGetProgramInfoLog(p)}" }
        return p
    }

    /**
     * Creates the surface the decoder renders into, for pictures of [width]×[height]. [onPicture] is called on
     * [handler]'s thread (which must be this object's thread) for every picture that arrives.
     */
    fun createInput(width: Int, height: Int, handler: Handler, onPicture: () -> Unit): Surface {
        val texture = SurfaceTexture(textureId)
        texture.setDefaultBufferSize(width, height)
        inputW = width
        inputH = height
        texture.setOnFrameAvailableListener({ onPicture() }, handler)
        surfaceTexture = texture
        return Surface(texture).also { inputSurface = it }
    }

    /** The input's size for a producer that does not give its own (the decoder does; the card's canvas does not). */
    fun resizeInput(width: Int, height: Int) {
        surfaceTexture?.setDefaultBufferSize(width, height)
        inputW = width
        inputH = height
    }

    /**
     * The picture of the stats text ([StatsOverlayInk.render]), or null for none; copied into a texture at once, so the
     * caller may recycle it. Drawn by [drawOverlay].
     */
    fun setOverlay(bitmap: Bitmap?) {
        if (bitmap == null) {
            overlayW = 0
            overlayH = 0
            return
        }
        if (overlayProgram == 0) initOverlay()
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, overlayTexture)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        overlayW = bitmap.width
        overlayH = bitmap.height
    }

    /** The picture of the last-button text ([ButtonOverlayInk.render]), or null for none; copied at once, as [setOverlay] does. Drawn by [drawButton]. */
    fun setButton(bitmap: Bitmap?) {
        if (bitmap == null) {
            buttonW = 0
            buttonH = 0
            return
        }
        if (overlayProgram == 0) initOverlay()
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, buttonTexture)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        buttonW = bitmap.width
        buttonH = bitmap.height
    }

    /** The picture of the "picture stuck" badge ([StaleBadgeInk.render]), or null for none; copied at once, as [setOverlay] does. */
    fun setBadge(bitmap: Bitmap?) {
        if (bitmap == null) {
            badgeW = 0
            badgeH = 0
            return
        }
        if (overlayProgram == 0) initOverlay()
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, badgeTexture)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        badgeW = bitmap.width
        badgeH = bitmap.height
    }

    /** The picture of the joystick's legend ([LegendInk.render]), or null for none; copied at once, as [setOverlay] does. Drawn by [drawLegend]. */
    fun setLegend(bitmap: Bitmap?) {
        if (bitmap == null) {
            legendW = 0
            legendH = 0
            return
        }
        if (overlayProgram == 0) initOverlay()
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, legendTexture)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        legendW = bitmap.width
        legendH = bitmap.height
    }

    /** The picture of the volume card ([VolumeCardInk.render]), or null for none; copied at once, as [setOverlay] does. Drawn by [drawVolumeCard]. */
    fun setVolumeCard(bitmap: Bitmap?) {
        if (bitmap == null) {
            volumeW = 0
            volumeH = 0
            return
        }
        if (overlayProgram == 0) initOverlay()
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, volumeTexture)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        volumeW = bitmap.width
        volumeH = bitmap.height
    }

    /** The picture of the call card ([CallCardInk.render]), or null for none; copied at once, as [setOverlay] does. Drawn by [drawCallCard]. */
    fun setCallCard(bitmap: Bitmap?) {
        if (bitmap == null) {
            callW = 0
            callH = 0
            return
        }
        if (overlayProgram == 0) initOverlay()
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, callTexture)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        callW = bitmap.width
        callH = bitmap.height
    }

    /** The picture of the info ring ([InfoRingInk.render]), or null for none; copied at once, as [setOverlay] does. */
    fun setRing(bitmap: Bitmap?) {
        if (bitmap == null) {
            ringW = 0
            ringH = 0
            return
        }
        if (overlayProgram == 0) initOverlay()
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ringTexture)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        ringW = bitmap.width
        ringH = bitmap.height
    }

    /**
     * The picture of the FPS test card ([FpsTestCardInk.draw]), whole frame, or null for none. Written into the texture at once, so the caller keeps its bitmap and draws on it again for the
     * next frame: a texture of the same size is written over ([GLUtils.texSubImage2D]), not made again. Drawn by [drawTestCard].
     */
    fun setTestCard(bitmap: Bitmap?) {
        if (bitmap == null) {
            testW = 0
            testH = 0
            return
        }
        if (overlayProgram == 0) initOverlay()
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, testTexture)
        if (testW == bitmap.width && testH == bitmap.height) {
            GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bitmap)
        } else {
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
            testW = bitmap.width
            testH = bitmap.height
        }
    }

    /** The picture of the millisecond clock ([MsClockInk.render]), written again for every frame that carries it. Drawn by [drawClock]. */
    fun setClock(bitmap: Bitmap) {
        if (overlayProgram == 0) initOverlay()
        if (clockTexture == 0) {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            clockTexture = ids[0]
            clockW = 0
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, clockTexture)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, clockTexture)
        if (clockW == bitmap.width && clockH == bitmap.height) {
            GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bitmap)
        } else {
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
            clockW = bitmap.width
            clockH = bitmap.height
        }
    }

    /** Lays the millisecond clock with its box's top-left corner at ([x], [y]), as [drawOverlay] does. Nothing without a picture from [setClock]. */
    fun drawClock(x: Int, y: Int) = drawQuad(clockTexture, clockW, clockH, x, y)

    private fun initOverlay() {
        val vs = """
            attribute vec4 aPosition;
            attribute vec2 aTexCoord;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = aPosition;
                vTexCoord = aTexCoord;
            }
        """.trimIndent()
        val fs = """
            precision mediump float;
            varying vec2 vTexCoord;
            uniform sampler2D sTexture;
            void main() {
                gl_FragColor = texture2D(sTexture, vTexCoord);
            }
        """.trimIndent()
        overlayProgram = buildProgram(vs, fs)
        overlayPosition = GLES20.glGetAttribLocation(overlayProgram, "aPosition")
        overlayTexCoord = GLES20.glGetAttribLocation(overlayProgram, "aTexCoord")
        val ids = IntArray(8)
        GLES20.glGenTextures(8, ids, 0)
        overlayTexture = ids[0]
        badgeTexture = ids[1]
        ringTexture = ids[2]
        buttonTexture = ids[3]
        legendTexture = ids[4]
        testTexture = ids[5]
        volumeTexture = ids[6]
        callTexture = ids[7]
        for (texture in ids) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        }
    }

    /**
     * Lays the stats text over what [draw] drew on the output, its box's top-left corner at ([x], [y]) in the dash's
     * frame (rows counted from the top, as they are seen). Nothing without a picture from [setOverlay]. The
     * bitmap is premultiplied, so it blends as (1, 1 − alpha).
     */
    fun drawOverlay(x: Int, y: Int) = drawQuad(overlayTexture, overlayW, overlayH, x, y)

    /** Lays the FPS test card over the whole output, the picture of Android Auto not drawn under it. Nothing without a picture from [setTestCard]. */
    fun drawTestCard() = drawQuad(testTexture, testW, testH, 0, 0)

    /** Lays the last-button text with its box's top-left corner at ([x], [y]), as [drawOverlay] does. Nothing without a picture from [setButton]. */
    fun drawButton(x: Int, y: Int) = drawQuad(buttonTexture, buttonW, buttonH, x, y)

    /** Lays the "picture stuck" badge at the bottom centre, over what [draw] drew (and over the stats text, if it is there). Nothing without a picture from [setBadge]. */
    fun drawBadge() {
        val (x, y) = StaleBadgeInk.corner(badgeW, badgeH)
        drawQuad(badgeTexture, badgeW, badgeH, x, y)
    }

    /** Lays the joystick's legend in the middle of the frame, over what [draw] drew. Nothing without a picture from [setLegend]. */
    fun drawLegend() {
        val (x, y) = LegendLayout.corner(legendW, legendH)
        drawQuad(legendTexture, legendW, legendH, x, y)
    }

    /** Lays the volume card at the top of the frame, over what [draw] drew. Nothing without a picture from [setVolumeCard]. */
    fun drawVolumeCard() = drawQuad(volumeTexture, volumeW, volumeH, VolumeCardLayout.X, VolumeCardLayout.Y)

    /** Lays the call card at the top of the frame, over what [draw] drew. Nothing without a picture from [setCallCard]. */
    fun drawCallCard() = drawQuad(callTexture, callW, callH, CallCardLayout.X, CallCardLayout.Y)

    /** Lays the info ring on the right of the frame, over what [draw] drew. Nothing without a picture from [setRing]. */
    fun drawRing() = drawQuad(ringTexture, ringW, ringH, if (ringInPlace) InfoRingSpot.PLACE_X else InfoRingSpot.X, InfoRingSpot.Y)

    /** Whether the ring is laid in the place of the dash's manoeuvre bubble (on the left) instead of on the right. Read and written on the GL thread. */
    var ringInPlace = false

    private fun drawQuad(texture: Int, width: Int, height: Int, x: Int, y: Int) {
        if (width == 0 || height == 0) return
        val q = CompositorMath.overlayQuad(RectPx(x, y, width, height), outputW, outputH)
        overlayQuad.clear()
        overlayQuad.put(floatArrayOf(q.left, q.bottom, 0f, 1f, q.right, q.bottom, 1f, 1f, q.left, q.top, 0f, 0f, q.right, q.top, 1f, 0f))
        GLES20.glViewport(0, 0, outputW, outputH)
        GLES20.glUseProgram(overlayProgram)
        overlayQuad.position(0)
        GLES20.glVertexAttribPointer(overlayPosition, 2, GLES20.GL_FLOAT, false, QUAD_STRIDE, overlayQuad)
        GLES20.glEnableVertexAttribArray(overlayPosition)
        overlayQuad.position(2)
        GLES20.glVertexAttribPointer(overlayTexCoord, 2, GLES20.GL_FLOAT, false, QUAD_STRIDE, overlayQuad)
        GLES20.glEnableVertexAttribArray(overlayTexCoord)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glDisableVertexAttribArray(overlayPosition)
        GLES20.glDisableVertexAttribArray(overlayTexCoord)
    }

    // A tiny copy of the picture for [look]: a framebuffer with a texture of its own, made on the first look.
    private var lookFbo = 0
    private var lookTexture = 0
    private val lookPixels: ByteBuffer = ByteBuffer.allocateDirect(PictureLook.SAMPLE_W * PictureLook.SAMPLE_H * 4).order(ByteOrder.nativeOrder())

    /**
     * The latched picture shrunk to [PictureLook.SAMPLE_W]×[PictureLook.SAMPLE_H], as RGBA bytes with the top row first, or null if it could not be taken: what
     * [PictureLook] reads. It is drawn the way the preview does, into a framebuffer, with the box filter (the average of each block, what the classifier was trained
     * on; see [PictureLook]); the output surfaces are left as they were (each draw makes its own current again).
     */
    fun look(): ByteArray? {
        if (!EGL14.eglMakeCurrent(eglDisplay, pbuffer, pbuffer, eglContext)) return null
        if (lookFbo == 0) {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            lookTexture = ids[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lookTexture)
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, PictureLook.SAMPLE_W, PictureLook.SAMPLE_H, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null,
            )
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glGenFramebuffers(1, ids, 0)
            lookFbo = ids[0]
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, lookFbo)
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, lookTexture, 0)
        } else {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, lookFbo)
        }
        val complete = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE
        var bytes: ByteArray? = null
        if (complete) {
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            val inside = content
            if (inside == null) {
                drawQuad(WHOLE_PICTURE, RectPx(0, 0, PictureLook.SAMPLE_W, PictureLook.SAMPLE_H), LOOK_FILTER)
            } else {
                surfaceTexture?.getTransformMatrix(texMatrix)
                scaled.drawArea(textureId, texMatrix, inside, LOOK_FILTER)
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, lookFbo)
                scaled.drawAreaCopy(RectPx(0, 0, PictureLook.SAMPLE_W, PictureLook.SAMPLE_H), LOOK_FILTER)
            }
            lookPixels.clear()
            GLES20.glReadPixels(0, 0, PictureLook.SAMPLE_W, PictureLook.SAMPLE_H, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, lookPixels)
            val bottomUp = ByteArray(PictureLook.SAMPLE_W * PictureLook.SAMPLE_H * 4).also { lookPixels.rewind(); lookPixels.get(it) }
            bytes = PictureLook.topDown(bottomUp, PictureLook.SAMPLE_W, PictureLook.SAMPLE_H) // glReadPixels starts at the bottom row
        }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        return bytes
    }

    /** Takes the newest picture into the texture. False if there was none to take or the surface is gone. */
    fun latch(): Boolean = runCatching { checkNotNull(surfaceTexture).updateTexImage() }.isSuccess

    /**
     * Makes [encoderSurface], whose buffers are [size] (the encoder's), the output, letting go of the previous one first. Throws when EGL refuses it, which
     * can no longer happen to one that [reserveOutput] made ahead.
     */
    fun attachOutput(encoderSurface: Surface, size: DashConfig.FrameSize = DashConfig.FULL_FRAME) {
        detachOutput()
        outputW = size.width
        outputH = size.height
        windowSurface = nextOutput.take(encoderSurface) ?: outputSurfaceOf(encoderSurface)
    }

    /** Makes the surface of the next output with the one that is there untouched, for [attachOutput] to take. Throws when EGL refuses it. */
    fun reserveOutput(encoderSurface: Surface) = nextOutput.prepare(encoderSurface)

    /** Lets go of what [reserveOutput] made for [encoderSurface], when no [attachOutput] took it. */
    fun dropReserved(encoderSurface: Surface) = nextOutput.drop(encoderSurface)

    private fun outputSurfaceOf(encoderSurface: Surface): EGLSurface {
        val made = EGL14.eglCreateWindowSurface(eglDisplay, eglConfig, encoderSurface, intArrayOf(EGL14.EGL_NONE), 0)
        check(made != EGL14.EGL_NO_SURFACE) { "eglCreateWindowSurface failed: 0x${Integer.toHexString(EGL14.eglGetError())}" }
        return made
    }

    fun detachOutput() {
        if (!hasOutput) return
        EGL14.eglMakeCurrent(eglDisplay, pbuffer, pbuffer, eglContext)
        EGL14.eglDestroySurface(eglDisplay, windowSurface)
        windowSurface = EGL14.EGL_NO_SURFACE
    }

    val hasPreview: Boolean get() = previewSurface != EGL14.EGL_NO_SURFACE

    /** Makes [surface] (the phone's preview screen) a second output, letting go of the previous one first. */
    fun attachPreview(surface: Surface) {
        detachPreview()
        previewSurface = EGL14.eglCreateWindowSurface(eglDisplay, eglConfig, surface, intArrayOf(EGL14.EGL_NONE), 0)
        check(hasPreview) { "eglCreateWindowSurface (preview) failed: 0x${Integer.toHexString(EGL14.eglGetError())}" }
    }

    /**
     * The size the preview's EGL surface really has now: the window's buffer as the system gave it, read with the surface current (the buffer of a window whose size changed is taken then), or null with no preview
     * or when the system says none.
     */
    fun previewSize(): Pair<Int, Int>? {
        if (!hasPreview || !EGL14.eglMakeCurrent(eglDisplay, previewSurface, previewSurface, eglContext)) return null
        val w = IntArray(1)
        val h = IntArray(1)
        val ok = EGL14.eglQuerySurface(eglDisplay, previewSurface, EGL14.EGL_WIDTH, w, 0) &&
            EGL14.eglQuerySurface(eglDisplay, previewSurface, EGL14.EGL_HEIGHT, h, 0)
        return if (ok && w[0] > 0 && h[0] > 0) w[0] to h[0] else null
    }

    fun detachPreview() {
        if (!hasPreview) return
        EGL14.eglMakeCurrent(eglDisplay, pbuffer, pbuffer, eglContext)
        EGL14.eglDestroySurface(eglDisplay, previewSurface)
        previewSurface = EGL14.EGL_NO_SURFACE
    }

    /**
     * Draws the [window] (the whole by default) of the latched picture into [viewport] of the [canvasW]×[canvasH] preview, on black, and shows it.
     * The swap does not wait for the phone's vsync (interval 0), so it never holds the dash's next frame back.
     * False if the preview surface refused it (the screen went away).
     */
    fun drawPreview(canvasW: Int, canvasH: Int, viewport: RectPx, window: CompositorMath.TexWindow = WHOLE_PICTURE): Boolean {
        if (!EGL14.eglMakeCurrent(eglDisplay, previewSurface, previewSurface, eglContext)) return false
        EGL14.eglSwapInterval(eglDisplay, 0)
        GLES20.glViewport(0, 0, canvasW, canvasH)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        drawQuad(window, viewport)
        return EGL14.eglSwapBuffers(eglDisplay, previewSurface)
    }

    val hasWeb: Boolean get() = webSurface != EGL14.EGL_NO_SURFACE

    /** Makes [surface] (the web encoder's input) one more output, letting go of the previous one first. */
    fun attachWeb(surface: Surface) {
        detachWeb()
        webSurface = EGL14.eglCreateWindowSurface(eglDisplay, eglConfig, surface, intArrayOf(EGL14.EGL_NONE), 0)
        check(hasWeb) { "eglCreateWindowSurface (web) failed: 0x${Integer.toHexString(EGL14.eglGetError())}" }
    }

    fun detachWeb() {
        if (!hasWeb) return
        EGL14.eglMakeCurrent(eglDisplay, pbuffer, pbuffer, eglContext)
        EGL14.eglDestroySurface(eglDisplay, webSurface)
        webSurface = EGL14.EGL_NO_SURFACE
    }

    /**
     * Draws the [window] (the whole latched picture by default) over the [canvasW]×[canvasH] web surface and posts it to its encoder with [stampNs].
     * The swap does not wait for any vsync. False if the surface refused it (the encoder is gone).
     */
    fun drawWeb(canvasW: Int, canvasH: Int, stampNs: Long, window: CompositorMath.TexWindow = WHOLE_PICTURE): Boolean {
        if (!EGL14.eglMakeCurrent(eglDisplay, webSurface, webSurface, eglContext)) return false
        EGL14.eglSwapInterval(eglDisplay, 0)
        GLES20.glViewport(0, 0, canvasW, canvasH)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        drawQuad(window, RectPx(0, 0, canvasW, canvasH))
        EGLExt.eglPresentationTimeANDROID(eglDisplay, webSurface, stampNs)
        return EGL14.eglSwapBuffers(eglDisplay, webSurface)
    }

    /**
     * Clears the output to black and, with a [window], draws that part of the latched picture into [viewport]
     * (OpenGL coordinates). Nothing is shown until [post].
     */
    /** Paints [rects] (GL pixels of the output) black, over what is drawn: the rider's cover. */
    fun fillBlack(rects: List<RectPx>) {
        if (rects.isEmpty()) return
        GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        for (r in rects) {
            GLES20.glScissor(r.x, r.y, r.w, r.h)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        }
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
    }

    fun draw(window: CompositorMath.TexWindow?, viewport: RectPx) {
        EGL14.eglMakeCurrent(eglDisplay, windowSurface, windowSurface, eglContext)
        GLES20.glViewport(0, 0, outputW, outputH)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        if (window == null) return
        drawQuad(window, viewport)
    }

    /** Draws the picture's [window] into [viewport]; with [filter] (the small copy of [look]) instead of the stream's [reductionFilter]. */
    private fun drawQuad(window: CompositorMath.TexWindow, viewport: RectPx, filter: ReductionFilter? = null) {
        surfaceTexture?.getTransformMatrix(texMatrix)
        content?.let { return scaled.draw(textureId, texMatrix, window, viewport, it, filter ?: reductionFilter) }
        GLES20.glViewport(viewport.x, viewport.y, viewport.w, viewport.h)
        val variant = (filter ?: reductionFilter).takeUnless { it.isCurrent }
        val prog = when {
            variant == null -> program
            variant.isAverage -> boxProgram()
            else -> filterProgram()
        }
        GLES20.glUseProgram(prog)
        val position = GLES20.glGetAttribLocation(prog, "aPosition")
        val texCoord = GLES20.glGetAttribLocation(prog, "aTexCoord")

        quad.position(0)
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, QUAD_STRIDE, quad)
        GLES20.glEnableVertexAttribArray(position)
        quad.position(2)
        GLES20.glVertexAttribPointer(texCoord, 2, GLES20.GL_FLOAT, false, QUAD_STRIDE, quad)
        GLES20.glEnableVertexAttribArray(texCoord)

        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(prog, "uTexMatrix"), 1, false, texMatrix, 0)
        GLES20.glUniform4f(GLES20.glGetUniformLocation(prog, "uWindow"), window.offsetU, window.offsetV, window.scaleU, window.scaleV)
        if (variant != null) {
            GLES20.glUniform1i(GLES20.glGetUniformLocation(prog, "uKernel"), variant.kernel.ordinal)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(prog, "uSharpen"), variant.sharpen)
            GLES20.glUniform2f(GLES20.glGetUniformLocation(prog, "uSrcSize"), inputW.toFloat(), inputH.toFloat())
            // One destination pixel, in the picture's own 0..1 coordinates: the footprint the filter averages over.
            GLES20.glUniform2f(
                GLES20.glGetUniformLocation(prog, "uDestStep"),
                window.scaleU / viewport.w * kotlin.math.abs(texMatrix[0]),
                window.scaleV / viewport.h * kotlin.math.abs(texMatrix[5]),
            )
        }

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        GLES20.glDisableVertexAttribArray(position)
        GLES20.glDisableVertexAttribArray(texCoord)
    }

    private fun boxProgram(): Int {
        if (boxProgram == 0) boxProgram = buildProgram(VERTEX_SOURCE, boxSource)
        return boxProgram
    }

    private fun filterProgram(): Int {
        if (filterProgram == 0) filterProgram = buildProgram(VERTEX_SOURCE, FILTER_FRAGMENT_SOURCE)
        return filterProgram
    }

    /** Hands the drawn frame to the encoder with presentation time [stampMs]. False if the surface refused it. */
    fun post(stampMs: Long): Boolean {
        EGLExt.eglPresentationTimeANDROID(eglDisplay, windowSurface, stampMs * NS_PER_MS)
        return EGL14.eglSwapBuffers(eglDisplay, windowSurface)
    }

    fun release() {
        runCatching { detachWeb() }
        runCatching { detachPreview() }
        runCatching { detachOutput() }
        runCatching { nextOutput.drop() }
        runCatching { inputSurface?.release() }
        inputSurface = null
        runCatching { surfaceTexture?.release() }
        surfaceTexture = null
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (pbuffer != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, pbuffer)
            if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
        }
        pbuffer = EGL14.EGL_NO_SURFACE
        eglDisplay = EGL14.EGL_NO_DISPLAY
        eglContext = EGL14.EGL_NO_CONTEXT
    }

    internal companion object {
        val VERTEX_SOURCE = """
            uniform mat4 uTexMatrix;
            uniform vec4 uWindow;
            attribute vec4 aPosition;
            attribute vec4 aTexCoord;
            varying vec2 vTexCoord;
            varying vec2 vPicture;
            void main() {
                gl_Position = aPosition;
                // uWindow = (offsetU, offsetV, scaleU, scaleV): the source rectangle inside the picture, rows
                // counted from the bottom. SurfaceTexture's own matrix then takes care of its flip and crop.
                float u = uWindow.x + aTexCoord.x * uWindow.z;
                float v = uWindow.y + aTexCoord.y * uWindow.w;
                vTexCoord = (uTexMatrix * vec4(u, v, 0.0, 1.0)).xy;
                vPicture = vec2(u, v); // where in Android Auto's picture, 0 to 1 inside it
            }
        """.trimIndent()

        /**
         * [FILTER_FRAGMENT_SOURCE] with only its average left ([ReductionFilter.Kernel.BOX], no sharpening): the same sixteen taps, the same precision and the same arithmetic, so the pixels
         * come out the same ([com.reau.app.video.LookShaderTest] compares them on a phone). Nothing else goes in here: every branch is compiled into the first look.
         */
        val BOX_FRAGMENT_SOURCE = """
            #extension GL_OES_EGL_image_external : require
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            varying vec2 vTexCoord;
            varying vec2 vPicture;
            uniform samplerExternalOES sTexture;
            uniform vec2 uDestStep;    // one destination pixel, in the picture's 0..1 coordinates

            vec4 shrink(vec2 uv) {
                vec4 sum = vec4(0.0);
                for (int j = 0; j < 4; j++) {
                    for (int i = 0; i < 4; i++) {
                        sum += texture2D(sTexture, uv + (vec2(float(i), float(j)) * 0.25 - 0.375) * uDestStep);
                    }
                }
                return sum / 16.0;
            }

            void main() {
                if (vPicture.x < 0.0 || vPicture.x > 1.0 || vPicture.y < 0.0 || vPicture.y > 1.0) {
                    gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0);
                    return;
                }
                vec4 c = shrink(vTexCoord);
                gl_FragColor = vec4(clamp(c.rgb, 0.0, 1.0), 1.0);
            }
        """.trimIndent()

        // The reduction variants (ReductionFilter). highp: with half-precision coordinates an 800-pixel texture is
        // sampled a few hundredths of a pixel off, which a sharp filter shows.
        val FILTER_FRAGMENT_SOURCE = """
            #extension GL_OES_EGL_image_external : require
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            varying vec2 vTexCoord;
            varying vec2 vPicture;
            uniform samplerExternalOES sTexture;
            uniform int uKernel;       // 0 bilinear, 1 soft, 2 cubic, 3 box (4x4 taps)
            uniform float uSharpen;
            uniform vec2 uSrcSize;     // the picture, in its own pixels
            uniform vec2 uDestStep;    // one destination pixel, in the picture's 0..1 coordinates

            vec4 catmullRom(float f) {
                float f2 = f * f;
                float f3 = f2 * f;
                return vec4(-0.5 * f3 + f2 - 0.5 * f, 1.5 * f3 - 2.5 * f2 + 1.0, -1.5 * f3 + 2.0 * f2 + 0.5 * f, 0.5 * f3 - 0.5 * f2);
            }

            float pick(vec4 w, int i) {
                return i == 0 ? w.x : (i == 1 ? w.y : (i == 2 ? w.z : w.w));
            }

            vec4 shrink(vec2 uv) {
                if (uKernel == 3) {
                    // 4x4 bilinear taps over the destination pixel's footprint (offsets of -3/8, -1/8, 1/8 and 3/8 of it): its area average
                    vec4 sum = vec4(0.0);
                    for (int j = 0; j < 4; j++) {
                        for (int i = 0; i < 4; i++) {
                            sum += texture2D(sTexture, uv + (vec2(float(i), float(j)) * 0.25 - 0.375) * uDestStep);
                        }
                    }
                    return sum / 16.0;
                }
                if (uKernel == 1) {
                    vec2 s = uDestStep * 0.5;
                    vec4 sum = vec4(0.0);
                    for (int j = -1; j <= 1; j++) {
                        for (int i = -1; i <= 1; i++) {
                            float w = (i == 0 ? 2.0 : 1.0) * (j == 0 ? 2.0 : 1.0);
                            sum += w * texture2D(sTexture, uv + vec2(float(i), float(j)) * s);
                        }
                    }
                    return sum / 16.0;
                }
                if (uKernel == 2) {
                    vec2 p = uv * uSrcSize - 0.5;
                    vec2 base = floor(p);
                    vec2 f = p - base;
                    vec4 wx = catmullRom(f.x);
                    vec4 wy = catmullRom(f.y);
                    vec4 sum = vec4(0.0);
                    for (int j = 0; j < 4; j++) {
                        for (int i = 0; i < 4; i++) {
                            vec2 q = (base + vec2(float(i) - 1.0, float(j) - 1.0) + 0.5) / uSrcSize;
                            sum += pick(wx, i) * pick(wy, j) * texture2D(sTexture, q);
                        }
                    }
                    return sum;
                }
                return texture2D(sTexture, uv);
            }

            void main() {
                if (vPicture.x < 0.0 || vPicture.x > 1.0 || vPicture.y < 0.0 || vPicture.y > 1.0) {
                    gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0);
                    return;
                }
                vec4 c = shrink(vTexCoord);
                if (uSharpen > 0.0) {
                    // Unsharp mask over the four neighbours, one destination pixel away.
                    vec4 blur = 0.25 * (shrink(vTexCoord + vec2(uDestStep.x, 0.0)) + shrink(vTexCoord - vec2(uDestStep.x, 0.0))
                        + shrink(vTexCoord + vec2(0.0, uDestStep.y)) + shrink(vTexCoord - vec2(0.0, uDestStep.y)));
                    c = c + uSharpen * (c - blur);
                }
                gl_FragColor = vec4(clamp(c.rgb, 0.0, 1.0), 1.0);
            }
        """.trimIndent()

        /** How the small copy of [look] is reduced: the average of each block, as the picture classifier was trained. */
        private val LOOK_FILTER = ReductionFilter(ReductionFilter.Kernel.BOX)

        const val NS_PER_MS = 1_000_000L
        const val QUAD_STRIDE = 16
        val WHOLE_PICTURE = CompositorMath.TexWindow(0f, 0f, 1f, 1f)
    }
}
