package com.aboadam.share.runtime.python;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

import com.chaquo.python.PyException;
import com.chaquo.python.PyObject;
import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;

public final class YtDlpRuntimeProvider extends ContentProvider {
    private static final String METHOD_EXTRACT = "extract";
    private static final String KEY_URL = "url";
    private static final String KEY_COOKIES = "cookies";
    private static final String KEY_RESULT = "result_json";
    private static final String KEY_ERROR = "error";
    private static final Object PYTHON_LOCK = new Object();

    @Override public boolean onCreate() { return true; }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Bundle response = new Bundle();
        if (!METHOD_EXTRACT.equals(method)) {
            response.putString(KEY_ERROR, "طريقة طلب غير مدعومة.");
            return response;
        }
        String url = extras == null ? null : extras.getString(KEY_URL);
        String cookies = extras == null ? "" : extras.getString(KEY_COOKIES, "");
        if (!isHttpUrl(url)) {
            response.putString(KEY_ERROR, "الرابط يجب أن يبدأ بـ http أو https.");
            return response;
        }
        try {
            synchronized (PYTHON_LOCK) {
                if (!Python.isStarted()) Python.start(new AndroidPlatform(safeRuntimeContext()));
                PyObject module = Python.getInstance().getModule("ytdlp_bridge");
                String json = module.callAttr("extract", url, cookies == null ? "" : cookies).toString();
                response.putString(KEY_RESULT, json);
            }
        } catch (PyException error) {
            response.putString(KEY_ERROR, safeMessage(error.getMessage()));
        } catch (Throwable error) {
            response.putString(KEY_ERROR, safeMessage(error.getMessage()));
        }
        return response;
    }

    private static boolean isHttpUrl(String value) {
        if (value == null || value.length() > 8192) return false;
        Uri uri = Uri.parse(value);
        String scheme = uri.getScheme();
        return "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
    }

    private static String safeMessage(String value) {
        if (value == null || value.trim().isEmpty()) return "تعذر تشغيل محرك yt-dlp.";
        String clean = value.replaceAll("[\\r\\n\\t]+", " ").trim();
        return clean.length() > 500 ? clean.substring(0, 500) : clean;
    }

    private android.content.Context safeRuntimeContext() {
        android.content.Context context = getContext();
        if (context == null) throw new IllegalStateException("Runtime context unavailable");
        return context;
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) { return null; }
    @Override public String getType(Uri uri) { return "application/json"; }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { throw new UnsupportedOperationException(); }
}
