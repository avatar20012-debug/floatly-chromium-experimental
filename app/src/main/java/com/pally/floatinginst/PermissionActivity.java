package com.pally.floatinginst;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Bundle;

import java.util.HashMap;
import java.util.Map;

/**
 * Translucent trampoline activity that requests Android runtime permissions
 * on behalf of Service-hosted WebViews and forwards the outcome via ActivityBridge.
 */
public final class PermissionActivity extends Activity {

    public static final String EXTRA_REQ_ID = "req_id";
    public static final String EXTRA_PERMISSIONS = "permissions";
    private static final int REQUEST_CODE = 4101;

    private int reqId = -1;
    private boolean delivered = false;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleController.wrapForServices(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        reqId = getIntent().getIntExtra(EXTRA_REQ_ID, -1);
        String[] perms = getIntent().getStringArrayExtra(EXTRA_PERMISSIONS);
        if (reqId < 0 || perms == null || perms.length == 0) {
            finish();
            return;
        }
        requestPermissions(perms, REQUEST_CODE);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_CODE && !delivered) {
            delivered = true;
            Map<String, Boolean> map = new HashMap<>();
            for (int i = 0; i < permissions.length; i++) {
                boolean granted = i < grantResults.length
                        && grantResults[i] == PackageManager.PERMISSION_GRANTED;
                map.put(permissions[i], granted);
            }
            ActivityBridge.deliverPermissionResult(reqId, map);
        }
        finish();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (!delivered && reqId >= 0) {
            delivered = true;
            ActivityBridge.deliverPermissionResult(reqId, new HashMap<>());
        }
    }
}
