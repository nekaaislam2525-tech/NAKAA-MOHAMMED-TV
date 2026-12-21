package com.nakaatv;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.graphics.Color;
import android.view.Gravity;

public class MainActivity extends Activity {
    private WebView web;
    private WebView playbackWeb;

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.setWebViewClient(new WebViewClient());
        web.setWebChromeClient(new WebChromeClient());
        web.addJavascriptInterface(
            new SupabaseBridge(this, BuildConfig.SUPABASE_URL,
                BuildConfig.SUPABASE_PUBLISHABLE_KEY),
            "AndroidSupabase"
        );
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
    }

    private boolean isOfficialHost(String host) {
        if (host == null) return false;
        String value = host.toLowerCase();
        return value.equals("aljazeera.com") || value.endsWith(".aljazeera.com")
            || value.equals("euronews.com") || value.endsWith(".euronews.com")
            || value.equals("nhk.or.jp") || value.endsWith(".nhk.or.jp")
            || value.equals("bein.com") || value.endsWith(".bein.com")
            || value.equals("bein.net") || value.endsWith(".bein.net")
            || value.equals("entv.dz") || value.endsWith(".entv.dz")
            || value.equals("ennaharonline.com") || value.endsWith(".ennaharonline.com")
            || value.equals("echoroukonline.com") || value.endsWith(".echoroukonline.com");
    }

    public void openOfficialStream(final String streamUrl) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                try {
                    android.net.Uri uri = android.net.Uri.parse(streamUrl);
                    if (!"https".equalsIgnoreCase(uri.getScheme()) || !isOfficialHost(uri.getHost())) return;
                    LinearLayout root = new LinearLayout(MainActivity.this);
                    root.setOrientation(LinearLayout.VERTICAL);
                    root.setBackgroundColor(Color.rgb(7, 27, 61));
                    Button back = new Button(MainActivity.this);
                    back.setText("رجوع إلى القنوات");
                    back.setTextColor(Color.WHITE);
                    back.setBackgroundColor(Color.rgb(23, 56, 92));
                    back.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View view) { closeOfficialStream(); }
                    });
                    root.addView(back, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
                    TextView hint = new TextView(MainActivity.this);
                    hint.setText("البث الرسمي للقناة — قد يستغرق التحميل بضع ثوانٍ");
                    hint.setTextColor(Color.WHITE);
                    hint.setGravity(Gravity.CENTER);
                    hint.setPadding(8, 8, 8, 8);
                    root.addView(hint, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
                    playbackWeb = new WebView(MainActivity.this);
                    playbackWeb.getSettings().setJavaScriptEnabled(true);
                    playbackWeb.getSettings().setDomStorageEnabled(true);
                    android.webkit.CookieManager.getInstance().setAcceptCookie(true);
                    android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(playbackWeb, true);
                    playbackWeb.getSettings().setMediaPlaybackRequiresUserGesture(false);
                    playbackWeb.setWebChromeClient(new WebChromeClient());
                    playbackWeb.setWebViewClient(new WebViewClient() {
                        @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                            if (!request.isForMainFrame()) return false;
                            return !isOfficialHost(request.getUrl().getHost());
                        }
                    });
                    root.addView(playbackWeb, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
                    setContentView(root);
                    playbackWeb.loadUrl(streamUrl);
                } catch (Exception ignored) { closeOfficialStream(); }
            }
        });
    }

    private void closeOfficialStream() {
        if (playbackWeb != null) {
            playbackWeb.stopLoading();
            playbackWeb.destroy();
            playbackWeb = null;
        }
        setContentView(web);
    }

    @Override public void onBackPressed() {
        if (playbackWeb != null) {
            if (playbackWeb.canGoBack()) playbackWeb.goBack();
            else closeOfficialStream();
        } else if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        if (playbackWeb != null) { playbackWeb.destroy(); playbackWeb = null; }
        super.onDestroy();
    }
}
