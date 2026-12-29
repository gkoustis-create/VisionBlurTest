package gr.gkoustis.voicescroll;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/** Το μεγάλο στρογγυλό μικρόφωνο. Όσο ακούει, οι κύκλοι γύρω του ανοίγουν με τη φωνή. */
final class MicButton extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private String label = "";
    private boolean on, pressed;
    private float target, level;

    MicButton(Context c) { super(c); }

    void set(boolean on, String label) {
        if (this.on == on && this.label.equals(label)) return;
        this.on = on; this.label = label;
        setContentDescription(label);
        invalidate();
    }

    /** 0 έως 1 */
    void level(float l) { target = Math.max(0, Math.min(1, l)); if (on) invalidate(); }

    @Override public void setPressed(boolean v) { super.setPressed(v); pressed = v; invalidate(); }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), cx = w / 2, cy = getHeight() / 2f, full = Math.min(w, getHeight()) / 2f, R = full * 0.72f;
        level += (target - level) * 0.25f;
        p.setStyle(Paint.Style.FILL);
        float open = on ? 0.35f + 0.65f * level : 0.3f;
        p.setColor(MainActivity.ACC); p.setAlpha(on ? 34 : 18);
        c.drawCircle(cx, cy, R + (full - R) * open, p);
        p.setAlpha(on ? 60 : 26);
        c.drawCircle(cx, cy, R + (full - R) * open * 0.5f, p);
        p.setAlpha(255);
        p.setColor(on ? 0xFF16302D : MainActivity.ACC);
        c.drawCircle(cx, cy, pressed ? R * 0.96f : R, p);
        if (on) {
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(R * 0.035f); p.setColor(MainActivity.ACC);
            c.drawCircle(cx, cy, (pressed ? R * 0.96f : R) - R * 0.017f, p);
        }
        int ink = on ? MainActivity.ACC : 0xFF06251F;
        boolean text = !label.isEmpty();
        float my = text ? cy - R * 0.2f : cy - R * 0.04f, u = R * (text ? 0.34f : 0.46f);
        p.setColor(ink);
        p.setStyle(Paint.Style.FILL);
        r.set(cx - u * 0.36f, my - u, cx + u * 0.36f, my + u * 0.3f);
        c.drawRoundRect(r, u * 0.36f, u * 0.36f, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(u * 0.17f); p.setStrokeCap(Paint.Cap.ROUND);
        r.set(cx - u * 0.68f, my - u * 0.75f, cx + u * 0.68f, my + u * 0.62f);
        c.drawArc(r, 0, 180, false, p);
        c.drawLine(cx, my + u * 0.62f, cx, my + u * 0.98f, p);
        c.drawLine(cx - u * 0.36f, my + u * 0.98f, cx + u * 0.36f, my + u * 0.98f, p);
        if (text) {
            p.setStyle(Paint.Style.FILL);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(R * 0.29f);
            float tw = p.measureText(label), max = R * 1.45f; // χωράει πάντα, όσο μεγάλα γράμματα κι αν έχει το κινητό
            if (tw > max) p.setTextSize(R * 0.29f * max / tw);
            c.drawText(label, cx, cy + R * 0.52f, p);
        }
        if (on && Math.abs(target - level) > 0.01f) postInvalidateOnAnimation();
    }
}
