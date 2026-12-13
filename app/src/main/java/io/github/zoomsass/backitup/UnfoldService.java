package io.github.zoomsass.backitup;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;

/**
 * When a locked phone is unfolded and the PIN pad appears, presses Back once so the
 * lock screen shows instead. A black overlay covers the switch and fades out afterwards.
 */
public class UnfoldService extends AccessibilityService implements SensorEventListener {

    private static final String TAG = "BackItUp";
    private static final String SYSUI = "com.android.systemui";

    // How long after an unfold the service may act, and when it checks for the PIN pad.
    private static final long ARM_WINDOW_MS = 3000;
    private static final long[] CHECK_DELAYS = {0, 20, 50, 90, 140, 200, 280, 380, 500, 650, 850, 1100, 1500, 2000};

    // Hinge angles (degrees) for "closed" and "opening".
    private static final float HINGE_CLOSED = 30f;
    private static final float HINGE_OPENING = 60f;

    // A screen counts as bigger/smaller when its area changes by more than this.
    private static final float AREA_CHANGE = 1.2f;

    private static final long FADE_DELAY_MS = 120;
    private static final long FADE_MS = 280;
    private static final long FADE_TIMEOUT_MS = 1000;

    // View IDs used by AOSP and One UI for the PIN, password and pattern screens.
    private static final String[] PIN_PAD_IDS = {
            "keyguard_pin_view", "keyguard_password_view", "keyguard_pattern_view",
            "keyguard_bouncer", "bouncer", "pinentry", "passwordentry", "lockpatternview",
            "keyguard_security_container"
    };

    private static final Object CHECK_TOKEN = new Object();

    private Handler handler;
    private KeyguardManager keyguard;
    private DisplayManager displays;
    private SensorManager sensors;
    private WindowManager windows;
    private PowerManager power;

    private long lastArea;
    private float lastHinge = -1f;
    private boolean hingeWasClosed;

    private long armedUntil;
    private boolean pressedThisUnfold;

    // Overlay windows. Only touched on overlayThread.
    private HandlerThread overlayThread;
    private Handler overlayHandler;
    private View anchor;
    private View cover;
    private boolean coverShowing;
    private final Runnable fadeTimeout = () -> fadeCoverNow(0);
    private final Runnable forceHide = this::hideCoverNow;

    private Object deviceStateManager;
    private Object deviceStateCallback;

    private final DisplayManager.DisplayListener displayListener = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int displayId) { }
        @Override public void onDisplayRemoved(int displayId) { }
        @Override public void onDisplayChanged(int displayId) {
            if (displayId == Display.DEFAULT_DISPLAY) checkScreenSize();
        }
    };

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_USER_PRESENT.equals(intent.getAction())) {
                detachCover();
            } else if (keyguard.isKeyguardLocked()) {
                attachCover();
            }
        }
    };

    @Override
    protected void onServiceConnected() {
        handler = new Handler(Looper.getMainLooper());
        keyguard = getSystemService(KeyguardManager.class);
        displays = getSystemService(DisplayManager.class);
        sensors = getSystemService(SensorManager.class);
        windows = getSystemService(WindowManager.class);
        power = getSystemService(PowerManager.class);

        overlayThread = new HandlerThread("overlay");
        overlayThread.start();
        overlayHandler = new Handler(overlayThread.getLooper());
        overlayHandler.post(this::attachAnchorNow);
        if (power.isInteractive() && keyguard.isKeyguardLocked()) attachCover();

        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        registerReceiver(screenReceiver, filter, null, handler, Context.RECEIVER_NOT_EXPORTED);

        lastArea = screenArea();
        displays.registerDisplayListener(displayListener, handler);

        Sensor hinge = sensors != null ? sensors.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE) : null;
        if (hinge != null) sensors.registerListener(this, hinge, SensorManager.SENSOR_DELAY_FASTEST, handler);

        startPostureUpdates();
    }

    @Override
    public void onDestroy() {
        try { unregisterReceiver(screenReceiver); } catch (Exception ignored) { }
        try { displays.unregisterDisplayListener(displayListener); } catch (Exception ignored) { }
        try { sensors.unregisterListener(this); } catch (Exception ignored) { }
        stopPostureUpdates();
        if (overlayHandler != null) {
            overlayHandler.post(() -> {
                detachCoverNow();
                if (anchor != null) {
                    try { windows.removeViewImmediate(anchor); } catch (Exception ignored) { }
                    anchor = null;
                }
            });
        }
        if (overlayThread != null) overlayThread.quitSafely();
        super.onDestroy();
    }

    @Override
    public void onInterrupt() { }

    // ---- Spotting an unfold ----
    // Three signals, whichever comes first: the device posture, the hinge sensor and
    // the main screen getting bigger. Comparing screen size rather than shape works
    // for book-style folds and flip phones alike.

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        checkScreenSize();
    }

    private long screenArea() {
        try {
            Display.Mode mode = displays.getDisplay(Display.DEFAULT_DISPLAY).getMode();
            return (long) mode.getPhysicalWidth() * mode.getPhysicalHeight();
        } catch (Exception e) {
            return 0;
        }
    }

    private void checkScreenSize() {
        long area = screenArea();
        if (area == 0 || lastArea == 0) {
            lastArea = area;
            return;
        }
        if (area > lastArea * AREA_CHANGE) arm();
        else if (area * AREA_CHANGE < lastArea) disarm();
        lastArea = area;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        float angle = event.values[0];
        if (angle <= HINGE_CLOSED) {
            if (!hingeWasClosed) disarm();
            hingeWasClosed = true;
        }
        if (hingeWasClosed && lastHinge < HINGE_OPENING && angle >= HINGE_OPENING) {
            hingeWasClosed = false;
            arm();
        }
        lastHinge = angle;
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) { }

    // DeviceStateManager isn't in the public SDK, so it's reached through reflection.
    // If it's missing the hinge sensor and screen size still work.
    private void startPostureUpdates() {
        try {
            Object manager = getSystemService("device_state");
            if (manager == null) return;
            Class<?> callbackClass = Class.forName("android.hardware.devicestate.DeviceStateManager$DeviceStateCallback");
            Object callback = Proxy.newProxyInstance(callbackClass.getClassLoader(), new Class<?>[]{callbackClass},
                    (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "onDeviceStateChanged":
                            case "onStateChanged":
                                if (args != null && args.length > 0) onPosture(postureName(args[0]));
                                return null;
                            case "hashCode":
                                return System.identityHashCode(proxy);
                            case "equals":
                                return args != null && args.length > 0 && proxy == args[0];
                            case "toString":
                                return "BackItUpPosture";
                            default:
                                return null;
                        }
                    });
            Executor onMain = handler::post;
            manager.getClass().getMethod("registerCallback", Executor.class, callbackClass).invoke(manager, onMain, callback);
            deviceStateManager = manager;
            deviceStateCallback = callback;
        } catch (Throwable t) {
            Log.i(TAG, "Posture updates unavailable: " + t);
        }
    }

    private void stopPostureUpdates() {
        if (deviceStateManager == null) return;
        try {
            Class<?> callbackClass = Class.forName("android.hardware.devicestate.DeviceStateManager$DeviceStateCallback");
            deviceStateManager.getClass().getMethod("unregisterCallback", callbackClass)
                    .invoke(deviceStateManager, deviceStateCallback);
        } catch (Throwable ignored) { }
        deviceStateManager = null;
        deviceStateCallback = null;
    }

    private static String postureName(Object state) {
        if (state instanceof Integer) {
            switch ((Integer) state) {
                case 0: return "CLOSED";
                case 2: return "HALF_OPENED";
                case 3: return "OPENED";
                default: return "OTHER";
            }
        }
        try {
            Object name = state.getClass().getMethod("getName").invoke(state);
            return name != null ? name.toString() : "";
        } catch (Throwable t) {
            return "";
        }
    }

    private void onPosture(String name) {
        String n = name.toUpperCase(Locale.ROOT);
        if (n.contains("CONCURRENT") || n.contains("REAR") || n.contains("TENT")) return;
        if (n.contains("HALF") || n.contains("UNFOLDED") || (n.contains("OPEN") && !n.contains("CLOSE"))) {
            arm();
        } else if (n.contains("CLOSE") || n.contains("FOLDED")) {
            disarm();
        }
    }

    private void arm() {
        if (!Store.enabled(this) || !keyguard.isKeyguardLocked()) return;
        long now = SystemClock.uptimeMillis();
        if (now > armedUntil) {
            pressedThisUnfold = false;
            // The PIN pad only appears when the phone was already awake, so only cover it then.
            if (Store.fade(this) && power.isInteractive()) showCover();
        }
        armedUntil = now + ARM_WINDOW_MS;
        for (long delay : CHECK_DELAYS) {
            handler.postAtTime(this::checkForPinPad, CHECK_TOKEN, now + delay);
        }
    }

    private void disarm() {
        armedUntil = 0;
        pressedThisUnfold = false;
        handler.removeCallbacksAndMessages(CHECK_TOKEN);
        hideCover();
    }

    // ---- Pressing Back ----

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || SystemClock.uptimeMillis() > armedUntil || pressedThisUnfold) return;
        CharSequence pkg = event.getPackageName();
        if (pkg != null && !SYSUI.contentEquals(pkg)) return;
        checkForPinPad();
    }

    private void checkForPinPad() {
        if (SystemClock.uptimeMillis() > armedUntil || pressedThisUnfold) return;
        if (!keyguard.isKeyguardLocked()) {
            // Unlocked another way (fingerprint, face): nothing to do.
            armedUntil = 0;
            fadeCover(0);
            return;
        }
        if (!pinPadShowing()) return;

        pressedThisUnfold = true;
        if (performGlobalAction(GLOBAL_ACTION_BACK)) Store.countBackPress(this);
        fadeCover(FADE_DELAY_MS);
    }

    private boolean pinPadShowing() {
        List<AccessibilityNodeInfo> roots = new ArrayList<>();
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                AccessibilityNodeInfo root = w.getRoot();
                if (root != null && root.getPackageName() != null && SYSUI.contentEquals(root.getPackageName())) {
                    roots.add(root);
                }
            }
        } catch (Exception ignored) { }
        if (roots.isEmpty()) {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root != null) roots.add(root);
        }

        int digitKeys = 0;
        int visited = 0;
        ArrayDeque<AccessibilityNodeInfo> stack = new ArrayDeque<>(roots);
        while (!stack.isEmpty() && visited < 4000) {
            AccessibilityNodeInfo node = stack.pop();
            visited++;
            if (!node.isVisibleToUser()) continue;

            String id = node.getViewIdResourceName();
            if (id != null) {
                String s = id.toLowerCase(Locale.ROOT);
                if (!s.contains("sim")) { // never touch the SIM PIN screen
                    for (String part : PIN_PAD_IDS) {
                        if (s.contains(part)) return true;
                    }
                    if (s.matches(".*:id/key[0-9]$") && ++digitKeys >= 6) return true;
                }
            }
            for (int i = node.getChildCount() - 1; i >= 0; i--) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) stack.push(child);
            }
        }
        return false;
    }

    // ---- Overlay windows ----
    // anchor: a 1 px transparent window that stays up so One UI's app freezer leaves
    //   the service running. A frozen service only hears about an unfold after it's over.
    // cover: a full-screen black window, added transparent while the lock screen is up
    //   and made opaque on unfold, so nothing has to be added mid-switch.

    private static WindowManager.LayoutParams overlayParams(int width, int height, String title) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                width, height,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        lp.setFitInsetsTypes(0);
        lp.windowAnimations = 0;
        lp.setTitle(title);
        addSamsungSkipFadeFlag(lp);
        return lp;
    }

    // One UI hides overlays while it switches screens and fades them back in afterwards.
    // This Samsung-only flag opts out, so the cover is already up when the inner screen lights.
    private static void addSamsungSkipFadeFlag(WindowManager.LayoutParams lp) {
        try {
            int flag = WindowManager.LayoutParams.class.getField("SEM_EXTENSION_FLAG2_SKIP_ASYNC_ROTATION").getInt(null);
            WindowManager.LayoutParams.class.getMethod("semAddExtensionFlags2", int.class).invoke(lp, flag);
        } catch (Throwable ignored) {
            // Not a Samsung phone.
        }
    }

    private void attachCover() { overlayHandler.post(this::attachCoverNow); }

    private void detachCover() { overlayHandler.post(this::detachCoverNow); }

    private void showCover() { overlayHandler.postAtFrontOfQueue(this::showCoverNow); }

    private void fadeCover(long delay) { overlayHandler.post(() -> fadeCoverNow(delay)); }

    private void hideCover() { overlayHandler.post(this::hideCoverNow); }

    private void attachAnchorNow() {
        if (anchor != null) return;
        View v = new View(this);
        WindowManager.LayoutParams lp = overlayParams(1, 1, "BackItUpAnchor");
        lp.alpha = 0f;
        try {
            windows.addView(v, lp);
            anchor = v;
        } catch (Exception e) {
            Log.w(TAG, "Could not add anchor window", e);
        }
    }

    private void attachCoverNow() {
        if (cover != null) return;
        View v = new View(this);
        v.setBackgroundColor(Color.BLACK);
        v.setAlpha(0f);
        try {
            windows.addView(v, overlayParams(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT, "BackItUpCover"));
            cover = v;
            coverShowing = false;
        } catch (Exception e) {
            Log.w(TAG, "Could not add cover window", e);
        }
    }

    private void detachCoverNow() {
        overlayHandler.removeCallbacks(fadeTimeout);
        overlayHandler.removeCallbacks(forceHide);
        View v = cover;
        cover = null;
        coverShowing = false;
        if (v == null) return;
        v.animate().cancel();
        try { windows.removeViewImmediate(v); } catch (Exception ignored) { }
    }

    private void showCoverNow() {
        if (cover == null) return;
        cover.animate().cancel();
        cover.setAlpha(1f);
        coverShowing = true;
        overlayHandler.removeCallbacks(forceHide);
        overlayHandler.removeCallbacks(fadeTimeout);
        overlayHandler.postDelayed(fadeTimeout, FADE_TIMEOUT_MS);
    }

    private void fadeCoverNow(long delay) {
        if (cover == null || !coverShowing) return;
        coverShowing = false;
        overlayHandler.removeCallbacks(fadeTimeout);
        cover.animate().alpha(0f).setStartDelay(delay).setDuration(FADE_MS).start();
        // In case animations are paused: never leave the screen black.
        overlayHandler.postDelayed(forceHide, delay + FADE_MS + 500);
    }

    private void hideCoverNow() {
        overlayHandler.removeCallbacks(fadeTimeout);
        overlayHandler.removeCallbacks(forceHide);
        coverShowing = false;
        if (cover == null) return;
        cover.animate().cancel();
        cover.setAlpha(0f);
    }
}
