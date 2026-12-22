/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  android.content.res.AssetManager
 *  android.graphics.Bitmap
 *  android.graphics.BitmapFactory
 *  android.graphics.Canvas
 *  android.graphics.ColorFilter
 *  android.graphics.LightingColorFilter
 *  android.graphics.Matrix
 *  android.graphics.Paint
 */
package com.example.weather;

import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LightingColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Locale;

final class AnimScene {
    private static final String DIR = "weather_anim/";
    private static final float FOCAL = 987.0f;
    private static final float JUMP = 120.0f;
    private boolean[] active;
    private float[] alphaMul;
    private float[][] base;
    int buildEnd;
    private float[] depth;
    private int[] drawOrder;
    private final float[] dst;
    private float[] dur;
    float fps;
    int height;
    private int[] layer;
    private float[] localT;
    int loopEnd;
    int loopStart;
    private final Matrix matrix;
    private int n;
    private float[] opac;
    private final Paint paint;
    private int[] parent;
    private float[] sh;
    private int[] sorted;
    private boolean[] sprite;
    private final float[] src;
    private float[] start;
    private float[] sw;
    private Bitmap[] tex;
    private int[] texIdx;
    private ColorFilter[] tint;
    private final float[] tmp;
    private Track[][] tracks;
    private final float[] val = new float[14];
    private boolean[] visible;
    int width;
    private float[][] world;

    AnimScene() {
        this.src = new float[8];
        this.dst = new float[8];
        this.tmp = new float[12];
        this.matrix = new Matrix();
        this.paint = new Paint(3);
    }

    private static int ch(float f) {
        return Math.max(0, Math.min(255, Math.round(f * 255.0f)));
    }

    private void compose(float[] fArray, float[] fArray2) {
        for (int i = 0; i < 3; ++i) {
            int n = i * 4;
            for (int j = 0; j < 4; ++j) {
                float[] fArray3 = this.tmp;
                float f = fArray2[j];
                float f2 = fArray[n];
                float f3 = fArray2[j + 4];
                float f4 = fArray[n + 1];
                float f5 = fArray2[j + 8];
                float f6 = fArray[n + 2];
                float f7 = j == 3 ? fArray[n + 3] : 0.0f;
                fArray3[n + j] = f * f2 + f3 * f4 + f5 * f6 + f7;
            }
        }
        System.arraycopy(this.tmp, 0, fArray2, 0, 12);
    }

    static int lambda$read$0(long[] lArray, long[] lArray2) {
        long l = lArray[0];
        long l2 = lArray2[0];
        int n = l != l2 ? Long.compare(l, l2) : Long.compare(lArray[1], lArray2[1]);
        return n;
    }

    static AnimScene load(AssetManager assetManager, String name) throws IOException {
        AnimScene animScene = new AnimScene();
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(assetManager.open(DIR + name)))) {
            animScene.read(in, assetManager);
        }
        return animScene;
    }

    private static void local(float[] fArray, float[] fArray2) {
        float f;
        float f2;
        float f3 = fArray[3];
        float f4 = fArray[4];
        float f5 = fArray[5];
        float f6 = fArray[6];
        float f7 = (float)Math.sqrt(f3 * f3 + f4 * f4 + f5 * f5 + f6 * f6);
        if (f7 > 0.0f) {
            f3 /= f7;
            f4 /= f7;
            f5 /= f7;
            f7 = f6 / f7;
        } else {
            f7 = 1.0f;
        }
        float f8 = fArray[7];
        float f9 = fArray[8];
        float f10 = fArray[9];
        float f11 = f4 * f4;
        float f12 = f5 * f5;
        fArray2[0] = f6 = (1.0f - (f11 + f12) * 2.0f) * f8;
        float f13 = f3 * f4;
        float f14 = f5 * f7;
        fArray2[1] = f2 = (f13 - f14) * 2.0f * f9;
        float f15 = f3 * f5;
        float f16 = f4 * f7;
        fArray2[2] = f = (f15 + f16) * 2.0f * f10;
        fArray2[4] = f13 = (f13 + f14) * 2.0f * f8;
        f14 = f3 * f3;
        fArray2[5] = f12 = (1.0f - (f14 + f12) * 2.0f) * f9;
        f5 = f4 * f5;
        f4 = f3 * f7;
        fArray2[6] = f3 = (f5 - f4) * 2.0f * f10;
        fArray2[8] = f7 = (f15 - f16) * 2.0f * f8;
        fArray2[9] = f5 = (f5 + f4) * 2.0f * f9;
        fArray2[10] = f9 = (1.0f - (f14 + f11) * 2.0f) * f10;
        f11 = fArray[11];
        f10 = fArray[12];
        f4 = fArray[13];
        fArray2[3] = fArray[0] + f6 * f11 + f2 * f10 + f * f4;
        fArray2[7] = fArray[1] + f13 * f11 + f12 * f10 + f3 * f4;
        fArray2[11] = fArray[2] + f7 * f11 + f5 * f10 + f9 * f4;
    }

    private void read(DataInputStream object, AssetManager assets) throws IOException {
        if (((DataInputStream)object).readInt() == 1213682481) {
            Object object3;
            int n;
            this.width = ((DataInputStream)object).readUnsignedShort();
            this.height = ((DataInputStream)object).readUnsignedShort();
            this.fps = ((DataInputStream)object).readFloat();
            this.buildEnd = ((DataInputStream)object).readInt();
            this.loopStart = ((DataInputStream)object).readInt();
            this.loopEnd = ((DataInputStream)object).readInt();
            this.tex = new Bitmap[((DataInputStream)object).readUnsignedShort()];
            int n2 = 0;
            for (n = 0; n < this.tex.length; ++n) {
                object3 = new StringBuilder("weather_anim/tex/");
                ((StringBuilder)object3).append(String.format(Locale.ROOT, "%08x", ((DataInputStream)object).readInt()));
                ((StringBuilder)object3).append(".webp");
                InputStream inputStream = assets.open(((StringBuilder)object3).toString());
                this.tex[n] = BitmapFactory.decodeStream((InputStream)inputStream);
                object3 = this.tex[n];
                if (object3 != null) {
                    this.tex[n].prepareToDraw();
                }
                if (inputStream == null) continue;
                inputStream.close();
            }
            this.n = n = ((DataInputStream)object).readUnsignedShort();
            this.parent = new int[n];
            this.layer = new int[n];
            this.texIdx = new int[n];
            this.sprite = new boolean[n];
            this.visible = new boolean[n];
            this.active = new boolean[n];
            this.start = new float[n];
            this.dur = new float[n];
            this.sw = new float[n];
            this.sh = new float[n];
            this.alphaMul = new float[n];
            this.localT = new float[n];
            this.opac = new float[n];
            this.depth = new float[n];
            this.base = new float[n][14];
            this.world = new float[this.n][12];
            n = this.n;
            this.tint = new ColorFilter[n];
            this.tracks = new Track[n][4];
            ArrayList object2 = new ArrayList();
            for (int i = 0; i < this.n; ++i) {
                this.parent[i] = ((DataInputStream)object).readShort();
                this.sprite[i] = ((DataInputStream)object).readUnsignedByte() != 0;
                this.visible[i] = ((DataInputStream)object).readUnsignedByte() != 0;
                this.layer[i] = ((DataInputStream)object).readShort();
                this.start[i] = ((DataInputStream)object).readFloat();
                this.dur[i] = ((DataInputStream)object).readFloat();
                for (n = 0; n < 14; ++n) {
                    this.base[i][n] = ((DataInputStream)object).readFloat();
                }
                if (this.sprite[i]) {
                    this.sw[i] = ((DataInputStream)object).readFloat();
                    this.sh[i] = ((DataInputStream)object).readFloat();
                    float f = ((DataInputStream)object).readFloat();
                    float f2 = ((DataInputStream)object).readFloat();
                    float f3 = ((DataInputStream)object).readFloat();
                    this.alphaMul[i] = ((DataInputStream)object).readFloat();
                    this.texIdx[i] = ((DataInputStream)object).readShort();
                    if (f < 0.999f || f2 < 0.999f || f3 < 0.999f) {
                        this.tint[i] = new LightingColorFilter(AnimScene.ch(f) << 16 | 0xFF000000 | AnimScene.ch(f2) << 8 | AnimScene.ch(f3), 0);
                    }
                    if (this.tex[this.texIdx[i]] != null) {
                        ((ArrayList)object2).add(new long[]{this.layer[i], i});
                    }
                }
                int n3 = ((DataInputStream)object).readUnsignedByte();
                for (int j = 0; j < n3; ++j) {
                    int n4;
                    Track track = new Track();
                    track.channel = ((DataInputStream)object).readUnsignedByte();
                    if (track.channel == 1) {
                        n = 4;
                    } else {
                        n4 = track.channel;
                        n = 3;
                        if (n4 == 3) {
                            n = 1;
                        }
                    }
                    track.comps = n;
                    track.start = ((DataInputStream)object).readFloat();
                    int n5 = ((DataInputStream)object).readUnsignedShort();
                    track.frames = new int[n5];
                    track.vals = new float[track.comps * n5];
                    for (n = 0; n < n5; ++n) {
                        track.frames[n] = ((DataInputStream)object).readUnsignedShort();
                        for (n4 = 0; n4 < track.comps; ++n4) {
                            track.vals[track.comps * n + n4] = ((DataInputStream)object).readFloat();
                        }
                    }
                    this.tracks[i][track.channel] = track;
                }
            }
            object2.sort((p, q) -> AnimScene.lambda$read$0((long[]) p, (long[]) q));
            this.drawOrder = new int[object2.size()];
            this.sorted = new int[object2.size()];
            for (int k = 0; k < this.drawOrder.length; ++k) {
                this.drawOrder[k] = (int) ((long[]) object2.get(k))[1];
            }
            return;
        }
        throw new IOException("not a baked scene");
    }

    float buildSeconds() {
        return (float)this.buildEnd / this.fps;
    }

    /** Draws one frame: animate the node tree, sort sprites by depth, project with perspective. */
    void draw(Canvas canvas, float frame, float scale, float ox, float oy, float globalAlpha) {
        for (int i = 0; i < this.n; ++i) {
            int p = this.parent[i];
            float t = p < 0 ? frame : this.localT[p] - this.start[i];
            this.localT[i] = t;
            boolean on = (p < 0 || this.active[p]) && this.visible[i] && t >= 0.0f
                    && (this.dur[i] < 0.0f || t < this.dur[i]);
            this.active[i] = on;
            if (!on) continue;
            System.arraycopy(this.base[i], 0, this.val, 0, 14);
            Track[] tr = this.tracks[i];
            if (tr[0] != null) tr[0].sample(t, this.val, 0);
            if (tr[1] != null) tr[1].sample(t, this.val, 3);
            if (tr[2] != null) tr[2].sample(t, this.val, 7);
            if (tr[3] != null) tr[3].sample(t, this.val, 10);
            this.opac[i] = (p < 0 ? 1.0f : this.opac[p]) * this.val[10];
            AnimScene.local(this.val, this.world[i]);
            if (p >= 0) this.compose(this.world[p], this.world[i]);
        }
        int count = 0;
        for (int k = 0; k < this.drawOrder.length; ++k) {
            int i = this.drawOrder[k];
            if (!this.active[i]) continue;
            float[] w = this.world[i];
            this.depth[i] = w[8] * this.sw[i] / 2.0f + w[9] * this.sh[i] / 2.0f + w[11];
            int at = count;
            while (at > 0 && !(this.depth[this.sorted[at - 1]] <= this.depth[i] + 0.01f)) {
                this.sorted[at] = this.sorted[at - 1];
                --at;
            }
            this.sorted[at] = i;
            ++count;
        }
        float cx = (float) this.width / 2.0f;
        float cy = (float) this.height / 2.0f;
        sprites:
        for (int k = 0; k < count; ++k) {
            int i = this.sorted[k];
            float alpha = this.opac[i] * this.alphaMul[i] * globalAlpha;
            if (alpha <= 0.002f) continue;
            float[] w = this.world[i];
            for (int c = 0; c < 4; ++c) {
                float x = c == 1 || c == 2 ? this.sw[i] : 0.0f;
                float y = c >= 2 ? this.sh[i] : 0.0f;
                float z = FOCAL - (w[8] * x + w[9] * y + w[11]);
                if (z <= 1.0f) continue sprites;
                float s = FOCAL / z;
                this.dst[c * 2] = ox + (cx + (w[0] * x + w[1] * y + w[3] - cx) * s) * scale;
                this.dst[c * 2 + 1] = oy + ((w[4] * x + w[5] * y + w[7] - cy) * s + cy) * scale;
            }
            Bitmap b = this.tex[this.texIdx[i]];
            float bw = b.getWidth();
            float bh = b.getHeight();
            this.src[0] = 0.0f;
            this.src[1] = 0.0f;
            this.src[2] = bw;
            this.src[3] = 0.0f;
            this.src[4] = bw;
            this.src[5] = bh;
            this.src[6] = 0.0f;
            this.src[7] = bh;
            if (!this.matrix.setPolyToPoly(this.src, 0, this.dst, 0, 4)) continue;
            this.paint.setAlpha(Math.min(255, Math.round(alpha * 255.0f)));
            this.paint.setColorFilter(this.tint[i]);
            canvas.drawBitmap(b, this.matrix, this.paint);
        }
    }

    float frameAt(float f) {
        float f2 = f * this.fps;
        int n = this.loopEnd;
        int n2 = this.loopStart;
        f = f2;
        if (n > n2) {
            if (f2 < (float)n) {
                f = f2;
            } else {
                f = n2;
                f = (f2 - f) % (float)(n - n2) + f;
            }
        }
        return f;
    }

    private static final class Track {
        int channel;
        int comps;
        int[] frames;
        float start;
        float[] vals;

        private Track() {
        }

        int key(int n) {
            int[] nArray = this.frames;
            int n2 = nArray.length - 1;
            int n3 = 0;
            if (n <= nArray[0]) {
                return 0;
            }
            while (n3 < n2) {
                int n4 = n3 + n2 + 1 >>> 1;
                if (this.frames[n4] <= n) {
                    n3 = n4;
                    continue;
                }
                n2 = n4 - 1;
            }
            return n3;
        }

        void sample(float time, float[] out, int off) {
            float t = time - this.start;
            int f = (int) Math.floor(t);
            float a = t - (float) f;
            int k0 = this.key(f);
            int k1 = this.key(f + 1);
            int i0 = this.comps * k0;
            int i1 = this.comps * k1;
            if (k0 == k1) {
                System.arraycopy(this.vals, i0, out, off, this.comps);
                return;
            }
            if (this.channel == 0) {
                for (int c = 0; c < this.comps; c++) {
                    if (Math.abs(this.vals[i1 + c] - this.vals[i0 + c]) > 120.0f) {
                        System.arraycopy(this.vals, a >= 0.5f ? i1 : i0, out, off, this.comps);
                        return;
                    }
                }
            }
            float sign = 1.0f;
            if (this.channel == 1) {
                float dot = 0.0f;
                for (int c = 0; c < 4; c++) {
                    dot += this.vals[i0 + c] * this.vals[i1 + c];
                }
                if (dot < 0.0f) {
                    sign = -1.0f;
                }
            }
            for (int c = 0; c < this.comps; c++) {
                float v = this.vals[i0 + c];
                out[off + c] = v + (this.vals[i1 + c] * sign - v) * a;
            }
        }
    }
}
