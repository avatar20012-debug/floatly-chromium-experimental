package com.pally.floatinginst;

import android.app.Activity;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.List;

/**
 * Translucent trampoline activity that launches the system file picker for WebView uploads.
 */
public final class FilePickerActivity extends Activity {

    public static final String EXTRA_PICKER_INTENT = "picker_intent";
    private static final int REQUEST_CODE = 4201;

    private boolean delivered = false;
    private boolean allowMultiple = false;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleController.wrapForServices(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent picker = getIntent().getParcelableExtra(EXTRA_PICKER_INTENT);
        if (picker == null) {
            picker = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            picker.addCategory(Intent.CATEGORY_OPENABLE);
            picker.setType("*/*");
        }
        allowMultiple = picker.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false);
        try {
            startActivityForResult(picker, REQUEST_CODE);
        } catch (Exception e) {
            Intent fallback = createFallbackIntent(picker);
            try {
                startActivityForResult(fallback, REQUEST_CODE);
            } catch (Exception ignored) {
                delivered = true;
                ActivityBridge.deliverFileResult(null);
                finish();
            }
        }
    }

    private static Intent createFallbackIntent(Intent original) {
        Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
        fallback.addCategory(Intent.CATEGORY_OPENABLE);
        String requestedType = original == null ? null : original.getType();
        fallback.setType(FilePickerPolicy.fallbackMimeType(requestedType));
        if (original != null) {
            String[] mimeTypes = original.getStringArrayExtra(Intent.EXTRA_MIME_TYPES);
            if (mimeTypes != null && mimeTypes.length > 0) {
                fallback.putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes);
            }
            if (original.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)) {
                fallback.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            }
            if (original.hasExtra(Intent.EXTRA_LOCAL_ONLY)) {
                fallback.putExtra(Intent.EXTRA_LOCAL_ONLY,
                        original.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY, false));
            }
            if (original.hasExtra(Intent.EXTRA_TITLE)) {
                fallback.putExtra(Intent.EXTRA_TITLE,
                        original.getStringExtra(Intent.EXTRA_TITLE));
            }
        }
        return fallback;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_CODE && !delivered) {
            delivered = true;
            Uri[] result = extractUris(resultCode, data, allowMultiple);
            ActivityBridge.deliverFileResult(result);
        }
        finish();
    }

    private static Uri[] extractUris(int resultCode, Intent data, boolean allowMultiple) {
        if (data == null) {
            return null;
        }
        List<Uri> clipUris = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) {
                ClipData.Item item = clip.getItemAt(i);
                if (item != null) clipUris.add(item.getUri());
            }
        }
        List<Uri> uris = FilePickerPolicy.collectResultUris(
                resultCode == RESULT_OK, clipUris, data.getData(), allowMultiple);
        return uris.isEmpty() ? null : uris.toArray(new Uri[0]);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (!delivered) {
            delivered = true;
            ActivityBridge.deliverFileResult(null);
        }
    }
}
