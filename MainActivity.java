package com.htinterkom.grup;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import com.getcapacitor.BridgeActivity;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends BridgeActivity {
    private static final int REQ_PERMISSIONS = 1001;
    private static final int REQ_OVERLAY = 1002;
    public static boolean isAppInForeground = true;
    public static boolean isChannelJoined = false;
    private boolean overlayPromptShown = false;

    private final BroadcastReceiver pttBroadcastReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || intent.getAction() == null) return;
            String action = intent.getAction();
            WebView webView = getBridge() != null ? getBridge().getWebView() : null;
            if (webView == null) return;

            if (IntercomForegroundService.ACTION_PTT_DOWN.equals(action)) {
                webView.post(() -> webView.evaluateJavascript(
                    "(function(){ if(typeof startTalking==='function') startTalking(); else { var b=document.getElementById('pttBtn')||document.querySelector('[data-ptt]'); if(b) b.dispatchEvent(new PointerEvent('pointerdown',{bubbles:true})); } })();",
                    null
                ));
            } else if (IntercomForegroundService.ACTION_PTT_UP.equals(action)) {
                webView.post(() -> webView.evaluateJavascript(
                    "(function(){ if(typeof stopTalking==='function') stopTalking(); else { var b=document.getElementById('pttBtn')||document.querySelector('[data-ptt]'); if(b) b.dispatchEvent(new PointerEvent('pointerup',{bubbles:true})); } })();",
                    null
                ));
            }
        }
    };

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestRuntimePermissions();
        setupWebViewAndBridge();
        registerPttReceiver();
    }

    private void registerPttReceiver() {
        IntentFilter filter = new IntentFilter();
        filter.addAction(IntercomForegroundService.ACTION_PTT_DOWN);
        filter.addAction(IntercomForegroundService.ACTION_PTT_UP);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(pttBroadcastReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(pttBroadcastReceiver, filter);
        }
    }

    private void setupWebViewAndBridge() {
        if (getBridge() != null && getBridge().getWebView() != null) {
            WebView webView = getBridge().getWebView();
            WebSettings settings = webView.getSettings();
            settings.setJavaScriptEnabled(true);
            settings.setDomStorageEnabled(true);
            settings.setMediaPlaybackRequiresUserGesture(false);

            webView.addJavascriptInterface(new NativeIntercomBridge(), "AndroidIntercom");

            webView.setWebChromeClient(new WebChromeClient() {
                @Override
                public void onPermissionRequest(final PermissionRequest request) {
                    runOnUiThread(() -> request.grant(request.getResources()));
                }
            });
        }
    }

    private void requestRuntimePermissions() {
        List<String> needed = new ArrayList<>();
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.RECORD_AUDIO);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.POST_NOTIFICATIONS);
            }
        }
        if (!needed.isEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toArray(new String[0]), REQ_PERMISSIONS);
        } else {
            checkAndRequestOverlayPermission();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMISSIONS) {
            checkAndRequestOverlayPermission();
        }
    }

    private void checkAndRequestOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this) && !overlayPromptShown) {
            overlayPromptShown = true;
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()));
            startActivityForResult(intent, REQ_OVERLAY);
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        isAppInForeground = true;
        sendServiceCommand(IntercomForegroundService.ACTION_HIDE_FLOATING, null);
    }

    @Override
    public void onPause() {
        super.onPause();
        isAppInForeground = false;
        if (isChannelJoined) {
            sendServiceCommand(IntercomForegroundService.ACTION_SHOW_FLOATING, null);
        }
    }

    @Override
    public void onDestroy() {
        isChannelJoined = false;
        try {
            Intent stopIntent = new Intent(this, IntercomForegroundService.class);
            stopIntent.setAction(IntercomForegroundService.ACTION_STOP);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(stopIntent);
            } else {
                startService(stopIntent);
            }
        } catch (Exception ignored) {}
        try {
            unregisterReceiver(pttBroadcastReceiver);
        } catch (Exception ignored) {}
        super.onDestroy();
    }

    private void sendServiceCommand(String action, String extraState) {
        Intent intent = new Intent(this, IntercomForegroundService.class);
        intent.setAction(action);
        if (extraState != null) {
            intent.putExtra("state", extraState);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }
    }

    public class NativeIntercomBridge {
        @JavascriptInterface
        public void startService(String channelName) {
            isChannelJoined = true;
            Intent intent = new Intent(MainActivity.this, IntercomForegroundService.class);
            intent.setAction(IntercomForegroundService.ACTION_START);
            intent.putExtra("channel", channelName);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent);
            } else {
                MainActivity.this.startService(intent);
            }
            if (!isAppInForeground) {
                sendServiceCommand(IntercomForegroundService.ACTION_SHOW_FLOATING, null);
            }
        }

        @JavascriptInterface
        public void stopService() {
            isChannelJoined = false;
            Intent intent = new Intent(MainActivity.this, IntercomForegroundService.class);
            intent.setAction(IntercomForegroundService.ACTION_STOP);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                MainActivity.this.startForegroundService(intent);
            } else {
                MainActivity.this.startService(intent);
            }
        }

        @JavascriptInterface
        public void updateFloatingState(String state) {
            sendServiceCommand(IntercomForegroundService.ACTION_UPDATE_STATE, state);
        }

        @JavascriptInterface
        public void requestOverlayPermission() {
            runOnUiThread(() -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(MainActivity.this)) {
                    Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()));
                    startActivityForResult(intent, REQ_OVERLAY);
                }
            });
        }
    }
}package com.htinterkom.grup;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import com.getcapacitor.BridgeActivity;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends BridgeActivity {
    private static final int REQ_PERMISSIONS = 1001;
    private static final int REQ_OVERLAY = 1002;
    public static boolean isAppInForeground = true;
    public static boolean isChannelJoined = false;
    private boolean overlayPromptShown = false;

    private final BroadcastReceiver pttBroadcastReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || intent.getAction() == null) return;
            String action = intent.getAction();
            WebView webView = getBridge() != null ? getBridge().getWebView() : null;
            if (webView == null) return;

            if (IntercomForegroundService.ACTION_PTT_DOWN.equals(action)) {
                webView.post(() -> webView.evaluateJavascript(
                    "(function(){ if(typeof startTalking==='function') startTalking(); else { var b=document.getElementById('pttBtn')||document.querySelector('[data-ptt]'); if(b) b.dispatchEvent(new PointerEvent('pointerdown',{bubbles:true})); } })();",
                    null
                ));
            } else if (IntercomForegroundService.ACTION_PTT_UP.equals(action)) {
                webView.post(() -> webView.evaluateJavascript(
                    "(function(){ if(typeof stopTalking==='function') stopTalking(); else { var b=document.getElementById('pttBtn')||document.querySelector('[data-ptt]'); if(b) b.dispatchEvent(new PointerEvent('pointerup',{bubbles:true})); } })();",
                    null
                ));
            }
        }
    };

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestRuntimePermissions();
        setupWebViewAndBridge();
        registerPttReceiver();
    }

    private void registerPttReceiver() {
        IntentFilter filter = new IntentFilter();
        filter.addAction(IntercomForegroundService.ACTION_PTT_DOWN);
        filter.addAction(IntercomForegroundService.ACTION_PTT_UP);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(pttBroadcastReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(pttBroadcastReceiver, filter);
        }
    }

    private void setupWebViewAndBridge() {
        if (getBridge() != null && getBridge().getWebView() != null) {
            WebView webView = getBridge().getWebView();
            WebSettings settings = webView.getSettings();
            settings.setJavaScriptEnabled(true);
            settings.setDomStorageEnabled(true);
            settings.setMediaPlaybackRequiresUserGesture(false);

            webView.addJavascriptInterface(new NativeIntercomBridge(), "AndroidIntercom");

            webView.setWebChromeClient(new WebChromeClient() {
                @Override
                public void onPermissionRequest(final PermissionRequest request) {
                    runOnUiThread(() -> request.grant(request.getResources()));
                }
            });
        }
    }

    private void requestRuntimePermissions() {
        List<String> needed = new ArrayList<>();
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.RECORD_AUDIO);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.POST_NOTIFICATIONS);
            }
        }
        if (!needed.isEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toArray(new String[0]), REQ_PERMISSIONS);
        } else {
            checkAndRequestOverlayPermission();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMISSIONS) {
            checkAndRequestOverlayPermission();
        }
    }

    private void checkAndRequestOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this) && !overlayPromptShown) {
            overlayPromptShown = true;
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()));
            startActivityForResult(intent, REQ_OVERLAY);
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        isAppInForeground = true;
        sendServiceCommand(IntercomForegroundService.ACTION_HIDE_FLOATING, null);
    }

    @Override
    public void onPause() {
        super.onPause();
        isAppInForeground = false;
        if (isChannelJoined) {
            sendServiceCommand(IntercomForegroundService.ACTION_SHOW_FLOATING, null);
        }
    }

    @Override
    public void onDestroy() {
        isChannelJoined = false;
        try {
            Intent stopIntent = new Intent(this, IntercomForegroundService.class);
            stopIntent.setAction(IntercomForegroundService.ACTION_STOP);
            startService(stopIntent);
        } catch (Exception ignored) {}
        try {
            unregisterReceiver(pttBroadcastReceiver);
        } catch (Exception ignored) {}
        super.onDestroy();
    }

    private void sendServiceCommand(String action, String extraState) {
        Intent intent = new Intent(this, IntercomForegroundService.class);
        intent.setAction(action);
        if (extraState != null) {
            intent.putExtra("state", extraState);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }
    }

    public class NativeIntercomBridge {
        @JavascriptInterface
        public void startService(String channelName) {
            isChannelJoined = true;
            Intent intent = new Intent(MainActivity.this, IntercomForegroundService.class);
            intent.setAction(IntercomForegroundService.ACTION_START);
            intent.putExtra("channel", channelName);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent);
            } else {
                MainActivity.this.startService(intent);
            }
            if (!isAppInForeground) {
                sendServiceCommand(IntercomForegroundService.ACTION_SHOW_FLOATING, null);
            }
        }

        @JavascriptInterface
        public void stopService() {
            isChannelJoined = false;
            Intent intent = new Intent(MainActivity.this, IntercomForegroundService.class);
            intent.setAction(IntercomForegroundService.ACTION_STOP);
            MainActivity.this.startService(intent);
        }

        @JavascriptInterface
        public void updateFloatingState(String state) {
            sendServiceCommand(IntercomForegroundService.ACTION_UPDATE_STATE, state);
        }

        @JavascriptInterface
        public void requestOverlayPermission() {
            runOnUiThread(() -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(MainActivity.this)) {
                    Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()));
                    startActivityForResult(intent, REQ_OVERLAY);
                }
            });
        }
    }
}
