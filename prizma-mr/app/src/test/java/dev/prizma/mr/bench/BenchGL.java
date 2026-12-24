package dev.prizma.mr.bench;

import static org.lwjgl.opengles.GLES30.*;

import android.graphics.Bitmap;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import org.lwjgl.egl.EGL;
import org.lwjgl.egl.EGL15;
import org.lwjgl.opengles.GLES;
import org.lwjgl.system.MemoryUtil;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

/** OpenGL ES приложения уходит в настоящий OpenGL ES этого компьютера, без экрана и видеокарты. */
public final class BenchGL {
    private BenchGL() {}

    private static final int EXTERNAL = 0x8D65;
    private static long display;
    private static long context;

    /** Холст заданного размера вместо экрана телефона. */
    public static void surface(int w, int h) {
        if (display == 0) {
            display = EGL15.eglGetDisplay(EGL15.EGL_DEFAULT_DISPLAY);
            int[] a = new int[1];
            int[] b = new int[1];
            if (!EGL15.eglInitialize(display, a, b)) throw new IllegalStateException("EGL не запустился");
            EGL.createDisplayCapabilities(display, a[0], b[0]);
            EGL15.eglBindAPI(EGL15.EGL_OPENGL_ES_API);
        }
        long config = config();
        if (context == 0) context = EGL15.eglCreateContext(display, config, 0, new int[] {EGL15.EGL_CONTEXT_CLIENT_VERSION, 3, EGL15.EGL_NONE});
        long s = EGL15.eglCreatePbufferSurface(display, config, new int[] {EGL15.EGL_WIDTH, w, EGL15.EGL_HEIGHT, h, EGL15.EGL_NONE});
        if (!EGL15.eglMakeCurrent(display, s, s, context)) throw new IllegalStateException("EGL: " + EGL15.eglGetError());
        GLES.createCapabilities();
    }

    private static long config() {
        org.lwjgl.PointerBuffer out = MemoryUtil.memAllocPointer(1);
        int[] n = new int[1];
        int[] want = {EGL15.EGL_SURFACE_TYPE, EGL15.EGL_PBUFFER_BIT, EGL15.EGL_RENDERABLE_TYPE, 0x40, EGL15.EGL_RED_SIZE, 8, EGL15.EGL_GREEN_SIZE, 8, EGL15.EGL_BLUE_SIZE, 8, EGL15.EGL_ALPHA_SIZE, 8, EGL15.EGL_NONE};
        EGL15.eglChooseConfig(display, want, out, n);
        if (n[0] == 0) throw new IllegalStateException("Нет подходящего режима EGL");
        return out.get(0);
    }

    /** Буферы Android бывают и в куче, и в прямой памяти; LWJGL понимает только прямую. */
    private static ByteBuffer direct(Buffer b, int bytes) {
        ByteBuffer d = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
        if (b instanceof FloatBuffer f) d.asFloatBuffer().put((FloatBuffer) f.duplicate().limit(f.position() + bytes / 4));
        else if (b instanceof ShortBuffer s) d.asShortBuffer().put((ShortBuffer) s.duplicate().limit(s.position() + bytes / 2));
        else if (b instanceof IntBuffer i) d.asIntBuffer().put((IntBuffer) i.duplicate().limit(i.position() + bytes / 4));
        else if (b instanceof ByteBuffer y) d.put((ByteBuffer) y.duplicate().limit(y.position() + bytes)).position(0);
        return d;
    }

    private static int target(int t) { return t == EXTERNAL ? GL_TEXTURE_2D : t; }

    /** Картинки камеры на компьютере обычные: особый вид текстур заменяется простым. */
    static String plain(String src) {
        return src.replaceAll("#extension GL_OES_EGL_image_external_essl3[^\\n]*\\n", "").replace("samplerExternalOES", "sampler2D");
    }

    @Implements(android.opengl.GLES20.class)
    public static class S20 {
        @Implementation protected static void glActiveTexture(int a) { org.lwjgl.opengles.GLES20.glActiveTexture(a); }
        @Implementation protected static void glAttachShader(int a, int b) { org.lwjgl.opengles.GLES20.glAttachShader(a, b); }
        @Implementation protected static void glBindBuffer(int a, int b) { org.lwjgl.opengles.GLES20.glBindBuffer(a, b); }
        @Implementation protected static void glBindFramebuffer(int a, int b) { org.lwjgl.opengles.GLES20.glBindFramebuffer(a, b); }
        @Implementation protected static void glBindRenderbuffer(int a, int b) { org.lwjgl.opengles.GLES20.glBindRenderbuffer(a, b); }
        @Implementation protected static void glBindTexture(int a, int b) { org.lwjgl.opengles.GLES20.glBindTexture(target(a), b); }
        @Implementation protected static void glBlendEquation(int a) { org.lwjgl.opengles.GLES20.glBlendEquation(a); }
        @Implementation protected static void glBlendFunc(int a, int b) { org.lwjgl.opengles.GLES20.glBlendFunc(a, b); }
        @Implementation protected static void glBlendFuncSeparate(int a, int b, int c, int d) { org.lwjgl.opengles.GLES20.glBlendFuncSeparate(a, b, c, d); }
        @Implementation protected static void glBufferData(int t, int size, Buffer b, int u) {
            if (b == null) org.lwjgl.opengles.GLES20.glBufferData(t, size, u); else org.lwjgl.opengles.GLES20.glBufferData(t, direct(b, size), u);
        }
        @Implementation protected static int glCheckFramebufferStatus(int a) { return org.lwjgl.opengles.GLES20.glCheckFramebufferStatus(a); }
        @Implementation protected static void glClear(int a) { org.lwjgl.opengles.GLES20.glClear(a); }
        @Implementation protected static void glClearColor(float a, float b, float c, float d) { org.lwjgl.opengles.GLES20.glClearColor(a, b, c, d); }
        @Implementation protected static void glColorMask(boolean a, boolean b, boolean c, boolean d) { org.lwjgl.opengles.GLES20.glColorMask(a, b, c, d); }
        @Implementation protected static void glCompileShader(int a) { org.lwjgl.opengles.GLES20.glCompileShader(a); }
        @Implementation protected static int glCreateProgram() { return org.lwjgl.opengles.GLES20.glCreateProgram(); }
        @Implementation protected static int glCreateShader(int a) { return org.lwjgl.opengles.GLES20.glCreateShader(a); }
        @Implementation protected static void glCullFace(int a) { org.lwjgl.opengles.GLES20.glCullFace(a); }
        @Implementation protected static void glDeleteBuffers(int n, int[] a, int o) { org.lwjgl.opengles.GLES20.glDeleteBuffers(a); }
        @Implementation protected static void glDeleteFramebuffers(int n, int[] a, int o) { org.lwjgl.opengles.GLES20.glDeleteFramebuffers(a); }
        @Implementation protected static void glDeleteRenderbuffers(int n, int[] a, int o) { org.lwjgl.opengles.GLES20.glDeleteRenderbuffers(a); }
        @Implementation protected static void glDeleteShader(int a) { org.lwjgl.opengles.GLES20.glDeleteShader(a); }
        @Implementation protected static void glDeleteTextures(int n, int[] a, int o) { org.lwjgl.opengles.GLES20.glDeleteTextures(a); }
        @Implementation protected static void glDepthFunc(int a) { org.lwjgl.opengles.GLES20.glDepthFunc(a); }
        @Implementation protected static void glDepthMask(boolean a) { org.lwjgl.opengles.GLES20.glDepthMask(a); }
        @Implementation protected static void glDisable(int a) { org.lwjgl.opengles.GLES20.glDisable(a); }
        @Implementation protected static void glDrawArrays(int a, int b, int c) { org.lwjgl.opengles.GLES20.glDrawArrays(a, b, c); }
        @Implementation protected static void glDrawElements(int a, int b, int c, int d) { org.lwjgl.opengles.GLES20.glDrawElements(a, b, c, (long) d); }
        @Implementation protected static void glEnable(int a) { org.lwjgl.opengles.GLES20.glEnable(a); }
        @Implementation protected static void glEnableVertexAttribArray(int a) { org.lwjgl.opengles.GLES20.glEnableVertexAttribArray(a); }
        @Implementation protected static void glFramebufferRenderbuffer(int a, int b, int c, int d) { org.lwjgl.opengles.GLES20.glFramebufferRenderbuffer(a, b, c, d); }
        @Implementation protected static void glFramebufferTexture2D(int a, int b, int c, int d, int e) { org.lwjgl.opengles.GLES20.glFramebufferTexture2D(a, b, c, d, e); }
        @Implementation protected static void glGenBuffers(int n, int[] a, int o) { org.lwjgl.opengles.GLES20.glGenBuffers(a); }
        @Implementation protected static void glGenFramebuffers(int n, int[] a, int o) { org.lwjgl.opengles.GLES20.glGenFramebuffers(a); }
        @Implementation protected static void glGenRenderbuffers(int n, int[] a, int o) { org.lwjgl.opengles.GLES20.glGenRenderbuffers(a); }
        @Implementation protected static void glGenTextures(int n, int[] a, int o) { org.lwjgl.opengles.GLES20.glGenTextures(a); }
        @Implementation protected static void glGenerateMipmap(int a) { org.lwjgl.opengles.GLES20.glGenerateMipmap(target(a)); }
        @Implementation protected static int glGetError() { return org.lwjgl.opengles.GLES20.glGetError(); }
        @Implementation protected static void glGetFloatv(int a, float[] v, int o) { org.lwjgl.opengles.GLES20.glGetFloatv(a, v); }
        @Implementation protected static String glGetProgramInfoLog(int a) { return org.lwjgl.opengles.GLES20.glGetProgramInfoLog(a); }
        @Implementation protected static void glGetProgramiv(int a, int b, int[] v, int o) { org.lwjgl.opengles.GLES20.glGetProgramiv(a, b, v); }
        @Implementation protected static String glGetShaderInfoLog(int a) { return org.lwjgl.opengles.GLES20.glGetShaderInfoLog(a); }
        @Implementation protected static void glGetShaderiv(int a, int b, int[] v, int o) { org.lwjgl.opengles.GLES20.glGetShaderiv(a, b, v); }
        @Implementation protected static String glGetString(int a) { return org.lwjgl.opengles.GLES20.glGetString(a); }
        @Implementation protected static int glGetUniformLocation(int a, String n) { return org.lwjgl.opengles.GLES20.glGetUniformLocation(a, n); }
        @Implementation protected static void glLinkProgram(int a) { org.lwjgl.opengles.GLES20.glLinkProgram(a); }
        @Implementation protected static void glPixelStorei(int a, int b) { org.lwjgl.opengles.GLES20.glPixelStorei(a, b); }
        @Implementation protected static void glPolygonOffset(float a, float b) { org.lwjgl.opengles.GLES20.glPolygonOffset(a, b); }
        @Implementation protected static void glReadPixels(int x, int y, int w, int h, int f, int t, Buffer b) {
            org.lwjgl.opengles.GLES20.glReadPixels(x, y, w, h, f, t, (ByteBuffer) b);
        }
        @Implementation protected static void glRenderbufferStorage(int a, int b, int c, int d) { org.lwjgl.opengles.GLES20.glRenderbufferStorage(a, b, c, d); }
        @Implementation protected static void glShaderSource(int a, String s) { org.lwjgl.opengles.GLES20.glShaderSource(a, plain(s)); }
        @Implementation protected static void glStencilFunc(int a, int b, int c) { org.lwjgl.opengles.GLES20.glStencilFunc(a, b, c); }
        @Implementation protected static void glStencilMask(int a) { org.lwjgl.opengles.GLES20.glStencilMask(a); }
        @Implementation protected static void glStencilOp(int a, int b, int c) { org.lwjgl.opengles.GLES20.glStencilOp(a, b, c); }
        @Implementation protected static void glTexParameterf(int a, int b, float c) { org.lwjgl.opengles.GLES20.glTexParameterf(target(a), b, c); }
        @Implementation protected static void glTexParameteri(int a, int b, int c) { org.lwjgl.opengles.GLES20.glTexParameteri(target(a), b, c); }
        @Implementation protected static void glUniform1f(int l, float a) { org.lwjgl.opengles.GLES20.glUniform1f(l, a); }
        @Implementation protected static void glUniform1i(int l, int a) { org.lwjgl.opengles.GLES20.glUniform1i(l, a); }
        @Implementation protected static void glUniform2f(int l, float a, float b) { org.lwjgl.opengles.GLES20.glUniform2f(l, a, b); }
        @Implementation protected static void glUniform3f(int l, float a, float b, float c) { org.lwjgl.opengles.GLES20.glUniform3f(l, a, b, c); }
        @Implementation protected static void glUniform4f(int l, float a, float b, float c, float d) { org.lwjgl.opengles.GLES20.glUniform4f(l, a, b, c, d); }
        @Implementation protected static void glUniformMatrix4fv(int l, int n, boolean t, float[] m, int o) { org.lwjgl.opengles.GLES20.glUniformMatrix4fv(l, t, m); }
        @Implementation protected static void glUniformMatrix3fv(int l, int n, boolean t, float[] m, int o) { org.lwjgl.opengles.GLES20.glUniformMatrix3fv(l, t, m); }
        @Implementation protected static void glUseProgram(int a) { org.lwjgl.opengles.GLES20.glUseProgram(a); }
        @Implementation protected static void glVertexAttribPointer(int a, int b, int c, boolean d, int e, int f) { org.lwjgl.opengles.GLES20.glVertexAttribPointer(a, b, c, d, e, (long) f); }
        @Implementation protected static void glViewport(int a, int b, int c, int d) { org.lwjgl.opengles.GLES20.glViewport(a, b, c, d); }
        @Implementation protected static void glScissor(int a, int b, int c, int d) { org.lwjgl.opengles.GLES20.glScissor(a, b, c, d); }
    }

    @Implements(android.opengl.GLES30.class)
    public static class S30 extends S20 {
        @Implementation protected static void glBindVertexArray(int a) { org.lwjgl.opengles.GLES30.glBindVertexArray(a); }
        @Implementation protected static void glBlitFramebuffer(int a, int b, int c, int d, int e, int f, int g, int h, int i, int j) { org.lwjgl.opengles.GLES30.glBlitFramebuffer(a, b, c, d, e, f, g, h, i, j); }
        @Implementation protected static void glDeleteVertexArrays(int n, int[] a, int o) { org.lwjgl.opengles.GLES30.glDeleteVertexArrays(a); }
        @Implementation protected static void glGenVertexArrays(int n, int[] a, int o) { org.lwjgl.opengles.GLES30.glGenVertexArrays(a); }
        @Implementation protected static void glInvalidateFramebuffer(int t, int n, int[] a, int o) { org.lwjgl.opengles.GLES30.glInvalidateFramebuffer(t, a); }
        @Implementation protected static void glRenderbufferStorageMultisample(int a, int b, int c, int d, int e) { org.lwjgl.opengles.GLES30.glRenderbufferStorageMultisample(a, b, c, d, e); }
        @Implementation protected static void glTexStorage2D(int a, int b, int c, int d, int e) { org.lwjgl.opengles.GLES30.glTexStorage2D(target(a), b, c, d, e); }
        @Implementation protected static void glUniform2ui(int l, int a, int b) { org.lwjgl.opengles.GLES30.glUniform2ui(l, a, b); }
    }

    @Implements(android.opengl.GLUtils.class)
    public static class SUtils {
        @Implementation protected static void texImage2D(int target, int level, Bitmap b, int border) { image(b, false, true); }
    }

    /** Кладёт картинку в текущую текстуру. */
    public static void image(Bitmap b, boolean flip, boolean allocate) {
        int w = b.getWidth();
        int h = b.getHeight();
        ByteBuffer d = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
        b.copyPixelsToBuffer(d);
        d.position(0);
        // На компьютере Skia хранит картинку в порядке BGRA, на телефоне RGBA.
        for (int i = 0; i < w * h * 4; i += 4) { byte r = d.get(i); d.put(i, d.get(i + 2)); d.put(i + 2, r); }
        if (flip) {
            ByteBuffer f = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
            for (int y = h - 1; y >= 0; y--) f.put((ByteBuffer) d.duplicate().limit((y + 1) * w * 4).position(y * w * 4));
            f.position(0);
            d = f;
        }
        org.lwjgl.opengles.GLES20.glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
        if (allocate) org.lwjgl.opengles.GLES20.glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, d);
        else org.lwjgl.opengles.GLES20.glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, d);
    }

    /** Кадр камеры из массива RGBA. */
    public static void rgba(int texture, int w, int h, ByteBuffer d) {
        org.lwjgl.opengles.GLES20.glBindTexture(GL_TEXTURE_2D, texture);
        org.lwjgl.opengles.GLES20.glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
        org.lwjgl.opengles.GLES20.glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, d);
    }
}
