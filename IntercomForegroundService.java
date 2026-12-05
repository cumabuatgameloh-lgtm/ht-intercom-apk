package com.htinterkom.grup;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;
import androidx.core.app.NotificationCompat;

public class IntercomForegroundService extends Service {
    public static final String CHANNEL_ID = "ht_intercom_silent_channel";
    public static final int NOTIF_ID = 8821;

    public static final String ACTION_START = "com.htinterkom.grup.ACTION_START";
    public static final String ACTION_STOP = "com.htinterkom.grup.ACTION_STOP";
    public static final String ACTION_SHOW_FLOATING = "com.htinterkom.grup.ACTION_SHOW_FLOATING";
    public static final String ACTION_HIDE_FLOATING = "com.htinterkom.grup.ACTION_HIDE_FLOATING";
    public static final String ACTION_UPDATE_STATE = "com.htinterkom.grup.ACTION_UPDATE_STATE";
    public static final String ACTION_PTT_DOWN = "com.htinterkom.grup.ACTION_PTT_DOWN";
    public static final String ACTION_PTT_UP = "com.htinterkom.grup.ACTION_PTT_UP";

    private PowerManager.WakeLock wakeLock;
    private WindowManager windowManager;
    private TextView floatingButton;
    private TextView removeZoneView;
    private WindowManager.LayoutParams floatParams;
    private WindowManager.LayoutParams removeZoneParams;
    private boolean isFloatingVisible = false;
    private boolean isRemoveZoneVisible = false;
    private String currentState = "idle";
    private String currentChannel = "Standby";
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @Override
    public void onCreate() {
        super.onCreate();
        createSilentNotificationChannel();
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "HTInterkom::BackgroundWakeLock");
        }
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : ACTION_START;

        if (ACTION_STOP.equals(action)) {
            mainHandler.removeCallbacksAndMessages(null);
            removeFloatingButton();
            hideRemoveZone();
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
            }
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }

        if (intent != null && intent.hasExtra("channel")) {
            String ch = intent.getStringExtra("channel");
            if (ch != null && !ch.isEmpty()) {
                currentChannel = ch;
            }
        }

        startForeground(NOTIF_ID, buildMinimalNotification());
        if (wakeLock != null && !wakeLock.isHeld()) {
            wakeLock.acquire();
        }

        if (ACTION_SHOW_FLOATING.equals(action)) {
            currentState = "idle";
            showFloatingButton();
        } else if (ACTION_HIDE_FLOATING.equals(action)) {
            currentState = "idle";
            removeFloatingButton();
            hideRemoveZone();
        } else if (ACTION_UPDATE_STATE.equals(action) && intent != null) {
            String state = intent.getStringExtra("state");
            if (state != null) {
                currentState = state;
                updateButtonAppearance();
            }
        }

        return START_STICKY;
    }

    private int getOverlayLayoutFlag() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    private void showRemoveZone() {
        if (isRemoveZoneVisible || windowManager == null) return;

        int sizePx = (int) (74 * getResources().getDisplayMetrics().density);
        int bottomMarginPx = (int) (48 * getResources().getDisplayMetrics().density);

        removeZoneView = new TextView(this);
        removeZoneView.setText("✕");
        removeZoneView.setTextColor(Color.WHITE);
        removeZoneView.setTextSize(26f);
        removeZoneView.setTypeface(Typeface.DEFAULT_BOLD);
        removeZoneView.setGravity(Gravity.CENTER);
        removeZoneView.setElevation(10f);
        setRemoveZoneHighlight(false);

        removeZoneParams = new WindowManager.LayoutParams(
                sizePx,
                sizePx,
                getOverlayLayoutFlag(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
        );
        removeZoneParams.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        removeZoneParams.y = bottomMarginPx;

        try {
            windowManager.addView(removeZoneView, removeZoneParams);
            isRemoveZoneVisible = true;
        } catch (Exception ignored) {}
    }

    private void setRemoveZoneHighlight(boolean highlighted) {
        if (removeZoneView == null) return;
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setStroke((int) (3 * getResources().getDisplayMetrics().density), Color.WHITE);
        bg.setColor(highlighted ? Color.parseColor("#EF4444") : Color.parseColor("#991B1B"));
        removeZoneView.setBackground(bg);
        removeZoneView.setScaleX(highlighted ? 1.18f : 1.0f);
        removeZoneView.setScaleY(highlighted ? 1.18f : 1.0f);
    }

    private void hideRemoveZone() {
        if (isRemoveZoneVisible && windowManager != null && removeZoneView != null) {
            try {
                windowManager.removeView(removeZoneView);
            } catch (Exception ignored) {}
        }
        isRemoveZoneVisible = false;
        removeZoneView = null;
    }

    private boolean isBubbleInRemoveZone() {
        if (!isFloatingVisible || floatingButton == null || floatParams == null) return false;
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int screenH = getResources().getDisplayMetrics().heightPixels;

        int bubbleSize = floatParams.width;
        float bubbleCenterX = floatParams.x + bubbleSize / 2f;
        float bubbleCenterY = floatParams.y + bubbleSize / 2f;

        int zoneSize = (int) (74 * getResources().getDisplayMetrics().density);
        int bottomMargin = (int) (48 * getResources().getDisplayMetrics().density);
        float zoneCenterX = screenW / 2f;
        float zoneCenterY = screenH - bottomMargin - zoneSize / 2f;

        float dx = bubbleCenterX - zoneCenterX;
        float dy = bubbleCenterY - zoneCenterY;
        float radiusThreshold = (int) (96 * getResources().getDisplayMetrics().density);

        return Math.hypot(dx, dy) <= radiusThreshold;
    }

    private void showFloatingButton() {
        if (isFloatingVisible || windowManager == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            return;
        }

        int sizePx = (int) (68 * getResources().getDisplayMetrics().density);
        floatingButton = new TextView(this);
        floatingButton.setText("PTT");
        floatingButton.setTextColor(Color.WHITE);
        floatingButton.setTextSize(15f);
        floatingButton.setTypeface(Typeface.DEFAULT_BOLD);
        floatingButton.setGravity(Gravity.CENTER);
        floatingButton.setElevation(12f);

        floatParams = new WindowManager.LayoutParams(
                sizePx,
                sizePx,
                getOverlayLayoutFlag(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
        );
        floatParams.gravity = Gravity.TOP | Gravity.START;
        floatParams.x = getResources().getDisplayMetrics().widthPixels - sizePx - 36;
        floatParams.y = getResources().getDisplayMetrics().heightPixels / 2;

        updateButtonAppearance();

        floatingButton.setOnTouchListener(new View.OnTouchListener() {
            private int initialX, initialY;
            private float initialTouchX, initialTouchY;
            private boolean isTalkingPressed = false;
            private boolean isLongPressRemoveMode = false;

            private final Runnable longPressRunnable = new Runnable() {
                @Override
                public void run() {
                    if (isTalkingPressed) {
                        isLongPressRemoveMode = true;
                        if (isTalkingPressed) {
                            sendPttAction(ACTION_PTT_UP);
                            currentState = "idle";
                            updateButtonAppearance();
                        }
                        showRemoveZone();
                    }
                }
            };

            private void cancelLongPressTimer() {
                mainHandler.removeCallbacks(longPressRunnable);
            }

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                int masked = event.getActionMasked();
                switch (masked) {
                    case MotionEvent.ACTION_DOWN:
                        initialX = floatParams.x;
                        initialY = floatParams.y;
                        initialTouchX = event.getRawX();
                        initialTouchY = event.getRawY();
                        isTalkingPressed = true;
                        isLongPressRemoveMode = false;

                        currentState = "talking";
                        updateButtonAppearance();
                        sendPttAction(ACTION_PTT_DOWN);

                        mainHandler.removeCallbacks(longPressRunnable);
                        mainHandler.postDelayed(longPressRunnable, 450);
                        return true;

                    case MotionEvent.ACTION_MOVE:
                        int dx = (int) (event.getRawX() - initialTouchX);
                        int dy = (int) (event.getRawY() - initialTouchY);
                        if (!isLongPressRemoveMode && (Math.abs(dx) > 16 || Math.abs(dy) > 16)) {
                            cancelLongPressTimer();
                        }

                        if (isLongPressRemoveMode || Math.abs(dx) > 18 || Math.abs(dy) > 18) {
                            floatParams.x = initialX + dx;
                            floatParams.y = initialY + dy;
                            if (isFloatingVisible && windowManager != null) {
                                windowManager.updateViewLayout(floatingButton, floatParams);
                            }
                            if (isLongPressRemoveMode) {
                                setRemoveZoneHighlight(isBubbleInRemoveZone());
                            }
                        }
                        return true;

                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                    case MotionEvent.ACTION_POINTER_UP:
                        cancelLongPressTimer();
                        if (isLongPressRemoveMode) {
                            boolean shouldRemove = isBubbleInRemoveZone();
                            isLongPressRemoveMode = false;
                            isTalkingPressed = false;
                            hideRemoveZone();
                            if (shouldRemove) {
                                currentState = "idle";
                                removeFloatingButton();
                            } else {
                                currentState = "idle";
                                updateButtonAppearance();
                            }
                            return true;
                        }

                        if (isTalkingPressed) {
                            isTalkingPressed = false;
                            sendPttAction(ACTION_PTT_UP);
                            currentState = "idle";
                            updateButtonAppearance();
                        }
                        return true;
                }
                return false;
            }
        });

        try {
            windowManager.addView(floatingButton, floatParams);
            isFloatingVisible = true;
            updateButtonAppearance();
        } catch (Exception ignored) {}
    }

    private void removeFloatingButton() {
        if (isFloatingVisible && windowManager != null && floatingButton != null) {
            try {
                windowManager.removeView(floatingButton);
            } catch (Exception ignored) {}
        }
        isFloatingVisible = false;
        floatingButton = null;
    }

    private void updateButtonAppearance() {
        if (floatingButton == null) return;
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setStroke((int) (3 * getResources().getDisplayMetrics().density), Color.WHITE);

        if ("talking".equals(currentState)) {
            bg.setColor(Color.parseColor("#DC2626"));
            floatingButton.setText("TX");
            floatingButton.setAlpha(1.0f);
        } else if ("receiving".equals(currentState)) {
            bg.setColor(Color.parseColor("#D97706"));
            floatingButton.setText("RX");
            floatingButton.setAlpha(1.0f);
        } else {
            bg.setColor(Color.parseColor("#2563EB"));
            floatingButton.setText("PTT");
            floatingButton.setAlpha(0.42f); // Transparan/redup saat tidak digunakan
        }
        floatingButton.setBackground(bg);
    }

    private void sendPttAction(String action) {
        Intent intent = new Intent(action);
        intent.setPackage(getPackageName());
        sendBroadcast(intent);
    }

    private void createSilentNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Layanan Latar Belakang HT",
                    NotificationManager.IMPORTANCE_MIN
            );
            channel.setDescription("Menjaga koneksi interkom dan tombol melayang tetap aktif");
            channel.setShowBadge(false);
            channel.enableLights(false);
            channel.enableVibration(false);
            channel.setSound(null, null);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    private Notification buildMinimalNotification() {
        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                this,
                0,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("HT Aktif • " + currentChannel)
                .setContentText("Ketuk untuk membuka layar utama")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setSilent(true)
                .setOngoing(true)
                .setContentIntent(pendingIntent)
                .build();
    }

    @Override
    public void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        removeFloatingButton();
        hideRemoveZone();
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
