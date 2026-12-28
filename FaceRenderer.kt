package com.pesfacestudio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.ArrayDeque
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs

class FaceRenderer : GLSurfaceView.Renderer {
    @Volatile private var mesh = demoMesh()
    @Volatile private var pendingBitmap: Bitmap? = null
    @Volatile private var textureRequested = false
    @Volatile private var resetRequested = false
    @Volatile private var uvOffsetX = 0f
    @Volatile private var uvOffsetY = 0f
    @Volatile private var uvScale = 1f
    @Volatile private var uvRotation = 0f
    @Volatile private var brushColor = 0xFFFF0000.toInt()
    @Volatile private var brushRadius = 18f
    @Volatile private var brushOpacity = 1f
    @Volatile private var eraseMode = false
    @Volatile private var paintingMode = false
    private var paintBitmap: Bitmap? = null
    private val undoStack = ArrayDeque<Bitmap>()
    private val redoStack = ArrayDeque<Bitmap>()
    @Volatile private var inverseMvp = FloatArray(16)
    @Volatile private var viewportWidth = 1
    @Volatile private var viewportHeight = 1
    @Volatile private var angle = 0f
    @Volatile private var pitch = 0f
    @Volatile private var cameraDistance = 4f
    @Volatile private var autoRotate = true
    private var program = 0
    private var aPosition = 0
    private var aTexCoord = 0
    private var uMvp = 0
    private var uTexture = 0
    private var uUseTexture = 0
    private var uUvTransform = 0
    private var vertexBuffer: FloatBuffer? = null
    private var uvBuffer: FloatBuffer? = null
    private var vertexCount = 0
    private var textureId = 0
    private var hasTexture = false
    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val model = FloatArray(16)
    private val mvp = FloatArray(16)

    fun setMesh(value: ObjMesh) { mesh = value; vertexBuffer = null; uvBuffer = null }
    @Synchronized fun setTexture(bitmap: Bitmap) {
        paintBitmap = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        undoStack.clear(); redoStack.clear()
        pendingBitmap = paintBitmap
        textureRequested = true
    }
    @Synchronized fun clearTexture() {
        paintBitmap = null; pendingBitmap = null; undoStack.forEach { it.recycle() }; redoStack.forEach { it.recycle() }; undoStack.clear(); redoStack.clear(); textureRequested = true
    }
    fun resetView() { resetRequested = true }
    fun rotateBy(dx: Float, dy: Float) {
        angle = (angle + dx * 0.55f) % 360f
        pitch = (pitch + dy * 0.45f).coerceIn(-85f, 85f)
    }
    fun zoomBy(factor: Float) { cameraDistance = (cameraDistance / factor).coerceIn(2.2f, 8f) }
    fun setAutoRotate(enabled: Boolean) { autoRotate = enabled }
    fun setPaintingMode(enabled: Boolean) { paintingMode = enabled }
    @Synchronized fun beginPaintStroke() {
        val bitmap = paintBitmap ?: return
        if (bitmap.isRecycled) return
        undoStack.addLast(bitmap.copy(Bitmap.Config.ARGB_8888, true))
        redoStack.forEach { it.recycle() }; redoStack.clear()
        while (undoStack.size > 12) undoStack.removeFirst().recycle()
    }
    fun setBrush(color: Int = brushColor, radius: Float = brushRadius, opacity: Float = brushOpacity, erase: Boolean = eraseMode) {
        brushColor = color; brushRadius = radius.coerceIn(2f, 100f)
        brushOpacity = opacity.coerceIn(0.05f, 1f); eraseMode = erase
    }
    @Synchronized fun exportTexture(): Bitmap? = paintBitmap?.takeIf { !it.isRecycled }?.copy(Bitmap.Config.ARGB_8888, false)
    /** Paint directly in normalized UV coordinates from the 2D texture editor. */
    @Synchronized fun paintUvAt(u: Float, v: Float, radius: Float = brushRadius): Boolean {
        val bitmap = paintBitmap ?: return false
        if (bitmap.isRecycled) return false
        val x = (u.coerceIn(0f, 1f) * bitmap.width)
        val y = ((1f - v.coerceIn(0f, 1f)) * bitmap.height)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.alpha = (brushOpacity * 255f).toInt().coerceIn(0, 255)
        if (eraseMode) paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) else paint.color = brushColor
        Canvas(bitmap).drawCircle(x, y, radius.coerceIn(2f, 100f), paint)
        paint.xfermode = null
        pendingBitmap = bitmap; textureRequested = true
        return true
    }
    @Synchronized fun undoPaint(): Boolean {
        if (undoStack.isEmpty() || paintBitmap == null) return false
        redoStack.addLast(paintBitmap!!.copy(Bitmap.Config.ARGB_8888, true))
        paintBitmap!!.recycle()
        paintBitmap = undoStack.removeLast()
        pendingBitmap = paintBitmap; textureRequested = true
        return true
    }
    @Synchronized fun redoPaint(): Boolean {
        if (redoStack.isEmpty() || paintBitmap == null) return false
        undoStack.addLast(paintBitmap!!.copy(Bitmap.Config.ARGB_8888, true))
        paintBitmap!!.recycle()
        paintBitmap = redoStack.removeLast()
        pendingBitmap = paintBitmap; textureRequested = true
        return true
    }
    @Synchronized fun paintAt(screenX: Float, screenY: Float): Boolean {
        val bitmap = paintBitmap ?: return false
        if (!hasTexture || bitmap.isRecycled) return false
        val uv = screenToUv(screenX, screenY) ?: return false
        val u0 = uv.first; val v0 = uv.second
        val c = Canvas(bitmap)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        p.alpha = (brushOpacity * 255f).toInt().coerceIn(0, 255)
        if (eraseMode) p.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) else p.color = brushColor
        val radiusPx = brushRadius.coerceIn(2f, 100f)
        c.drawCircle(u0 * bitmap.width, (1f - v0) * bitmap.height, radiusPx, p)
        p.xfermode = null
        pendingBitmap = bitmap
        textureRequested = true
        return true
    }
    /** Interpola os pontos de um traço para evitar falhas quando o dedo se move rápido. */
    @Synchronized fun paintLine(fromX: Float, fromY: Float, toX: Float, toY: Float): Boolean {
        val dx = toX - fromX
        val dy = toY - fromY
        val distance = kotlin.math.sqrt(dx * dx + dy * dy)
        val spacing = (brushRadius * 0.35f).coerceAtLeast(2f)
        val steps = kotlin.math.ceil(distance / spacing).toInt().coerceIn(1, 256)
        var painted = false
        for (step in 1..steps) {
            val t = step.toFloat() / steps
            painted = paintAt(fromX + dx * t, fromY + dy * t) || painted
        }
        return painted
    }

    private fun screenToUv(x: Float, y: Float): Pair<Float, Float>? {
        val w = viewportWidth.toFloat().coerceAtLeast(1f); val h = viewportHeight.toFloat().coerceAtLeast(1f)
        val nx = 2f * x / w - 1f; val ny = 1f - 2f * y / h
        val nearClip = floatArrayOf(nx, ny, -1f, 1f); val farClip = floatArrayOf(nx, ny, 1f, 1f)
        val near = FloatArray(4); val far = FloatArray(4); val inv = inverseMvp
        Matrix.multiplyMV(near, 0, inv, 0, nearClip, 0)
        Matrix.multiplyMV(far, 0, inv, 0, farClip, 0)
        if (abs(near[3]) < 1e-6f || abs(far[3]) < 1e-6f) return null
        for (j in 0..2) { near[j] /= near[3]; far[j] /= far[3] }
        val origin = floatArrayOf(near[0], near[1], near[2])
        val dir = floatArrayOf(far[0] - near[0], far[1] - near[1], far[2] - near[2])
        val current = mesh
        var bestT = Float.POSITIVE_INFINITY
        var bestU = 0f; var bestV = 0f
        val p = current.positions; val t = current.texCoords
        var found = false
        var i = 0
        while (i + 8 < p.size) {
            val ti = (i / 3) * 2
            if (ti + 5 >= t.size) break
            val ax=p[i]; val ay=p[i+1]; val az=p[i+2]
            val e1x=p[i+3]-ax; val e1y=p[i+4]-ay; val e1z=p[i+5]-az
            val e2x=p[i+6]-ax; val e2y=p[i+7]-ay; val e2z=p[i+8]-az
            val hx=dir[1]*e2z-dir[2]*e2y; val hy=dir[2]*e2x-dir[0]*e2z; val hz=dir[0]*e2y-dir[1]*e2x
            val det=e1x*hx+e1y*hy+e1z*hz
            if (abs(det) > 1e-7f) {
                val invDet=1f/det; val sx=origin[0]-ax; val sy=origin[1]-ay; val sz=origin[2]-az
                val b1=(sx*hx+sy*hy+sz*hz)*invDet
                if (b1 >= 0f && b1 <= 1f) {
                    val qx=sy*e1z-sz*e1y; val qy=sz*e1x-sx*e1z; val qz=sx*e1y-sy*e1x
                    val b2=(dir[0]*qx+dir[1]*qy+dir[2]*qz)*invDet
                    val hitT=(e2x*qx+e2y*qy+e2z*qz)*invDet
                    if (b2 >= 0f && b1+b2 <= 1f && hitT > 0f && hitT < bestT) {
                        val b0=1f-b1-b2
                        var u=b0*t[ti]+b1*t[ti+2]+b2*t[ti+4]
                        var v=b0*t[ti+1]+b1*t[ti+3]+b2*t[ti+5]
                        val px=u-0.5f; val py=v-0.5f
                        val rad=Math.toRadians(uvRotation.toDouble()).toFloat()
                        val cs=kotlin.math.cos(rad); val sn=kotlin.math.sin(rad)
                        u=(px*cs-py*sn)*uvScale+0.5f+uvOffsetX
                        v=(px*sn+py*cs)*uvScale+0.5f+uvOffsetY
                        bestT=hitT; bestU=u.coerceIn(0f,1f); bestV=v.coerceIn(0f,1f); found=true
                    }
                }
            }
            i += 9
        }
        return if (found) bestU to bestV else null
    }
    fun setTextureTransform(offsetX: Float, offsetY: Float, scale: Float, rotationDegrees: Float) {
        uvOffsetX = offsetX.coerceIn(-1f, 1f); uvOffsetY = offsetY.coerceIn(-1f, 1f)
        uvScale = scale.coerceIn(0.25f, 3f); uvRotation = rotationDegrees
    }
    fun resetTextureTransform() = setTextureTransform(0f, 0f, 1f, 0f)

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.055f, 0.075f, 0.095f, 1f)
        val vs = "uniform mat4 uMVP; uniform vec4 uUvTransform; attribute vec3 aPosition; attribute vec2 aTexCoord; varying vec2 vTexCoord; void main(){ gl_Position=uMVP*vec4(aPosition,1.0); vec2 p=aTexCoord-vec2(0.5); float c=cos(uUvTransform.w); float s=sin(uUvTransform.w); p=mat2(c,-s,s,c)*p; p*=uUvTransform.z; vTexCoord=p+vec2(0.5)+uUvTransform.xy; }"
        val fs = "precision mediump float; uniform sampler2D uTexture; uniform float uUseTexture; varying vec2 vTexCoord; void main(){ vec4 base=vec4(0.82,0.88,0.94,1.0); gl_FragColor=mix(base, texture2D(uTexture,vTexCoord), uUseTexture); }"
        program = link(vs, fs)
        aPosition = GLES20.glGetAttribLocation(program, "aPosition"); aTexCoord = GLES20.glGetAttribLocation(program, "aTexCoord")
        uMvp = GLES20.glGetUniformLocation(program, "uMVP"); uTexture = GLES20.glGetUniformLocation(program, "uTexture")
        uUseTexture = GLES20.glGetUniformLocation(program, "uUseTexture"); uUvTransform = GLES20.glGetUniformLocation(program, "uUvTransform")
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
    }
    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportWidth=width; viewportHeight=height
        GLES20.glViewport(0, 0, width, height)
        val ratio = width.toFloat() / height.coerceAtLeast(1)
        Matrix.frustumM(projection, 0, -ratio, ratio, -1f, 1f, 2f, 10f)
    }
    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        if (resetRequested) { angle = 0f; pitch = 0f; cameraDistance = 4f; resetRequested = false }
        uploadIfNeeded(); updateTextureIfNeeded()
        Matrix.setLookAtM(view, 0, 0f, 0f, cameraDistance, 0f, 0f, 0f, 0f, 1f, 0f)
        Matrix.setIdentityM(model, 0); Matrix.rotateM(model, 0, pitch, 1f, 0f, 0f); Matrix.rotateM(model, 0, angle, 0f, 1f, 0f)
        if (autoRotate && !paintingMode) angle = (angle + 0.22f) % 360f
        Matrix.multiplyMM(mvp, 0, view, 0, model, 0); Matrix.multiplyMM(mvp, 0, projection, 0, mvp, 0)
        val inv = FloatArray(16); if (Matrix.invertM(inv, 0, mvp, 0)) inverseMvp = inv
        GLES20.glUseProgram(program); GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
        vertexBuffer?.position(0); uvBuffer?.position(0)
        GLES20.glEnableVertexAttribArray(aPosition); GLES20.glVertexAttribPointer(aPosition, 3, GLES20.GL_FLOAT, false, 12, vertexBuffer)
        GLES20.glEnableVertexAttribArray(aTexCoord); GLES20.glVertexAttribPointer(aTexCoord, 2, GLES20.GL_FLOAT, false, 8, uvBuffer)
        GLES20.glUniform1f(uUseTexture, if (hasTexture) 1f else 0f)
        GLES20.glUniform4f(uUvTransform, uvOffsetX, uvOffsetY, uvScale, Math.toRadians(uvRotation.toDouble()).toFloat())
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId); GLES20.glUniform1i(uTexture, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertexCount)
        GLES20.glDisableVertexAttribArray(aPosition); GLES20.glDisableVertexAttribArray(aTexCoord)
    }
    private fun uploadIfNeeded() {
        if (vertexBuffer != null && uvBuffer != null) return
        val current=mesh; vertexCount=current.positions.size/3
        vertexBuffer=ByteBuffer.allocateDirect(current.positions.size*4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(current.positions); position(0) }
        uvBuffer=ByteBuffer.allocateDirect(current.texCoords.size*4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(current.texCoords); position(0) }
    }
    @Synchronized private fun updateTextureIfNeeded() {
        if (!textureRequested) return
        textureRequested=false; val bitmap=pendingBitmap
        if (textureId != 0) GLES20.glDeleteTextures(1, intArrayOf(textureId), 0)
        textureId=0; hasTexture=false
        if (bitmap != null && !bitmap.isRecycled) {
            val ids=IntArray(1); GLES20.glGenTextures(1, ids, 0); textureId=ids[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0); hasTexture=true
        }
    }
    private fun link(vs:String, fs:String):Int {
        fun compile(type:Int, source:String):Int { val shader=GLES20.glCreateShader(type); GLES20.glShaderSource(shader,source); GLES20.glCompileShader(shader); val ok=IntArray(1); GLES20.glGetShaderiv(shader,GLES20.GL_COMPILE_STATUS,ok,0); check(ok[0]!=0){GLES20.glGetShaderInfoLog(shader)}; return shader }
        val v=compile(GLES20.GL_VERTEX_SHADER,vs); val f=compile(GLES20.GL_FRAGMENT_SHADER,fs); val p=GLES20.glCreateProgram()
        GLES20.glAttachShader(p,v); GLES20.glAttachShader(p,f); GLES20.glLinkProgram(p); val ok=IntArray(1); GLES20.glGetProgramiv(p,GLES20.GL_LINK_STATUS,ok,0); check(ok[0]!=0){GLES20.glGetProgramInfoLog(p)}; return p
    }
    companion object {
        private fun demoMesh():ObjMesh { val p=floatArrayOf(0f,1f,0f,-1f,0f,0f,0f,0f,1f,0f,1f,0f,0f,0f,1f,1f,0f,0f,0f,1f,0f,1f,0f,0f,0f,0f,-1f,0f,1f,0f,0f,0f,-1f,-1f,0f,0f,0f,-1f,0f,0f,0f,1f,-1f,0f,0f,0f,-1f,0f,1f,0f,0f,0f,0f,-1f,1f,0f,0f,0f,-1f,0f,-1f,0f,0f,0f,0f,-1f); return ObjMesh(p,FloatArray((p.size/3)*2)) }
    }
}
