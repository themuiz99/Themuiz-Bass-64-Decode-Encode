package com.themuiz.base64;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.View;
import android.view.Window;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import androidx.webkit.WebViewAssetLoader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int FILE_PICKER_REQUEST = 4001;
    private static final long MAX_SHARED_FILE_BYTES = 64L * 1024L * 1024L;
    private WebView webView;
    private volatile String pendingPayload;
    private volatile boolean pageReady = false;
    private ValueCallback<Uri[]> fileChooserCallback;
    private WebViewAssetLoader assetLoader;
    private volatile File currentSharedFile;
    private volatile String currentSharedMime = "application/octet-stream";
    private final ExecutorService shareExecutor = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window window = getWindow();
        window.setStatusBarColor(Color.rgb(11, 15, 25));
        window.setNavigationBarColor(Color.rgb(11, 15, 25));

        assetLoader = new WebViewAssetLoader.Builder()
                .setDomain("appassets.androidplatform.net")
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .addPathHandler("/shared/", path -> {
                    File shared = currentSharedFile;
                    if (!"current".equals(path) || shared == null || !shared.isFile()) return null;
                    try {
                        return new WebResourceResponse(currentSharedMime, null, new FileInputStream(shared));
                    } catch (Exception error) {
                        return null;
                    }
                })
                .build();
        webView = new WebView(this);
        webView.setBackgroundColor(Color.rgb(11, 15, 25));
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setLoadsImagesAutomatically(true);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                pageReady = true;
                dispatchPendingShare();
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return assetLoader.shouldInterceptRequest(request.getUrl());
            }
        });
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileChooserCallback != null) fileChooserCallback.onReceiveValue(null);
                fileChooserCallback = callback;
                Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                picker.addCategory(Intent.CATEGORY_OPENABLE);
                picker.setType("*/*");
                try {
                    startActivityForResult(picker, FILE_PICKER_REQUEST);
                } catch (Exception error) {
                    fileChooserCallback = null;
                    callback.onReceiveValue(null);
                    Toast.makeText(MainActivity.this, "เปิดตัวเลือกไฟล์ไม่ได้", Toast.LENGTH_SHORT).show();
                }
                return true;
            }
        });

        setContentView(webView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        webView.loadUrl("https://appassets.androidplatform.net/assets/index.html");
        if (savedInstanceState == null) acceptShareIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        acceptShareIntent(intent);
    }

    private void acceptShareIntent(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (!Intent.ACTION_SEND.equals(action) && !Intent.ACTION_SEND_MULTIPLE.equals(action)) return;

        String sharedText = "";
        CharSequence text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        if (text != null) sharedText = text.toString();
        if (sharedText.isEmpty()) {
            CharSequence subject = intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT);
            if (subject != null) sharedText = subject.toString();
        }
        final String textToShare = sharedText;
        final Uri fileUri = firstSharedUri(intent, action);
        final String declaredMime = intent.getType();
        currentSharedFile = null;

        shareExecutor.execute(() -> {
            JSONObject payload = new JSONObject();
            try {
                payload.put("text", textToShare);
                JSONArray files = new JSONArray();
                if (fileUri != null) {
                    String mime = getContentResolver().getType(fileUri);
                    if (mime == null || mime.trim().isEmpty() || "*/*".equals(mime)) {
                        mime = (declaredMime != null && !"*/*".equals(declaredMime))
                                ? declaredMime : "application/octet-stream";
                    }
                    String name = getDisplayName(fileUri);
                    currentSharedMime = mime;
                    long size = copySharedFile(fileUri);
                    JSONObject file = new JSONObject();
                    file.put("name", name);
                    file.put("mime", mime);
                    file.put("size", size);
                    file.put("path", "/shared/current");
                    files.put(file);
                }
                payload.put("files", files);
            } catch (Exception error) {
                try {
                    payload.put("error", error.getMessage() == null ? "อ่านไฟล์ที่แชร์ไม่สำเร็จ" : error.getMessage());
                    payload.put("files", new JSONArray());
                } catch (Exception ignored) { }
            }
            pendingPayload = payload.toString();
            runOnUiThread(this::dispatchPendingShare);
        });
    }

    private Uri firstSharedUri(Intent intent, String action) {
        Uri uri = null;
        if (Intent.ACTION_SEND.equals(action)) {
            if (Build.VERSION.SDK_INT >= 33) uri = intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri.class);
            else {
                //noinspection deprecation
                uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            }
        } else {
            if (Build.VERSION.SDK_INT >= 33) {
                java.util.ArrayList<Uri> uris = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri.class);
                if (uris != null && !uris.isEmpty()) uri = uris.get(0);
            } else {
                //noinspection deprecation
                java.util.ArrayList<Uri> uris = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                if (uris != null && !uris.isEmpty()) uri = uris.get(0);
            }
        }
        if (uri == null && intent.getClipData() != null && intent.getClipData().getItemCount() > 0) {
            uri = intent.getClipData().getItemAt(0).getUri();
        }
        return uri;
    }

    private long copySharedFile(Uri uri) throws Exception {
        File target = new File(getCacheDir(), "native-shared-file.bin");
        try (InputStream input = getContentResolver().openInputStream(uri);
             FileOutputStream output = new FileOutputStream(target, false)) {
            if (input == null) throw new IllegalArgumentException("เปิดไฟล์ที่แชร์มาไม่ได้");
            byte[] buffer = new byte[16 * 1024];
            long total = 0;
            int read;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > MAX_SHARED_FILE_BYTES) {
                    target.delete();
                    throw new IllegalArgumentException("ไฟล์ใหญ่เกิน 64 MB กรุณาเลือกไฟล์ขนาดเล็กกว่า");
                }
                output.write(buffer, 0, read);
            }
            output.flush();
            currentSharedFile = target;
            return total;
        }
    }

    private String getDisplayName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (column >= 0) return cursor.getString(column);
            }
        } catch (Exception ignored) { }
        String segment = uri.getLastPathSegment();
        return segment == null || segment.isEmpty() ? "shared_file" : segment;
    }

    private void dispatchPendingShare() {
        if (webView == null || !pageReady || pendingPayload == null) return;
        final String payload = pendingPayload;
        pendingPayload = null;
        webView.evaluateJavascript("if(window.receiveNativeShare){window.receiveNativeShare(" + payload + ");}", null);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == FILE_PICKER_REQUEST && fileChooserCallback != null) {
            Uri uri = resultCode == RESULT_OK && data != null ? data.getData() : null;
            fileChooserCallback.onReceiveValue(uri == null ? null : new Uri[]{uri});
            fileChooserCallback = null;
        }
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (fileChooserCallback != null) fileChooserCallback.onReceiveValue(null);
        if (webView != null) {
            webView.stopLoading();
            webView.destroy();
        }
        shareExecutor.shutdownNow();
        super.onDestroy();
    }
}
