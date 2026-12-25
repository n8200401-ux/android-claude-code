package dev.prizma.mr.gl

import android.graphics.Bitmap
import android.opengl.GLES11Ext
import android.opengl.GLES30.*
import android.opengl.GLUtils
import android.util.Log
import dev.prizma.core.Vec3
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer

fun floats(a: FloatArray): FloatBuffer = ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(a); position(0) }
fun shorts(a: ShortArray): ShortBuffer = ByteBuffer.allocateDirect(a.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer().apply { put(a); position(0) }

object Gl {
    private var anisotropy = 0f

    fun init() {
        val ext = glGetString(GL_EXTENSIONS) ?: ""
        anisotropy = if ("GL_EXT_texture_filter_anisotropic" in ext) {
            val m = FloatArray(1)
            glGetFloatv(0x84FF, m, 0)
            m[0].coerceAtMost(4f)
        } else 0f
    }

    fun check(where: String) {
        var e = glGetError()
        while (e != GL_NO_ERROR) {
            Log.e("Prizma", "GL 0x${Integer.toHexString(e)} в $where")
            e = glGetError()
        }
    }

    fun externalTexture(): Int {
        val t = IntArray(1)
        glGenTextures(1, t, 0)
        glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, t[0])
        params(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, false)
        return t[0]
    }

    fun texture(w: Int, h: Int, mips: Boolean, internal: Int = GL_RGBA8, format: Int = GL_RGBA): Int {
        val t = IntArray(1)
        glGenTextures(1, t, 0)
        glBindTexture(GL_TEXTURE_2D, t[0])
        val levels = if (mips) 32 - Integer.numberOfLeadingZeros(maxOf(w, h)) else 1
        glTexStorage2D(GL_TEXTURE_2D, levels, internal, w, h)
        params(GL_TEXTURE_2D, mips)
        return t[0]
    }

    fun bitmapTexture(b: Bitmap): Int {
        val t = IntArray(1)
        glGenTextures(1, t, 0)
        glBindTexture(GL_TEXTURE_2D, t[0])
        GLUtils.texImage2D(GL_TEXTURE_2D, 0, b, 0)
        params(GL_TEXTURE_2D, true)
        glGenerateMipmap(GL_TEXTURE_2D)
        return t[0]
    }

    private fun params(target: Int, mips: Boolean) {
        glTexParameteri(target, GL_TEXTURE_MIN_FILTER, if (mips) GL_LINEAR_MIPMAP_LINEAR else GL_LINEAR)
        glTexParameteri(target, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(target, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(target, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        if (mips && anisotropy > 1f) glTexParameterf(target, 0x84FE, anisotropy)
    }

    fun deleteTexture(t: Int) { if (t != 0) glDeleteTextures(1, intArrayOf(t), 0) }
}

class Program(name: String, vs: String, fs: String) {
    private val id: Int
    private val locations = HashMap<String, Int>()

    init {
        val v = compile(name, GL_VERTEX_SHADER, vs)
        val f = compile(name, GL_FRAGMENT_SHADER, fs)
        id = glCreateProgram()
        glAttachShader(id, v)
        glAttachShader(id, f)
        glLinkProgram(id)
        val ok = IntArray(1)
        glGetProgramiv(id, GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { "Шейдер $name не собрался: ${glGetProgramInfoLog(id)}" }
        glDeleteShader(v)
        glDeleteShader(f)
    }

    private fun compile(name: String, type: Int, src: String): Int {
        val s = glCreateShader(type)
        glShaderSource(s, src)
        glCompileShader(s)
        val ok = IntArray(1)
        glGetShaderiv(s, GL_COMPILE_STATUS, ok, 0)
        check(ok[0] != 0) { "Шейдер $name: ${glGetShaderInfoLog(s)}" }
        return s
    }

    fun use() = apply { glUseProgram(id) }
    private fun loc(n: String) = locations.getOrPut(n) { glGetUniformLocation(id, n) }
    fun set(n: String, v: Float) = glUniform1f(loc(n), v)
    fun set(n: String, v: Int) = glUniform1i(loc(n), v)
    fun set(n: String, x: Float, y: Float) = glUniform2f(loc(n), x, y)
    fun set(n: String, x: Float, y: Float, z: Float) = glUniform3f(loc(n), x, y, z)
    fun set(n: String, v: Vec3) = glUniform3f(loc(n), v.x, v.y, v.z)
    fun set(n: String, x: Float, y: Float, z: Float, w: Float) = glUniform4f(loc(n), x, y, z, w)
    fun uvec2(n: String, x: Int, y: Int) = glUniform2ui(loc(n), x, y)
    fun matrix(n: String, m: FloatArray) = glUniformMatrix4fv(loc(n), 1, false, m, 0)
    fun matrix3(n: String, m: FloatArray) = glUniformMatrix3fv(loc(n), 1, false, m, 0)
    fun color(n: String, argb: Int, alpha: Float = (argb ushr 24) / 255f) =
        glUniform4f(loc(n), (argb shr 16 and 255) / 255f, (argb shr 8 and 255) / 255f, (argb and 255) / 255f, alpha)

    fun texture(n: String, unit: Int, tex: Int, target: Int = GL_TEXTURE_2D) {
        glActiveTexture(GL_TEXTURE0 + unit)
        glBindTexture(target, tex)
        glUniform1i(loc(n), unit)
    }
}

/** Сетка в видеопамяти. [sizes] это число компонент каждого атрибута подряд. */
class Mesh(vertices: FloatArray, private val sizes: IntArray, indices: ShortArray?, private val mode: Int = GL_TRIANGLES) {
    private val ids = IntArray(2)
    private val vao = IntArray(1)
    private val stride = sizes.sum()
    private var count = indices?.size ?: (vertices.size / stride)
    private val indexed = indices != null
    private var reuse: FloatBuffer? = null

    init {
        glGenVertexArrays(1, vao, 0)
        glGenBuffers(2, ids, 0)
        glBindVertexArray(vao[0])
        glBindBuffer(GL_ARRAY_BUFFER, ids[0])
        glBufferData(GL_ARRAY_BUFFER, vertices.size * 4, floats(vertices), GL_STATIC_DRAW)
        if (indices != null) {
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ids[1])
            glBufferData(GL_ELEMENT_ARRAY_BUFFER, indices.size * 2, shorts(indices), GL_STATIC_DRAW)
        }
        var off = 0
        for ((i, s) in sizes.withIndex()) {
            glEnableVertexAttribArray(i)
            glVertexAttribPointer(i, s, GL_FLOAT, false, stride * 4, off * 4)
            off += s
        }
        glBindVertexArray(0)
    }

    fun update(vertices: FloatArray, indices: ShortArray?) {
        glBindVertexArray(vao[0])
        glBindBuffer(GL_ARRAY_BUFFER, ids[0])
        var b = reuse
        if (b == null || b.capacity() < vertices.size) {
            b = ByteBuffer.allocateDirect(vertices.size * 5 + 256).order(ByteOrder.nativeOrder()).asFloatBuffer()!!
            reuse = b
        }
        b.clear()
        b.put(vertices).flip()
        glBufferData(GL_ARRAY_BUFFER, vertices.size * 4, b, GL_DYNAMIC_DRAW)
        if (indices != null) {
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ids[1])
            glBufferData(GL_ELEMENT_ARRAY_BUFFER, indices.size * 2, shorts(indices), GL_DYNAMIC_DRAW)
            count = indices.size
        } else if (!indexed) count = vertices.size / stride
        glBindVertexArray(0)
    }

    fun draw() {
        if (count == 0) return
        glBindVertexArray(vao[0])
        if (indexed) glDrawElements(mode, count, GL_UNSIGNED_SHORT, 0) else glDrawArrays(mode, 0, count)
        glBindVertexArray(0)
    }

    fun delete() {
        glDeleteVertexArrays(1, vao, 0)
        glDeleteBuffers(2, ids, 0)
    }
}

/** Картинка, в которую можно рисовать. При [samples] больше 1 края предметов сглаживаются. */
class Target(val width: Int, val height: Int, depth: Boolean = false, private val mips: Boolean = false, private val samples: Int = 0, internal: Int = GL_RGBA8, format: Int = GL_RGBA) {
    val texture = Gl.texture(width, height, mips, internal, format)
    private val fbo = IntArray(2)
    private val rb = IntArray(2)

    init {
        glGenFramebuffers(2, fbo, 0)
        glGenRenderbuffers(2, rb, 0)
        glBindFramebuffer(GL_FRAMEBUFFER, fbo[0])
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0)
        if (samples > 1) {
            verify()
            glBindFramebuffer(GL_FRAMEBUFFER, fbo[1])
            glBindRenderbuffer(GL_RENDERBUFFER, rb[1])
            glRenderbufferStorageMultisample(GL_RENDERBUFFER, samples, internal, width, height)
            glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, rb[1])
        }
        if (depth) {
            glBindRenderbuffer(GL_RENDERBUFFER, rb[0])
            if (samples > 1) glRenderbufferStorageMultisample(GL_RENDERBUFFER, samples, GL_DEPTH24_STENCIL8, width, height)
            else glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH24_STENCIL8, width, height)
            glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_STENCIL_ATTACHMENT, GL_RENDERBUFFER, rb[0])
        }
        verify()
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
    }

    private fun verify() {
        val s = glCheckFramebufferStatus(GL_FRAMEBUFFER)
        if (s != GL_FRAMEBUFFER_COMPLETE) Log.e("Prizma", "Буфер ${width}x$height не готов: $s")
    }

    fun bind() {
        glBindFramebuffer(GL_FRAMEBUFFER, if (samples > 1) fbo[1] else fbo[0])
        glViewport(0, 0, width, height)
    }

    /** Прозрачная пустота. */
    fun wipe() { bind(); glClearColor(0f, 0f, 0f, 0f); glClear(GL_COLOR_BUFFER_BIT); glBindFramebuffer(GL_FRAMEBUFFER, 0) }

    /** Рисование закончено: сглаженные точки сводятся в текстуру, глубина выбрасывается, не попадая в память. */
    fun finish() {
        if (samples > 1) {
            glBindFramebuffer(GL_READ_FRAMEBUFFER, fbo[1])
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, fbo[0])
            glBlitFramebuffer(0, 0, width, height, 0, 0, width, height, GL_COLOR_BUFFER_BIT, GL_NEAREST)
            glInvalidateFramebuffer(GL_READ_FRAMEBUFFER, 2, intArrayOf(GL_COLOR_ATTACHMENT0, GL_DEPTH_STENCIL_ATTACHMENT), 0)
        } else glInvalidateFramebuffer(GL_FRAMEBUFFER, 1, intArrayOf(GL_DEPTH_STENCIL_ATTACHMENT), 0)
        refreshMips()
    }

    fun refreshMips() {
        if (!mips) return
        glBindTexture(GL_TEXTURE_2D, texture)
        glGenerateMipmap(GL_TEXTURE_2D)
    }

    /** Читает готовую картинку: для снимка в галерею. */
    fun read(into: java.nio.ByteBuffer) {
        glBindFramebuffer(GL_READ_FRAMEBUFFER, fbo[0])
        glPixelStorei(GL_PACK_ALIGNMENT, 1)
        glReadPixels(0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE, into)
        glBindFramebuffer(GL_READ_FRAMEBUFFER, 0)
    }

    fun delete() {
        glDeleteFramebuffers(2, fbo, 0)
        glDeleteRenderbuffers(2, rb, 0)
        Gl.deleteTexture(texture)
    }
}
