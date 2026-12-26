package com.github.tvbox.osc.mobile.ui.aisleep

import android.content.Context
import android.graphics.PixelFormat
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 3D精灵：自建 stylized 几何（球/锥/柱拼小羊与小女孩 chibi 造型）+ OpenGL ES 2.0 真 3D 渲染，
 * 不是贴纸、不用有版权模型。眨眼/呼吸起伏/挥手/翅膀扇动，陪睡播放时闭眼睡觉态。
 * 低功耗：WHEN_DIRTY + 30fps 节流，隐藏/切后台停渲染。
 */

private class Mesh(val positions: FloatBuffer, val normals: FloatBuffer, val count: Int)

private fun floatBuffer(data: FloatArray): FloatBuffer =
    ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(data); position(0) }

private fun sphereMesh(radius: Float = 1f, lonSeg: Int = 20, latSeg: Int = 14): Mesh {
    val pos = ArrayList<Float>()
    val nor = ArrayList<Float>()
    fun vertex(theta: Double, phi: Double) {
        val x = (radius * sin(phi) * cos(theta)).toFloat()
        val y = (radius * cos(phi)).toFloat()
        val z = (radius * sin(phi) * sin(theta)).toFloat()
        pos.add(x); pos.add(y); pos.add(z)
        val inv = 1f / radius
        nor.add(x * inv); nor.add(y * inv); nor.add(z * inv)
    }
    for (i in 0 until lonSeg) {
        for (j in 0 until latSeg) {
            val t0 = i * 2 * PI / lonSeg
            val t1 = (i + 1) * 2 * PI / lonSeg
            val p0 = j * PI / latSeg
            val p1 = (j + 1) * PI / latSeg
            vertex(t0, p0); vertex(t1, p0); vertex(t0, p1)
            vertex(t1, p0); vertex(t1, p1); vertex(t0, p1)
        }
    }
    return Mesh(floatBuffer(pos.toFloatArray()), floatBuffer(nor.toFloatArray()), pos.size / 3)
}

private fun coneMesh(radius: Float = 1f, height: Float = 1f, seg: Int = 20): Mesh {
    val pos = ArrayList<Float>()
    val nor = ArrayList<Float>()
    val slope = radius / height
    for (i in 0 until seg) {
        val t0 = i * 2 * PI / seg
        val t1 = (i + 1) * 2 * PI / seg
        val x0 = (radius * cos(t0)).toFloat(); val z0 = (radius * sin(t0)).toFloat()
        val x1 = (radius * cos(t1)).toFloat(); val z1 = (radius * sin(t1)).toFloat()
        // 侧面
        pos.addAll(listOf(x0, -height / 2, z0, x1, -height / 2, z1, 0f, height / 2, 0f))
        listOf(t0, t1, (t0 + t1) / 2).forEach { t ->
            val nx = cos(t).toFloat(); val nz = sin(t).toFloat()
            val inv = 1f / kotlin.math.sqrt(1f + slope * slope)
            nor.add(nx * inv); nor.add(slope * inv); nor.add(nz * inv)
        }
        // 底面
        pos.addAll(listOf(0f, -height / 2, 0f, x1, -height / 2, z1, x0, -height / 2, z0))
        repeat(3) { nor.add(0f); nor.add(-1f); nor.add(0f) }
    }
    return Mesh(floatBuffer(pos.toFloatArray()), floatBuffer(nor.toFloatArray()), pos.size / 3)
}

private fun cylinderMesh(radius: Float = 1f, height: Float = 1f, seg: Int = 16): Mesh {
    val pos = ArrayList<Float>()
    val nor = ArrayList<Float>()
    for (i in 0 until seg) {
        val t0 = i * 2 * PI / seg
        val t1 = (i + 1) * 2 * PI / seg
        val x0 = (radius * cos(t0)).toFloat(); val z0 = (radius * sin(t0)).toFloat()
        val x1 = (radius * cos(t1)).toFloat(); val z1 = (radius * sin(t1)).toFloat()
        pos.addAll(
            listOf(
                x0, -height / 2, z0, x1, -height / 2, z1, x0, height / 2, z0,
                x1, -height / 2, z1, x1, height / 2, z1, x0, height / 2, z0,
            ),
        )
        listOf(t0, t1, t0, t1, t1, t0).forEach { t ->
            nor.add(cos(t).toFloat()); nor.add(0f); nor.add(sin(t).toFloat())
        }
        // 顶盖
        pos.addAll(listOf(0f, height / 2, 0f, x0, height / 2, z0, x1, height / 2, z1))
        repeat(3) { nor.add(0f); nor.add(1f); nor.add(0f) }
    }
    return Mesh(floatBuffer(pos.toFloatArray()), floatBuffer(nor.toFloatArray()), pos.size / 3)
}

private data class Part(
    val mesh: Mesh,
    val color: FloatArray,
    val x: Float, val y: Float, val z: Float,
    val sx: Float, val sy: Float, val sz: Float,
    val rotX: Float = 0f, val rotY: Float = 0f, val rotZ: Float = 0f,
    val alpha: Float = 1f,
)

private fun rgb(hex: Int): FloatArray = floatArrayOf(
    ((hex shr 16) and 0xFF) / 255f,
    ((hex shr 8) and 0xFF) / 255f,
    (hex and 0xFF) / 255f,
)

private class ElfRenderer : GLSurfaceView.Renderer {
    @Volatile var kind: ElfKind = ElfKind.Sheep
    @Volatile var sleeping: Boolean = false

    private var program = 0
    private var aPos = 0
    private var aNor = 0
    private var uMvp = 0
    private var uModel = 0
    private var uColor = 0
    private var uAlpha = 0
    private lateinit var sphere: Mesh
    private lateinit var cone: Mesh
    private lateinit var cylinder: Mesh
    private var aspect = 1f
    private val startMs = System.currentTimeMillis()

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        val vs = """
            attribute vec3 aPos;
            attribute vec3 aNor;
            uniform mat4 uMvp;
            uniform mat4 uModel;
            varying vec3 vNor;
            void main() {
                vNor = mat3(uModel) * aNor;
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """.trimIndent()
        val fs = """
            precision mediump float;
            uniform vec3 uColor;
            uniform float uAlpha;
            varying vec3 vNor;
            void main() {
                vec3 n = normalize(vNor);
                vec3 light = normalize(vec3(0.45, 0.8, 0.65));
                float diff = max(dot(n, light), 0.0);
                float shade = 0.52 + 0.58 * diff;
                gl_FragColor = vec4(uColor * shade, uAlpha);
            }
        """.trimIndent()
        fun shader(type: Int, src: String): Int {
            val id = GLES20.glCreateShader(type)
            GLES20.glShaderSource(id, src)
            GLES20.glCompileShader(id)
            return id
        }
        program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, shader(GLES20.GL_VERTEX_SHADER, vs))
        GLES20.glAttachShader(program, shader(GLES20.GL_FRAGMENT_SHADER, fs))
        GLES20.glLinkProgram(program)
        aPos = GLES20.glGetAttribLocation(program, "aPos")
        aNor = GLES20.glGetAttribLocation(program, "aNor")
        uMvp = GLES20.glGetUniformLocation(program, "uMvp")
        uModel = GLES20.glGetUniformLocation(program, "uModel")
        uColor = GLES20.glGetUniformLocation(program, "uColor")
        uAlpha = GLES20.glGetUniformLocation(program, "uAlpha")
        sphere = sphereMesh()
        cone = coneMesh()
        cylinder = cylinderMesh()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        aspect = if (height == 0) 1f else width.toFloat() / height.toFloat()
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        GLES20.glUseProgram(program)
        val t = (System.currentTimeMillis() - startMs) / 1000f
        val proj = FloatArray(16)
        Matrix.perspectiveM(proj, 0, 42f, aspect, 0.1f, 20f)
        val view = FloatArray(16)
        Matrix.setLookAtM(view, 0, 0f, 0.15f, 4.4f, 0f, 0f, 0f, 0f, 1f, 0f)
        val vp = FloatArray(16)
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0)

        val sleep = sleeping
        val bob = if (sleep) sin(t * 1.1f) * 0.035f else sin(t * 2.2f) * 0.07f
        val breathe = 1f + sin(t * (if (sleep) 1.1f else 2.2f)) * 0.02f
        val swayY = sin(t * 0.9f) * (if (sleep) 4f else 10f)
        // 眨眼：每 3.2 秒闭 0.13 秒；睡觉一直闭眼
        val blinkPhase = t % 3.2f
        val eyeScaleY = when {
            sleep -> 0.12f
            blinkPhase > 3.07f -> 0.12f
            else -> 1f
        }
        val wave = if (sleep) 0f else sin(t * 5f) * 28f
        val wingFlap = sin(t * (if (sleep) 2f else 7f)) * (if (sleep) 8f else 22f)

        val parts = ArrayList<Part>()
        // 翅膀（精灵标志）：半透明青色椭球，扇动
        val wingColor = rgb(0x9FE8FF)
        parts.add(Part(sphere, wingColor, -0.52f, 0.28f, -0.34f, 0.42f, 0.20f, 0.06f, rotZ = 32f + wingFlap, alpha = 0.55f))
        parts.add(Part(sphere, wingColor, 0.52f, 0.28f, -0.34f, 0.42f, 0.20f, 0.06f, rotZ = -32f - wingFlap, alpha = 0.55f))
        parts.add(Part(sphere, wingColor, -0.46f, -0.02f, -0.36f, 0.32f, 0.15f, 0.05f, rotZ = 12f + wingFlap * 0.7f, alpha = 0.45f))
        parts.add(Part(sphere, wingColor, 0.46f, -0.02f, -0.36f, 0.32f, 0.15f, 0.05f, rotZ = -12f - wingFlap * 0.7f, alpha = 0.45f))

        if (kind == ElfKind.Girl) {
            val skin = rgb(0xFFD9BE)
            val hair = rgb(0x7A4A2B)
            val dress = rgb(0xFF8FB3)
            val dressDark = rgb(0xF26D9D)
            // 裙子 + 身体
            parts.add(Part(cone, dress, 0f, -0.42f, 0f, 0.52f, 0.95f, 0.52f, rotX = 180f))
            parts.add(Part(sphere, dressDark, 0f, -0.02f, 0f, 0.30f * breathe, 0.34f, 0.27f))
            // 腿 + 鞋
            parts.add(Part(cylinder, skin, -0.15f, -0.92f, 0.02f, 0.085f, 0.34f, 0.085f))
            parts.add(Part(cylinder, skin, 0.15f, -0.92f, 0.02f, 0.085f, 0.34f, 0.085f))
            parts.add(Part(sphere, dressDark, -0.15f, -1.08f, 0.08f, 0.11f, 0.07f, 0.15f))
            parts.add(Part(sphere, dressDark, 0.15f, -1.08f, 0.08f, 0.11f, 0.07f, 0.15f))
            // 手臂：左臂垂下，右臂挥手
            parts.add(Part(cylinder, skin, -0.40f, -0.12f, 0.05f, 0.075f, 0.42f, 0.075f, rotZ = 38f))
            parts.add(Part(cylinder, skin, 0.46f, 0.16f, 0.05f, 0.075f, 0.42f, 0.075f, rotZ = -128f + wave))
            parts.add(Part(sphere, skin, 0.62f, 0.36f, 0.05f, 0.09f, 0.09f, 0.09f))
            // 头发（后脑 + 双马尾 + 刘海）
            parts.add(Part(sphere, hair, 0f, 0.52f, -0.10f, 0.42f, 0.46f, 0.40f))
            parts.add(Part(sphere, hair, -0.44f, 0.30f, -0.05f, 0.17f, 0.34f, 0.17f, rotZ = 14f))
            parts.add(Part(sphere, hair, 0.44f, 0.30f, -0.05f, 0.17f, 0.34f, 0.17f, rotZ = -14f))
            // 脸
            parts.add(Part(sphere, skin, 0f, 0.46f, 0.06f, 0.37f, 0.38f, 0.34f))
            parts.add(Part(sphere, hair, 0f, 0.72f, 0.16f, 0.38f, 0.20f, 0.30f))
            // 蝴蝶结
            parts.add(Part(cone, dressDark, -0.16f, 0.92f, 0.18f, 0.13f, 0.20f, 0.06f, rotZ = 90f))
            parts.add(Part(cone, dressDark, 0.16f, 0.92f, 0.18f, 0.13f, 0.20f, 0.06f, rotZ = -90f))
            parts.add(Part(sphere, dress, 0f, 0.92f, 0.20f, 0.07f, 0.07f, 0.07f))
            // 眼睛 + 腮红 + 嘴
            val eye = rgb(0x2B2118)
            parts.add(Part(sphere, eye, -0.14f, 0.48f, 0.38f, 0.05f, 0.065f * eyeScaleY, 0.03f))
            parts.add(Part(sphere, eye, 0.14f, 0.48f, 0.38f, 0.05f, 0.065f * eyeScaleY, 0.03f))
            val blush = rgb(0xFFB3C2)
            parts.add(Part(sphere, blush, -0.24f, 0.36f, 0.34f, 0.07f, 0.04f, 0.02f, alpha = 0.85f))
            parts.add(Part(sphere, blush, 0.24f, 0.36f, 0.34f, 0.07f, 0.04f, 0.02f, alpha = 0.85f))
            parts.add(Part(sphere, rgb(0xD96A7B), 0f, 0.32f, 0.39f, 0.045f, 0.025f, 0.02f))
        } else {
            // 小羊（照 GDriplay 图标可爱小羊）
            val wool = rgb(0xFFFFFF)
            val woolShade = rgb(0xEAF6F2)
            val face = rgb(0xF6D7B8)
            val dark = rgb(0x4A4238)
            // 身体羊毛团
            parts.add(Part(sphere, wool, 0f, -0.18f, -0.05f, 0.58f * breathe, 0.50f, 0.50f))
            val bumps = listOf(
                Triple(-0.42f, 0.12f, 0.18f), Triple(0.42f, 0.12f, 0.18f),
                Triple(-0.30f, 0.28f, -0.10f), Triple(0.30f, 0.28f, -0.10f),
                Triple(0f, 0.34f, 0.05f), Triple(-0.52f, -0.18f, -0.05f),
                Triple(0.52f, -0.18f, -0.05f), Triple(0f, -0.05f, -0.48f),
            )
            bumps.forEach { (x, y, z) ->
                parts.add(Part(sphere, woolShade, x, y, z, 0.24f, 0.24f, 0.24f))
            }
            // 腿
            listOf(-0.30f to 0.22f, 0.30f to 0.22f, -0.30f to -0.28f, 0.30f to -0.28f).forEach { (x, z) ->
                parts.add(Part(cylinder, dark, x, -0.72f, z, 0.09f, 0.36f, 0.09f))
            }
            // 尾巴
            parts.add(Part(sphere, wool, 0f, -0.02f, -0.62f, 0.18f, 0.18f, 0.18f))
            // 头 + 羊毛帽 + 耳朵
            parts.add(Part(sphere, face, 0f, 0.34f, 0.42f, 0.36f, 0.34f, 0.32f))
            parts.add(Part(sphere, wool, 0f, 0.62f, 0.36f, 0.34f, 0.22f, 0.32f))
            parts.add(Part(sphere, woolShade, -0.20f, 0.66f, 0.44f, 0.16f, 0.14f, 0.16f))
            parts.add(Part(sphere, woolShade, 0.20f, 0.66f, 0.44f, 0.16f, 0.14f, 0.16f))
            parts.add(Part(sphere, face, -0.40f, 0.40f, 0.36f, 0.20f, 0.09f, 0.12f, rotZ = 28f + if (sleep) 0f else sin(t * 3f) * 5f))
            parts.add(Part(sphere, face, 0.40f, 0.40f, 0.36f, 0.20f, 0.09f, 0.12f, rotZ = -28f - if (sleep) 0f else sin(t * 3f) * 5f))
            // 眼睛 + 鼻子 + 腮红
            val eye = rgb(0x2B2118)
            parts.add(Part(sphere, eye, -0.14f, 0.38f, 0.71f, 0.045f, 0.06f * eyeScaleY, 0.03f))
            parts.add(Part(sphere, eye, 0.14f, 0.38f, 0.71f, 0.045f, 0.06f * eyeScaleY, 0.03f))
            parts.add(Part(sphere, rgb(0xF2A0B5), 0f, 0.24f, 0.73f, 0.06f, 0.04f, 0.03f))
            val blush = rgb(0xFFC2D1)
            parts.add(Part(sphere, blush, -0.25f, 0.26f, 0.66f, 0.07f, 0.04f, 0.02f, alpha = 0.85f))
            parts.add(Part(sphere, blush, 0.25f, 0.26f, 0.66f, 0.07f, 0.04f, 0.02f, alpha = 0.85f))
            // 青碧小铃铛（图标色）
            parts.add(Part(sphere, rgb(0x2EC4B6), 0f, -0.02f, 0.55f, 0.09f, 0.09f, 0.09f))
        }

        val root = FloatArray(16)
        Matrix.setIdentityM(root, 0)
        Matrix.translateM(root, 0, 0f, bob, 0f)
        Matrix.rotateM(root, 0, swayY, 0f, 1f, 0f)
        if (sleep) Matrix.rotateM(root, 0, 6f, 0f, 0f, 1f)

        val model = FloatArray(16)
        val mvp = FloatArray(16)
        for (part in parts) {
            Matrix.setIdentityM(model, 0)
            Matrix.translateM(model, 0, part.x, part.y, part.z)
            if (part.rotX != 0f) Matrix.rotateM(model, 0, part.rotX, 1f, 0f, 0f)
            if (part.rotY != 0f) Matrix.rotateM(model, 0, part.rotY, 0f, 1f, 0f)
            if (part.rotZ != 0f) Matrix.rotateM(model, 0, part.rotZ, 0f, 0f, 1f)
            Matrix.scaleM(model, 0, part.sx, part.sy, part.sz)
            val world = FloatArray(16)
            Matrix.multiplyMM(world, 0, root, 0, model, 0)
            Matrix.multiplyMM(mvp, 0, vp, 0, world, 0)
            GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
            GLES20.glUniformMatrix4fv(uModel, 1, false, world, 0)
            GLES20.glUniform3f(uColor, part.color[0], part.color[1], part.color[2])
            GLES20.glUniform1f(uAlpha, part.alpha)
            GLES20.glEnableVertexAttribArray(aPos)
            GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 0, part.mesh.positions)
            GLES20.glEnableVertexAttribArray(aNor)
            GLES20.glVertexAttribPointer(aNor, 3, GLES20.GL_FLOAT, false, 0, part.mesh.normals)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, part.mesh.count)
        }
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aNor)
    }
}

private class ElfGlView(context: Context) : GLSurfaceView(context) {
    val renderer = ElfRenderer()
    private val handler = Handler(Looper.getMainLooper())
    @Volatile
    private var ticking = false
    private val tick = object : Runnable {
        override fun run() {
            if (!ticking) return
            requestRender()
            handler.postDelayed(this, 33L)
        }
    }

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        setZOrderOnTop(true)
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun startTicking() {
        if (ticking) return
        ticking = true
        onResume()
        handler.post(tick)
    }

    fun stopTicking() {
        ticking = false
        handler.removeCallbacks(tick)
        onPause()
    }
}

/**
 * 精灵悬浮层：右下角默认位置，可拖动（位置持久化），点它打开 AI陪睡，
 * 长按隐藏（等同设置里关闭）。陪睡开关关或精灵关闭时不显示。
 */
@Composable
fun AiSleepElfOverlay(onTap: () -> Unit) {
    if (!AiSleepStore.enabled || AiSleepStore.elf == ElfKind.Off) return
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val sleeping = AiSleepStore.playingTitle.isNotBlank()
    val kind = AiSleepStore.elf

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val elfSize = 96.dp
        val maxX = with(density) { (maxWidth - elfSize).toPx() }.coerceAtLeast(0f)
        val maxY = with(density) { (maxHeight - elfSize - 72.dp).toPx() }.coerceAtLeast(0f)
        var offsetX by remember(maxX) { mutableFloatStateOf(AiSleepStore.posX * maxX) }
        var offsetY by remember(maxY) { mutableFloatStateOf(AiSleepStore.posY * maxY) }
        var glView by remember { androidx.compose.runtime.mutableStateOf<ElfGlView?>(null) }

        Box(
            Modifier
                .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
                .size(elfSize)
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { onTap() },
                        onLongPress = {
                            AiSleepStore.chooseElf(ElfKind.Off)
                            android.widget.Toast.makeText(
                                context,
                                "精灵已隐藏，去 AI大模型设置里可重新打开",
                                android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        },
                    )
                }
                .pointerInput(maxX, maxY) {
                    detectDragGestures(
                        onDragEnd = {
                            AiSleepStore.savePos(
                                if (maxX > 0) offsetX / maxX else 0.86f,
                                if (maxY > 0) offsetY / maxY else 0.72f,
                            )
                        },
                    ) { change, drag ->
                        change.consume()
                        offsetX = (offsetX + drag.x).coerceIn(0f, maxX)
                        offsetY = (offsetY + drag.y).coerceIn(0f, maxY)
                    }
                },
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx -> ElfGlView(ctx).also { glView = it; it.startTicking() } },
                update = { view ->
                    view.renderer.kind = kind
                    view.renderer.sleeping = sleeping
                },
                onRelease = { view -> view.stopTicking() },
            )
            if (sleeping) {
                Text(
                    "陪睡中",
                    color = Color.White,
                    fontSize = 10.sp,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .background(Color(0xCC5B4BC4), RoundedCornerShape(8.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }

        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                // 切后台停渲染省电，回前台恢复
                when (event) {
                    Lifecycle.Event.ON_STOP -> glView?.stopTicking()
                    Lifecycle.Event.ON_START -> glView?.startTicking()
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
    }
}

/** 精灵头像（陪睡聊天面板顶部 / 海报拿不到时占位）：同一套 3D 渲染小尺寸 */
@Composable
fun AiSleepElfAvatar(modifier: Modifier = Modifier) {
    val kind = if (AiSleepStore.elf == ElfKind.Off) ElfKind.Sheep else AiSleepStore.elf
    val sleeping = AiSleepStore.playingTitle.isNotBlank()
    var glView by remember { androidx.compose.runtime.mutableStateOf<ElfGlView?>(null) }
    AndroidView(
        modifier = modifier,
        factory = { ctx -> ElfGlView(ctx).also { glView = it; it.startTicking() } },
        update = { view ->
            view.renderer.kind = kind
            view.renderer.sleeping = sleeping
        },
        onRelease = { view -> view.stopTicking() },
    )
}
