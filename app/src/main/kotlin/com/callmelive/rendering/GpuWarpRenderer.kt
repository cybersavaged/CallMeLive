package com.callmelive.rendering

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import com.callmelive.transformation.MaskMesh
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.nio.ShortBuffer
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Production OpenGL ES 2.0 warp renderer.
 *
 * Architecture (docs/ARCHITECTURE.md, "Rendering"):
 *  - The analyzer thread (WarpRenderStage) copies frame pixels and mesh
 *    geometry into a pooled slot and publishes it atomically; the GL thread
 *    consumes it in [onDrawFrame] (the source MaskMesh arrays are reused by
 *    the analyzer's next frame, so both are slot-owned copies).
 *    Triple buffering means the analyzer never blocks; when
 *    the GL thread cannot keep up, submissions are DROPPED (counted), never
 *    queued without bound.
 *  - Drawing: background quad textured with the frame, then the warped mesh
 *    (displaced positions, source-position texture coordinates, per-vertex
 *    feather alpha) blended on top. CPU-composited frames arrive with
 *    mesh=null/meshApplied=true and reuse the background path.
 *  - The display transform (rotation, mirroring, FILL_CENTER crop) comes
 *    from the pure [WarpViewport] and is applied as a uniform matrix.
 *  - Context loss is handled by rebuilding every GPU resource in
 *    [onSurfaceCreated]; static resources exist once per context; per-frame
 *    work reuses pooled buffers and direct buffer views with no allocation.
 *
 * Thread model: GLSurfaceView owns the GL thread; [submit]/[setActive]/
 * [release] are safe from any thread.
 */
class GpuWarpRenderer(
    private val surfaceView: GLSurfaceView,
    private val onActiveChanged: ((active: Boolean) -> Unit)? = null,
    /**
     * Build 004 qualification hook: invoked on the submitting (analyzer)
     * thread after each submission's slot-owned mesh copy, with its duration
     * in nanoseconds (monotonic clock). Null in production default wiring is
     * allowed; the callback must not allocate.
     */
    private val onMeshCopied: ((meshCopyNanos: Long) -> Unit)? = null,
) : GLSurfaceView.Renderer, WarpRenderer {

    private val mainHandler = Handler(Looper.getMainLooper())

    private class FrameSlot(var pixels: IntArray) {
        var width = 0
        var height = 0
        var rotationDegrees = 0
        var mirrored = false
        var meshApplied = false

        /**
         * Slot-owned copy of the submitted mesh vertex arrays. The source
         * [MaskMesh] arrays are reused by the analyzer thread's next frame,
         * so the mesh data must be owned by the slot like the pixels are.
         * Allocated once per slot; refilled per submission.
         */
        var hasMesh = false
        var meshVertexCount = 0
        val meshPositionsX = FloatArray(MAX_MESH_VERTICES)
        val meshPositionsY = FloatArray(MAX_MESH_VERTICES)
        val meshTextureXs = FloatArray(MAX_MESH_VERTICES)
        val meshTextureYs = FloatArray(MAX_MESH_VERTICES)
        val meshAlphas = FloatArray(MAX_MESH_VERTICES)

        /** Shared reference: triangle indices are immutable after construction. */
        var triangleIndices = IntArray(0)
    }

    private val poolLock = Any()
    private val freeSlots = ArrayDeque<FrameSlot>()
    private val pending = AtomicReference<FrameSlot?>(null)
    private var displayed: FrameSlot? = null
    private var submissionsDropped = 0L

    @Volatile
    private var active = false

    @Volatile
    private var released = false

    @Volatile
    private var surfaceWidth = 0

    @Volatile
    private var surfaceHeight = 0

    private var backgroundProgram = 0
    private var meshProgram = 0
    private var frameTexture = 0
    private var textureAllocatedWidth = 0
    private var textureAllocatedHeight = 0
    private var resourcesBuilt = false

    private val quadPositions: FloatBuffer = directFloatBuffer(BACKGROUND_QUAD.size)
    private val quadUvs: FloatBuffer = directFloatBuffer(BACKGROUND_QUAD.size)
    private val vertexBuffer: FloatBuffer = directFloatBuffer(MAX_MESH_FLOATS)
    private val indexBuffer: ShortBuffer = directShortBuffer(MAX_MESH_INDICES)

    init {
        surfaceView.setEGLContextClientVersion(2)
        surfaceView.setRenderer(this)
        surfaceView.renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
        surfaceView.setPreserveEGLContextOnPause(true)
        for (i in 0 until POOL_SIZE) {
            freeSlots.add(FrameSlot(IntArray(0)))
        }
        quadPositions.put(BACKGROUND_QUAD).rewind()
        quadUvs.put(BACKGROUND_QUAD).rewind()
    }

    // ---------------------------------------------------------------- submission

    override fun submit(
        pixels: IntArray,
        frameWidth: Int,
        frameHeight: Int,
        rotationDegrees: Int,
        mirrored: Boolean,
        mesh: MaskMesh?,
        meshApplied: Boolean,
    ) {
        if (released) return
        val slot = acquireSlot(pixels.size) ?: return
        System.arraycopy(pixels, 0, slot.pixels, 0, pixels.size)
        slot.width = frameWidth
        slot.height = frameHeight
        slot.rotationDegrees = rotationDegrees
        slot.mirrored = mirrored
        slot.meshApplied = meshApplied
        if (mesh != null && !meshApplied) {
            fillMesh(slot, mesh)
        } else {
            slot.hasMesh = false
        }
        val previous = pending.getAndSet(slot)
        if (previous != null) {
            recycle(previous)
        }
        surfaceView.requestRender()
    }

    override fun setActive(active: Boolean) {
        if (this.active == active || released) return
        this.active = active
        onActiveChanged?.let { callback ->
            if (Looper.myLooper() == Looper.getMainLooper()) {
                callback(active)
            } else {
                mainHandler.post { callback(active) }
            }
        }
    }

    override fun release() {
        if (released) return
        released = true
        setActive(false)
        val pendingSlot = pending.getAndSet(null)
        synchronized(poolLock) {
            pendingSlot?.let { freeSlots.addLast(it) }
            freeSlots.clear()
        }
        displayed = null
    }

    val droppedSubmissions: Long
        get() = submissionsDropped

    private fun acquireSlot(pixelCount: Int): FrameSlot? {
        val slot = synchronized(poolLock) { freeSlots.removeFirstOrNull() }
        if (slot == null) {
            submissionsDropped++
            return null
        }
        if (slot.pixels.size < pixelCount) {
            slot.pixels = IntArray(pixelCount)
        }
        return slot
    }

    private fun recycle(slot: FrameSlot) {
        synchronized(poolLock) { freeSlots.addLast(slot) }
    }

    // ---------------------------------------------------------------- GL lifecycle

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        if (resourcesBuilt) {
            deleteGpuResources()
        }
        buildGpuResources()
        resourcesBuilt = true
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        surfaceWidth = width
        surfaceHeight = height
        GLES20.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        if (released || !active) return
        val fresh = pending.getAndSet(null)
        if (fresh != null) {
            val previous = displayed
            displayed = fresh
            previous?.let { recycle(it) }
        }
        val slot = displayed ?: return
        if (slot.width == 0) return
        uploadFrameTexture(slot)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        val transform = WarpViewport.compute(
            slot.width, slot.height, slot.rotationDegrees, slot.mirrored, surfaceWidth, surfaceHeight,
        )
        drawBackgroundQuad(transform)
        if (slot.hasMesh && !slot.meshApplied) {
            drawWarpMesh(slot, transform)
        }
    }

    // ---------------------------------------------------------------- drawing

    private fun drawBackgroundQuad(transform: WarpViewport.Transform) {
        GLES20.glUseProgram(backgroundProgram)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, frameTexture)
        val positionHandle = GLES20.glGetAttribLocation(backgroundProgram, "aPosition")
        val uvHandle = GLES20.glGetAttribLocation(backgroundProgram, "aUv")
        GLES20.glEnableVertexAttribArray(positionHandle)
        GLES20.glVertexAttribPointer(positionHandle, 2, GLES20.GL_FLOAT, false, 0, quadPositions)
        GLES20.glEnableVertexAttribArray(uvHandle)
        GLES20.glVertexAttribPointer(uvHandle, 2, GLES20.GL_FLOAT, false, 0, quadUvs)
        GLES20.glUniformMatrix4fv(
            GLES20.glGetUniformLocation(backgroundProgram, "uMvp"),
            1, false, transform.clipMatrix, 0,
        )
        GLES20.glUniform1i(GLES20.glGetUniformLocation(backgroundProgram, "uTexture"), 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(positionHandle)
        GLES20.glDisableVertexAttribArray(uvHandle)
    }

    private fun fillMesh(slot: FrameSlot, mesh: MaskMesh) {
        val start = System.nanoTime()
        slot.meshVertexCount = SlotMeshFill.fill(
            slot.meshPositionsX, slot.meshPositionsY,
            slot.meshTextureXs, slot.meshTextureYs, slot.meshAlphas, mesh,
        )
        slot.triangleIndices = mesh.triangleIndices
        slot.hasMesh = true
        onMeshCopied?.invoke(System.nanoTime() - start)
    }

    private fun drawWarpMesh(slot: FrameSlot, transform: WarpViewport.Transform) {
        GLES20.glUseProgram(meshProgram)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, frameTexture)

        val vertexCount = slot.meshVertexCount
        vertexBuffer.rewind()
        for (i in 0 until vertexCount) {
            vertexBuffer.put(slot.meshPositionsX[i])
            vertexBuffer.put(slot.meshPositionsY[i])
        }
        for (i in 0 until vertexCount) {
            vertexBuffer.put(slot.meshTextureXs[i])
            vertexBuffer.put(slot.meshTextureYs[i])
        }
        for (i in 0 until vertexCount) {
            vertexBuffer.put(slot.meshAlphas[i])
        }
        vertexBuffer.rewind()

        val positionHandle = GLES20.glGetAttribLocation(meshProgram, "aPosition")
        val uvHandle = GLES20.glGetAttribLocation(meshProgram, "aUv")
        val alphaHandle = GLES20.glGetAttribLocation(meshProgram, "aAlpha")
        GLES20.glEnableVertexAttribArray(positionHandle)
        GLES20.glVertexAttribPointer(positionHandle, 2, GLES20.GL_FLOAT, false, 0, vertexBuffer)
        vertexBuffer.position(vertexCount * 2)
        GLES20.glEnableVertexAttribArray(uvHandle)
        GLES20.glVertexAttribPointer(uvHandle, 2, GLES20.GL_FLOAT, false, 0, vertexBuffer)
        vertexBuffer.position(vertexCount * 4)
        GLES20.glEnableVertexAttribArray(alphaHandle)
        GLES20.glVertexAttribPointer(alphaHandle, 1, GLES20.GL_FLOAT, false, 0, vertexBuffer)
        vertexBuffer.position(0)

        GLES20.glUniformMatrix4fv(
            GLES20.glGetUniformLocation(meshProgram, "uMvp"),
            1, false, transform.clipMatrix, 0,
        )
        GLES20.glUniform1i(GLES20.glGetUniformLocation(meshProgram, "uTexture"), 0)

        val triangles = slot.triangleIndices
        val indexCount = minOf(triangles.size, MAX_MESH_INDICES)
        indexBuffer.rewind()
        for (i in 0 until indexCount) {
            indexBuffer.put(triangles[i].toShort())
        }
        indexBuffer.rewind()
        GLES20.glDrawElements(
            GLES20.GL_TRIANGLES, indexCount, GLES20.GL_UNSIGNED_SHORT, indexBuffer,
        )
        GLES20.glDisableVertexAttribArray(positionHandle)
        GLES20.glDisableVertexAttribArray(uvHandle)
        GLES20.glDisableVertexAttribArray(alphaHandle)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    // ---------------------------------------------------------------- resources

    private fun uploadFrameTexture(slot: FrameSlot) {
        if (frameTexture == 0) return
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, frameTexture)
        val width = slot.width
        val height = slot.height
        if (textureAllocatedWidth != width || textureAllocatedHeight != height) {
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0,
                GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null,
            )
            textureAllocatedWidth = width
            textureAllocatedHeight = height
        }
        GLES20.glTexSubImage2D(
            GLES20.GL_TEXTURE_2D, 0, 0, 0, width, height,
            GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE,
            IntBuffer.wrap(slot.pixels, 0, width * height),
        )
    }

    private fun buildGpuResources() {
        backgroundProgram = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER_SAMPLE)
        meshProgram = buildProgram(MESH_VERTEX_SHADER, FRAGMENT_SHADER_MESH)
        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        frameTexture = textures[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, frameTexture)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        textureAllocatedWidth = 0
        textureAllocatedHeight = 0
    }

    private fun deleteGpuResources() {
        if (frameTexture != 0) {
            GLES20.glDeleteTextures(1, intArrayOf(frameTexture), 0)
            frameTexture = 0
        }
        if (backgroundProgram != 0) {
            GLES20.glDeleteProgram(backgroundProgram)
            backgroundProgram = 0
        }
        if (meshProgram != 0) {
            GLES20.glDeleteProgram(meshProgram)
            meshProgram = 0
        }
        resourcesBuilt = false
    }

    private fun buildProgram(vertexSource: String, fragmentSource: String): Int {
        val vertexShader = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource)
        val fragmentShader = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vertexShader)
        GLES20.glAttachShader(program, fragmentShader)
        GLES20.glLinkProgram(program)
        val linked = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0)
        if (linked[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(program)
            GLES20.glDeleteProgram(program)
            throw IllegalStateException("Warp shader link failed: $log")
        }
        return program
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            throw IllegalStateException("Warp shader compile failed: $log")
        }
        return shader
    }

    private fun directFloatBuffer(size: Int): FloatBuffer =
        ByteBuffer.allocateDirect(size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()

    private fun directShortBuffer(size: Int): ShortBuffer =
        ByteBuffer.allocateDirect(size * 2)
            .order(ByteOrder.nativeOrder())
            .asShortBuffer()

    companion object {
        /**
         * Maximum mesh vertices: 468 mesh + 36 feather ring, rounded up.
         * Floats: 2 position + 2 uv + 1 alpha per vertex.
         */
        const val MAX_MESH_VERTICES = 504
        const val MAX_MESH_FLOATS = MAX_MESH_VERTICES * 5

        /** Maximum indices: 898 mesh + 72 ring triangles, x 3. */
        const val MAX_MESH_INDICES = 970 * 3
        const val POOL_SIZE = 3

        private val BACKGROUND_QUAD = floatArrayOf(
            0f, 0f,
            1f, 0f,
            0f, 1f,
            1f, 1f,
        )

        private const val VERTEX_SHADER = """
            attribute vec2 aPosition;
            attribute vec2 aUv;
            uniform mat4 uMvp;
            varying vec2 vUv;
            void main() {
                vUv = aUv;
                gl_Position = uMvp * vec4(aPosition, 0.0, 1.0);
            }
        """

        private const val FRAGMENT_SHADER_SAMPLE = """
            precision mediump float;
            varying vec2 vUv;
            uniform sampler2D uTexture;
            void main() {
                gl_FragColor = texture2D(uTexture, vUv);
            }
        """

        private const val MESH_VERTEX_SHADER = """
            attribute vec2 aPosition;
            attribute vec2 aUv;
            attribute float aAlpha;
            uniform mat4 uMvp;
            varying vec2 vUv;
            varying float vAlpha;
            void main() {
                vUv = aUv;
                vAlpha = aAlpha;
                gl_Position = uMvp * vec4(aPosition, 0.0, 1.0);
            }
        """

        private const val FRAGMENT_SHADER_MESH = """
            precision mediump float;
            varying vec2 vUv;
            varying float vAlpha;
            uniform sampler2D uTexture;
            void main() {
                vec4 color = texture2D(uTexture, vUv);
                gl_FragColor = vec4(color.rgb, color.a * vAlpha);
            }
        """
    }
}

/**
 * Copies submitted [MaskMesh] vertex data into renderer-slot-owned arrays.
 *
 * The analyzer thread's mask generator reuses its arrays for the next frame,
 * so the GL thread must never read them after the submission returns: every
 * submission owns a copy (same ownership rule as the frame pixels).
 */
internal object SlotMeshFill {
    const val MAX_VERTICES = GpuWarpRenderer.MAX_MESH_VERTICES

    fun fill(
        dstPositionsX: FloatArray,
        dstPositionsY: FloatArray,
        dstTextureXs: FloatArray,
        dstTextureYs: FloatArray,
        dstAlphas: FloatArray,
        mesh: MaskMesh,
    ): Int {
        val count = mesh.vertexCount
        System.arraycopy(mesh.positionsX, 0, dstPositionsX, 0, count)
        System.arraycopy(mesh.positionsY, 0, dstPositionsY, 0, count)
        System.arraycopy(mesh.textureXs, 0, dstTextureXs, 0, count)
        System.arraycopy(mesh.textureYs, 0, dstTextureYs, 0, count)
        System.arraycopy(mesh.alphas, 0, dstAlphas, 0, count)
        return count
    }
}
