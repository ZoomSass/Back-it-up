package io.github.zoomsass.backitup;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.animation.PathInterpolator;

/** A Back button that backs up when tapped. */
final class BackButtonView extends View {

    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint key = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arrow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();

    private int accent = 0xFFB9A7FF;
    private int ink = 0xFF2E1F6B;
    private boolean dim;
    private float progress; // 0 at rest, 1 at the end of a back-up
    private ValueAnimator anim;

    BackButtonView(Context context) {
        super(context);
        arrow.setStyle(Paint.Style.STROKE);
        arrow.setStrokeCap(Paint.Cap.ROUND);
        arrow.setStrokeJoin(Paint.Join.ROUND);
        setClickable(true);
        setContentDescription("Back button");
        setOnClickListener(v -> {
            performHapticFeedback(HapticFeedbackConstants.CONFIRM);
            backUp(0);
        });
    }

    void setColors(int accent, int ink) {
        this.accent = accent;
        this.ink = ink;
        invalidate();
    }

    void setDim(boolean dim) {
        this.dim = dim;
        invalidate();
    }

    /** Presses in, backs up three steps, springs back. */
    void backUp(long delay) {
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setStartDelay(delay);
        anim.setDuration(900);
        anim.setInterpolator(new PathInterpolator(0.3f, 0f, 0.2f, 1f));
        anim.addUpdateListener(a -> {
            progress = (float) a.getAnimatedValue();
            invalidate();
        });
        anim.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (anim != null) anim.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float s = Math.min(w, h);
        float cx = w / 2f, cy = h / 2f;
        int main = dim ? 0xFF6B7280 : accent;

        glow.setShader(new RadialGradient(cx, cy, s * 0.5f,
                new int[]{withAlpha(main, dim ? 40 : 110), withAlpha(main, 0)}, null, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, s * 0.5f, glow);

        // The key dips in at the start, like a press.
        float press = progress < 0.25f ? progress / 0.25f : Math.max(0f, 1f - (progress - 0.25f) / 0.35f);
        float scale = 1f - 0.08f * press;
        float half = s * 0.30f * scale;
        rect.set(cx - half, cy - half, cx + half, cy + half);
        key.setColor(dim ? 0xFFD1D5DB : 0xFFFFFFFF);
        c.drawRoundRect(rect, s * 0.11f * scale, s * 0.11f * scale, key);

        // The arrow backs up to the left, leaving a fading trail, then returns.
        float travel = (float) Math.sin(Math.PI * progress);
        float shift = -s * 0.09f * travel;
        float aw = s * 0.075f;
        arrow.setStrokeWidth(s * 0.055f * scale);
        int arrowColor = dim ? 0xFF6B7280 : ink;
        c.save();
        c.clipRect(rect);
        for (int i = 2; i >= 0; i--) {
            float alpha = i == 0 ? 1f : travel * (i == 1 ? 0.45f : 0.2f);
            if (alpha <= 0.01f) continue;
            arrow.setColor(withAlpha(arrowColor, Math.round(255 * alpha)));
            float x = cx + shift + i * s * 0.07f * travel;
            path.reset();
            path.moveTo(x + aw * 0.55f, cy - aw);
            path.lineTo(x - aw * 0.55f, cy);
            path.lineTo(x + aw * 0.55f, cy + aw);
            c.drawPath(path, arrow);
        }
        c.restore();
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }
}
