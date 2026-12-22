package com.shilin.xholdspeed;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * XHoldSpeed v2.0.0 — X (Twitter) Android Xposed / LSPatch module.
 *
 * Features:
 * - Long-press anywhere on a video surface (0.32s) to accelerate playback to 2.0x.
 * - While holding, slide horizontally left/right to switch smoothly between
 *   1.5x / 2.0x / 2.5x / 3.0x with ratchet anti-jitter stepping and tick haptics.
 * - Release finger to restore the video's original playback speed and swallow the tap
 *   so it does not accidentally pause the video.
 * - Automatically restores speed on Activity.onPause() and blocks external speed resets
 *   back to 1.0x during an active hold gesture.
 * - Enables XLite Video Tab native hold-to-speed-up flag when present.
 * - Exact obfuscation mapping for X 12.18.0-release.0 (ExoPlayer2 d0/v/r2/q1),
 *   plus generic ExoPlayerImpl / Media3 fallback for other versions.
 */
public class XHoldSpeedHook implements IXposedHookLoadPackage {
    private static final String TAG = "XHoldSpeed";
    private static final String TARGET_PACKAGE = "com.twitter.android";

    private static final float[] SPEED_STEPS = {1.5f, 2.0f, 2.5f, 3.0f};
    private static final int DEFAULT_STEP_IDX = 1; // 2.0x
    private static final long HOLD_DELAY_MS = 320L;
    private static final long ACTIVE_WINDOW_MS = 30_000L;
    private static final long FALLBACK_ACTIVE_WINDOW_MS = 15_000L;
    private static final int BADGE_ACCENT_COLOR = 0xFF1D9BF0;
    private static final int BADGE_DIM_COLOR = 0xFFAAAAAA;
    private static final int BADGE_BG_COLOR = 0xCC000000;

    // X 12.18.0-release.0 exact obfuscated classes verified via dexdump
    private static final String CLS_D0 = "com.twitter.media.av.player.mediaplayer.support.d0";
    private static final String CLS_D0_B = "com.twitter.media.av.player.mediaplayer.support.d0$b";
    private static final String CLS_V = "com.twitter.media.av.player.mediaplayer.support.v";
    private static final String CLS_R2 = "com.google.android.exoplayer2.r2";
    private static final String CLS_C0 = "com.twitter.media.av.player.mediaplayer.c0";
    private static final String CLS_D3 = "com.google.android.exoplayer2.d3";
    private static final String CLS_Q1 = "com.twitter.media.av.player.mediaplayer.support.q1";
    private static final String CLS_XLITE_VIDEO_FLAGS = "com.x.video.tab.l";

    private enum HookMode {
        NONE,
        X12_18_EXACT,
        GENERIC_EXO
    }

    private static volatile HookMode sHookMode = HookMode.NONE;
    private static final AtomicBoolean HOOKS_INSTALLED = new AtomicBoolean(false);
    private static final AtomicBoolean XLITE_HOOK_INSTALLED = new AtomicBoolean(false);
    private static final AtomicBoolean TOUCH_HOOKS_INSTALLED = new AtomicBoolean(false);
    private static final AtomicBoolean ATTACH_HOOK_INSTALLED = new AtomicBoolean(false);

    private static final Object PLAYERS_LOCK = new Object();
    private static final Map<Object, PlayerRecord> PLAYERS = new WeakHashMap<>();
    private static final Set<Object> SELF_TASKS =
            Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));
    private static final ThreadLocal<Boolean> SELF_GENERIC_SET = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> SYNTHETIC_CANCEL = new ThreadLocal<>();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    // Exact X 12.18.0 reflection handles
    private static Constructor<?> sCtorR2Float;
    private static Field sFieldR2Speed;
    private static Class<?> sClassV;
    private static Constructor<?> sCtorVObj;
    private static Field sFieldVObj;
    private static Method sMethodD0L0;
    private static Field sFieldD0Handler;
    private static Field sFieldD0Snapshot;
    private static Field sFieldQ1PlayWhenReady;
    private static Field sFieldQ1State;
    private static Field sFieldQ1IsPlaying;
    private static Field sFieldQ1PlaybackParams;

    // Generic ExoPlayer/Media3 fallback reflection handles
    private static Method sGenericSetSpeed;
    private static Method sGenericGetLooper;

    // Touch & speed gesture state (main thread)
    private static WeakReference<TextView> sOverlayView = new WeakReference<>(null);
    private static Runnable sPendingHoldRunnable = null;
    private static volatile boolean sIsHolding = false;
    private static volatile float sCurrentHoldSpeed = SPEED_STEPS[DEFAULT_STEP_IDX];
    private static int sHoldStepIdx = DEFAULT_STEP_IDX;
    private static float sDownRawX = 0f;
    private static float sDownRawY = 0f;
    private static float sHoldAnchorX = 0f;
    private static long sDownTime = 0L;
    private static int sTouchSlopPx = 0;
    private static int sStepDistancePx = 0;
    private static final Map<Object, Float> sHeldOriginalSpeeds = new WeakHashMap<>();
    private static volatile long sLastSelfSetMs = 0L;

    private static final class PlayerRecord {
        volatile float normalSpeed = 1.0f;
        volatile boolean playing = false;
        volatile int state = 0;
        volatile long lastActiveTime = SystemClock.elapsedRealtime();
    }

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) {
        if (!TARGET_PACKAGE.equals(lpparam.packageName)) {
            return;
        }
        Log.i(TAG, "v2.0.0 handleLoadPackage: " + lpparam.processName);
        installTouchHooks();
        tryInstallPlayerHooks(lpparam.classLoader, "handleLoadPackage");
        tryInstallXLiteFlagHook(lpparam.classLoader, "handleLoadPackage");
        installApplicationAttachHook();
    }

    private void installApplicationAttachHook() {
        if (!ATTACH_HOOK_INSTALLED.compareAndSet(false, true)) {
            return;
        }
        try {
            XposedHelpers.findAndHookMethod(
                    Application.class,
                    "attach",
                    Context.class,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(final MethodHookParam param) {
                            final Context ctx = (Context) param.args[0];
                            if (ctx != null && ctx.getClassLoader() != null) {
                                tryInstallPlayerHooks(ctx.getClassLoader(), "Application.attach");
                                tryInstallXLiteFlagHook(ctx.getClassLoader(), "Application.attach");
                            }
                        }
                    }
            );
        } catch (final Throwable t) {
            Log.e(TAG, "Application.attach hook failed", t);
        }
    }

    private void tryInstallXLiteFlagHook(final ClassLoader cl, final String source) {
        if (XLITE_HOOK_INSTALLED.get()) {
            return;
        }
        try {
            final Class<?> clsFlags = XposedHelpers.findClassIfExists(CLS_XLITE_VIDEO_FLAGS, cl);
            if (clsFlags == null) {
                return;
            }
            for (final Method m : clsFlags.getDeclaredMethods()) {
                if ("a".equals(m.getName())
                        && m.getParameterTypes().length == 0
                        && m.getReturnType() == boolean.class) {
                    if (!XLITE_HOOK_INSTALLED.compareAndSet(false, true)) {
                        return;
                    }
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(final MethodHookParam param) {
                            param.setResult(Boolean.TRUE);
                        }
                    });
                    Log.i(TAG, "XLite flag override enabled (" + source + "): "
                            + CLS_XLITE_VIDEO_FLAGS + ".a() -> true (xlite_video_playback_speed_hold)");
                    break;
                }
            }
        } catch (final Throwable t) {
            Log.w(TAG, "XLite flag hook skipped (" + source + "): " + t.getMessage());
        }
    }

    private void tryInstallPlayerHooks(final ClassLoader cl, final String source) {
        if (HOOKS_INSTALLED.get()) {
            return;
        }
        if (tryInstallExactX1218Hooks(cl, source)) {
            return;
        }
        if ("Application.attach".equals(source)) {
            tryInstallGenericExoFallback(cl, source);
        }
    }

    private boolean tryInstallExactX1218Hooks(final ClassLoader cl, final String source) {
        try {
            final Class<?> clsD0 = XposedHelpers.findClassIfExists(CLS_D0, cl);
            final Class<?> clsD0B = XposedHelpers.findClassIfExists(CLS_D0_B, cl);
            final Class<?> clsV = XposedHelpers.findClassIfExists(CLS_V, cl);
            final Class<?> clsR2 = XposedHelpers.findClassIfExists(CLS_R2, cl);
            final Class<?> clsD3 = XposedHelpers.findClassIfExists(CLS_D3, cl);
            final Class<?> clsQ1 = XposedHelpers.findClassIfExists(CLS_Q1, cl);

            if (clsD0 == null || clsD0B == null || clsV == null || clsR2 == null || clsD3 == null) {
                Log.i(TAG, "exact classes not ready (" + source + ")"
                        + " d0=" + (clsD0 != null)
                        + " v=" + (clsV != null)
                        + " r2=" + (clsR2 != null));
                return false;
            }
            if (!HOOKS_INSTALLED.compareAndSet(false, true)) {
                return true;
            }

            sCtorR2Float = clsR2.getConstructor(float.class);
            sFieldR2Speed = clsR2.getField("a");
            sClassV = clsV;
            sCtorVObj = clsV.getConstructor(Object.class);
            sFieldVObj = clsV.getField("a");
            sMethodD0L0 = clsD0.getMethod("l0", clsD0B);
            sFieldD0Handler = clsD0.getField("b");
            sFieldD0Snapshot = clsD0.getField("d");
            if (clsQ1 != null) {
                try {
                    sFieldQ1PlayWhenReady = clsQ1.getField("b");
                    sFieldQ1State = clsQ1.getField("c");
                    sFieldQ1IsPlaying = clsQ1.getField("l");
                    sFieldQ1PlaybackParams = clsQ1.getField("j");
                } catch (final Throwable t) {
                    Log.w(TAG, "q1 field lookup partial: " + t.getMessage());
                }
            }

            int hookedCount = 0;

            // 1. Track d0 player wrapper construction
            XposedHelpers.findAndHookConstructor(
                    clsD0,
                    clsD3,
                    Handler.class,
                    boolean.class,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(final MethodHookParam param) {
                            registerPlayer(param.thisObject);
                            Log.i(TAG, "captured d0 player@" + System.identityHashCode(param.thisObject));
                        }
                    }
            );
            hookedCount++;

            // 2. Track player state snapshot updates via d0.B0(...)
            for (final Method m : clsD0.getDeclaredMethods()) {
                if ("B0".equals(m.getName()) && m.getParameterTypes().length == 2) {
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(final MethodHookParam param) {
                            updatePlayerFromSnapshot(param.thisObject);
                        }
                    });
                    hookedCount++;
                    break;
                }
            }

            // 3. Intercept d0.l0(...) speed commands to record user speed & protect active hold speed
            XposedBridge.hookMethod(sMethodD0L0, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(final MethodHookParam param) {
                    final Object d0 = param.thisObject;
                    registerPlayer(d0);
                    final Object cmd = param.args[0];
                    if (cmd == null || !sClassV.isInstance(cmd)) {
                        return;
                    }
                    if (SELF_TASKS.remove(cmd)) {
                        return;
                    }
                    final Float spd = extractSpeedFromV(cmd);
                    if (spd == null || spd <= 0f) {
                        return;
                    }
                    final float activeHold = sCurrentHoldSpeed;
                    if (sIsHolding && Math.abs(spd - activeHold) > 0.05f) {
                        synchronized (PLAYERS_LOCK) {
                            final PlayerRecord rec = getOrCreateRecord(d0);
                            rec.normalSpeed = spd;
                        }
                        if (sHeldOriginalSpeeds.containsKey(d0)) {
                            sHeldOriginalSpeeds.put(d0, spd);
                        }
                        param.setResult(null);
                        Log.i(TAG, "blocked external speed reset " + spd + " during hold " + activeHold + "x");
                        return;
                    }
                    synchronized (PLAYERS_LOCK) {
                        final PlayerRecord rec = getOrCreateRecord(d0);
                        rec.normalSpeed = spd;
                        rec.lastActiveTime = SystemClock.elapsedRealtime();
                    }
                }
            });
            hookedCount++;

            // 4. Optional callback observer on c0.u0(r2)
            final Class<?> clsC0 = XposedHelpers.findClassIfExists(CLS_C0, cl);
            if (clsC0 != null) {
                for (final Method m : clsC0.getDeclaredMethods()) {
                    if ("u0".equals(m.getName())
                            && m.getParameterTypes().length == 1
                            && m.getParameterTypes()[0] == clsR2) {
                        XposedBridge.hookMethod(m, new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(final MethodHookParam param) {
                                final Float spd = extractSpeedFromR2(param.args[0]);
                                final long now = SystemClock.elapsedRealtime();
                                if (spd != null && !sIsHolding && (now - sLastSelfSetMs > 400L)) {
                                    Log.i(TAG, "c0.u0 speed callback: " + spd);
                                }
                            }
                        });
                        hookedCount++;
                        break;
                    }
                }
            }

            sHookMode = HookMode.X12_18_EXACT;
            Log.i(TAG, "mode=X12.18-Exact installed from " + source + ", hooks=" + hookedCount);
            return true;
        } catch (final Throwable t) {
            Log.e(TAG, "tryInstallExactX1218Hooks failed (" + source + ")", t);
            return false;
        }
    }

    private void tryInstallGenericExoFallback(final ClassLoader cl, final String source) {
        final String[] candidates = {
                "androidx.media3.exoplayer.ExoPlayerImpl",
                "com.google.android.exoplayer2.ExoPlayerImpl",
                "com.google.android.exoplayer2.SimpleExoPlayer",
        };
        for (final String name : candidates) {
            try {
                final Class<?> cls = XposedHelpers.findClassIfExists(name, cl);
                if (cls == null) {
                    continue;
                }
                Method setSpeed = null;
                Method getLooper = null;
                for (final Method m : cls.getMethods()) {
                    if ("setPlaybackSpeed".equals(m.getName())
                            && m.getParameterTypes().length == 1
                            && m.getParameterTypes()[0] == float.class) {
                        setSpeed = m;
                    } else if ("getApplicationLooper".equals(m.getName())
                            && m.getParameterTypes().length == 0
                            && m.getReturnType() == Looper.class) {
                        getLooper = m;
                    }
                }
                if (setSpeed == null) {
                    continue;
                }
                if (!HOOKS_INSTALLED.compareAndSet(false, true)) {
                    return;
                }
                sGenericSetSpeed = setSpeed;
                sGenericGetLooper = getLooper;

                XposedBridge.hookAllConstructors(cls, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(final MethodHookParam param) {
                        registerPlayer(param.thisObject);
                        Log.i(TAG, "captured generic player@" + System.identityHashCode(param.thisObject));
                    }
                });

                XposedBridge.hookMethod(setSpeed, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(final MethodHookParam param) {
                        final Object p = param.thisObject;
                        registerPlayer(p);
                        if (Boolean.TRUE.equals(SELF_GENERIC_SET.get()) || !(param.args[0] instanceof Float)) {
                            return;
                        }
                        final float spd = (Float) param.args[0];
                        if (spd <= 0f) {
                            return;
                        }
                        final float activeHold = sCurrentHoldSpeed;
                        if (sIsHolding && Math.abs(spd - activeHold) > 0.05f) {
                            synchronized (PLAYERS_LOCK) {
                                getOrCreateRecord(p).normalSpeed = spd;
                            }
                            if (sHeldOriginalSpeeds.containsKey(p)) {
                                sHeldOriginalSpeeds.put(p, spd);
                            }
                            param.setResult(null);
                            return;
                        }
                        synchronized (PLAYERS_LOCK) {
                            final PlayerRecord rec = getOrCreateRecord(p);
                            rec.normalSpeed = spd;
                            rec.lastActiveTime = SystemClock.elapsedRealtime();
                        }
                    }
                });

                sHookMode = HookMode.GENERIC_EXO;
                Log.i(TAG, "mode=Generic-Exo installed on " + name + " (" + source + ")");
                return;
            } catch (final Throwable t) {
                Log.w(TAG, "generic fallback skipped " + name + ": " + t.getMessage());
            }
        }
        Log.w(TAG, "No compatible ExoPlayer class found (" + source + ")");
    }

    private static PlayerRecord getOrCreateRecord(final Object player) {
        PlayerRecord rec = PLAYERS.get(player);
        if (rec == null) {
            rec = new PlayerRecord();
            PLAYERS.put(player, rec);
        }
        return rec;
    }

    private static void registerPlayer(final Object player) {
        if (player == null) {
            return;
        }
        synchronized (PLAYERS_LOCK) {
            getOrCreateRecord(player).lastActiveTime = SystemClock.elapsedRealtime();
        }
    }

    private static void updatePlayerFromSnapshot(final Object d0) {
        if (d0 == null || sFieldD0Snapshot == null) {
            return;
        }
        try {
            final Object snap = sFieldD0Snapshot.get(d0);
            if (snap == null) {
                return;
            }
            boolean isPlaying = false;
            boolean playWhenReady = false;
            int state = 0;
            Float snapSpeed = null;

            if (sFieldQ1IsPlaying != null) {
                isPlaying = sFieldQ1IsPlaying.getBoolean(snap);
            }
            if (sFieldQ1PlayWhenReady != null) {
                playWhenReady = sFieldQ1PlayWhenReady.getBoolean(snap);
            }
            if (sFieldQ1State != null) {
                state = sFieldQ1State.getInt(snap);
            }
            if (sFieldQ1PlaybackParams != null) {
                snapSpeed = extractSpeedFromR2(sFieldQ1PlaybackParams.get(snap));
            }

            final boolean effectivePlaying = isPlaying || (playWhenReady && state == 3);
            final long now = SystemClock.elapsedRealtime();
            synchronized (PLAYERS_LOCK) {
                final PlayerRecord rec = getOrCreateRecord(d0);
                rec.playing = effectivePlaying;
                rec.state = state;
                if (effectivePlaying || state == 2) {
                    rec.lastActiveTime = now;
                }
                if (snapSpeed != null && snapSpeed > 0f && !sIsHolding && (now - sLastSelfSetMs > 400L)) {
                    rec.normalSpeed = snapSpeed;
                }
            }
        } catch (final Throwable t) {
            Log.w(TAG, "updatePlayerFromSnapshot error: " + t.getMessage());
        }
    }

    private static Float extractSpeedFromV(final Object vObj) {
        try {
            return extractSpeedFromR2(sFieldVObj.get(vObj));
        } catch (final Throwable ignored) {
            return null;
        }
    }

    private static Float extractSpeedFromR2(final Object r2Obj) {
        if (r2Obj == null || sFieldR2Speed == null) {
            return null;
        }
        try {
            return sFieldR2Speed.getFloat(r2Obj);
        } catch (final Throwable ignored) {
            return null;
        }
    }

    private static boolean setPlayerSpeed(final Object player, final float speed) {
        if (player == null) {
            return false;
        }
        if (sHookMode == HookMode.X12_18_EXACT) {
            if (sCtorR2Float == null || sCtorVObj == null || sMethodD0L0 == null) {
                return false;
            }
            try {
                if (sFieldD0Handler != null) {
                    final Handler handler = (Handler) sFieldD0Handler.get(player);
                    if (handler != null) {
                        final Looper looper = handler.getLooper();
                        if (looper != null && looper.getThread() != null && !looper.getThread().isAlive()) {
                            return false;
                        }
                    }
                }
                final Object r2 = sCtorR2Float.newInstance(speed);
                final Object v = sCtorVObj.newInstance(r2);
                SELF_TASKS.add(v);
                sLastSelfSetMs = SystemClock.elapsedRealtime();
                sMethodD0L0.invoke(player, v);
                return true;
            } catch (final Throwable t) {
                Log.e(TAG, "setPlayerSpeed(" + speed + ") exact failed", t);
                return false;
            }
        } else if (sHookMode == HookMode.GENERIC_EXO && sGenericSetSpeed != null) {
            try {
                Looper targetLooper = Looper.getMainLooper();
                if (sGenericGetLooper != null) {
                    final Looper lp = (Looper) sGenericGetLooper.invoke(player);
                    if (lp != null && lp.getThread() != null && lp.getThread().isAlive()) {
                        targetLooper = lp;
                    }
                }
                final Runnable task = () -> {
                    try {
                        SELF_GENERIC_SET.set(Boolean.TRUE);
                        sLastSelfSetMs = SystemClock.elapsedRealtime();
                        sGenericSetSpeed.invoke(player, speed);
                    } catch (final Throwable t) {
                        Log.e(TAG, "setPlayerSpeed(" + speed + ") generic failed", t);
                    } finally {
                        SELF_GENERIC_SET.remove();
                    }
                };
                if (Looper.myLooper() == targetLooper) {
                    task.run();
                } else {
                    new Handler(targetLooper).post(task);
                }
                return true;
            } catch (final Throwable t) {
                Log.e(TAG, "setPlayerSpeed dispatch failed", t);
                return false;
            }
        }
        return false;
    }

    private static boolean hasAnyActivePlayer() {
        final long now = SystemClock.elapsedRealtime();
        synchronized (PLAYERS_LOCK) {
            for (final Map.Entry<Object, PlayerRecord> entry : PLAYERS.entrySet()) {
                final PlayerRecord rec = entry.getValue();
                if (rec == null || entry.getKey() == null) {
                    continue;
                }
                if (rec.playing || (rec.state != 1 && (now - rec.lastActiveTime <= ACTIVE_WINDOW_MS))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static List<Object> collectTargetPlayers() {
        final long now = SystemClock.elapsedRealtime();
        final List<Object> playingList = new ArrayList<>();
        final List<Object> recentList = new ArrayList<>();
        synchronized (PLAYERS_LOCK) {
            for (final Map.Entry<Object, PlayerRecord> entry : PLAYERS.entrySet()) {
                final Object player = entry.getKey();
                final PlayerRecord rec = entry.getValue();
                if (player == null || rec == null) {
                    continue;
                }
                if (rec.playing) {
                    playingList.add(player);
                } else if (rec.state != 1 && (now - rec.lastActiveTime <= FALLBACK_ACTIVE_WINDOW_MS)) {
                    recentList.add(player);
                }
            }
        }
        return playingList.isEmpty() ? recentList : playingList;
    }

    private void installTouchHooks() {
        if (!TOUCH_HOOKS_INSTALLED.compareAndSet(false, true)) {
            return;
        }
        try {
            XposedHelpers.findAndHookMethod(
                    Activity.class,
                    "dispatchTouchEvent",
                    MotionEvent.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(final MethodHookParam param) {
                            if (Boolean.TRUE.equals(SYNTHETIC_CANCEL.get())) {
                                return;
                            }
                            final Activity activity = (Activity) param.thisObject;
                            final MotionEvent ev = (MotionEvent) param.args[0];
                            if (activity == null || ev == null) {
                                return;
                            }
                            if (handleTouchEvent(activity, ev)) {
                                param.setResult(Boolean.TRUE);
                            }
                        }
                    }
            );

            XposedHelpers.findAndHookMethod(
                    Activity.class,
                    "onPause",
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(final MethodHookParam param) {
                            cancelPendingHold();
                            if (sIsHolding) {
                                endHoldSpeed("Activity.onPause");
                            }
                        }
                    }
            );
            Log.i(TAG, "Activity touch hooks installed");
        } catch (final Throwable t) {
            Log.e(TAG, "installTouchHooks failed", t);
        }
    }

    private static boolean handleTouchEvent(final Activity activity, final MotionEvent ev) {
        final int action = ev.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                cancelPendingHold();
                if (sIsHolding) {
                    endHoldSpeed("stale ACTION_DOWN");
                }
                if (!HOOKS_INSTALLED.get() || !hasAnyActivePlayer()) {
                    return false;
                }
                final View decor = activity.getWindow() != null ? activity.getWindow().getDecorView() : null;
                if (decor == null) {
                    return false;
                }
                final float rawX = ev.getRawX();
                final float rawY = ev.getRawY();
                if (!isTouchOnVideoArea(activity, decor, rawX, rawY)) {
                    return false;
                }
                sDownRawX = rawX;
                sDownRawY = rawY;
                sHoldAnchorX = rawX;
                sDownTime = ev.getDownTime();
                if (sTouchSlopPx == 0) {
                    final int sysSlop = ViewConfiguration.get(activity).getScaledTouchSlop();
                    sTouchSlopPx = Math.max(sysSlop, dp(activity, 20f));
                    sStepDistancePx = dp(activity, 36f);
                }
                sPendingHoldRunnable = () -> {
                    sPendingHoldRunnable = null;
                    triggerHoldSpeed(activity, decor);
                };
                MAIN_HANDLER.postDelayed(sPendingHoldRunnable, HOLD_DELAY_MS);
                return false;
            }
            case MotionEvent.ACTION_POINTER_DOWN: {
                cancelPendingHold();
                if (sIsHolding) {
                    endHoldSpeed("ACTION_POINTER_DOWN");
                }
                return false;
            }
            case MotionEvent.ACTION_MOVE: {
                final float rawX = ev.getRawX();
                final float rawY = ev.getRawY();
                if (!sIsHolding) {
                    if (sPendingHoldRunnable != null) {
                        final float dx = rawX - sDownRawX;
                        final float dy = rawY - sDownRawY;
                        if (dx * dx + dy * dy > (float) sTouchSlopPx * sTouchSlopPx) {
                            cancelPendingHold();
                        } else {
                            // Keep anchor synced to finger position until hold triggers
                            sHoldAnchorX = rawX;
                        }
                    }
                    return false;
                }
                // Ratchet horizontal slide-to-adjust speed while holding
                final float deltaX = rawX - sHoldAnchorX;
                int newIdx = sHoldStepIdx;
                if (deltaX >= sStepDistancePx && sHoldStepIdx < SPEED_STEPS.length - 1) {
                    newIdx = sHoldStepIdx + 1;
                    sHoldAnchorX += sStepDistancePx;
                } else if (deltaX <= -sStepDistancePx && sHoldStepIdx > 0) {
                    newIdx = sHoldStepIdx - 1;
                    sHoldAnchorX -= sStepDistancePx;
                }
                if (newIdx != sHoldStepIdx) {
                    applyHoldStep(activity, decorOrNull(activity), newIdx);
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                cancelPendingHold();
                if (sIsHolding) {
                    endHoldSpeed(action == MotionEvent.ACTION_UP ? "ACTION_UP" : "ACTION_CANCEL");
                    return true;
                }
                return false;
            }
            default:
                return false;
        }
    }

    private static View decorOrNull(final Activity activity) {
        return activity.getWindow() != null ? activity.getWindow().getDecorView() : null;
    }

    private static void cancelPendingHold() {
        if (sPendingHoldRunnable != null) {
            MAIN_HANDLER.removeCallbacks(sPendingHoldRunnable);
            sPendingHoldRunnable = null;
        }
    }

    private static void triggerHoldSpeed(final Activity activity, final View decor) {
        if (activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        final List<Object> targets = collectTargetPlayers();
        if (targets.isEmpty()) {
            Log.i(TAG, "triggerHoldSpeed skipped: no active players");
            return;
        }

        sHoldStepIdx = DEFAULT_STEP_IDX;
        final float initialSpeed = SPEED_STEPS[sHoldStepIdx];
        sCurrentHoldSpeed = initialSpeed;

        int applied = 0;
        sHeldOriginalSpeeds.clear();
        for (final Object player : targets) {
            float origSpeed = 1.0f;
            synchronized (PLAYERS_LOCK) {
                final PlayerRecord rec = PLAYERS.get(player);
                if (rec != null && rec.normalSpeed > 0f && !isHoldPreset(rec.normalSpeed)) {
                    origSpeed = rec.normalSpeed;
                }
            }
            if (setPlayerSpeed(player, initialSpeed)) {
                sHeldOriginalSpeeds.put(player, origSpeed);
                applied++;
            }
        }
        if (applied == 0) {
            return;
        }

        sIsHolding = true;
        Log.i(TAG, "HOLD " + initialSpeed + "x activated on " + applied + " player(s)");

        try {
            decor.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        } catch (final Throwable ignored) {
        }

        showOrUpdateOverlay(activity, decor, sHoldStepIdx);
        dispatchSyntheticCancel(activity);
    }

    private static void applyHoldStep(final Activity activity, final View decor, final int newIdx) {
        sHoldStepIdx = newIdx;
        final float newSpeed = SPEED_STEPS[newIdx];
        sCurrentHoldSpeed = newSpeed;

        for (final Object player : sHeldOriginalSpeeds.keySet()) {
            setPlayerSpeed(player, newSpeed);
        }
        Log.i(TAG, "HOLD switched to " + newSpeed + "x");

        if (decor != null) {
            try {
                decor.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            } catch (final Throwable ignored) {
            }
            showOrUpdateOverlay(activity, decor, newIdx);
        }
    }

    private static boolean isHoldPreset(final float speed) {
        for (final float preset : SPEED_STEPS) {
            if (Math.abs(speed - preset) <= 0.05f) {
                return true;
            }
        }
        return false;
    }

    private static void endHoldSpeed(final String reason) {
        sIsHolding = false;
        int restored = 0;
        for (final Map.Entry<Object, Float> entry : sHeldOriginalSpeeds.entrySet()) {
            final Object player = entry.getKey();
            final float orig = entry.getValue() != null && entry.getValue() > 0f ? entry.getValue() : 1.0f;
            if (setPlayerSpeed(player, orig)) {
                restored++;
            }
        }
        sHeldOriginalSpeeds.clear();
        sHoldStepIdx = DEFAULT_STEP_IDX;
        sCurrentHoldSpeed = SPEED_STEPS[DEFAULT_STEP_IDX];
        hideOverlay();
        Log.i(TAG, "HOLD released (" + reason + "), restored " + restored + " player(s)");
    }

    private static void dispatchSyntheticCancel(final Activity activity) {
        MotionEvent cancel = null;
        try {
            final long now = SystemClock.uptimeMillis();
            cancel = MotionEvent.obtain(sDownTime, now, MotionEvent.ACTION_CANCEL, sDownRawX, sDownRawY, 0);
            SYNTHETIC_CANCEL.set(Boolean.TRUE);
            activity.dispatchTouchEvent(cancel);
        } catch (final Throwable t) {
            Log.w(TAG, "dispatchSyntheticCancel failed: " + t.getMessage());
        } finally {
            SYNTHETIC_CANCEL.remove();
            if (cancel != null) {
                cancel.recycle();
            }
        }
    }

    private static CharSequence buildBadgeText(final int activeIdx) {
        final SpannableStringBuilder sb = new SpannableStringBuilder();
        final String headline = String.format(Locale.US, "%.1fx ▶▶", SPEED_STEPS[activeIdx]);
        sb.append(headline);
        sb.setSpan(new StyleSpan(Typeface.BOLD), 0, headline.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new ForegroundColorSpan(Color.WHITE), 0, headline.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new RelativeSizeSpan(1.0f), 0, headline.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        sb.append('\n');
        for (int i = 0; i < SPEED_STEPS.length; i++) {
            if (i > 0) {
                sb.append("   ");
            }
            final int start = sb.length();
            final String label = String.format(Locale.US, "%.1fx", SPEED_STEPS[i]);
            sb.append(label);
            final int end = sb.length();
            final boolean selected = (i == activeIdx);
            sb.setSpan(new RelativeSizeSpan(0.73f), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new ForegroundColorSpan(selected ? BADGE_ACCENT_COLOR : BADGE_DIM_COLOR),
                    start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (selected) {
                sb.setSpan(new StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        final int tipStart = sb.length();
        sb.append("  ·  ⇄");
        sb.setSpan(new RelativeSizeSpan(0.70f), tipStart, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new ForegroundColorSpan(BADGE_DIM_COLOR), tipStart, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return sb;
    }

    private static void showOrUpdateOverlay(final Activity activity, final View decor, final int activeIdx) {
        if (!(decor instanceof FrameLayout)) {
            return;
        }
        final TextView existing = sOverlayView.get();
        if (existing != null && existing.getParent() == decor) {
            existing.setText(buildBadgeText(activeIdx));
            return;
        }
        hideOverlay();
        final FrameLayout root = (FrameLayout) decor;
        final TextView badge = new TextView(activity);
        badge.setGravity(Gravity.CENTER);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        badge.setLineSpacing(dp(activity, 2f), 1.0f);
        badge.setText(buildBadgeText(activeIdx));
        badge.setClickable(false);
        badge.setFocusable(false);
        badge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);

        final int padH = dp(activity, 18f);
        final int padV = dp(activity, 8f);
        badge.setPadding(padH, padV, padH, padV);

        final GradientDrawable bg = new GradientDrawable();
        bg.setColor(BADGE_BG_COLOR);
        bg.setCornerRadius(dp(activity, 22f));
        badge.setBackground(bg);
        badge.setElevation(dp(activity, 14f));

        final FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL
        );
        lp.topMargin = getStatusBarHeight(activity) + dp(activity, 16f);

        root.addView(badge, lp);
        sOverlayView = new WeakReference<>(badge);
    }

    private static void hideOverlay() {
        final TextView view = sOverlayView.get();
        sOverlayView = new WeakReference<>(null);
        if (view != null && view.getParent() instanceof ViewGroup) {
            ((ViewGroup) view.getParent()).removeView(view);
        }
    }

    private static boolean isTouchOnVideoArea(final Activity activity,
                                              final View decor,
                                              final float rawX,
                                              final float rawY) {
        final int topExclude = Math.max(getStatusBarHeight(activity), dp(activity, 48f));
        final int bottomExclude = dp(activity, 64f);
        final int screenH = decor.getHeight();
        if (rawY < topExclude || (screenH > 0 && rawY > screenH - bottomExclude)) {
            return false;
        }
        final int minSizePx = dp(activity, 80f);
        final int[] loc = new int[2];
        final Rect rect = new Rect();
        return findVideoViewAt(decor, rawX, rawY, minSizePx, loc, rect);
    }

    private static boolean findVideoViewAt(final View view,
                                           final float rawX,
                                           final float rawY,
                                           final int minSizePx,
                                           final int[] loc,
                                           final Rect rect) {
        if (view == null || view.getVisibility() != View.VISIBLE || view.getAlpha() <= 0.01f) {
            return false;
        }
        view.getLocationOnScreen(loc);
        rect.set(loc[0], loc[1], loc[0] + view.getWidth(), loc[1] + view.getHeight());
        if (!rect.contains((int) rawX, (int) rawY)) {
            return false;
        }

        if (view instanceof ViewGroup) {
            final ViewGroup group = (ViewGroup) view;
            for (int i = group.getChildCount() - 1; i >= 0; i--) {
                if (findVideoViewAt(group.getChildAt(i), rawX, rawY, minSizePx, loc, rect)) {
                    return true;
                }
            }
        }

        if (view.getWidth() < minSizePx || view.getHeight() < minSizePx) {
            return false;
        }
        if (view instanceof TextureView || view instanceof SurfaceView) {
            return true;
        }
        final String className = view.getClass().getName();
        return className.contains("Video")
                || className.contains("Player")
                || className.contains("AVPlayer")
                || className.contains("Media")
                || className.contains("Playable");
    }

    private static int getStatusBarHeight(final Context ctx) {
        final int resId = ctx.getResources().getIdentifier("status_bar_height", "dimen", "android");
        if (resId > 0) {
            return ctx.getResources().getDimensionPixelSize(resId);
        }
        return dp(ctx, 28f);
    }

    private static int dp(final Context ctx, final float value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics()));
    }
}
