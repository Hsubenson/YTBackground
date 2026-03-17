package com.ytbackground.app;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import android.Manifest;
import android.content.pm.PackageManager;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

public class MainActivity extends AppCompatActivity {

    private WebView webView;
    private EditText urlInput;
    private PowerManager.WakeLock wakeLock;
    private static final String DEFAULT_URL = "https://m.youtube.com";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Keep screen on while app is open
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        setContentView(R.layout.activity_main);

        // Request notification permission for Android 13+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this,
                        new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
            }
        }

        // Set audio stream
        setVolumeControlStream(AudioManager.STREAM_MUSIC);

        webView = findViewById(R.id.webView);
        urlInput = findViewById(R.id.urlInput);
        Button goButton = findViewById(R.id.goButton);
        Button homeButton = findViewById(R.id.homeButton);

        setupWebView();

        goButton.setOnClickListener(v -> {
            String url = urlInput.getText().toString().trim();
            if (!url.isEmpty()) {
                if (!url.startsWith("http")) {
                    // If it looks like a search query
                    if (!url.contains(".")) {
                        url = "https://m.youtube.com/results?search_query=" + url.replace(" ", "+");
                    } else {
                        url = "https://" + url;
                    }
                }
                // Convert desktop YouTube to mobile
                url = url.replace("youtube.com", "m.youtube.com")
                         .replace("m.m.youtube.com", "m.youtube.com");
                webView.loadUrl(url);
            }
        });

        homeButton.setOnClickListener(v -> {
            webView.loadUrl(DEFAULT_URL);
        });

        // Load YouTube mobile
        webView.loadUrl(DEFAULT_URL);

        // Start background service
        startBackgroundService();
    }

    private void setupWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setAllowFileAccess(true);
        settings.setLoadsImagesAutomatically(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);

        // Set desktop user agent to avoid some restrictions
        settings.setUserAgentString(
            "Mozilla/5.0 (Linux; Android 12; Pixel 6) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/112.0.0.0 Mobile Safari/537.36"
        );

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                if (newProgress == 100) {
                    injectBackgroundPlayScript();
                }
            }
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                injectBackgroundPlayScript();
                // Update URL bar
                urlInput.setText(url);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                view.loadUrl(url);
                return true;
            }
        });
    }

    /**
     * Inject JavaScript to prevent YouTube from pausing when screen turns off.
     * This overrides the visibilitychange and blur events YouTube uses to detect background.
     */
    private void injectBackgroundPlayScript() {
        String script =
            "javascript:(function() {" +
            // Override document visibility API
            "  Object.defineProperty(document, 'hidden', { value: false, writable: true });" +
            "  Object.defineProperty(document, 'visibilityState', { value: 'visible', writable: true });" +
            // Suppress visibility change events
            "  document.addEventListener('visibilitychange', function(e) {" +
            "    e.stopImmediatePropagation();" +
            "  }, true);" +
            // Suppress blur/pause events
            "  window.addEventListener('blur', function(e) {" +
            "    e.stopImmediatePropagation();" +
            "  }, true);" +
            // Auto-resume any paused video every 2 seconds
            "  setInterval(function() {" +
            "    var videos = document.querySelectorAll('video');" +
            "    for (var i = 0; i < videos.length; i++) {" +
            "      if (videos[i].paused && videos[i].src) {" +
            "        videos[i].play().catch(function(){});" +
            "      }" +
            "    }" +
            "  }, 2000);" +
            "})();";

        webView.loadUrl(script);
    }

    private void startBackgroundService() {
        Intent serviceIntent = new Intent(this, BackgroundPlayService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK && webView.canGoBack()) {
            webView.goBack();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onResume() {
        super.onResume();
        webView.onResume();
        // Re-inject script when resuming
        injectBackgroundPlayScript();
    }

    @Override
    protected void onPause() {
        super.onPause();
        // Do NOT call webView.onPause() - this is key to background playback
        // webView.onPause(); <-- intentionally commented out
        Toast.makeText(this, getString(R.string.toast_background_audio), Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        // Stop service when app is destroyed
        stopService(new Intent(this, BackgroundPlayService.class));
    }
}
