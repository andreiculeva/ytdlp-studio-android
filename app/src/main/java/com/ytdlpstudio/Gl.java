package com.ytdlpstudio;

import android.graphics.Bitmap;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLUtils;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.HashMap;
import java.util.Map;

/** The bits of OpenGL the editor needs. Everything runs on the thread that made it. */
final class Gl {
    // ───────────────────────────────────────────── screen / encoder connection
    static final class Egl {
        private final EGLDisplay display;
        private final EGLContext context;
        private final EGLConfig config;
        private EGLSurface surface = EGL14.EGL_NO_SURFACE;
        private final EGLSurface idle;

        Egl(boolean forEncoder) {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            int[] v = new int[2];
            if (!EGL14.eglInitialize(display, v, 0, v, 1)) throw new IllegalStateException("No graphics display");
            int[] want = {EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT | EGL14.EGL_PBUFFER_BIT,
                    forEncoder ? 0x3142 /* EGL_RECORDABLE_ANDROID */ : EGL14.EGL_NONE, 1, EGL14.EGL_NONE};
            EGLConfig[] c = new EGLConfig[1];
            int[] n = new int[1];
            if (!EGL14.eglChooseConfig(display, want, 0, c, 0, 1, n, 0) || n[0] == 0) throw new IllegalStateException("No graphics mode");
            config = c[0];
            context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
            idle = EGL14.eglCreatePbufferSurface(display, config, new int[]{EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE}, 0);
            use(null);
        }

        /** Draws into this window or encoder from now on (null = nowhere). */
        void use(Object window) {
            EGL14.eglMakeCurrent(display, idle, idle, context);
            if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface);
            surface = EGL14.EGL_NO_SURFACE;
            if (window == null) return;
            EGLSurface s = EGL14.eglCreateWindowSurface(display, config, window, new int[]{EGL14.EGL_NONE}, 0);
            if (s == null || s == EGL14.EGL_NO_SURFACE) return;
            surface = s;
            if (!EGL14.eglMakeCurrent(display, s, s, context)) use(null);
        }

        boolean attached() {
            return surface != EGL14.EGL_NO_SURFACE;
        }

        void time(long ns) {
            EGLExt.eglPresentationTimeANDROID(display, surface, ns);
        }

        boolean swap() {
            return surface != EGL14.EGL_NO_SURFACE && EGL14.eglSwapBuffers(display, surface);
        }

        void close() {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface);
            EGL14.eglDestroySurface(display, idle);
            EGL14.eglDestroyContext(display, context);
            EGL14.eglReleaseThread();
        }
    }

    // ───────────────────────────────────────────── programs
    static final class Program {
        final int id;
        private final Map<String, Integer> at = new HashMap<>();

        Program(String vert, String frag, String defs) {
            int v = shader(GLES20.GL_VERTEX_SHADER, vert), f = shader(GLES20.GL_FRAGMENT_SHADER, defs + frag);
            id = GLES20.glCreateProgram();
            GLES20.glAttachShader(id, v);
            GLES20.glAttachShader(id, f);
            GLES20.glBindAttribLocation(id, 0, "aPos");
            GLES20.glLinkProgram(id);
            int[] ok = new int[1];
            GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, ok, 0);
            if (ok[0] == 0) throw new IllegalStateException("Shader link: " + GLES20.glGetProgramInfoLog(id));
            GLES20.glDeleteShader(v);
            GLES20.glDeleteShader(f);
        }

        private static int shader(int type, String src) {
            int s = GLES20.glCreateShader(type);
            GLES20.glShaderSource(s, src);
            GLES20.glCompileShader(s);
            int[] ok = new int[1];
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
            if (ok[0] == 0) throw new IllegalStateException("Shader: " + GLES20.glGetShaderInfoLog(s));
            return s;
        }

        int u(String n) {
            Integer i = at.get(n);
            if (i == null) at.put(n, i = GLES20.glGetUniformLocation(id, n));
            return i;
        }

        void use() {
            GLES20.glUseProgram(id);
        }
    }

    private static final FloatBuffer SQUARE = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().put(new float[]{0, 0, 1, 0, 0, 1, 1, 1});

    static void square() {
        SQUARE.position(0);
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, SQUARE);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
    }

    // ───────────────────────────────────────────── pictures
    static int texture(boolean fromDecoder) {
        int[] t = new int[1];
        GLES20.glGenTextures(1, t, 0);
        int kind = fromDecoder ? GLES11Ext.GL_TEXTURE_EXTERNAL_OES : GLES20.GL_TEXTURE_2D;
        GLES20.glBindTexture(kind, t[0]);
        GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        return t[0];
    }

    private static Boolean npot;

    static int texture(Bitmap b) {
        int t = texture(false);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0);
        if (Math.max(b.getWidth(), b.getHeight()) > 1200) {              // big pictures stay crisp when shown small
            if (npot == null) npot = String.valueOf(GLES20.glGetString(GLES20.GL_EXTENSIONS)).contains("texture_npot") || String.valueOf(GLES20.glGetString(GLES20.GL_VERSION)).contains("ES 3");
            if (npot) {
                GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR);
            }
        }
        return t;
    }

    /** Reports graphics errors once each, so a problem on some phone can be found in its log. */
    static void check(String where) {
        for (int e; (e = GLES20.glGetError()) != 0; ) android.util.Log.w("Studio", "graphics error 0x" + Integer.toHexString(e) + " at " + where);
    }

    static void free(int tex) {
        if (tex != 0) GLES20.glDeleteTextures(1, new int[]{tex}, 0);
    }

    /** A picture that can be drawn into. */
    static final class Canvas {
        int tex, w, h;
        private int fbo;

        void size(int w, int h) {
            if (fbo != 0 && this.w == w && this.h == h) return;
            close();
            this.w = w;
            this.h = h;
            tex = texture(false);
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);
            int[] f = new int[1];
            GLES20.glGenFramebuffers(1, f, 0);
            fbo = f[0];
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo);
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, tex, 0);
        }

        void target() {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo);
            GLES20.glViewport(0, 0, w, h);
        }

        void close() {
            if (fbo == 0) return;
            GLES20.glDeleteFramebuffers(1, new int[]{fbo}, 0);
            free(tex);
            fbo = tex = 0;
        }
    }

    static void window(int w, int h) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
        GLES20.glViewport(0, 0, w, h);
    }

    private Gl() {
    }
}
