package com.example.weather;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.view.Display;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import java.util.Arrays;
import java.util.Locale;

/** Transparent full-screen overlay: plays one .hws weather scene around the tapped icon. */
public class WeatherFxActivity extends Activity {
    public static final String EXTRA_CODE = "code"; // HTC icon number, see WeatherIcons
    private static final float FADE_S = 0.7f;
    private static final float ICON_Y = 0.47f;

    public static Intent intent(Context context, int iconNumber) {
        Intent i = new Intent(context, WeatherFxActivity.class);
        i.putExtra(EXTRA_CODE, iconNumber);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return i;
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        if (Build.VERSION.SDK_INT >= 30) {
            Display display = getDisplay();
            if (display != null) {
                Display.Mode best = display.getMode();
                for (Display.Mode m : display.getSupportedModes()) {
                    if (m.getPhysicalWidth() == best.getPhysicalWidth()
                            && m.getPhysicalHeight() == best.getPhysicalHeight()
                            && m.getRefreshRate() > best.getRefreshRate()) {
                        best = m;
                    }
                }
                lp.preferredDisplayModeId = best.getModeId();
                lp.preferredRefreshRate = best.getRefreshRate();
            }
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        }
        getWindow().setAttributes(lp);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);

        final String scene = sceneFor(getIntent().getIntExtra(EXTRA_CODE, 7));
        if (scene == null) {
            finish();
            return;
        }
        final Player player = new Player(this, getIntent().getSourceBounds());
        setContentView(player);
        new Thread(() -> {
            try {
                final AnimScene loaded = AnimScene.load(getAssets(), scene);
                player.post(() -> player.start(loaded));
            } catch (Exception e) {
                player.post(this::close);
            }
        }, "weather-fx").start();
    }

    private String sceneFor(int icon) {
        try {
            String[] list = getAssets().list("weather_anim");
            if (list == null) return null;
            int[] tries = {icon, (icon >= 33 && icon <= 44) ? 33 : 1};
            for (int n : tries) {
                String name = String.format(Locale.ROOT, "%02d.hws", n);
                if (Arrays.asList(list).contains(name)) return name;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    void close() {
        finish();
        overridePendingTransition(0, 0);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (!isFinishing()) close();
    }

    private final class Player extends View {
        private final Rect tap;
        private AnimScene scene;
        private boolean done;
        private boolean placed;
        private float endS;
        private float scale = 1f;
        private float ox;
        private float oy;
        private long t0;

        Player(Context context, Rect tap) {
            super(context);
            this.tap = tap;
        }

        void start(AnimScene s) {
            if (done) return;
            scene = s;
            endS = Math.max(6f, s.buildSeconds() + 3.5f);
            postInvalidateOnAnimation();
        }

        private void place() {
            float w = getWidth();
            scale = Math.min(w, getHeight() * 0.62f) / scene.width;
            ox = (w - scene.width * scale) / 2f;
            oy = 0f;
            if (tap == null || tap.isEmpty()) return;
            int[] loc = new int[2];
            getLocationOnScreen(loc);
            ox = tap.exactCenterX() - loc[0] - scene.width * 0.5f * scale;
            oy = tap.exactCenterY() - loc[1] - scene.height * ICON_Y * scale;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (scene == null || done) return;
            if (t0 == 0) t0 = System.nanoTime();
            float t = (System.nanoTime() - t0) / 1e9f;
            float alpha = t > endS ? 1f - (t - endS) / FADE_S : 1f;
            if (alpha <= 0f) {
                done = true;
                close();
                return;
            }
            if (!placed) {
                place();
                placed = true;
            }
            scene.draw(canvas, scene.frameAt(t), scale, ox, oy, alpha);
            postInvalidateOnAnimation();
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (e.getAction() == MotionEvent.ACTION_UP && !done) {
                done = true;
                close();
            }
            return true;
        }
    }
}
