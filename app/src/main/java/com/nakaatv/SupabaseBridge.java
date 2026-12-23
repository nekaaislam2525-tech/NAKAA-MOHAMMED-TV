package com.nakaatv;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.webkit.JavascriptInterface;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import android.util.Base64;

public class SupabaseBridge {
    private static final String PREFS = "nakaatv_supabase";
    private static final String ACCESS_TOKEN = "access_token";
    private static final String REFRESH_TOKEN = "refresh_token";
    private static final String USER_ID = "user_id";

    private final Context context;
    private final String supabaseUrl;
    private final String publishableKey;

    public SupabaseBridge(Context context, String supabaseUrl, String publishableKey) {
        this.context = context;
        this.supabaseUrl = normalizeUrl(supabaseUrl);
        this.publishableKey = publishableKey == null ? "" : publishableKey.trim();
    }

    @JavascriptInterface
    public String getStatus() {
        JSONObject result = new JSONObject();
        try {
            result.put("configured", isConfigured());
            result.put("authenticated", isConfigured() && getAccessToken().length() > 0);
            result.put("admin", isAdmin());
            if (!isConfigured()) {
                result.put("message", "لم يتم توفير إعداد Supabase بعد.");
            }
        } catch (Exception ignored) {
            return "{}";
        }
        return result.toString();
    }

    @JavascriptInterface
    public String signIn(String email, String password) {
        if (!isConfigured()) return error("لم يتم توفير إعداد Supabase.");
        try {
            JSONObject body = new JSONObject();
            body.put("email", email);
            body.put("password", password);
            return authRequest("/auth/v1/token?grant_type=password", body);
        } catch (Exception exception) {
            return error(exception.getMessage());
        }
    }

    @JavascriptInterface
    public String signUp(String email, String password, String displayName, String phone) {
        if (!isConfigured()) return error("لم يتم توفير إعداد Supabase.");
        try {
            JSONObject body = new JSONObject();
            body.put("email", email);
            body.put("password", password);
            JSONObject data = new JSONObject();
            data.put("display_name", displayName);
            data.put("phone", phone);
            body.put("data", data);
            return authRequest("/auth/v1/signup", body);
        } catch (Exception exception) {
            return error(exception.getMessage());
        }
    }

    @JavascriptInterface
    public String signOut() {
        getPrefs().edit()
            .remove(ACCESS_TOKEN)
            .remove(REFRESH_TOKEN)
            .remove(USER_ID)
            .apply();
        return success("signed_out");
    }

    @JavascriptInterface
    public String getCatalog() {
        if (!isConfigured()) return error("لم يتم توفير إعداد Supabase.");

        // Anonymous catalog reads are restricted by Supabase RLS policies.
        try {
            JSONObject result = new JSONObject();
            result.put("categories", getRows("tv_categories",
                "id,name_ar,name_fr,sort_order,active", "sort_order.asc"));
            result.put("channels", getRows("tv_channels",
                "id,category_id,name_ar,name_fr,logo_url,description_ar,is_free,active,sort_order",
                "sort_order.asc"));
            // Sources are protected by existing RLS and may be hidden from anonymous visitors.
            // Keep the public channel catalog available even when sources are not readable.
            try {
                result.put("sources", getRows("tv_channel_sources",
                    "id,channel_id,source_name,stream_url,quality,active", "quality.asc"));
            } catch (Exception sourcesRestricted) {
                result.put("sources", new JSONArray());
                result.put("sourcesRestricted", true);
            }
            result.put("plans", getRows("tv_plans",
                "code,name_ar,monthly_price_dzd,active,features", "code.asc"));
            result.put("ok", true);
            return result.toString();
        } catch (Exception exception) {
            return error(exception.getMessage());
        }
    }

    private String m3uAttribute(String line, String key) {
        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile(
            "(?:^|\\\\s)" + java.util.regex.Pattern.quote(key) + "=\\\"([^\\\"]*)\\\"",
            java.util.regex.Pattern.CASE_INSENSITIVE
        );
        java.util.regex.Matcher matcher = pattern.matcher(line);
        return matcher.find() ? matcher.group(1).trim() : "";
    }

    private String normalizeM3uQuality(String line) {
        String raw = m3uAttribute(line, "tvg-quality").toLowerCase(java.util.Locale.ROOT);
        if (raw.length() == 0) {
            java.util.regex.Matcher resolution = java.util.regex.Pattern
                .compile("(?:RESOLUTION=|\\\\b)(3840x2160|1920x1080|1280x720|854x480)", java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(line);
            if (resolution.find()) raw = resolution.group(1);
        }
        if (raw.contains("2160") || raw.contains("4k")) return "4k";
        if (raw.contains("1080") || raw.contains("full") || raw.contains("fhd")) return "full_hd";
        if (raw.contains("720") || raw.equals("hd")) return "hd";
        if (raw.contains("480") || raw.equals("sd")) return "sd";
        return "auto";
    }

    @JavascriptInterface
    public String loadPublicM3uCatalog() {
        final String cacheKey = "public_m3u_catalog_v1";
        final String timeKey = "public_m3u_catalog_time_v1";
        SharedPreferences prefs = getPrefs();
        String cached = prefs.getString(cacheKey, "");
        long lastLoaded = prefs.getLong(timeKey, 0L);
        if (cached.length() > 0 && System.currentTimeMillis() - lastLoaded < 6L * 60L * 60L * 1000L) {
            return cached;
        }

        String[] playlistUrls = {
            "https://iptv-org.github.io/iptv/languages/ara.m3u",
            "https://iptv-org.github.io/iptv/languages/fra.m3u",
            "https://iptv-org.github.io/iptv/categories/sports.m3u"
        };
        String[] defaultCategories = {"قنوات عربية", "قنوات فرنسية", "قنوات رياضية"};
        JSONArray entries = new JSONArray();
        java.util.HashSet<String> seen = new java.util.HashSet<>();

        for (int listIndex = 0; listIndex < playlistUrls.length && entries.length() < 600; listIndex++) {
            HttpURLConnection connection = null;
            try {
                URL playlist = new URL(playlistUrls[listIndex]);
                connection = (HttpURLConnection) playlist.openConnection();
                connection.setConnectTimeout(8000);
                connection.setReadTimeout(12000);
                connection.setInstanceFollowRedirects(true);
                connection.setRequestProperty("User-Agent", "NAKAA-TV-PRO/1.2.3");
                int status = connection.getResponseCode();
                if (status != 200 || !"https".equalsIgnoreCase(connection.getURL().getProtocol())) continue;

                String extInfo = "";
                int bytes = 0;
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null && entries.length() < 600) {
                        bytes += line.length();
                        if (bytes > 2 * 1024 * 1024) break;
                        line = line.trim();
                        if (line.startsWith("#EXTINF")) {
                            extInfo = line;
                        } else if (line.startsWith("https://") && extInfo.length() > 0) {
                            if (seen.add(line)) {
                                int comma = extInfo.lastIndexOf(',');
                                String name = comma >= 0 ? extInfo.substring(comma + 1).trim() : "قناة";
                                if (name.length() == 0) name = "قناة";
                                String category = m3uAttribute(extInfo, "group-title");
                                if (category.length() == 0) category = defaultCategories[listIndex];
                                JSONObject item = new JSONObject();
                                item.put("name", name.substring(0, Math.min(120, name.length())));
                                item.put("category", category.substring(0, Math.min(80, category.length())));
                                String logo = m3uAttribute(extInfo, "tvg-logo");
                                item.put("logo", logo.startsWith("https://") ? logo : "");
                                item.put("quality", normalizeM3uQuality(extInfo));
                                item.put("url", line);
                                entries.put(item);
                            }
                            extInfo = "";
                        } else if (line.length() > 0 && !line.startsWith("#")) {
                            extInfo = "";
                        }
                    }
                }
            } catch (Exception ignored) {
                // Keep channels from other public lists if one source is unavailable.
            } finally {
                if (connection != null) connection.disconnect();
            }
        }

        try {
            if (entries.length() > 0) {
                JSONObject result = new JSONObject();
                result.put("ok", true);
                result.put("channels", entries);
                result.put("count", entries.length());
                result.put("updatedAt", System.currentTimeMillis());
                String value = result.toString();
                prefs.edit().putString(cacheKey, value).putLong(timeKey, System.currentTimeMillis()).apply();
                return value;
            }
            if (cached.length() > 0) return cached;
            return error("لم تتوفر قوائم القنوات العامة حالياً. تحقق من الإنترنت ثم أعد المحاولة.");
        } catch (Exception exception) {
            return error(exception.getMessage());
        }
    }

    @JavascriptInterface
    public String loadPersonalM3u(String playlistUrl) {
        HttpURLConnection connection = null;
        try {
            android.net.Uri uri = android.net.Uri.parse(playlistUrl == null ? "" : playlistUrl.trim());
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) return error("رابط القائمة يجب أن يبدأ بـ HTTPS.");
            connection = (HttpURLConnection) new URL(uri.toString()).openConnection();
            connection.setConnectTimeout(12000); connection.setReadTimeout(20000); connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "NAKAA-MOHAMMED-TV-Android");
            int code = connection.getResponseCode();
            if (code != 200) return error("تعذر تحميل القائمة (HTTP " + code + ").");
            if (!"https".equalsIgnoreCase(connection.getURL().getProtocol())) return error("تم رفض تحويل القائمة إلى اتصال غير آمن.");
            JSONArray entries = new JSONArray(); String line, extInfo = "", channelName = ""; int bytes = 0;
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                while ((line = reader.readLine()) != null) {
                    bytes += line.length(); if (bytes > 2 * 1024 * 1024) throw new Exception("حجم القائمة أكبر من 2 ميغابايت.");
                    line = line.trim();
                    if (line.startsWith("#EXTINF")) { extInfo = line; int comma = line.lastIndexOf(','); channelName = comma >= 0 ? line.substring(comma + 1).trim() : "قناة"; if (channelName.length() == 0) channelName = "قناة"; }
                    else if (line.startsWith("https://") && channelName.length() > 0) {
                        android.net.Uri stream = android.net.Uri.parse(line); if (stream.getHost() == null) { channelName = ""; extInfo = ""; continue; }
                        JSONObject item = new JSONObject(); item.put("name", channelName.substring(0, Math.min(120, channelName.length())));
                        String category = m3uAttribute(extInfo, "group-title");
                        item.put("category", category.length() == 0 ? "عام" : category.substring(0, Math.min(80, category.length())));
                        item.put("logo", m3uAttribute(extInfo, "tvg-logo"));
                        item.put("quality", normalizeM3uQuality(extInfo)); item.put("url", line); entries.put(item); channelName = ""; extInfo = "";
                        if (entries.length() >= 300) break;
                    } else if (line.length() > 0 && !line.startsWith("#")) { channelName = ""; extInfo = ""; }
                }
            }
            if (entries.length() == 0) return error("لم نعثر على قنوات بروابط HTTPS صالحة.");
            String userId = getPrefs().getString(USER_ID, "");
            if (userId.length() == 0) return error("سجّل الدخول قبل حفظ قائمتك الشخصية.");
            getPrefs().edit().putString("personal_m3u_url_" + userId, uri.toString()).apply();
            JSONObject result = new JSONObject(); result.put("ok", true); result.put("channels", entries); result.put("count", entries.length()); return result.toString();
        } catch (Exception exception) { return error(exception.getMessage()); }
        finally { if (connection != null) connection.disconnect(); }
    }

    @JavascriptInterface
    public String getPersonalM3uUrl() {
        String userId = getPrefs().getString(USER_ID, "");
        if (userId.length() == 0) return "";
        return getPrefs().getString("personal_m3u_url_" + userId, "");
    }

    @JavascriptInterface
    public String clearPersonalM3uUrl() {
        String userId = getPrefs().getString(USER_ID, "");
        if (userId.length() == 0) return error("سجّل الدخول أولاً.");
        getPrefs().edit().remove("personal_m3u_url_" + userId).apply();
        return success("personal_list_cleared");
    }

    private static final String PERSONAL_CHANNELS_KEY = "personal_channels_encrypted_v1";
    private static final String KEYSTORE_ALIAS = "nakaa_tv_personal_channels_key";

    @JavascriptInterface
    public String savePersonalChannels(String channelsJson) {
        try {
            if (channelsJson == null || channelsJson.length() > 1500000) return error("قائمة الروابط كبيرة جداً.");
            JSONArray channels = new JSONArray(channelsJson);
            JSONArray safe = new JSONArray();
            for (int i = 0; i < channels.length() && safe.length() < 300; i++) {
                JSONObject item = channels.optJSONObject(i);
                if (item == null) continue;
                String stream = item.optString("url", "");
                android.net.Uri uri = android.net.Uri.parse(stream);
                String scheme = uri.getScheme();
                if (uri.getHost() == null || !("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))) continue;
                JSONObject row = new JSONObject();
                row.put("name", item.optString("name", "قناة"));
                row.put("category", item.optString("category", "عام"));
                row.put("logo", item.optString("logo", ""));
                row.put("quality", item.optString("quality", "auto"));
                row.put("url", stream);
                safe.put(row);
            }
            byte[] plain = safe.toString().getBytes(StandardCharsets.UTF_8);
            KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
            keyStore.load(null);
            SecretKey key;
            if (keyStore.containsAlias(KEYSTORE_ALIAS)) {
                key = (SecretKey) keyStore.getKey(KEYSTORE_ALIAS, null);
            } else {
                KeyGenerator generator = KeyGenerator.getInstance("AES", "AndroidKeyStore");
                android.security.keystore.KeyGenParameterSpec spec =
                    new android.security.keystore.KeyGenParameterSpec.Builder(KEYSTORE_ALIAS,
                        android.security.keystore.KeyProperties.PURPOSE_ENCRYPT | android.security.keystore.KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setRandomizedEncryptionRequired(true).build();
                generator.init(spec); key = generator.generateKey();
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key);
            byte[] encrypted = cipher.doFinal(plain);
            byte[] iv = cipher.getIV();
            byte[] packed = new byte[iv.length + encrypted.length];
            System.arraycopy(iv, 0, packed, 0, iv.length);
            System.arraycopy(encrypted, 0, packed, iv.length, encrypted.length);
            getPrefs().edit().putString(PERSONAL_CHANNELS_KEY, Base64.encodeToString(packed, Base64.NO_WRAP)).apply();
            return success("personal_channels_saved");
        } catch (Exception exception) { return error("تعذر حفظ الروابط المشفّرة: " + exception.getMessage()); }
    }

    @JavascriptInterface
    public String getPersonalChannels() {
        try {
            String packedText = getPrefs().getString(PERSONAL_CHANNELS_KEY, "");
            if (packedText.length() == 0) {
                JSONObject empty = new JSONObject(); empty.put("ok", true); empty.put("channels", new JSONArray()); return empty.toString();
            }
            byte[] packed = Base64.decode(packedText, Base64.DEFAULT);
            if (packed.length < 29) return error("بيانات الروابط المحفوظة غير صالحة.");
            byte[] iv = java.util.Arrays.copyOfRange(packed, 0, 12);
            byte[] encrypted = java.util.Arrays.copyOfRange(packed, 12, packed.length);
            KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore"); keyStore.load(null);
            SecretKey key = (SecretKey) keyStore.getKey(KEYSTORE_ALIAS, null);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
            JSONArray channels = new JSONArray(new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8));
            JSONObject result = new JSONObject(); result.put("ok", true); result.put("channels", channels); return result.toString();
        } catch (Exception exception) { return error("تعذر استعادة الروابط المحفوظة؛ أعد استيراد القائمة."); }
    }

    @JavascriptInterface
    public String clearPersonalChannels() {
        getPrefs().edit().remove(PERSONAL_CHANNELS_KEY).apply();
        return success("personal_channels_cleared");
    }

    @JavascriptInterface
    public String loadPersonalXtream(String server, String username, String password) {
        HttpURLConnection connection = null;
        try {
            String base = normalizeUrl(server);
            android.net.Uri baseUri = android.net.Uri.parse(base);
            String scheme = baseUri.getScheme();
            if (!( "https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme)) || baseUri.getHost() == null)
                return error("أدخل رابط Xtream صحيحاً يبدأ بـ http:// أو https://.");
            if (username == null || username.trim().length() == 0 || password == null || password.length() == 0)
                return error("أدخل اسم المستخدم وكلمة المرور.");
            String query = "/player_api.php?username=" + java.net.URLEncoder.encode(username.trim(), "UTF-8")
                + "&password=" + java.net.URLEncoder.encode(password, "UTF-8") + "&action=get_live_streams";
            connection = (HttpURLConnection) new URL(base + query).openConnection();
            connection.setConnectTimeout(15000); connection.setReadTimeout(30000); connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "VLC/3.0.20 LibVLC/3.0.20");
            connection.setRequestProperty("Accept", "application/json, text/plain, */*");
            int code = connection.getResponseCode();
            if (code != 200) {
                String detail = "";
                try { InputStream err = connection.getErrorStream(); if (err != null) detail = readResponse(err); } catch (Exception ignored) {}
                if (detail.length() > 160) detail = detail.substring(0,160);
                return error("خادم Xtream ردّ برمز HTTP " + code + (detail.length() > 0 ? ": " + detail : ""));
            }
            String finalScheme = connection.getURL().getProtocol();
            if (!"https".equalsIgnoreCase(finalScheme) && !"http".equalsIgnoreCase(finalScheme))
                return error("رفض التطبيق تحويل الاتصال إلى بروتوكول غير مدعوم.");
            if ("https".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(finalScheme))
                return error("رفض التطبيق التحويل من HTTPS إلى HTTP لحماية بيانات الدخول.");
            String response = readResponse(connection.getInputStream()).trim();
            if (response.length() == 0) return error("الخادم أعاد استجابة فارغة. تحقق من بيانات الاشتراك.");
            JSONArray raw;
            try { raw = new JSONArray(response); }
            catch (Exception notArray) {
                JSONObject object = new JSONObject(response);
                String message = object.optString("message", object.optString("error", ""));
                if (object.has("user_info") && object.optJSONObject("user_info") != null) {
                    JSONObject info = object.optJSONObject("user_info");
                    if (info.optInt("auth", 0) != 1) return error("رفض مزوّد Xtream بيانات الدخول أو أن الاشتراك منتهي.");
                }
                return error(message.length() > 0 ? "ردّ المزوّد: " + message : "ردّ المزوّد بصيغة غير متوقعة؛ تحقق من رابط الخادم وبيانات الدخول.");
            }
            JSONArray channels = new JSONArray();
            String safeUser = android.net.Uri.encode(username.trim());
            String safePass = android.net.Uri.encode(password);
            for (int i = 0; i < raw.length() && channels.length() < 300; i++) {
                JSONObject item = raw.optJSONObject(i); if (item == null) continue;
                String streamId = item.optString("stream_id", "");
                if (!streamId.matches("[0-9]+")) continue;
                String name = item.optString("name", "قناة");
                JSONObject channel = new JSONObject();
                channel.put("name", name.substring(0, Math.min(120, name.length())));
                channel.put("category", item.optString("category_name", "عام"));
                channel.put("logo", item.optString("stream_icon", ""));
                String ext = item.optString("container_extension", "m3u8").toLowerCase(java.util.Locale.ROOT);
                if (!ext.matches("m3u8|ts|mp4")) ext = "m3u8";
                channel.put("url", base + "/live/" + safeUser + "/" + safePass + "/" + streamId + "." + ext);
                channel.put("quality", "auto"); channels.put(channel);
            }
            if (channels.length() == 0) return error("تم الاتصال بالخادم لكن لم يُرجع قنوات مباشرة. قد تكون بيانات الدخول أو صلاحية Live TV غير صحيحة.");
            JSONObject result = new JSONObject(); result.put("ok", true); result.put("channels", channels);
            result.put("count", channels.length()); result.put("format", "provider_container_extension");
            return result.toString();
        } catch (java.net.UnknownHostException exception) {
            return error("تعذر العثور على عنوان خادم Xtream (DNS). تأكد من كتابة اسم النطاق والمنفذ كما أعطاك المزوّد، وجرّب شبكة أخرى. هذا الخطأ لا يعني أن كلمة المرور خاطئة.");
        } catch (java.net.SocketTimeoutException exception) {
            return error("انتهت مهلة الاتصال بخادم Xtream. قد يكون الخادم متوقفاً أو المنفذ مغلقاً؛ تحقق من رابط الخادم والمنفذ.");
        } catch (java.net.ConnectException exception) {
            return error("تعذر فتح اتصال بخادم Xtream. تحقق من المنفذ أو من أن الخادم يسمح بالاتصال من شبكتك.");
        } catch (Exception exception) {
            String message = exception.getMessage();
            return error(message == null ? "تعذر الاتصال بمزوّد Xtream. تحقق من الإنترنت ورابط الخادم." : "خطأ Xtream: " + message);
        } finally { if (connection != null) connection.disconnect(); }
    }
    @JavascriptInterface
    public String loadPersonalXtreamVod(String server, String username, String password) {
        try {
            String base=normalizeUrl(server); android.net.Uri uri=android.net.Uri.parse(base);
            if(uri.getHost()==null||!("http".equalsIgnoreCase(uri.getScheme())||"https".equalsIgnoreCase(uri.getScheme())))return error("رابط خادم Xtream غير صالح.");
            if(username==null||username.trim().isEmpty()||password==null||password.isEmpty())return error("أدخل بيانات الاشتراك.");
            String auth="username="+java.net.URLEncoder.encode(username.trim(),"UTF-8")+"&password="+java.net.URLEncoder.encode(password,"UTF-8");
            JSONArray movieRows=fetchXtreamArray(base+"/player_api.php?"+auth+"&action=get_vod_streams");
            JSONArray seriesRows=fetchXtreamArray(base+"/player_api.php?"+auth+"&action=get_series");
            JSONArray movies=new JSONArray(),series=new JSONArray();
            for(int i=0;i<movieRows.length()&&movies.length()<500;i++){JSONObject x=movieRows.optJSONObject(i);if(x==null)continue;String id=x.optString("stream_id","");if(!id.matches("[0-9]+"))continue;String ext=x.optString("container_extension","mp4").toLowerCase(java.util.Locale.ROOT);if(!ext.matches("mp4|mkv|avi|m3u8"))ext="mp4";movies.put(new JSONObject().put("id",id).put("name",x.optString("name","فيلم")).put("category",x.optString("category_name","أفلام")).put("logo",x.optString("stream_icon","")).put("extension",ext));}
            for(int i=0;i<seriesRows.length()&&series.length()<300;i++){JSONObject x=seriesRows.optJSONObject(i);if(x==null)continue;String id=x.optString("series_id",x.optString("id",""));if(!id.matches("[0-9]+"))continue;series.put(new JSONObject().put("id",id).put("name",x.optString("name","مسلسل")).put("category",x.optString("category_name","مسلسلات")).put("logo",x.optString("cover",x.optString("cover_big",""))));}
            return new JSONObject().put("ok",true).put("movies",movies).put("series",series).toString();
        }catch(Exception e){return error("تعذر تحميل محتوى Xtream: "+e.getMessage());}
    }

    @JavascriptInterface
    public String loadPersonalXtreamSeriesInfo(String server,String username,String password,String seriesId){
        try{
            if(seriesId==null||!seriesId.matches("[0-9]+"))return error("معرّف المسلسل غير صالح.");
            String base=normalizeUrl(server),auth="username="+java.net.URLEncoder.encode(username.trim(),"UTF-8")+"&password="+java.net.URLEncoder.encode(password,"UTF-8");
            URL url=new URL(base+"/player_api.php?"+auth+"&action=get_series_info&series_id="+seriesId);
            HttpURLConnection c=(HttpURLConnection)url.openConnection();c.setConnectTimeout(15000);c.setReadTimeout(25000);
            int code=c.getResponseCode();String body=readResponse(code>=400?c.getErrorStream():c.getInputStream());c.disconnect();
            if(code<200||code>=300)return error("تعذر تحميل الحلقات (HTTP "+code+").");
            JSONObject data=new JSONObject(body);JSONArray groups=data.optJSONArray("episodes"),out=new JSONArray();
            String u=android.net.Uri.encode(username.trim()),p=android.net.Uri.encode(password);
            if(groups!=null)for(int i=0;i<groups.length()&&out.length()<300;i++){Object value=groups.opt(i);JSONArray rows=value instanceof JSONArray?(JSONArray)value:new JSONArray().put(value);for(int k=0;k<rows.length()&&out.length()<300;k++){JSONObject ep=rows.optJSONObject(k);if(ep==null)continue;String id=ep.optString("id","");if(!id.matches("[0-9]+"))continue;String ext=ep.optString("container_extension","mp4").toLowerCase(java.util.Locale.ROOT);if(!ext.matches("mp4|mkv|avi|m3u8"))ext="mp4";out.put(new JSONObject().put("id",id).put("name",ep.optString("title",ep.optString("name","حلقة"))).put("url",base+"/series/"+u+"/"+p+"/"+id+"."+ext));}}
            return new JSONObject().put("ok",true).put("episodes",out).toString();
        }catch(Exception e){return error("تعذر جلب حلقات المسلسل: "+e.getMessage());}
    }

    @JavascriptInterface
    public String buildPersonalXtreamVodUrl(String server,String username,String password,String streamId,String extension,String type){
        try{
            if(streamId==null||!streamId.matches("[0-9]+"))return error("معرّف الفيلم غير صالح.");
            String base=normalizeUrl(server);android.net.Uri uri=android.net.Uri.parse(base);
            if(uri.getHost()==null||!("http".equalsIgnoreCase(uri.getScheme())||"https".equalsIgnoreCase(uri.getScheme())))return error("رابط الخادم غير صالح.");
            String ext=extension==null?"mp4":extension.toLowerCase(java.util.Locale.ROOT);if(!ext.matches("mp4|mkv|avi|m3u8"))ext="mp4";
            String url=base+"/movie/"+android.net.Uri.encode(username.trim())+"/"+android.net.Uri.encode(password)+"/"+streamId+"."+ext;
            return new JSONObject().put("ok",true).put("url",url).toString();
        }catch(Exception e){return error(e.getMessage());}
    }

    private JSONArray fetchXtreamArray(String address)throws Exception{
        HttpURLConnection c=(HttpURLConnection)new URL(address).openConnection();c.setConnectTimeout(15000);c.setReadTimeout(30000);c.setRequestProperty("Accept","application/json");
        int code=c.getResponseCode();String body=readResponse(code>=400?c.getErrorStream():c.getInputStream());c.disconnect();
        if(code<200||code>=300)throw new Exception("HTTP "+code);return new JSONArray(body);
    }

    @JavascriptInterface
    public String adminImportM3u(String playlistUrl, String defaultCategory) {
        if (!isAdmin()) return error("استيراد IPTV متاح للمسؤول فقط.");
        HttpURLConnection connection = null;
        try {
            android.net.Uri uri = android.net.Uri.parse(playlistUrl == null ? "" : playlistUrl.trim());
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
                return error("رابط القائمة يجب أن يكون HTTPS.");
            }
            connection = (HttpURLConnection) new URL(uri.toString()).openConnection();
            connection.setConnectTimeout(12000);
            connection.setReadTimeout(20000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "NAKAA-MOHAMMED-TV-IPTV");
            int code = connection.getResponseCode();
            if (code != 200) return error("تعذر تحميل قائمة IPTV (HTTP " + code + ").");
            if (!"https".equalsIgnoreCase(connection.getURL().getProtocol())) {
                return error("تم رفض تحويل القائمة إلى اتصال غير آمن.");
            }

            JSONArray entries = new JSONArray();
            String line;
            String extInfo = "";
            String channelName = "";
            int bytes = 0;
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                while ((line = reader.readLine()) != null) {
                    bytes += line.length();
                    if (bytes > 2 * 1024 * 1024) {
                        throw new Exception("حجم قائمة IPTV أكبر من 2 ميغابايت.");
                    }
                    line = line.trim();
                    if (line.startsWith("#EXTINF")) {
                        extInfo = line;
                        int comma = line.lastIndexOf(',');
                        channelName = comma >= 0 ? line.substring(comma + 1).trim() : "قناة IPTV";
                        if (channelName.length() == 0) channelName = "قناة IPTV";
                    } else if (line.startsWith("https://") && channelName.length() > 0) {
                        JSONObject item = new JSONObject();
                        item.put("name", channelName.substring(0, Math.min(120, channelName.length())));
                        String group = m3uAttribute(extInfo, "group-title");
                        if (group.length() == 0) group = (defaultCategory == null || defaultCategory.trim().length() == 0) ? "عام" : defaultCategory.trim();
                        item.put("category", group.substring(0, Math.min(80, group.length())));
                        String logo = m3uAttribute(extInfo, "tvg-logo");
                        if (logo.startsWith("https://") && android.net.Uri.parse(logo).getHost() != null) {
                            item.put("logo", logo.substring(0, Math.min(1000, logo.length())));
                        } else {
                            item.put("logo", "");
                        }
                        item.put("quality", normalizeM3uQuality(extInfo));
                        item.put("url", line);
                        entries.put(item);
                        channelName = "";
                        extInfo = "";
                        if (entries.length() >= 300) break;
                    } else if (line.length() > 0 && !line.startsWith("#")) {
                        channelName = "";
                        extInfo = "";
                    }
                }
            }
            if (entries.length() == 0) {
                return error("لم نعثر على روابط بث HTTPS صالحة في القائمة.");
            }

            java.util.HashMap<String, String> categoryIds = new java.util.HashMap<>();
            int imported = 0;
            int skipped = 0;
            int newCategories = 0;
            for (int i = 0; i < entries.length(); i++) {
                JSONObject item = entries.getJSONObject(i);
                String name = item.getString("name");
                String categoryName = item.optString("category", "عام");
                String categoryId = categoryIds.get(categoryName);
                if (categoryId == null) {
                    String encodedCategory = java.net.URLEncoder.encode(categoryName, "UTF-8");
                    JSONArray foundCategories = requestRows(
                        "/rest/v1/tv_categories?select=id&name_ar=eq." + encodedCategory + "&limit=1",
                        "GET", null
                    );
                    if (foundCategories.length() > 0) {
                        categoryId = foundCategories.getJSONObject(0).optString("id", "");
                    } else {
                        JSONObject newCategory = new JSONObject();
                        newCategory.put("name_ar", categoryName);
                        newCategory.put("sort_order", 9000 + newCategories);
                        newCategory.put("active", true);
                        JSONArray createdCategory = requestRows(
                            "/rest/v1/tv_categories", "POST", newCategory
                        );
                        if (createdCategory.length() > 0) {
                            categoryId = createdCategory.getJSONObject(0).optString("id", "");
                            newCategories++;
                        }
                    }
                    if (categoryId.length() > 0) categoryIds.put(categoryName, categoryId);
                }
                if (categoryId == null || categoryId.length() == 0) {
                    skipped++;
                    continue;
                }

                String encodedName = java.net.URLEncoder.encode(name, "UTF-8");
                JSONArray existing = requestRows(
                    "/rest/v1/tv_channels?select=id&name_ar=eq." + encodedName + "&limit=1",
                    "GET", null
                );
                String channelId = existing.length() > 0
                    ? existing.getJSONObject(0).optString("id", "") : "";
                if (channelId.length() == 0) {
                    JSONObject channel = new JSONObject();
                    channel.put("category_id", categoryId);
                    channel.put("name_ar", name);
                    channel.put("logo_url", item.optString("logo", ""));
                    channel.put("description_ar", "قناة مستوردة عبر قائمة IPTV");
                    channel.put("is_free", true);
                    channel.put("active", true);
                    channel.put("sort_order", 9999);
                    JSONArray created = requestRows("/rest/v1/tv_channels", "POST", channel);
                    if (created.length() > 0) {
                        channelId = created.getJSONObject(0).optString("id", "");
                    }
                } else if (item.optString("logo", "").length() > 0) {
                    JSONObject updateChannel = new JSONObject();
                    updateChannel.put("category_id", categoryId);
                    updateChannel.put("logo_url", item.optString("logo"));
                    requestRows(
                        "/rest/v1/tv_channels?id=eq." + java.net.URLEncoder.encode(channelId, "UTF-8"),
                        "PATCH", updateChannel
                    );
                }
                if (channelId.length() == 0) {
                    skipped++;
                    continue;
                }

                String streamUrl = item.getString("url");
                String encodedChannel = java.net.URLEncoder.encode(channelId, "UTF-8");
                String encodedSourceName = java.net.URLEncoder.encode("IPTV - M3U", "UTF-8");
                JSONArray managedSources = requestRows(
                    "/rest/v1/tv_channel_sources?select=id,stream_url&channel_id=eq."
                        + encodedChannel + "&source_name=eq." + encodedSourceName + "&limit=1",
                    "GET", null
                );
                JSONObject source = new JSONObject();
                source.put("channel_id", channelId);
                source.put("source_name", "IPTV - M3U");
                source.put("stream_url", streamUrl);
                source.put("quality", item.optString("quality", "auto"));
                source.put("active", true);
                if (managedSources.length() > 0) {
                    String sourceId = managedSources.getJSONObject(0).optString("id", "");
                    String oldUrl = managedSources.getJSONObject(0).optString("stream_url", "");
                    if (sourceId.length() > 0 && !streamUrl.equals(oldUrl)) {
                        JSONArray updated = requestRows(
                            "/rest/v1/tv_channel_sources?id=eq."
                                + java.net.URLEncoder.encode(sourceId, "UTF-8"),
                            "PATCH", source
                        );
                        if (updated.length() > 0) imported++;
                        else skipped++;
                    } else {
                        skipped++;
                    }
                } else {
                    JSONArray added = requestRows("/rest/v1/tv_channel_sources", "POST", source);
                    if (added.length() > 0) imported++;
                    else skipped++;
                }
            }

            JSONObject result = new JSONObject();
            result.put("ok", true);
            result.put("imported", imported);
            result.put("skipped", skipped);
            result.put("categories_created", newCategories);
            return result.toString();
        } catch (Exception exception) {
            return error(exception.getMessage() == null
                ? "تعذر استيراد قائمة IPTV." : exception.getMessage());
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

        @JavascriptInterface
    public String getPersonalAd() {
        if (!isConfigured()) return error("إعداد الاتصال غير مكتمل.");
        try {
            JSONArray rows = requestRows(
                "/rest/v1/tv_personal_ads?select=id,title,body,image_url,target_url,active,updated_at&id=eq.main&limit=1",
                "GET", null
            );
            JSONObject result = new JSONObject();
            result.put("ok", true);
            result.put("ad", rows.length() > 0 ? rows.getJSONObject(0) : JSONObject.NULL);
            return result.toString();
        } catch (Exception exception) {
            return error(exception.getMessage());
        }
    }

    @JavascriptInterface
    public String adminSavePersonalAd(String title, String body, String imageUrl, String targetUrl, boolean active) {
        if (!isAdmin()) return error("إدارة الإعلان متاحة للمسؤول فقط.");
        try {
            String safeImage = validateAdUrl(imageUrl);
            String safeTarget = validateAdUrl(targetUrl);
            JSONObject payload = new JSONObject();
            payload.put("title", title == null ? "" : title.trim());
            payload.put("body", body == null ? "" : body.trim());
            payload.put("image_url", safeImage.length() == 0 ? JSONObject.NULL : safeImage);
            payload.put("target_url", safeTarget.length() == 0 ? JSONObject.NULL : safeTarget);
            payload.put("active", active);
            payload.put("updated_at", utcNow());
            JSONArray rows = requestRows(
                "/rest/v1/tv_personal_ads?id=eq.main",
                "PATCH", payload
            );
            if (rows.length() == 0) return error("لم يتم حفظ الإعلان. تحقق من صلاحيات المسؤول.");
            JSONObject result = new JSONObject();
            result.put("ok", true);
            result.put("ad", rows.getJSONObject(0));
            return result.toString();
        } catch (Exception exception) {
            return error(exception.getMessage());
        }
    }

    private String validateAdUrl(String value) throws Exception {
        String clean = value == null ? "" : value.trim();
        if (clean.length() == 0) return "";
        android.net.Uri uri = android.net.Uri.parse(clean);
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
            throw new Exception("يجب أن يبدأ رابط الإعلان بـ HTTPS.");
        }
        return clean;
    }

    private boolean isDirectMediaUri(android.net.Uri uri) {
        if (uri == null || uri.getHost() == null ||
            !("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))) return false;
        String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(java.util.Locale.ROOT);
        String hint = (uri.getQueryParameter("format") + " " +
            uri.getQueryParameter("type") + " " + uri.getQueryParameter("mime"))
            .toLowerCase(java.util.Locale.ROOT);
        return path.matches("(?s).*\\.(m3u8|mpd|mp4|webm)$") ||
            hint.contains("m3u8") || hint.contains("mpegurl") || hint.contains("hls") ||
            hint.contains("dash") || hint.contains("application/dash+xml") || hint.contains("mp4") ||
            hint.contains("webm") || hint.contains("video/");
    }

    @JavascriptInterface
    public String openStreams(String streamsJson) {
        if (streamsJson == null) return error("قائمة مصادر البث غير صالحة.");
        try {
            JSONArray input = new JSONArray(streamsJson);
            java.util.ArrayList<String> urls = new java.util.ArrayList<>();
            for (int i = 0; i < input.length() && urls.size() < 12; i++) {
                String value = input.optString(i, "").trim();
                android.net.Uri uri = android.net.Uri.parse(value);
                if (isDirectMediaUri(uri)) {
                    if (!urls.contains(value)) urls.add(value);
                }
            }
            if (urls.isEmpty()) return error("لا توجد روابط فيديو مباشرة صالحة.");
            if (!(context instanceof MainActivity)) return error("مشغل الفيديو غير متاح.");
            ((MainActivity) context).openDirectMediaList(urls);
            return success("native_player_opened");
        } catch (Exception exception) {
            return error("تعذر تجهيز مصادر البث الاحتياطية.");
        }
    }

    @JavascriptInterface
    public String openStream(String streamUrl) {
        if (streamUrl == null) return error("رابط البث غير صالح.");
        try {
            android.net.Uri uri = android.net.Uri.parse(streamUrl.trim());
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase();
            boolean official = "https".equalsIgnoreCase(uri.getScheme()) &&
                (host.equals("aljazeera.com") || host.endsWith(".aljazeera.com") ||
                 host.equals("euronews.com") || host.endsWith(".euronews.com") ||
                 host.equals("nhk.or.jp") || host.endsWith(".nhk.or.jp") ||
                 host.equals("bein.com") || host.endsWith(".bein.com") ||
                 host.equals("bein.net") || host.endsWith(".bein.net") ||
                 host.equals("entv.dz") || host.endsWith(".entv.dz") ||
                 host.equals("ennaharonline.com") || host.endsWith(".ennaharonline.com") ||
                 host.equals("echoroukonline.com") || host.endsWith(".echoroukonline.com") ||
                 host.equals("player.dzsecurity.net") ||
                 host.equals("youtube.com") || host.endsWith(".youtube.com") ||
                 host.equals("youtube-nocookie.com") || host.endsWith(".youtube-nocookie.com") ||
                  host.equals("shahid.mbc.net") || host.endsWith(".shahid.mbc.net"));
            boolean directMedia = isDirectMediaUri(uri);
            if (directMedia) {
                if (!(context instanceof MainActivity)) return error("مشغل الفيديو غير متاح.");
                ((MainActivity) context).openDirectMedia(uri.toString());
                return success("native_player_opened");
            }
            if (!official) return error("هذا المصدر ليس ضمن قائمة المواقع الرسمية المعتمدة.");
            if (host.equals("bein.com") || host.endsWith(".bein.com") ||
                host.equals("bein.net") || host.endsWith(".bein.net")) {
                // beIN CONNECT uses protected playback; use its official Android app instead of
                // embedding its website in a WebView that may only show the site shell.
                Intent launch = context.getPackageManager().getLaunchIntentForPackage("ptv.bein.mena");
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    context.startActivity(launch);
                    return success("bein_official_app_opened");
                }
                if (context instanceof MainActivity) {
                    ((MainActivity) context).openOfficialStream(uri.toString());
                    return success("bein_official_webview_fallback");
                }
                return error("مشغل القناة داخل التطبيق غير متاح.");
            }
            if (!(context instanceof MainActivity)) return error("مشغل البث داخل التطبيق غير متاح.");
            final String safeUrl = uri.toString();
            ((MainActivity) context).openOfficialStream(safeUrl);
            return success("in_app_player_opened");
        } catch (Exception exception) {
            return error("تعذر فتح صفحة البث الرسمية.");
        }
    }

    @JavascriptInterface
    public String getAccount() {
        if (!isConfigured()) return error("لم يتم توفير إعداد Supabase.");
        if (getAccessToken().length() == 0) return error("يلزم تسجيل الدخول.");

        try {
            String userId = getPrefs().getString(USER_ID, "");
            JSONObject payload = new JSONObject();
            payload.put("ok", true);
            payload.put("profile", getProfile(userId));
            payload.put("subscriptions", getSubscriptions(userId));
            payload.put("payments", getPayments(userId));
            payload.put("history", getWatchHistory(userId));
            payload.put("historyAvailable", true);
            payload.put("authenticated", getAccessToken().length() > 0);
            return payload.toString();
        } catch (Exception exception) {
            return error(exception.getMessage());
        }
    }

    @JavascriptInterface
    public String requestSubscription(String planCode) {
        if (!isConfigured()) return error("إعداد الاتصال غير مكتمل.");
        String userId = getPrefs().getString(USER_ID, "");
        if (getAccessToken().length() == 0 || userId.length() == 0) {
            return error("سجّل الدخول أولاً قبل طلب الاشتراك.");
        }
        if (planCode == null || !(planCode.equals("free") || planCode.equals("pro"))) {
            return error("الخطة المطلوبة غير معروفة.");
        }
        try {
            String encodedPlan = java.net.URLEncoder.encode(planCode, "UTF-8");
            JSONArray planRows = requestRows(
                "/rest/v1/tv_plans?select=code,monthly_price_dzd,active&code=eq."
                    + encodedPlan + "&active=eq.true",
                "GET", null
            );
            if (planRows.length() == 0) return error("هذه الخطة غير متاحة حالياً.");
            int amount = planRows.getJSONObject(0).optInt("monthly_price_dzd", -1);
            if (amount < 0) return error("سعر الخطة غير صالح.");

            String userFilter = java.net.URLEncoder.encode(userId, "UTF-8");
            JSONArray pending = requestRows(
                "/rest/v1/tv_subscriptions?select=id,plan_code,status,created_at"
                    + "&user_id=eq." + userFilter
                    + "&plan_code=eq." + encodedPlan
                    + "&status=eq.pending&order=created_at.asc&limit=100",
                "GET", null
            );
            String subscriptionId;
            if (pending.length() > 0) {
                // Keep the oldest pending request and close accidental duplicates.
                subscriptionId = pending.getJSONObject(0).optString("id", "");
                for (int i = 1; i < pending.length(); i++) {
                    String duplicateId = pending.getJSONObject(i).optString("id", "");
                    if (isUuid(duplicateId)) {
                        JSONObject duplicateStatus = new JSONObject();
                        duplicateStatus.put("status", "cancelled");
                        requestRows("/rest/v1/tv_subscriptions?id=eq."
                            + java.net.URLEncoder.encode(duplicateId, "UTF-8"),
                            "PATCH", duplicateStatus);
                    }
                }
            } else {
                JSONObject body = new JSONObject();
                body.put("user_id", userId);
                body.put("plan_code", planCode);
                body.put("status", "pending");
                JSONArray created = requestRows("/rest/v1/tv_subscriptions", "POST", body);
                if (created.length() == 0) return error("لم يتم إنشاء طلب الاشتراك.");
                subscriptionId = created.getJSONObject(0).optString("id", "");
            }
            JSONObject result = new JSONObject();
            result.put("ok", subscriptionId.length() > 0);
            result.put("subscription_id", subscriptionId);
            result.put("plan_code", planCode);
            result.put("amount_dzd", amount);
            result.put("state", "pending");
            return result.toString();
        } catch (Exception exception) {
            return error(exception.getMessage());
        }
    }

    @JavascriptInterface
    public String submitPayment(String subscriptionId, String method, String reference) {
        if (!isConfigured()) return error("إعداد الاتصال غير مكتمل.");
        String userId = getPrefs().getString(USER_ID, "");
        if (getAccessToken().length() == 0 || userId.length() == 0) {
            return error("سجّل الدخول أولاً.");
        }
        if (subscriptionId == null || subscriptionId.trim().length() == 0) {
            return error("طلب الاشتراك غير صالح.");
        }
        if (method == null || !(
            method.equals("baridimob") || method.equals("ccp")
                || method.equals("cash") || method.equals("other")
        )) {
            return error("طريقة الدفع غير معتمدة.");
        }
        String cleanReference = reference == null ? "" : reference.trim();
        if ((method.equals("baridimob") || method.equals("ccp")) && cleanReference.length() == 0) {
            return error("أدخل رقم أو مرجع عملية الدفع.");
        }
        try {
            String userFilter = java.net.URLEncoder.encode(userId, "UTF-8");
            String subFilter = java.net.URLEncoder.encode(subscriptionId.trim(), "UTF-8");
            JSONArray subscriptions = requestRows(
                "/rest/v1/tv_subscriptions?select=id,plan_code,status"
                    + "&id=eq." + subFilter
                    + "&user_id=eq." + userFilter
                    + "&status=eq.pending&limit=1",
                "GET", null
            );
            if (subscriptions.length() == 0) {
                return error("لم يتم العثور على طلب اشتراك معلّق لهذا الحساب.");
            }
            JSONArray existing = requestRows(
                "/rest/v1/tv_payments?select=id,status"
                    + "&subscription_id=eq." + subFilter
                    + "&user_id=eq." + userFilter
                    + "&status=eq.pending&limit=1",
                "GET", null
            );
            if (existing.length() > 0) {
                JSONObject result = new JSONObject();
                result.put("ok", true);
                result.put("state", "already_pending");
                result.put("payment_id", existing.getJSONObject(0).optString("id", ""));
                return result.toString();
            }
            String planCode = subscriptions.getJSONObject(0).optString("plan_code", "");
            String encodedPlan = java.net.URLEncoder.encode(planCode, "UTF-8");
            JSONArray plans = requestRows(
                "/rest/v1/tv_plans?select=monthly_price_dzd&code=eq."
                    + encodedPlan + "&active=eq.true",
                "GET", null
            );
            if (plans.length() == 0) return error("تعذر التحقق من سعر الاشتراك.");
            int amount = plans.getJSONObject(0).optInt("monthly_price_dzd", 0);
            if (amount <= 0) return error("هذه الخطة لا تحتاج إلى دفع.");

            JSONObject body = new JSONObject();
            body.put("user_id", userId);
            body.put("subscription_id", subscriptionId.trim());
            body.put("amount_dzd", amount);
            body.put("method", method);
            body.put("reference", cleanReference.length() == 0 ? JSONObject.NULL : cleanReference);
            body.put("status", "pending");
            JSONArray created = requestRows("/rest/v1/tv_payments", "POST", body);
            if (created.length() == 0) return error("لم يتم تسجيل طلب الدفع.");
            JSONObject result = new JSONObject();
            result.put("ok", true);
            result.put("state", "pending");
            result.put("payment_id", created.getJSONObject(0).optString("id", ""));
            return result.toString();
        } catch (Exception exception) {
            return error(exception.getMessage());
        }
    }

    @JavascriptInterface
    public String getAdminData() {
        if (!isAdmin()) return error("هذه الصفحة مخصصة للمسؤول فقط.");
        try {
            JSONObject result = new JSONObject();
            JSONArray subscriptions = requestRows(
                "/rest/v1/tv_subscriptions?select=id,user_id,plan_code,status,starts_at,ends_at,created_at&order=created_at.desc&limit=200",
                "GET", null);
            JSONArray payments = requestRows(
                "/rest/v1/tv_payments?select=id,user_id,subscription_id,amount_dzd,method,reference,status,created_at&order=created_at.desc&limit=200",
                "GET", null);
            JSONArray profiles = requestRows(
                "/rest/v1/tv_profiles?select=user_id,display_name,phone&limit=1000",
                "GET", null);
            java.util.HashMap<String, JSONObject> profileByUser = new java.util.HashMap<>();
            for (int i = 0; i < profiles.length(); i++) {
                JSONObject profile = profiles.getJSONObject(i);
                profileByUser.put(profile.optString("user_id", ""), profile);
            }
            for (int i = 0; i < subscriptions.length(); i++) {
                JSONObject row = subscriptions.getJSONObject(i);
                JSONObject profile = profileByUser.get(row.optString("user_id", ""));
                row.put("display_name", profile == null ? "" : profile.optString("display_name", ""));
                row.put("phone", profile == null ? "" : profile.optString("phone", ""));
            }
            for (int i = 0; i < payments.length(); i++) {
                JSONObject row = payments.getJSONObject(i);
                JSONObject profile = profileByUser.get(row.optString("user_id", ""));
                row.put("display_name", profile == null ? "" : profile.optString("display_name", ""));
                row.put("phone", profile == null ? "" : profile.optString("phone", ""));
            }
            result.put("customers", profiles);
            result.put("subscriptions", subscriptions);
            result.put("payments", payments);
            result.put("ok", true);
            return result.toString();
        } catch (Exception exception) { return error(exception.getMessage()); }
    }

    @JavascriptInterface
    public String adminCreateSubscription(String userId, String planCode, int days) {
        if (!isAdmin()) return error("هذه العملية للمسؤول فقط.");
        if (userId == null || !userId.matches("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))
            return error("أدخل معرّف حساب صحيحاً لمستخدم مسجل.");
        if (planCode == null || !(planCode.equals("free") || planCode.equals("pro")))
            return error("الخطة غير معروفة.");
        if (days < 1 || days > 3650) return error("مدة الاشتراك يجب أن تكون بين يوم و3650 يوماً.");
        try {
            String start = utcNow();
            String end = utcAfterDays(days);
            JSONObject body = new JSONObject();
            body.put("user_id", userId);
            body.put("plan_code", planCode);
            body.put("status", "active");
            body.put("starts_at", start);
            body.put("ends_at", end);
            JSONArray created = requestRows("/rest/v1/tv_subscriptions", "POST", body);
            if (created.length() == 0) return error("لم يتم إنشاء الاشتراك.");
            return new JSONObject().put("ok", true).put("id", created.getJSONObject(0).optString("id","")).toString();
        } catch (Exception exception) { return error(exception.getMessage()); }
    }

    @JavascriptInterface
    public String adminReviewSubscription(String subscriptionId, String action, int days) {
        if (!isAdmin()) return error("هذه العملية للمسؤول فقط.");
        if (!isUuid(subscriptionId)) return error("معرّف الاشتراك غير صالح.");
        if (action == null || !(action.equals("activate") || action.equals("reject")))
            return error("الإجراء غير معروف.");
        try {
            JSONObject body = new JSONObject();
            if (action.equals("reject")) {
                body.put("status", "rejected");
            } else {
                if (days < 1 || days > 3650) return error("مدة الاشتراك غير صالحة.");
                body.put("status", "active");
                body.put("starts_at", utcNow());
                body.put("ends_at", utcAfterDays(days));
            }
            JSONArray updated = requestRows(
                "/rest/v1/tv_subscriptions?id=eq." + java.net.URLEncoder.encode(subscriptionId, "UTF-8"),
                "PATCH", body);
            if (updated.length() == 0) return error("لم يتغير الاشتراك. تحقق من الصلاحيات أو حالته.");
            return success("subscription_updated");
        } catch (Exception exception) { return error(exception.getMessage()); }
    }

    @JavascriptInterface
    public String adminReviewPayment(String paymentId, String action) {
        if (!isAdmin()) return error("هذه العملية للمسؤول فقط.");
        if (!isUuid(paymentId)) return error("معرّف الدفع غير صالح.");
        if (action == null || !(action.equals("confirm") || action.equals("reject")))
            return error("الإجراء غير معروف.");
        try {
            JSONObject body = new JSONObject();
            body.put("status", action.equals("confirm") ? "confirmed" : "rejected");
            body.put("reviewed_at", utcNow());
            JSONArray updated = requestRows(
                "/rest/v1/tv_payments?id=eq." + java.net.URLEncoder.encode(paymentId, "UTF-8"),
                "PATCH", body);
            if (updated.length() == 0) return error("لم يتغير طلب الدفع.");
            return success("payment_updated");
        } catch (Exception exception) { return error(exception.getMessage()); }
    }

    private boolean isAdmin() {
        String token = getAccessToken();
        if (token.length() == 0) return false;
        try {
            String[] parts = token.split("\\.");
            if (parts.length != 3) return false;
            byte[] decoded = android.util.Base64.decode(parts[1],
                android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP | android.util.Base64.NO_PADDING);
            JSONObject claims = new JSONObject(new String(decoded, StandardCharsets.UTF_8));
            JSONObject metadata = claims.optJSONObject("app_metadata");
            return metadata != null && "admin".equals(metadata.optString("role", ""));
        } catch (Exception ignored) { return false; }
    }

    private boolean isUuid(String value) {
        return value != null && value.matches("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    }

    private String utcNow() {
        java.text.SimpleDateFormat format = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US);
        format.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return format.format(new java.util.Date());
    }

    private String utcAfterDays(int days) {
        java.util.Calendar calendar = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
        calendar.add(java.util.Calendar.DAY_OF_YEAR, days);
        java.text.SimpleDateFormat format = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US);
        format.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return format.format(calendar.getTime());
    }

    private JSONArray requestRows(String path, String method, JSONObject body) throws Exception {
        HttpURLConnection connection = openJsonConnection(path, method);
        if (body != null) {
            connection.setDoOutput(true);
            connection.setRequestProperty("Prefer", "return=representation");
            writeBody(connection, body.toString());
        } else {
            connection.setDoOutput(false);
        }
        int status = connection.getResponseCode();
        String response = readResponse(status >= 400
            ? connection.getErrorStream()
            : connection.getInputStream());
        connection.disconnect();
        if (status < 200 || status >= 300) {
            throw new Exception("تعذر إتمام الطلب (HTTP " + status + "): " + response);
        }
        return new JSONArray(response);
    }

    private boolean isConfigured() {
        return supabaseUrl.startsWith("https://") && publishableKey.length() > 0;
    }

    private String normalizeUrl(String value) {
        if (value == null) return "";
        String result = value.trim();
        while (result.endsWith("/")) result = result.substring(0, result.length() - 1);
        return result;
    }

    private SharedPreferences getPrefs() {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private String getAccessToken() {
        return getPrefs().getString(ACCESS_TOKEN, "");
    }

    private String authRequest(String path, JSONObject body) throws Exception {
        HttpURLConnection connection = openJsonConnection(path, "POST");
        connection.setDoOutput(true);
        writeBody(connection, body.toString());

        int status = connection.getResponseCode();
        String response = readResponse(status >= 400
            ? connection.getErrorStream()
            : connection.getInputStream());
        connection.disconnect();

        if (status < 200 || status >= 300) {
            return error(response);
        }

        JSONObject auth = new JSONObject(response);
        String accessToken = auth.optString("access_token", "");
        String refreshToken = auth.optString("refresh_token", "");
        String userId = "";
        JSONObject user = auth.optJSONObject("user");
        if (user != null) userId = user.optString("id", "");
        if (accessToken.length() == 0) {
            return error("لم تُعد الخدمة جلسة مصادقة.");
        }
        getPrefs().edit()
            .putString(ACCESS_TOKEN, accessToken)
            .putString(REFRESH_TOKEN, refreshToken)
            .putString(USER_ID, userId)
            .apply();
        return success("authenticated");
    }

    private JSONArray getRows(String table, String columns, String order) throws Exception {
        String path = "/rest/v1/" + table + "?select="
            + java.net.URLEncoder.encode(columns, "UTF-8")
            + "&active=eq.true&order="
            + java.net.URLEncoder.encode(order, "UTF-8");
        HttpURLConnection connection = openJsonConnection(path, "GET");
        connection.setDoOutput(false);

        int status = connection.getResponseCode();
        String response = readResponse(status >= 400
            ? connection.getErrorStream()
            : connection.getInputStream());
        connection.disconnect();

        if (status < 200 || status >= 300) {
            throw new Exception("تعذر تحميل " + table + " (HTTP " + status + ").");
        }
        return new JSONArray(response);
    }

    private JSONObject getProfile(String userId) throws Exception {
        if (userId.length() == 0) return new JSONObject();
        JSONArray rows = getUserRows(
            "tv_profiles",
            "user_id,display_name,phone",
            userId
        );
        if (rows.length() > 0) return rows.getJSONObject(0);

        // Backfill the signed-in user's own profile from Auth metadata.
        HttpURLConnection authConnection = openJsonConnection("/auth/v1/user", "GET");
        authConnection.setDoOutput(false);
        int authStatus = authConnection.getResponseCode();
        String authResponse = readResponse(authStatus >= 400
            ? authConnection.getErrorStream() : authConnection.getInputStream());
        authConnection.disconnect();
        if (authStatus < 200 || authStatus >= 300) return new JSONObject();

        JSONObject authUser = new JSONObject(authResponse);
        JSONObject metadata = authUser.optJSONObject("user_metadata");
        if (metadata == null) metadata = new JSONObject();
        String displayName = metadata.optString("display_name", "").trim();
        String phone = metadata.optString("phone", "").trim();
        if (displayName.length() == 0 && phone.length() == 0) return new JSONObject();

        JSONObject profileBody = new JSONObject();
        profileBody.put("user_id", userId);
        profileBody.put("display_name", displayName);
        profileBody.put("phone", phone);
        JSONArray created = requestRows("/rest/v1/tv_profiles", "POST", profileBody);
        return created.length() > 0 ? created.getJSONObject(0) : profileBody;
    }

    private JSONArray getPayments(String userId) throws Exception {
        if (userId.length() == 0) return new JSONArray();
        return getUserRows(
            "tv_payments",
            "id,subscription_id,amount_dzd,method,reference,status,created_at",
            userId
        );
    }

    private JSONArray getWatchHistory(String userId) throws Exception {
        if (userId.length() == 0) return new JSONArray();
        String path = "/rest/v1/tv_watch_history?select=id,watched_at,duration_seconds,channel:tv_channels(name_ar,name_fr)"
            + "&user_id=eq."
            + java.net.URLEncoder.encode(userId, "UTF-8")
            + "&order=watched_at.desc&limit=50";
        HttpURLConnection connection = openJsonConnection(path, "GET");
        connection.setDoOutput(false);
        int status = connection.getResponseCode();
        String response = readResponse(status >= 400
            ? connection.getErrorStream()
            : connection.getInputStream());
        connection.disconnect();
        if (status < 200 || status >= 300) {
            throw new Exception("تعذر تحميل سجل المشاهدة (HTTP " + status + ").");
        }
        return new JSONArray(response);
    }

    private JSONArray getSubscriptions(String userId) throws Exception {
        if (userId.length() == 0) return new JSONArray();
        return getUserRows(
            "tv_subscriptions",
            "id,user_id,plan_code,status,starts_at,ends_at",
            userId
        );
    }

    private JSONArray getUserRows(String table, String columns, String userId)
        throws Exception {
        String path = "/rest/v1/" + table + "?select="
            + java.net.URLEncoder.encode(columns, "UTF-8")
            + "&user_id=eq."
            + java.net.URLEncoder.encode(userId, "UTF-8");
        HttpURLConnection connection = openJsonConnection(path, "GET");
        connection.setDoOutput(false);

        int status = connection.getResponseCode();
        String response = readResponse(status >= 400
            ? connection.getErrorStream()
            : connection.getInputStream());
        connection.disconnect();

        if (status < 200 || status >= 300) {
            throw new Exception("تعذر تحميل " + table + " (HTTP " + status + ").");
        }
        return new JSONArray(response);
    }

    private HttpURLConnection openJsonConnection(String path, String method) throws Exception {
        URL url = new URL(supabaseUrl + path);
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setRequestMethod(method);
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(15000);
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("Content-Type", "application/json");
        connection.setRequestProperty("apikey", publishableKey);

        if (getAccessToken().length() > 0) {
            connection.setRequestProperty("Authorization", "Bearer " + getAccessToken());
        }
        return connection;
    }

    private void writeBody(HttpURLConnection connection, String body) throws Exception {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        connection.setFixedLengthStreamingMode(bytes.length);
        OutputStream output = connection.getOutputStream();
        output.write(bytes);
        output.flush();
        output.close();
    }

    private String readResponse(InputStream stream) throws Exception {
        if (stream == null) return "";
        BufferedReader reader = new BufferedReader(
            new InputStreamReader(stream, StandardCharsets.UTF_8)
        );
        StringBuilder result = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) result.append(line);
        reader.close();
        return result.toString();
    }

    private String success(String state) {
        try {
            return new JSONObject().put("ok", true).put("state", state).toString();
        } catch (Exception exception) {
            return "{\"ok\":false}";
        }
    }

    private String error(String message) {
        try {
            return new JSONObject()
                .put("ok", false)
                .put("error", message == null ? "تعذر إكمال العملية." : message)
                .toString();
        } catch (Exception exception) {
            return "{\"ok\":false,\"error\":\"تعذر إكمال العملية.\"}";
        }
    }
}
