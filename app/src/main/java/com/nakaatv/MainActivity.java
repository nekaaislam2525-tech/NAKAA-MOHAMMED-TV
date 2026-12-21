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
import android.webkit.CookieManager;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

public class MainActivity extends Activity {
    private WebView web;
    private WebView playbackWeb;
    private static final String UPDATE_MANIFEST =
        "https://raw.githubusercontent.com/nekaaislam2525-tech/NAKAA-MOHAMMED-TV/main/app/src/main/assets/updates.json";

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(true);
        web.setWebViewClient(new WebViewClient());
        web.setWebChromeClient(new WebChromeClient());
        web.addJavascriptInterface(
            new SupabaseBridge(this, BuildConfig.SUPABASE_URL,
                BuildConfig.SUPABASE_PUBLISHABLE_KEY),
            "AndroidSupabase"
        );
        setContentView(web);
        final File appDir = new File(getFilesDir(), "webapp");
        try {
            if (!new File(appDir, "index.html").exists()) copyBundledAssets(appDir);
            loadLocalApp(appDir);
        } catch (Exception error) {
            Log.e("NakaTVUpdate", "Unable to prepare local app", error);
        }
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    boolean changed = checkAndApplyWebUpdate(appDir);
                    if (changed) runOnUiThread(new Runnable() {
                        @Override public void run() { loadLocalApp(appDir); }
                    });
                } catch (Exception error) {
                    Log.w("NakaTVUpdate", "Update unavailable; keeping installed app", error);
                }
            }
        }).start();
    }

    private void loadLocalApp(File dir) {
        File index = new File(dir, "index.html");
        web.loadUrl("file://" + index.getAbsolutePath());
    }

    private void copyBundledAssets(File dir) throws Exception {
        if (!dir.exists() && !dir.mkdirs()) throw new Exception("Cannot create app directory");
        String[] names = {"index.html", "app.css", "app.js"};
        for (String name : names) {
            File target = new File(dir, name);
            InputStream in = getAssets().open(name);
            FileOutputStream out = new FileOutputStream(target);
            copy(in, out);
            in.close(); out.close();
        }
    }

    private boolean checkAndApplyWebUpdate(File dir) throws Exception {
        byte[] manifestBytes = download(UPDATE_MANIFEST);
        JSONObject manifest = new JSONObject(new String(manifestBytes, "UTF-8"));
        JSONArray files = manifest.getJSONArray("files");
        String[] allowed = {"index.html", "app.css", "app.js"};
        File[] temps = new File[allowed.length];
        boolean changed = false;
        for (int i = 0; i < allowed.length; i++) {
            JSONObject item = null;
            for (int j = 0; j < files.length(); j++) {
                JSONObject candidate = files.getJSONObject(j);
                if (allowed[i].equals(candidate.optString("name"))) item = candidate;
            }
            if (item == null) throw new Exception("Missing update asset: " + allowed[i]);
            byte[] data = download(item.getString("url"));
            String actual = gitBlobSha1(data);
            if (!actual.equalsIgnoreCase(item.getString("gitBlobSha1"))) {
                throw new Exception("Update integrity check failed: " + allowed[i]);
            }
            File current = new File(dir, allowed[i]);
            if (!current.exists() || !actual.equalsIgnoreCase(gitBlobSha1(readFile(current)))) changed = true;
            temps[i] = new File(dir, allowed[i] + ".update");
            FileOutputStream out = new FileOutputStream(temps[i]);
            out.write(data); out.close();
        }
        if (changed) {
            // Replace styles and script first; replace HTML last.
            for (int i = 1; i < allowed.length; i++) replaceFile(temps[i], new File(dir, allowed[i]));
            replaceFile(temps[0], new File(dir, allowed[0]));
        } else {
            for (File temp : temps) if (temp.exists()) temp.delete();
        }
        return changed;
    }

    private void replaceFile(File source, File target) throws Exception {
        if (target.exists() && !target.delete()) throw new Exception("Cannot replace " + target.getName());
        if (!source.renameTo(target)) throw new Exception("Cannot install " + target.getName());
    }

    private byte[] download(String address) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(12000);
        connection.setReadTimeout(20000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", "NAKAA-MOHAMMED-TV-Android");
        try {
            int code = connection.getResponseCode();
            if (code != 200) throw new Exception("Update server HTTP " + code);
            InputStream in = connection.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            copy(in, out);
            in.close();
            return out.toByteArray();
        } finally { connection.disconnect(); }
    }

    private void copy(InputStream in, java.io.OutputStream out) throws Exception {
        byte[] buffer = new byte[8192];
        int count;
        while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
    }

    private byte[] readFile(File file) throws Exception {
        FileInputStream in = new FileInputStream(file);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        copy(in, out); in.close();
        return out.toByteArray();
    }

    private String gitBlobSha1(byte[] data) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-1");
        digest.update(("blob " + data.length + " ").getBytes("UTF-8"));
        digest.update((byte) 0);
        byte[] hash = digest.digest(data);
        StringBuilder result = new StringBuilder();
        for (byte value : hash) result.append(String.format("%02x", value & 0xff));
        return result.toString();
    }

    private static final String PLAYER_ONLY_SCRIPT =
        "(function(){"
        + "if(window.__nakaPlayerOnlyInstalled)return;window.__nakaPlayerOnlyInstalled=true;"
        + "function isolate(){try{var all=[].slice.call(document.querySelectorAll('video,iframe'));"
        + "var candidates=all.filter(function(e){var r=e.getBoundingClientRect();var s=getComputedStyle(e);return r.width>180&&r.height>90&&s.display!=='none'&&s.visibility!=='hidden';});"
        + "if(!candidates.length)return; candidates.sort(function(a,b){var x=a.getBoundingClientRect(),y=b.getBoundingClientRect();return (y.width*y.height)-(x.width*x.height);});"
        + "var target=candidates[0];var r=target.getBoundingClientRect();"
        + "document.documentElement.style.cssText='margin:0!important;padding:0!important;width:100%!important;height:100%!important;overflow:hidden!important;background:#000!important';"
        + "document.body.style.cssText='margin:0!important;padding:0!important;width:100%!important;height:100%!important;overflow:hidden!important;background:#000!important';"
        + "var node=target;while(node&&node!==document.body&&node!==document.documentElement){var parent=node.parentElement;if(!parent)break;"
        + "[].slice.call(parent.children).forEach(function(sibling){if(sibling!==node)sibling.style.setProperty('display','none','important');});node=parent;}"
        + "target.style.setProperty('position','fixed','important');target.style.setProperty('left','0','important');target.style.setProperty('top','0','important');"
        + "target.style.setProperty('width','100vw','important');target.style.setProperty('height','100vh','important');target.style.setProperty('max-width','100vw','important');target.style.setProperty('max-height','100vh','important');"
        + "target.style.setProperty('margin','0','important');target.style.setProperty('z-index','2147483647','important');target.style.setProperty('background','#000','important');"
        + "if(target.tagName==='VIDEO'){target.setAttribute('controls','controls');target.setAttribute('playsinline','playsinline');target.style.setProperty('object-fit','contain','important');}"
        + "}catch(e){}}"
        + "isolate();var count=0;var timer=setInterval(function(){isolate();if(++count>40)clearInterval(timer);},750);"
        + "if(window.MutationObserver){var observer=new MutationObserver(isolate);observer.observe(document.documentElement,{childList:true,subtree:true,attributes:true});setTimeout(function(){observer.disconnect();},45000);}"
        + "})();";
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
            || value.equals("echoroukonline.com") || value.endsWith(".echoroukonline.com")
            // Ennahar's official live page embeds its player through this provider.
            || value.equals("player.dzsecurity.net")
            || value.equals("youtube.com") || value.endsWith(".youtube.com")
            || value.equals("youtube-nocookie.com") || value.endsWith(".youtube-nocookie.com");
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
                    playbackWeb = new WebView(MainActivity.this);
                    playbackWeb.getSettings().setJavaScriptEnabled(true);
                    playbackWeb.getSettings().setDomStorageEnabled(true);
                    CookieManager.getInstance().setAcceptCookie(true);
                    CookieManager.getInstance().setAcceptThirdPartyCookies(playbackWeb, true);
                    playbackWeb.getSettings().setMediaPlaybackRequiresUserGesture(false);
                    playbackWeb.setWebChromeClient(new WebChromeClient());
                    playbackWeb.setWebViewClient(new WebViewClient() {
                        @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                            if (!request.isForMainFrame()) return false;
                            return !isOfficialHost(request.getUrl().getHost());
                        }
                        @Override public void onPageFinished(WebView view, String url) {
                            super.onPageFinished(view, url);
                            // Keep the broadcaster's video/iframe only; hide surrounding site navigation and content.
                            view.evaluateJavascript(PLAYER_ONLY_SCRIPT, null);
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
