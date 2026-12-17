package dev.dead4w.deepspace.client.map;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;

/**
 * Flat shapes for the maps, in screen pixels given as doubles: whatever lies far off the drawn rectangle is cut away
 * in double precision first, so a planet thousands of screens wide or an orbit through the view draws exactly.
 */
final class Canvas {
    private final BufferBuilder bb;
    private final Matrix4f m;
    final double x0, y0, x1, y1;

    Canvas(GuiGraphics g, double x0, double y0, double x1, double y1) {
        g.flush(); // whatever was queued before goes under
        this.m = g.pose().last().pose();
        this.x0 = x0;
        this.y0 = y0;
        this.x1 = x1;
        this.y1 = y1;
        bb = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
    }

    void end() {
        MeshData mesh = bb.build();
        if (mesh == null) return;
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferUploader.drawWithShader(mesh);
        RenderSystem.enableCull();
    }

    private void v(double x, double y, int argb) {
        bb.addVertex(m, (float) x, (float) y, 0).setColor(argb);
    }

    void tri(double ax, double ay, double bx, double by, double cx, double cy, int argb) {
        v(ax, ay, argb);
        v(bx, by, argb);
        v(cx, cy, argb);
    }

    void rect(double ax, double ay, double bx, double by, int argb) {
        ax = Math.max(ax, x0 - 2); ay = Math.max(ay, y0 - 2); bx = Math.min(bx, x1 + 2); by = Math.min(by, y1 + 2);
        if (ax >= bx || ay >= by) return;
        tri(ax, ay, bx, ay, bx, by, argb);
        tri(ax, ay, bx, by, ax, by, argb);
    }

    /** Whether a segment can touch the rectangle (grown by {@code pad}). */
    boolean near(double ax, double ay, double bx, double by, double pad) {
        return Math.max(ax, bx) >= x0 - pad && Math.min(ax, bx) <= x1 + pad
                && Math.max(ay, by) >= y0 - pad && Math.min(ay, by) <= y1 + pad;
    }

    /** A line {@code w} pixels wide, cut to the rectangle. */
    void line(double ax, double ay, double bx, double by, double w, int argb) {
        // Liang–Barsky against the rectangle grown by the width
        double pad = w + 2, t0 = 0, t1 = 1, dx = bx - ax, dy = by - ay;
        double[] p = {-dx, dx, -dy, dy}, q = {ax - (x0 - pad), (x1 + pad) - ax, ay - (y0 - pad), (y1 + pad) - ay};
        for (int i = 0; i < 4; i++) {
            if (p[i] == 0) {
                if (q[i] < 0) return;
            } else {
                double r = q[i] / p[i];
                if (p[i] < 0) { if (r > t1) return; if (r > t0) t0 = r; }
                else { if (r < t0) return; if (r < t1) t1 = r; }
            }
        }
        double sx = ax + dx * t0, sy = ay + dy * t0, ex = ax + dx * t1, ey = ay + dy * t1;
        double len = Math.hypot(ex - sx, ey - sy);
        if (len < 1e-6) return;
        double nx = -(ey - sy) / len * w / 2, ny = (ex - sx) / len * w / 2;
        tri(sx + nx, sy + ny, sx - nx, sy - ny, ex - nx, ey - ny, argb);
        tri(sx + nx, sy + ny, ex - nx, ey - ny, ex + nx, ey + ny, argb);
    }

    /** A filled disc; a big one row by row, its edge worked out exactly in each. */
    void disk(double cx, double cy, double r, int argb) {
        if (cx + r < x0 || cx - r > x1 || cy + r < y0 || cy - r > y1) return;
        if (r < 120) {
            int segs = (int) Math.max(12, Math.min(96, r * 2));
            for (int i = 0; i < segs; i++) {
                double a = i * 2 * Math.PI / segs, b = (i + 1) * 2 * Math.PI / segs;
                tri(cx, cy, cx + Math.cos(a) * r, cy + Math.sin(a) * r, cx + Math.cos(b) * r, cy + Math.sin(b) * r, argb);
            }
            return;
        }
        double top = Math.max(y0, Math.floor(cy - r)), bottom = Math.min(y1, Math.ceil(cy + r));
        for (double y = top; y < bottom; y += 1) {
            double ym = y + 0.5 - cy, h = r * r - ym * ym;
            if (h <= 0) continue;
            double s = Math.sqrt(h);
            rect(cx - s, y, cx + s, y + 1, argb);
        }
    }

    /** A circle's outline, in as many pieces as keep it round where it is seen. */
    void ring(double cx, double cy, double r, double w, int argb) {
        if (cx + r < x0 || cx - r > x1 || cy + r < y0 || cy - r > y1) return;
        // the whole view inside it: nothing to draw
        double fx = Math.max(Math.abs(x0 - cx), Math.abs(x1 - cx)), fy = Math.max(Math.abs(y0 - cy), Math.abs(y1 - cy));
        if (fx * fx + fy * fy < (r - w) * (r - w)) return;
        curve(a -> new double[]{cx + Math.cos(a) * r, cy + Math.sin(a) * r}, 0, 2 * Math.PI, 32, w, argb, null);
    }

    interface Fn {
        double[] at(double t);
    }

    interface Seg {
        void seg(double ta, double ax, double ay, double tb, double bx, double by);
    }

    /**
     * Curve {@code f} over [t0, t1], begun in {@code n} pieces and each piece seen in the view halved until it is
     * short, so it stays smooth at any zoom; {@code onSeg} hears of every piece drawn.
     */
    void curve(Fn f, double t0, double t1, int n, double w, int argb, Seg onSeg) {
        double[] a = f.at(t0);
        for (int i = 1; i <= n; i++) {
            double t = t0 + (t1 - t0) * i / n;
            double[] b = f.at(t);
            piece(f, t0 + (t1 - t0) * (i - 1) / n, a, t, b, 0, w, argb, onSeg);
            a = b;
        }
    }

    private void piece(Fn f, double ta, double[] a, double tb, double[] b, int depth, double w, int argb, Seg onSeg) {
        double len = Math.hypot(b[0] - a[0], b[1] - a[1]);
        if (!near(a[0], a[1], b[0], b[1], len * 0.6 + 4)) return;
        if (len < 6 || depth >= 26) {
            line(a[0], a[1], b[0], b[1], w, argb);
            if (onSeg != null) onSeg.seg(ta, a[0], a[1], tb, b[0], b[1]);
            return;
        }
        double tm = (ta + tb) / 2;
        double[] mid = f.at(tm);
        piece(f, ta, a, tm, mid, depth + 1, w, argb, onSeg);
        piece(f, tm, mid, tb, b, depth + 1, w, argb, onSeg);
    }
}
