package com.jueves.asistente;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Locale;

/**
 * Un gráfico suelto como imagen grande y nítida (2400 x 1500), con el estilo de Jueves: fondo oscuro con
 * cuadrícula, barras, líneas o anillo en cian y ámbar, el valor sobre cada barra y la conclusión abajo.
 */
final class ChartPic {

    static final int W = 2400, H = 1500;
    private static final int BG = 0xFF061520, GRID = 0x1427DDEE, TEXT = 0xFFE8F6F9, MUTED = 0xFF86A3AB, LINE = 0x3327DDEE;
    private static final int[] COLORS = {0xFF27DDEE, 0xFFFFB547, 0xFF8C7BFF, 0xFF4FD69C, 0xFFFF7A90, 0xFF6FA8FF};

    private ChartPic() {
    }

    /** JPEG del gráfico. title y note pueden ir vacíos. */
    static byte[] render(Context ctx, Slides.Chart c, String title, String note, String source) {
        Bitmap bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bmp);
        Typeface body = Fonts.medium(ctx), bold = Fonts.bold(ctx), wide = Fonts.wide(ctx);
        cv.drawColor(BG);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        // cuadrícula de fondo y un brillo suave arriba a la izquierda
        p.setColor(GRID);
        p.setStrokeWidth(2);
        for (int x = 0; x < W; x += 60) cv.drawLine(x, 0, x, H, p);
        for (int y = 0; y < H; y += 60) cv.drawLine(0, y, W, y, p);
        p.setShader(new android.graphics.RadialGradient(300, 200, 1100, 0x3327DDEE, 0x0027DDEE, Shader.TileMode.CLAMP));
        cv.drawRect(0, 0, W, H, p);
        p.setShader(null);

        float pad = 130;
        // encabezado
        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        tp.setTypeface(wide);
        tp.setColor(0xFF27DDEE);
        tp.setTextSize(30);
        tp.setLetterSpacing(0.25f);
        cv.drawText("GRÁFICO DE JUEVES", pad, 150, tp);
        p.setColor(0xFF27DDEE);
        cv.drawRoundRect(new RectF(pad, 175, pad + 110, 183), 4, 4, p);
        tp.setLetterSpacing(0);
        tp.setTypeface(bold);
        tp.setColor(TEXT);
        tp.setTextSize(title.length() > 45 ? 62 : 76);
        String t = TextUtilsLite.ellipsize(title.isEmpty() ? "Gráfico" : title, tp, W - 2 * pad);
        cv.drawText(t, pad, 290, tp);

        float footer = note.isEmpty() ? 150 : 250;
        RectF area = new RectF(pad, 360, W - pad, H - footer);
        boolean pie = c.kind.equals("pie");
        if (pie) drawRing(cv, c, area, body, bold);
        else drawAxes(cv, c, area, body, bold, c.kind.equals("line"));

        // conclusión y fuente
        if (!note.isEmpty()) {
            TextPaint np = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            np.setTypeface(body);
            np.setColor(TEXT);
            np.setTextSize(42);
            p.setColor(0xFFFFB547);
            cv.drawRoundRect(new RectF(pad, H - 215, pad + 10, H - 125), 5, 5, p);
            StaticLayout sl = new StaticLayout(note, np, (int) (W - 2 * pad - 40), Layout.Alignment.ALIGN_NORMAL, 1.1f, 0, false);
            cv.save();
            cv.translate(pad + 40, H - 225);
            if (sl.getLineCount() > 2) np.setTextSize(34);
            new StaticLayout(note, np, (int) (W - 2 * pad - 40), Layout.Alignment.ALIGN_NORMAL, 1.1f, 0, false).draw(cv);
            cv.restore();
        }
        TextPaint fp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        fp.setTypeface(body);
        fp.setColor(MUTED);
        fp.setTextSize(28);
        String foot = source == null || source.isEmpty() ? "Hecho con Jueves" : "Fuente: " + source + "  ·  Hecho con Jueves";
        cv.drawText(TextUtilsLite.ellipsize(foot, fp, W - 2 * pad), pad, H - 60, fp);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bmp.compress(Bitmap.CompressFormat.JPEG, 94, out);
        bmp.recycle();
        return out.toByteArray();
    }

    private static String fmt(double v, String unit) {
        String s;
        if (Math.abs(v - Math.rint(v)) < 0.001) s = String.format(Locale.ROOT, "%,d", (long) Math.rint(v)).replace(',', '.');
        else s = String.format(Locale.ROOT, "%,.1f", v).replace(',', '#').replace('.', ',').replace('#', '.');
        if (unit == null || unit.isEmpty()) return s;
        return unit.equals("%") ? s + " %" : unit.length() <= 3 ? s + " " + unit : s;
    }

    private static double niceStep(double range) {
        double raw = range / 5;
        double mag = Math.pow(10, Math.floor(Math.log10(raw)));
        double f = raw / mag;
        double nice = f < 1.5 ? 1 : f < 3 ? 2 : f < 7 ? 5 : 10;
        return nice * mag;
    }

    private static void drawAxes(Canvas cv, Slides.Chart c, RectF area, Typeface body, Typeface bold, boolean line) {
        double min = 0, max = 0;
        for (List<Double> s : c.values) for (double v : s) {
            min = Math.min(min, v);
            max = Math.max(max, v);
        }
        if (max == min) max = min + 1;
        double step = niceStep(max - min);
        double lo = Math.floor(min / step) * step, hi = Math.ceil(max / step) * step;
        if (hi < max * 1.06 && max > 0) hi += step;

        // leyenda arriba a la derecha si hay más de una serie
        TextPaint lp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        lp.setTypeface(body);
        lp.setTextSize(34);
        lp.setColor(TEXT);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float top = area.top;
        if (c.values.size() > 1) {
            float lx = area.left;
            for (int i = 0; i < c.values.size(); i++) {
                p.setColor(COLORS[i % COLORS.length]);
                cv.drawRoundRect(new RectF(lx, top + 4, lx + 34, top + 30), 8, 8, p);
                cv.drawText(c.names.get(i), lx + 50, top + 30, lp);
                lx += 50 + lp.measureText(c.names.get(i)) + 70;
            }
            top += 80;
        }

        TextPaint ap = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        ap.setTypeface(body);
        ap.setTextSize(32);
        ap.setColor(MUTED);
        float labelW = 0;
        for (double v = lo; v <= hi + step / 2; v += step) labelW = Math.max(labelW, ap.measureText(fmt(v, c.unit)));
        if (c.unit.length() > 3) {
            TextPaint up = new TextPaint(ap);
            up.setTextSize(30);
            cv.drawText("En " + c.unit, area.left, top + 20, up);
            top += 30;
        }
        RectF plot = new RectF(area.left + labelW + 30, top + 40, area.right, area.bottom - 70);

        Paint gp = new Paint(Paint.ANTI_ALIAS_FLAG);
        gp.setColor(LINE);
        gp.setStrokeWidth(2);
        gp.setPathEffect(new android.graphics.DashPathEffect(new float[]{14, 12}, 0));
        for (double v = lo; v <= hi + step / 2; v += step) {
            float y = (float) (plot.bottom - (v - lo) / (hi - lo) * plot.height());
            cv.drawLine(plot.left, y, plot.right, y, gp);
            String s = fmt(v, c.unit);
            cv.drawText(s, plot.left - 30 - ap.measureText(s), y + 11, ap);
        }
        float zero = (float) (plot.bottom - (0 - lo) / (hi - lo) * plot.height());
        Paint axis = new Paint(Paint.ANTI_ALIAS_FLAG);
        axis.setColor(0x6627DDEE);
        axis.setStrokeWidth(3);
        cv.drawLine(plot.left, zero, plot.right, zero, axis);

        int n = c.labels.size(), k = c.values.size();
        float slot = plot.width() / n;
        // etiquetas de abajo, más chicas si no caben
        TextPaint xp = new TextPaint(ap);
        xp.setColor(TEXT);
        float longest = 0;
        for (String l : c.labels) longest = Math.max(longest, xp.measureText(l));
        if (longest > slot - 10) xp.setTextSize(Math.max(20, 32 * (slot - 10) / longest));
        for (int i = 0; i < n; i++) {
            String l = TextUtilsLite.ellipsize(c.labels.get(i), xp, slot - 6);
            cv.drawText(l, plot.left + slot * i + slot / 2 - xp.measureText(l) / 2, plot.bottom + 55, xp);
        }

        TextPaint vp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        vp.setTypeface(bold);
        vp.setColor(TEXT);
        vp.setTextSize(n * k > 24 ? 24 : n * k > 12 ? 30 : 38);
        boolean showValues = n * k <= 40;
        if (!line) {
            float group = slot * 0.72f, bw = group / k;
            for (int si = 0; si < k; si++) {
                int col = COLORS[si % COLORS.length];
                for (int i = 0; i < n; i++) {
                    double v = c.values.get(si).get(i);
                    float x0 = plot.left + slot * i + (slot - group) / 2 + bw * si + bw * 0.08f;
                    float x1 = x0 + bw * 0.84f;
                    float y = (float) (plot.bottom - (v - lo) / (hi - lo) * plot.height());
                    Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG);
                    bp.setShader(new LinearGradient(0, Math.min(y, zero), 0, Math.max(y, zero), col, (col & 0x00FFFFFF) | 0x55000000,
                            Shader.TileMode.CLAMP));
                    float r = Math.min(18, (x1 - x0) / 3);
                    RectF bar = new RectF(x0, Math.min(y, zero), x1, Math.max(y, zero));
                    cv.drawRoundRect(bar, r, r, bp);
                    if (showValues) {
                        String s = fmt(v, c.unit);
                        float tw = vp.measureText(s);
                        if (tw < bw * 1.6f) cv.drawText(s, (x0 + x1) / 2 - tw / 2, v >= 0 ? y - 16 : y + vp.getTextSize() + 10, vp);
                    }
                }
            }
        } else {
            for (int si = 0; si < k; si++) {
                int col = COLORS[si % COLORS.length];
                Path path = new Path(), fill = new Path();
                float[] xs = new float[n], ys = new float[n];
                for (int i = 0; i < n; i++) {
                    xs[i] = plot.left + slot * i + slot / 2;
                    ys[i] = (float) (plot.bottom - (c.values.get(si).get(i) - lo) / (hi - lo) * plot.height());
                    if (i == 0) {
                        path.moveTo(xs[i], ys[i]);
                        fill.moveTo(xs[i], zero);
                    } else {
                        path.lineTo(xs[i], ys[i]);
                    }
                    fill.lineTo(xs[i], ys[i]);
                }
                fill.lineTo(xs[n - 1], zero);
                fill.close();
                if (k == 1) {
                    Paint fp = new Paint(Paint.ANTI_ALIAS_FLAG);
                    fp.setShader(new LinearGradient(0, plot.top, 0, zero, (col & 0x00FFFFFF) | 0x55000000, col & 0x00FFFFFF,
                            Shader.TileMode.CLAMP));
                    cv.drawPath(fill, fp);
                }
                Paint lpn = new Paint(Paint.ANTI_ALIAS_FLAG);
                lpn.setColor(col);
                lpn.setStyle(Paint.Style.STROKE);
                lpn.setStrokeWidth(9);
                lpn.setStrokeJoin(Paint.Join.ROUND);
                lpn.setStrokeCap(Paint.Cap.ROUND);
                cv.drawPath(path, lpn);
                Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
                for (int i = 0; i < n; i++) {
                    dot.setColor(BG);
                    cv.drawCircle(xs[i], ys[i], 15, dot);
                    dot.setColor(col);
                    dot.setStyle(Paint.Style.STROKE);
                    dot.setStrokeWidth(7);
                    cv.drawCircle(xs[i], ys[i], 15, dot);
                    dot.setStyle(Paint.Style.FILL);
                    if (showValues && (k == 1 || n <= 8)) {
                        String s = fmt(c.values.get(si).get(i), c.unit);
                        cv.drawText(s, xs[i] - vp.measureText(s) / 2, ys[i] - 34, vp);
                    }
                }
            }
        }
    }

    private static void drawRing(Canvas cv, Slides.Chart c, RectF area, Typeface body, Typeface bold) {
        List<Double> vals = c.values.get(0);
        double total = 0;
        for (double v : vals) total += Math.max(0, v);
        if (total <= 0) total = 1;
        float size = Math.min(area.height(), area.width() * 0.42f);
        float cx = area.left + size / 2 + 20, cy = area.centerY();
        float stroke = size * 0.17f, inset = stroke / 2 + 10;
        RectF ring = new RectF(cx - size / 2 + inset, cy - size / 2 + inset, cx + size / 2 - inset, cy + size / 2 - inset);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(stroke);
        p.setStrokeCap(Paint.Cap.BUTT);
        float start = -90;
        for (int i = 0; i < vals.size(); i++) {
            float sweep = (float) (Math.max(0, vals.get(i)) / total * 360);
            p.setColor(COLORS[i % COLORS.length]);
            cv.drawArc(ring, start + 0.8f, Math.max(0.5f, sweep - 1.6f), false, p);
            start += sweep;
        }
        // en el centro: el total, o la parte más grande si ya son porcentajes
        boolean percent = c.unit.equals("%");
        int top = 0;
        for (int i = 1; i < vals.size(); i++) if (vals.get(i) > vals.get(top)) top = i;
        String big = percent ? String.format(Locale.ROOT, "%.0f %%", Math.max(0, vals.get(top)) / total * 100) : fmt(total, c.unit);
        String small = percent ? c.labels.get(top) : "en total";
        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        tp.setTypeface(bold);
        tp.setColor(TEXT);
        tp.setTextSize(size * 0.12f);
        while (tp.measureText(big) > size * 0.55f && tp.getTextSize() > 30) tp.setTextSize(tp.getTextSize() - 4);
        cv.drawText(big, cx - tp.measureText(big) / 2, cy + tp.getTextSize() * 0.2f, tp);
        tp.setTypeface(body);
        tp.setColor(MUTED);
        tp.setTextSize(size * 0.05f);
        small = TextUtilsLite.ellipsize(small, tp, size * 0.5f);
        cv.drawText(small, cx - tp.measureText(small) / 2, cy + size * 0.11f, tp);

        // leyenda a la derecha, con porcentaje
        float lx = cx + size / 2 + 120, rows = vals.size();
        float rowH = Math.min(110, area.height() / Math.max(1, rows));
        float ly = cy - rowH * rows / 2 + rowH / 2;
        TextPaint np = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        np.setTypeface(body);
        np.setColor(TEXT);
        np.setTextSize(Math.min(44, rowH * 0.42f));
        TextPaint pp = new TextPaint(np);
        pp.setTypeface(bold);
        Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (int i = 0; i < vals.size(); i++) {
            dot.setColor(COLORS[i % COLORS.length]);
            cv.drawRoundRect(new RectF(lx, ly - 22, lx + 44, ly + 22), 12, 12, dot);
            double share = Math.max(0, vals.get(i)) / total * 100;
            String pct = (share < 10 && Math.abs(share - Math.rint(share)) > 0.05
                    ? String.format(Locale.ROOT, "%.1f %%", share) : String.format(Locale.ROOT, "%.0f %%", share)).replace('.', ',');
            cv.drawText(pct, lx + 74, ly + np.getTextSize() * 0.35f, pp);
            float px = lx + 74 + pp.measureText("100,0 %") + 30;
            String name = TextUtilsLite.ellipsize(percent ? c.labels.get(i) : c.labels.get(i) + "  ·  " + fmt(vals.get(i), c.unit),
                    np, area.right - px);
            cv.drawText(name, px, ly + np.getTextSize() * 0.35f, np);
            ly += rowH;
        }
    }

    /** Recorta con "…" sin depender de TextUtils (que en las pruebas no mide igual). */
    static final class TextUtilsLite {
        static String ellipsize(String s, Paint p, float max) {
            if (p.measureText(s) <= max) return s;
            String t = s;
            while (t.length() > 1 && p.measureText(t + "…") > max) t = t.substring(0, t.length() - 1);
            return t.trim() + "…";
        }
    }
}
