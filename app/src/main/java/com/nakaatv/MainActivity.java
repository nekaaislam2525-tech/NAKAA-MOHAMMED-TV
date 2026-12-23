package com.nakaatv;

import android.app.Activity;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.MimeTypes;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.EditText;
import android.widget.Toast;
import android.util.Base64;
import java.security.SecureRandom;
import java.security.spec.KeySpec;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.util.concurrent.Executor;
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
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.UnknownHostException;
import java.net.SocketTimeoutException;
import javax.net.ssl.SSLException;
import java.security.MessageDigest;

public class MainActivity extends Activity {
    private WebView web;
    private WebView playbackWeb;
    private PlayerView directPlayerView;
    private ExoPlayer directPlayer;
    private boolean appUnlocked = false;
    private boolean lockDialogVisible = false;
    private static final String LOCK_PREFS = "naka_local_app_lock";
    private static final String LOCK_SALT = "pin_salt";
    private static final String LOCK_HASH = "pin_hash";
    private static final String LOCK_PIN_LENGTH = "pin_length";
    private static final String LOCK_SESSION = "remember_unlocked_session";
    private static final int PIN_ITERATIONS = 120000;
    private File appDir;
    private volatile boolean autoUpdateRunning = false;
    private long lastAutoUpdateCheck = 0L;
    private static final String UPDATE_MANIFEST =
        "https://raw.githubusercontent.com/nekaaislam2525-tech/NAKAA-MOHAMMED-TV/main/app/src/main/assets/updates.json?v=1.4.1";
    private static final String LATEST_RELEASE_API =
        "https://api.github.com/repos/nekaaislam2525-tech/NAKAA-MOHAMMED-TV/releases/latest";

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        android.content.SharedPreferences lockPrefs = getSharedPreferences(LOCK_PREFS, MODE_PRIVATE);
        appUnlocked = !lockPrefs.getBoolean("pin_enabled", true)
            || lockPrefs.getBoolean(LOCK_SESSION, false);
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
        web.addJavascriptInterface(this, "AndroidApp");
        setContentView(web);
        appDir = new File(getFilesDir(), "webapp");
        try {
            if (!new File(appDir, "index.html").exists()) copyBundledAssets(appDir);
            loadLocalApp(appDir);
        } catch (Exception error) {
            Log.e("NakaTVUpdate", "Unable to prepare local app", error);
        }
    }

    private void checkForWebUpdatesAutomatically() {
        final long now = System.currentTimeMillis();
        if (autoUpdateRunning || (lastAutoUpdateCheck > 0L && now - lastAutoUpdateCheck < 6L * 60L * 60L * 1000L)) return;
        autoUpdateRunning = true;
        lastAutoUpdateCheck = now;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    final boolean changed = checkAndApplyWebUpdate(appDir);
                    if (changed) runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (web != null && !isFinishing()) loadLocalApp(appDir);
                        }
                    });
                } catch (Exception error) {
                    Log.w("NakaTVUpdate", "Automatic update unavailable; keeping installed app", error);
                } finally {
                    autoUpdateRunning = false;
                }
            }
        }).start();
    }



    @android.webkit.JavascriptInterface
    public void checkForUpdates() {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    final boolean changed = checkAndApplyWebUpdate(appDir);
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (changed) {
                                Toast.makeText(MainActivity.this, "تم تحديث ملفات الواجهة. جارٍ إعادة التحميل...", Toast.LENGTH_LONG).show();
                                loadLocalApp(appDir);
                            } else {
                                if (web != null) web.evaluateJavascript(
                                    "window.NAKAA_TV_UI && window.NAKAA_TV_UI.setUpdateStatus('ملفات الواجهة محدّثة بالفعل؛ لا توجد ملفات جديدة.', true);", null);
                                Toast.makeText(MainActivity.this, "ملفات الواجهة محدّثة بالفعل", Toast.LENGTH_SHORT).show();
                            }
                        }
                    });
                } catch (final Exception error) {
                    Log.w("NakaTVUpdate", "Manual update failed", error);
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            final String message = getUpdateErrorMessage(error);
                            if (web != null) web.evaluateJavascript(
                                "window.NAKAA_TV_UI && window.NAKAA_TV_UI.setUpdateStatus(" +
                                JSONObject.quote(message) + ", false);", null);
                            new AlertDialog.Builder(MainActivity.this).setTitle("تعذر تحديث ملفات الواجهة")
                                .setMessage(message).setPositiveButton("إعادة المحاولة", new DialogInterface.OnClickListener() {
                                    @Override public void onClick(DialogInterface dialog, int which) { checkForUpdates(); }
                                }).setNegativeButton("إغلاق", null).show();
                        }
                    });
                }
            }
        }).start();
    }

    @android.webkit.JavascriptInterface
    public String getAppVersion() { return BuildConfig.VERSION_NAME; }

    @android.webkit.JavascriptInterface
    public void checkAppVersion() {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    JSONObject release = new JSONObject(new String(download(LATEST_RELEASE_API), "UTF-8"));
                    String tag = release.optString("tag_name", "").replaceFirst("^[vV]", "");
                    JSONArray assets = release.optJSONArray("assets");
                    boolean hasApk = false;
                    if (assets != null) {
                        for (int i = 0; i < assets.length(); i++) {
                            if (assets.getJSONObject(i).optString("name").toLowerCase().endsWith(".apk")) {
                                hasApk = true;
                                break;
                            }
                        }
                    }
                    final String latest = hasApk && tag.length() > 0 ? tag : BuildConfig.VERSION_NAME;
                    final String installed = BuildConfig.VERSION_NAME;
                    final boolean available = hasApk && compareVersions(latest, installed) > 0;
                    final boolean requiresReinstall = BuildConfig.VERSION_CODE < 1000000;
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (web != null) web.evaluateJavascript(
                                "window.NAKAA_TV_UI && window.NAKAA_TV_UI.setUpdateNotice("
                                + available + "," + JSONObject.quote(latest) + "," + JSONObject.quote(installed) + ","
                                + requiresReinstall + ");", null);
                        }
                    });
                } catch (Exception error) {
                    Log.w("NakaTVUpdate", "Unable to check app release version", error);
                }
            }
        }).start();
    }

    @android.webkit.JavascriptInterface
    public void openLatestRelease() {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                try {
                    startActivity(new android.content.Intent(
                        android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse("https://github.com/nekaaislam2525-tech/NAKAA-MOHAMMED-TV/releases/latest")));
                } catch (Exception error) {
                    Toast.makeText(MainActivity.this, "تعذر فتح صفحة الإصدارات الرسمية", Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    private int compareVersions(String first, String second) {
        String[] a = first.split("\\.");
        String[] b = second.split("\\.");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int x = i < a.length ? parseVersionPart(a[i]) : 0;
            int y = i < b.length ? parseVersionPart(b[i]) : 0;
            if (x != y) return x > y ? 1 : -1;
        }
        return 0;
    }

    private int parseVersionPart(String value) {
        String digits = value.replaceAll("[^0-9].*$", "");
        try { return Integer.parseInt(digits); } catch (Exception ignored) { return 0; }
    }

    @android.webkit.JavascriptInterface
    public void openDeveloperContact() {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                new AlertDialog.Builder(MainActivity.this)
                    .setTitle("معلومات المطور")
                    .setMessage("الاسم: إسلام نكاع\\nالمدينة: قسنطينة\\nالهاتف: 0667151032\\nالبريد الإلكتروني: nekaaislam2525@gmail.com")
                    .setPositiveButton("اتصال بالمطور", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface dialog, int which) {
                            try {
                                startActivity(new android.content.Intent(
                                    android.content.Intent.ACTION_DIAL,
                                    android.net.Uri.parse("tel:0667151032")));
                            } catch (Exception error) {
                                Toast.makeText(MainActivity.this, "تعذر فتح تطبيق الاتصال", Toast.LENGTH_SHORT).show();
                            }
                        }
                    })
                    .setNeutralButton("إرسال بريد", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface dialog, int which) {
                            try {
                                startActivity(new android.content.Intent(
                                    android.content.Intent.ACTION_SENDTO,
                                    android.net.Uri.parse("mailto:nekaaislam2525@gmail.com")));
                            } catch (Exception error) {
                                Toast.makeText(MainActivity.this, "تعذر فتح تطبيق البريد", Toast.LENGTH_SHORT).show();
                            }
                        }
                    })
                    .setNegativeButton("إغلاق", null)
                    .show();
            }
        });
    }

    @android.webkit.JavascriptInterface
    public void openFacebookPage() {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                try {
                    android.content.Intent intent = new android.content.Intent(
                        android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse("https://www.facebook.com/share/14yV3EzyqFg/"));
                    startActivity(intent);
                } catch (Exception error) {
                    Toast.makeText(MainActivity.this, "تعذر فتح صفحة فيسبوك", Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    @android.webkit.JavascriptInterface
    public void openLockSettings() {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                new AlertDialog.Builder(MainActivity.this)
                    .setTitle("إعدادات حماية التطبيق")
                    .setMessage("يمكنك إدارة رمز فتح التطبيق ورمز المطوّر كلٌّ على حدة.")
                    .setPositiveButton("تغيير PIN التطبيق", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface dialog, int which) { showChangePinDialog(); }
                    })
                    .setNeutralButton("إعداد PIN المطوّر", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface dialog, int which) { showDeveloperPinSettings(); }
                    })
                    .setNegativeButton("إغلاق", null)
                    .show();
            }
        });
    }

    private static final String DEV_PIN_PREFS = "naka_developer_pin";
    private static final String DEV_PIN_SALT = "developer_pin_salt";
    private static final String DEV_PIN_HASH = "developer_pin_hash";
    private static final String DEV_PIN_LENGTH = "developer_pin_length";

    @android.webkit.JavascriptInterface
    public void openDeveloperAccess() {
        runOnUiThread(new Runnable() { @Override public void run() { showDeveloperPinGate(); } });
    }

    private boolean hasDeveloperPin() {
        android.content.SharedPreferences p = getSharedPreferences(DEV_PIN_PREFS, MODE_PRIVATE);
        return p.contains(DEV_PIN_HASH) && p.contains(DEV_PIN_SALT);
    }

    private boolean verifyDeveloperPin(String pin) {
        try {
            android.content.SharedPreferences p = getSharedPreferences(DEV_PIN_PREFS, MODE_PRIVATE);
            byte[] salt = Base64.decode(p.getString(DEV_PIN_SALT, ""), Base64.NO_WRAP);
            byte[] expected = Base64.decode(p.getString(DEV_PIN_HASH, ""), Base64.NO_WRAP);
            return MessageDigest.isEqual(expected, derivePinHash(pin, salt));
        } catch (Exception e) { return false; }
    }

    private void saveDeveloperPin(String pin) throws Exception {
        byte[] salt = new byte[16]; new SecureRandom().nextBytes(salt);
        byte[] hash = derivePinHash(pin, salt);
        boolean saved = getSharedPreferences(DEV_PIN_PREFS, MODE_PRIVATE).edit()
            .putString(DEV_PIN_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(DEV_PIN_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
            .putInt(DEV_PIN_LENGTH, pin.length()).commit();
        if (!saved) throw new Exception("تعذر حفظ PIN المطوّر");
    }

    private void showDeveloperPinSettings() {
        if (!hasDeveloperPin()) { showDeveloperPinSetup(); return; }
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("أدخل PIN المطوّر الحالي");
        new AlertDialog.Builder(this).setTitle("التحقق من PIN المطوّر").setView(input)
            .setPositiveButton("متابعة", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    if (verifyDeveloperPin(input.getText().toString())) showDeveloperPinSetup();
                    else Toast.makeText(MainActivity.this, "PIN المطوّر غير صحيح", Toast.LENGTH_LONG).show();
                }
            }).setNegativeButton("إلغاء", null).show();
    }

    private void showDeveloperPinSetup() {
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("رمز المطوّر: 3 أو 4 أرقام");
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(4)});
        final AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle(hasDeveloperPin() ? "تغيير PIN المطوّر" : "إنشاء PIN المطوّر")
            .setMessage("هذا الرمز مستقل عن PIN فتح التطبيق.")
            .setView(input).setPositiveButton("متابعة", null).setNegativeButton("إلغاء", null).create();
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override public void onShow(DialogInterface d) {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        final String pin = input.getText().toString();
                        if (!pin.matches("[0-9]{3,4}")) { input.setError("استعمل 3 أو 4 أرقام فقط"); return; }
                        dialog.dismiss(); showDeveloperPinConfirmation(pin);
                    }
                });
            }
        });
        dialog.show();
    }

    private void showDeveloperPinConfirmation(final String firstPin) {
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("أعد إدخال PIN المطوّر");
        final AlertDialog dialog = new AlertDialog.Builder(this).setTitle("تأكيد PIN المطوّر")
            .setView(input).setPositiveButton("حفظ", null).setNegativeButton("إلغاء", null).create();
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override public void onShow(DialogInterface d) {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (!firstPin.equals(input.getText().toString())) { input.setText(""); input.setError("الرمزان غير متطابقين"); return; }
                        try { saveDeveloperPin(firstPin); dialog.dismiss(); Toast.makeText(MainActivity.this, "تم حفظ PIN المطوّر بشكل مستقل", Toast.LENGTH_LONG).show(); }
                        catch (Exception e) { Toast.makeText(MainActivity.this, "تعذر حفظ PIN المطوّر", Toast.LENGTH_LONG).show(); }
                    }
                });
            }
        });
        dialog.show();
    }


    // Auto-verifies the saved PIN length. Legacy PINs without a stored length are
    // checked as prefixes without clearing a partially entered code.
    private void enableAutoPinVerification(final EditText input, final AlertDialog dialog,
                                           final Runnable onSuccess, final String errorMessage, final boolean developerPin) {
        final Handler handler = new Handler(Looper.getMainLooper());
        final Runnable[] pending = new Runnable[1];
        final android.content.SharedPreferences prefs = getSharedPreferences(
            developerPin ? DEV_PIN_PREFS : LOCK_PREFS, MODE_PRIVATE);
        final int expectedLength = prefs.getInt(
            developerPin ? DEV_PIN_LENGTH : LOCK_PIN_LENGTH, 0);
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable editable) {
                if (pending[0] != null) handler.removeCallbacks(pending[0]);
                final String pin = editable.toString();
                if (expectedLength > 0 ? pin.length() != expectedLength : !pin.matches("[0-9]{6,12}")) return;
                if (expectedLength > 0 && pin.length() != expectedLength) return;
                pending[0] = new Runnable() {
                    @Override public void run() {
                        boolean valid = developerPin ? verifyDeveloperPin(pin) : verifyLocalPin(pin);
                        if (dialog.isShowing() && valid) {
                            dialog.dismiss();
                            onSuccess.run();
                        } else if (dialog.isShowing() && input.getText().toString().equals(pin)) {
                            if (expectedLength > 0 || pin.length() == 12) {
                                input.setError(errorMessage);
                                input.setText("");
                            }
                        }
                    }
                };
                handler.postDelayed(pending[0], 220);
            }
        });
    }


    private void showDeveloperPinGate() {
        if (!hasDeveloperPin()) {
            new AlertDialog.Builder(this).setTitle("PIN المطوّر غير مُعد")
                .setMessage("أنشئ PIN المطوّر أولاً من إعدادات الحماية.")
                .setPositiveButton("إعداد PIN", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) { showDeveloperPinSetup(); }
                }).setNegativeButton("إلغاء", null).show();
            return;
        }
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setTextSize(25);
        input.setLetterSpacing(0.28f);
        input.setGravity(android.view.Gravity.CENTER);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("●  ●  ●  ●");
        input.setPadding(24, 22, 24, 22);
        input.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF2878FF));
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(getSharedPreferences(DEV_PIN_PREFS, MODE_PRIVATE).getInt(DEV_PIN_LENGTH, 4))});
        final AlertDialog dialog = new AlertDialog.Builder(this).setTitle("🔐 دخول المطوّر")
            .setMessage("أدخل رمز PIN المحفوظ. سيتم التحقق تلقائياً عند اكتماله.")
            .setView(input).setNegativeButton("إلغاء", null).create();
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override public void onShow(DialogInterface d) {
                enableAutoPinVerification(input, dialog, new Runnable() {
                    @Override public void run() {
                        web.evaluateJavascript("window.NAKAA_TV_UI && window.NAKAA_TV_UI.showDeveloperPanel();", null);
                    }
                }, "PIN المطوّر غير صحيح", true);
                input.requestFocus();
                input.postDelayed(new Runnable() {
                    @Override public void run() {
                        android.view.inputmethod.InputMethodManager imm =
                            (android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
                        if (imm != null) imm.showSoftInput(input, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
                    }
                }, 180);
            }
        });
        dialog.show();
    }
    private void showChangePinDialog() {
        if (!hasLocalPin()) { showPinDialog(true); return; }
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("أدخل PIN الحالي");
        new AlertDialog.Builder(this)
            .setTitle("التحقق من PIN الحالي")
            .setView(input)
            .setPositiveButton("متابعة", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    if (verifyLocalPin(input.getText().toString())) {
                        showNewPinDialog();
                    } else {
                        Toast.makeText(MainActivity.this, "رمز PIN غير صحيح", Toast.LENGTH_LONG).show();
                    }
                }
            })
            .setNegativeButton("إلغاء", null)
            .show();
    }

    private void showNewPinDialog() {
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("رمز جديد: 3 أو 4 أرقام");
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(4)});
        new AlertDialog.Builder(this)
            .setTitle("تغيير رمز PIN")
            .setView(input)
            .setPositiveButton("حفظ", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    final String pin = input.getText().toString();
                    if (!pin.matches("[0-9]{3,4}")) {
                        Toast.makeText(MainActivity.this, "استعمل 3 أو 4 أرقام فقط", Toast.LENGTH_LONG).show();
                        return;
                    }
                    showPinConfirmation(pin);
                }
            })
            .setNegativeButton("إلغاء", null)
            .show();
    }

    @Override protected void onResume() {
        super.onResume();
        android.content.SharedPreferences lockPrefs = getSharedPreferences(LOCK_PREFS, MODE_PRIVATE);
        appUnlocked = !lockPrefs.getBoolean("pin_enabled", true)
            || lockPrefs.getBoolean(LOCK_SESSION, false);
        if (!appUnlocked && !lockDialogVisible) showAppLock();
        checkForWebUpdatesAutomatically();
    }

    @Override protected void onStop() {
        super.onStop();
    }

    private void showAppLock() {
        if (isFinishing()) return;
        if (!hasLocalPin()) { showPinDialog(true); return; }
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            lockDialogVisible = true;
            final AlertDialog gate = new AlertDialog.Builder(this)
                .setTitle("حماية التطبيق")
                .setMessage("افتح التطبيق بالبصمة أو أدخل رمز PIN.")
                .setPositiveButton("إدخال PIN", null)
                .setNegativeButton("البصمة", null)
                .setCancelable(false).create();
            gate.setOnShowListener(new DialogInterface.OnShowListener() {
                @Override public void onShow(DialogInterface d) {
                    gate.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            gate.dismiss(); lockDialogVisible = false; showPinDialog(false);
                        }
                    });
                    gate.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            gate.dismiss(); lockDialogVisible = false; showBiometricPrompt();
                        }
                    });
                }
            });
            gate.show();
        } else showPinDialog(false);
    }

    private boolean hasLocalPin() {
        android.content.SharedPreferences p = getSharedPreferences(LOCK_PREFS, MODE_PRIVATE);
        return p.contains(LOCK_HASH) && p.contains(LOCK_SALT);
    }

    private void showPinDialog(final boolean setup) {
        if (isFinishing()) return;
        lockDialogVisible = true;
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setTextSize(25);
        input.setLetterSpacing(0.28f);
        input.setGravity(android.view.Gravity.CENTER);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint(setup ? "●  ●  ●  ●" : "أدخل رمز PIN");
        input.setPadding(24, 22, 24, 22);
        input.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF2878FF));
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(setup ? 4 : getSharedPreferences(LOCK_PREFS, MODE_PRIVATE).getInt(LOCK_PIN_LENGTH, 12))});
        final AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle(setup ? "🔐 إنشاء رمز حماية" : "🔐 فتح التطبيق")
            .setMessage(setup ? "أنشئ رمزاً من 3 أو 4 أرقام." : "أدخل رمزك؛ سيتم فتح التطبيق تلقائياً عند اكتماله.")
            .setView(input).setCancelable(false)
            .setPositiveButton(setup ? "متابعة" : "فتح", setup ? null : null).create();
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override public void onShow(DialogInterface d) {
                if (!setup) {
                    enableAutoPinVerification(input, dialog, new Runnable() {
                        @Override public void run() {
                            appUnlocked = true;
                            getSharedPreferences(LOCK_PREFS, MODE_PRIVATE).edit()
                                .putBoolean("pin_enabled", true).putBoolean(LOCK_SESSION, true).commit();
                            lockDialogVisible = false;
                        }
                    }, "رمز PIN غير صحيح", false);
                }
                if (setup) {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            final String pin = input.getText().toString();
                            if (!pin.matches("[0-9]{3,4}")) { input.setError("استعمل 3 أو 4 أرقام فقط"); return; }
                            dialog.dismiss(); showPinConfirmation(pin);
                        }
                    });
                } else {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setVisibility(View.GONE);
                    input.requestFocus();
                    input.postDelayed(new Runnable() {
                        @Override public void run() {
                            android.view.inputmethod.InputMethodManager imm =
                                (android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
                            if (imm != null) imm.showSoftInput(input, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
                        }
                    }, 180);
                }
            }
        });
        dialog.show();
    }

    private void showPinConfirmation(final String firstPin) {
        lockDialogVisible = true;
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("أعد إدخال الرمز");
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(4)});
        input.setPadding(48, 24, 48, 24);
        final AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle("تأكيد رمز الحماية").setView(input).setCancelable(false)
            .setPositiveButton("حفظ", null).create();
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override public void onShow(DialogInterface d) {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (!firstPin.equals(input.getText().toString())) {
                            input.setText(""); input.setError("الرمزان غير متطابقين"); return;
                        }
                        try {
                            saveLocalPin(firstPin); appUnlocked = true;
                            getSharedPreferences(LOCK_PREFS, MODE_PRIVATE).edit()
                                .putBoolean("pin_enabled", true).putBoolean(LOCK_SESSION, true).commit();
                            lockDialogVisible = false;
                            dialog.dismiss();
                            Toast.makeText(MainActivity.this, "تم إعداد حماية التطبيق", Toast.LENGTH_LONG).show();
                        } catch (Exception e) {
                            Toast.makeText(MainActivity.this, "تعذر حفظ رمز الحماية", Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        });
        dialog.show();
    }

    private void saveLocalPin(String pin) throws Exception {
        byte[] salt = new byte[16]; new SecureRandom().nextBytes(salt);
        byte[] hash = derivePinHash(pin, salt);
        getSharedPreferences(LOCK_PREFS, MODE_PRIVATE).edit()
            .putString(LOCK_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(LOCK_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
            .putInt(LOCK_PIN_LENGTH, pin.length())
            .putBoolean("pin_enabled", true)
            .putBoolean(LOCK_SESSION, true).commit();
    }

    private boolean verifyLocalPin(String pin) {
        try {
            android.content.SharedPreferences p = getSharedPreferences(LOCK_PREFS, MODE_PRIVATE);
            byte[] salt = Base64.decode(p.getString(LOCK_SALT, ""), Base64.NO_WRAP);
            byte[] expected = Base64.decode(p.getString(LOCK_HASH, ""), Base64.NO_WRAP);
            return MessageDigest.isEqual(expected, derivePinHash(pin, salt));
        } catch (Exception e) { return false; }
    }

    private byte[] derivePinHash(String pin, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(pin.toCharArray(), salt, PIN_ITERATIONS, 256);
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).getEncoded();
    }

    private void showBiometricPrompt() {
        if (android.os.Build.VERSION.SDK_INT < 28) { showPinDialog(false); return; }
        try {
            lockDialogVisible = true;
            final Executor executor = new Executor() {
                @Override public void execute(Runnable command) {
                    new Handler(Looper.getMainLooper()).post(command);
                }
            };
            android.hardware.biometrics.BiometricPrompt prompt =
                new android.hardware.biometrics.BiometricPrompt.Builder(this)
                    .setTitle("فتح NAKAA MOHAMMED TV")
                    .setSubtitle("استخدم البصمة أو وسيلة القياس الحيوي المدعومة")
                    .setDescription("يمكنك دائماً الرجوع إلى رمز PIN.")
                    .setNegativeButton("استخدام PIN", executor, new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface dialog, int which) {
                            lockDialogVisible = false; showPinDialog(false);
                        }
                    }).build();
            prompt.authenticate(new CancellationSignal(), executor,
                new android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                    @Override public void onAuthenticationSucceeded(
                        android.hardware.biometrics.BiometricPrompt.AuthenticationResult result) {
                        appUnlocked = true;
                        getSharedPreferences(LOCK_PREFS, MODE_PRIVATE).edit()
                                .putBoolean("pin_enabled", true).putBoolean(LOCK_SESSION, true).commit();
                        lockDialogVisible = false;
                    }
                    @Override public void onAuthenticationError(int code, CharSequence message) {
                        lockDialogVisible = false;
                        if (!appUnlocked && !isFinishing()) showPinDialog(false);
                    }
                    @Override public void onAuthenticationFailed() {
                        Toast.makeText(MainActivity.this, "لم يتم التعرف، حاول مجدداً أو استخدم PIN", Toast.LENGTH_SHORT).show();
                    }
                });
        } catch (Exception e) { lockDialogVisible = false; showPinDialog(false); }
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


    private String getUpdateErrorMessage(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof UnknownHostException) {
                return "تعذر الوصول إلى خادم التحديث GitHub. تحقق من اتصال الهاتف أو جرّب شبكة أخرى.";
            }
            if (current instanceof SocketTimeoutException) {
                return "انتهت مهلة الاتصال بخادم التحديث. جرّب مرة أخرى بعد قليل.";
            }
            if (current instanceof SSLException) {
                return "تعذر إنشاء اتصال آمن بخادم التحديث. تحقق من تاريخ ووقت الهاتف ثم أعد المحاولة.";
            }
            String message = current.getMessage();
            if (message != null) {
                if (message.startsWith("Update server HTTP ")) {
                    return "رفض خادم التحديث الطلب (" + message.substring("Update server HTTP ".length()) + "). قد يكون رابط الملف غير متاح مؤقتاً.";
                }
                if (message.startsWith("Update integrity check failed:")) {
                    return "فشل التحقق من سلامة ملف التحديث: " + message.substring(message.indexOf(':') + 1).trim() + ". لم يتم تثبيته.";
                }
                if (message.startsWith("Missing update asset:")) {
                    return "ملف التحديث ناقص على الخادم: " + message.substring(message.indexOf(':') + 1).trim() + ".";
                }
                if (message.contains("Cannot replace") || message.contains("Cannot install")) {
                    return "تم الوصول إلى التحديث لكن تعذر حفظه داخل التطبيق. أعد تشغيل التطبيق وحاول مجدداً.";
                }
            }
            current = current.getCause();
        }
        String detail = error == null ? null : error.getMessage();
        return "حدث خطأ أثناء قراءة ملفات التحديث أو تثبيتها.\nالتفاصيل: " +
            (detail == null || detail.length() == 0 ? "غير متاحة" : detail) +
            "\nملفات التطبيق الحالية لم تُحذف.";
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
            byte[] data = downloadVerifiedAsset(item);
            String actual = gitBlobSha1(data);
            if (!actual.equalsIgnoreCase(item.getString("gitBlobSha1"))) {
                throw new Exception("Update integrity check failed: " + allowed[i] + " (expected " + item.getString("gitBlobSha1") + ", received " + actual + ")");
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

    private byte[] downloadVerifiedAsset(JSONObject item) throws Exception {
        String address = item.getString("url");
        if (address.startsWith("https://api.github.com/")) {
            byte[] response = download(address);
            JSONObject apiFile = new JSONObject(new String(response, "UTF-8"));
            if (!"base64".equalsIgnoreCase(apiFile.optString("encoding"))) {
                throw new Exception("Unsupported GitHub asset encoding: " + item.optString("name"));
            }
            String encoded = apiFile.optString("content", "").replaceAll("\\s", "");
            if (encoded.length() == 0) throw new Exception("Empty GitHub asset: " + item.optString("name"));
            return Base64.decode(encoded, Base64.DEFAULT);
        }
        return download(address);
    }

    private void replaceFile(File source, File target) throws Exception {
        if (target.exists() && !target.delete()) throw new Exception("Cannot replace " + target.getName());
        if (!source.renameTo(target)) throw new Exception("Cannot install " + target.getName());
    }

    private byte[] download(String address) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setUseCaches(false);
        connection.setConnectTimeout(12000);
        connection.setReadTimeout(20000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", "NAKAA-MOHAMMED-TV-Android");
        connection.setRequestProperty("Cache-Control", "no-cache, no-store, max-age=0");
        connection.setRequestProperty("Pragma", "no-cache");
        connection.setRequestProperty("Accept", address.startsWith("https://api.github.com/") ? "application/vnd.github+json" : "*/*");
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
        + "if(!candidates.length){if(/(^|\\.)youtube\\.com$/i.test(location.hostname)){var p=document.querySelector(\"#movie_player, ytd-player, #player-container\");if(!p)return;"
        + "[\"ytd-masthead\",\"#masthead-container\",\"#secondary\",\"#below\",\"#comments\",\"#chat\",\"#guide\",\"ytd-watch-metadata\",\"ytd-mini-guide-renderer\"].forEach(function(sel){[].slice.call(document.querySelectorAll(sel)).forEach(function(n){n.style.setProperty(\"display\",\"none\",\"important\");});});"
        + "var box=p.closest(\"#player-container-outer\")||p.closest(\"#player\")||p;document.documentElement.style.cssText=\"margin:0!important;padding:0!important;width:100%!important;height:100%!important;overflow:hidden!important;background:#000!important\";document.body.style.cssText=\"margin:0!important;padding:0!important;width:100%!important;height:100%!important;overflow:hidden!important;background:#000!important\";"
        + "box.style.setProperty(\"position\",\"fixed\",\"important\");box.style.setProperty(\"left\",\"0\",\"important\");box.style.setProperty(\"top\",\"0\",\"important\");box.style.setProperty(\"width\",\"100vw\",\"important\");box.style.setProperty(\"height\",\"100vh\",\"important\");box.style.setProperty(\"z-index\",\"2147483647\",\"important\");box.style.setProperty(\"background\",\"#000\",\"important\");}return;} candidates.sort(function(a,b){var x=a.getBoundingClientRect(),y=b.getBoundingClientRect();return (y.width*y.height)-(x.width*x.height);});"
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
            || value.equals("youtube-nocookie.com") || value.endsWith(".youtube-nocookie.com")
            || value.equals("shahid.mbc.net") || value.endsWith(".shahid.mbc.net")
            || value.equals("livescores.com") || value.endsWith(".livescores.com");
    }

    @android.webkit.JavascriptInterface
    public void openMatchCenter() {
        openOfficialStream("https://www.livescores.com/football/");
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


    public void openDirectMedia(final String mediaUrl) {
        java.util.ArrayList<String> urls = new java.util.ArrayList<>();
        urls.add(mediaUrl);
        openDirectMediaList(urls);
    }

    public void openDirectMediaList(final java.util.ArrayList<String> mediaUrls) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                try {
                    final java.util.ArrayList<MediaItem> items = new java.util.ArrayList<>();
                    for (String mediaUrl : mediaUrls) {
                        android.net.Uri uri = android.net.Uri.parse(mediaUrl);
                        if (!"https".equalsIgnoreCase(uri.getScheme()) && !"http".equalsIgnoreCase(uri.getScheme())) continue;
                        String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(java.util.Locale.ROOT);
                        String hint = (uri.getQueryParameter("format") + " " +
                            uri.getQueryParameter("type") + " " + uri.getQueryParameter("mime"))
                            .toLowerCase(java.util.Locale.ROOT);
                        String mime;
                        if (path.endsWith(".ts")) {
                            mime = MimeTypes.VIDEO_MP2T;
                        } else if (path.endsWith(".m3u8") || hint.contains("m3u8") ||
                            hint.contains("mpegurl") || hint.contains("hls")) {
                            mime = MimeTypes.APPLICATION_M3U8;
                        } else if (path.endsWith(".mpd") || hint.contains("dash") ||
                            hint.contains("application/dash+xml")) {
                            mime = MimeTypes.APPLICATION_MPD;
                        } else if (path.endsWith(".webm") || hint.contains("webm")) {
                            mime = MimeTypes.VIDEO_WEBM;
                        } else {
                            mime = MimeTypes.VIDEO_MP4;
                        }
                        items.add(new MediaItem.Builder().setUri(uri).setMimeType(mime).build());
                    }
                    if (items.isEmpty()) {
                        Toast.makeText(MainActivity.this, "لا توجد روابط بث صالحة.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    closeOfficialStream();
                    LinearLayout root = new LinearLayout(MainActivity.this);
                    root.setOrientation(LinearLayout.VERTICAL);
                    root.setBackgroundColor(Color.BLACK);
                    Button back = new Button(MainActivity.this);
                    back.setText("رجوع إلى القنوات");
                    back.setTextColor(Color.WHITE);
                    back.setBackgroundColor(Color.rgb(23, 56, 92));
                    back.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View view) { closeOfficialStream(); }
                    });
                    root.addView(back, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
                    directPlayerView = new PlayerView(MainActivity.this);
                    directPlayerView.setUseController(true);
                    directPlayerView.setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS);
                    root.addView(directPlayerView, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
                    setContentView(root);
                    directPlayer = new ExoPlayer.Builder(MainActivity.this).build();
                    directPlayerView.setPlayer(directPlayer);
                    directPlayer.addListener(new Player.Listener() {
                        @Override public void onPlayerError(PlaybackException error) {
                            int next = directPlayer.getCurrentMediaItemIndex() + 1;
                            if (next < items.size()) {
                                Toast.makeText(MainActivity.this,
                                    "تعطل المصدر؛ جارٍ تجربة المصدر الاحتياطي " + (next + 1) + " من " + items.size(),
                                    Toast.LENGTH_SHORT).show();
                                directPlayer.seekToDefaultPosition(next);
                                directPlayer.prepare();
                                directPlayer.play();
                            } else {
                                Toast.makeText(MainActivity.this,
                                    "تعذر تشغيل جميع المصادر المتاحة لهذه القناة.",
                                    Toast.LENGTH_LONG).show();
                            }
                        }
                    });
                    directPlayer.setMediaItems(items, 0, 0);
                    directPlayer.prepare();
                    directPlayer.play();
                } catch (Exception exception) {
                    Toast.makeText(MainActivity.this, "تعذر تشغيل رابط البث المباشر.", Toast.LENGTH_LONG).show();
                    closeOfficialStream();
                }
            }
        });
    }

    private void closeOfficialStream() {
        if (directPlayer != null) { directPlayer.release(); directPlayer = null; }
        if (directPlayerView != null) { directPlayerView.setPlayer(null); directPlayerView = null; }
        if (playbackWeb != null) {
            playbackWeb.stopLoading();
            playbackWeb.destroy();
            playbackWeb = null;
        }
        setContentView(web);
    }

    @Override public void onBackPressed() {
        if (directPlayer != null) {
            closeOfficialStream();
        } else if (playbackWeb != null) {
            if (playbackWeb.canGoBack()) playbackWeb.goBack();
            else closeOfficialStream();
        } else if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        if (directPlayer != null) { directPlayer.release(); directPlayer = null; }
        if (playbackWeb != null) { playbackWeb.destroy(); playbackWeb = null; }
        super.onDestroy();
    }
}
