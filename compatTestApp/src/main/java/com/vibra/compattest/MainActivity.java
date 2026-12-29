package com.vibra.compattest;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.net.ssl.SSLHandshakeException;

import okhttp3.ConnectionSpec;
import okhttp3.Handshake;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.TlsVersion;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

/**
 * Standalone Android 7.0 (API 24) compatibility validation app for vivo Y69 (Model 1714).
 * Verifies all 12 required hardware/OS checks before building the full VIBRA Music Server.
 */
public class MainActivity extends Activity {

    private static final int REQ_STORAGE_PERMS = 1001;
    private static final int REQ_PICK_SD_TREE = 1002;
    private static final String PREF_TREE_URI = "persisted_sd_tree_uri";
    private static final String DEFAULT_TLS_URL = "https://example.com";
    private static final String DEFAULT_WS_URL = "wss://ws.postman-echo.com/raw";

    private static final int BG_COLOR = Color.parseColor("#10151B");
    private static final int CARD_COLOR = Color.parseColor("#19222A");
    private static final int ACCENT_COLOR = Color.parseColor("#4E95FB");
    private static final int PASS_COLOR = Color.parseColor("#3DD6C0");
    private static final int FAIL_COLOR = Color.parseColor("#FF6352");
    private static final int WARN_COLOR = Color.parseColor("#FFA73A");
    private static final int TEXT_PRIMARY = Color.WHITE;
    private static final int TEXT_SECONDARY = Color.parseColor("#8E99A6");

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Map<String, String> statuses = new LinkedHashMap<String, String>();
    private final Map<String, TextView> badgeViews = new LinkedHashMap<String, TextView>();
    private final StringBuilder logBuffer = new StringBuilder();

    private EditText tlsUrlInput;
    private EditText wsUrlInput;
    private CheckBox wakeLockCheck;
    private TextView logView;
    private TextView serviceStatusView;
    private TextView selectedUriView;

    private final Runnable uiRefreshRunnable = new Runnable() {
        @Override
        public void run() {
            refreshServiceStatus();
            mainHandler.postDelayed(this, 3000L);
        }
    };

    private static final String[] CHECK_KEYS = new String[]{
            "1. Android API & Device",
            "2. SD Card Detection",
            "3. SD Read Permission",
            "4. SD Write Permission",
            "5. File Creation (SAF)",
            "6. File Reading (SAF)",
            "7. File Renaming (SAF)",
            "8. File Deletion (SAF)",
            "9. Persistable URI Perm",
            "10. TLS 1.2 Handshake",
            "11. OkHttp WebSocket",
            "12. Background Service"
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        for (String key : CHECK_KEYS) {
            statuses.put(key, "PENDING");
        }
        setContentView(buildUi());
        runDeviceInfoAndSdDetection();
        checkPersistedPermissionState();
        refreshServiceStatus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshServiceStatus();
        mainHandler.postDelayed(uiRefreshRunnable, 3000L);
    }

    @Override
    protected void onPause() {
        mainHandler.removeCallbacks(uiRefreshRunnable);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG_COLOR);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(24), dp(16), dp(32));
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("VIBRA Compatibility Test");
        title.setTextColor(TEXT_PRIMARY);
        title.setTextSize(22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("vivo Y69 / Android 7.0 (API 24) Pre-Flight Validation");
        subtitle.setTextColor(TEXT_SECONDARY);
        subtitle.setTextSize(13);
        subtitle.setPadding(0, dp(4), 0, dp(14));
        root.addView(subtitle);

        // Status Card
        LinearLayout statusCard = createCard();
        for (String key : CHECK_KEYS) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, dp(4), 0, dp(4));
            row.setGravity(Gravity.CENTER_VERTICAL);

            TextView label = new TextView(this);
            label.setText(key);
            label.setTextColor(TEXT_PRIMARY);
            label.setTextSize(13);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            row.addView(label, lp);

            TextView badge = new TextView(this);
            badge.setText("PENDING");
            badge.setTextColor(TEXT_SECONDARY);
            badge.setTextSize(12);
            badge.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            badgeViews.put(key, badge);
            row.addView(badge);
            statusCard.addView(row);
        }
        root.addView(statusCard);

        // Storage & SAF Actions Card
        LinearLayout storageCard = createCard();
        storageCard.addView(sectionHeader("Storage & SD Card Tests"));

        selectedUriView = new TextView(this);
        selectedUriView.setText("Selected SAF Folder: None");
        selectedUriView.setTextColor(TEXT_SECONDARY);
        selectedUriView.setTextSize(12);
        selectedUriView.setPadding(0, dp(2), 0, dp(8));
        storageCard.addView(selectedUriView);

        storageCard.addView(createButton("1. Request Legacy Storage Permissions", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestLegacyStoragePermissions();
            }
        }));
        storageCard.addView(createButton("2. Select SD Card Folder (SAF Tree)", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchSafFolderPicker();
            }
        }));
        storageCard.addView(createButton("3. Run SD CRUD & Persistence Tests", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runSafCrudTests();
            }
        }));
        root.addView(storageCard);

        // Network & TLS Card
        LinearLayout netCard = createCard();
        netCard.addView(sectionHeader("TLS 1.2 & OkHttp WebSocket Tests"));

        TextView tlsLabel = smallLabel("HTTPS Test URL (TLS 1.2+):");
        netCard.addView(tlsLabel);
        tlsUrlInput = createInput(DEFAULT_TLS_URL);
        netCard.addView(tlsUrlInput);

        TextView wsLabel = smallLabel("WSS Test URL (OkHttp WebSocket):");
        netCard.addView(wsLabel);
        wsUrlInput = createInput(DEFAULT_WS_URL);
        netCard.addView(wsUrlInput);

        netCard.addView(createButton("4. Run TLS 1.2 + WebSocket Tests", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runNetworkTests();
            }
        }));
        root.addView(netCard);

        // Background Service Card
        LinearLayout svcCard = createCard();
        svcCard.addView(sectionHeader("Background Service (Screen-Off Test)"));

        wakeLockCheck = new CheckBox(this);
        wakeLockCheck.setText("Hold partial WakeLock (30m cap)");
        wakeLockCheck.setTextColor(TEXT_PRIMARY);
        wakeLockCheck.setChecked(true);
        svcCard.addView(wakeLockCheck);

        serviceStatusView = new TextView(this);
        serviceStatusView.setText("Service stopped.");
        serviceStatusView.setTextColor(TEXT_SECONDARY);
        serviceStatusView.setTextSize(12);
        serviceStatusView.setPadding(0, dp(4), 0, dp(8));
        svcCard.addView(serviceStatusView);

        TextView hint = new TextView(this);
        hint.setText("Funtouch OS 3.2 tip: i Manager → Battery → High background power consumption → enable VIBRA Compat Test; also allow Autostart.");
        hint.setTextColor(WARN_COLOR);
        hint.setTextSize(11);
        hint.setPadding(0, 0, 0, dp(8));
        svcCard.addView(hint);

        LinearLayout svcRow = new LinearLayout(this);
        svcRow.setOrientation(LinearLayout.HORIZONTAL);
        Button startBtn = createButton("Start Service", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                CompatHeartbeatService.startCompatService(MainActivity.this, wakeLockCheck.isChecked());
                appendLog("Started CompatHeartbeatService (START_STICKY, WakeLock=" + wakeLockCheck.isChecked() + "). Lock screen for 2–5 minutes, then unlock to verify heartbeats.");
                updateStatus("12. Background Service", "WARN", "Started — waiting screen-off check");
                refreshServiceStatus();
            }
        });
        LinearLayout.LayoutParams btnLp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        btnLp1.setMargins(0, dp(4), dp(6), dp(4));
        svcRow.addView(startBtn, btnLp1);

        Button stopBtn = createButton("Stop Service", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                CompatHeartbeatService.stopCompatService(MainActivity.this);
                appendLog("Stopped CompatHeartbeatService.");
                refreshServiceStatus();
            }
        });
        LinearLayout.LayoutParams btnLp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        btnLp2.setMargins(dp(6), dp(4), 0, dp(4));
        svcRow.addView(stopBtn, btnLp2);
        svcCard.addView(svcRow);

        root.addView(svcCard);

        // Log & Report Card
        LinearLayout logCard = createCard();
        logCard.addView(sectionHeader("Diagnostic Report Log"));

        logCard.addView(createButton("Copy Full Report to Clipboard", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                copyReport();
            }
        }));

        logView = new TextView(this);
        logView.setTextColor(Color.parseColor("#CFD8DC"));
        logView.setTextSize(11);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setPadding(0, dp(8), 0, 0);
        logCard.addView(logView);
        root.addView(logCard);

        return scroll;
    }

    private void runDeviceInfoAndSdDetection() {
        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        if (am != null) am.getMemoryInfo(mi);
        long totalRamMb = mi.totalMem / (1024L * 1024L);
        long availRamMb = mi.availMem / (1024L * 1024L);

        String internalStats = formatStatFs(Environment.getDataDirectory());
        String abis = Arrays.toString(Build.SUPPORTED_ABIS);

        appendLog("=== DEVICE INFO ===");
        appendLog("Manufacturer/Model: " + Build.MANUFACTURER + " " + Build.MODEL);
        appendLog("Android: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")");
        appendLog("ABIs: " + abis);
        appendLog("RAM: " + availRamMb + " MB free / " + totalRamMb + " MB total");
        appendLog("Internal Data Storage: " + internalStats);
        updateStatus("1. Android API & Device", Build.VERSION.SDK_INT >= 24 ? "PASS" : "FAIL",
                "API " + Build.VERSION.SDK_INT);

        // Detect removable SD card via API 24 StorageManager.getStorageVolumes() — zero hardcoded paths
        appendLog("=== STORAGE VOLUMES (API 24 StorageManager) ===");
        boolean removableFound = false;
        StorageManager sm = (StorageManager) getSystemService(Context.STORAGE_SERVICE);
        if (sm != null) {
            List<StorageVolume> volumes = sm.getStorageVolumes();
            for (StorageVolume vol : volumes) {
                String desc = vol.getDescription(this);
                boolean removable = vol.isRemovable();
                String state = vol.getState();
                String uuid = vol.getUuid();
                appendLog("Volume: " + desc + " | removable=" + removable + " | state=" + state + " | uuid=" + uuid);
                if (removable && Environment.MEDIA_MOUNTED.equals(state)) {
                    removableFound = true;
                }
            }
        }
        File[] extDirs = getExternalFilesDirs(null);
        if (extDirs != null) {
            for (int i = 0; i < extDirs.length; i++) {
                File d = extDirs[i];
                if (d != null) {
                    appendLog("getExternalFilesDirs[" + i + "]: " + d.getAbsolutePath() + " (" + formatStatFs(d) + ")");
                }
            }
        }

        if (removableFound) {
            updateStatus("2. SD Card Detection", "PASS", "Removable SD mounted (optional)");
        } else {
            updateStatus("2. SD Card Detection", "WARN", "No SD detected — internal storage supported");
        }

        boolean readGranted = checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        boolean writeGranted = checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        updateStatus("3. SD Read Permission", readGranted ? "PASS" : "PENDING", readGranted ? "Legacy read granted" : "Tap Request Perms");
        updateStatus("4. SD Write Permission", writeGranted ? "PASS" : "PENDING", writeGranted ? "Legacy write granted" : "Tap Request Perms");
    }

    private void requestLegacyStoragePermissions() {
        requestPermissions(
                new String[]{
                        Manifest.permission.READ_EXTERNAL_STORAGE,
                        Manifest.permission.WRITE_EXTERNAL_STORAGE
                },
                REQ_STORAGE_PERMS
        );
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_STORAGE_PERMS) {
            boolean readOk = checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
            boolean writeOk = checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
            appendLog("Legacy permissions result: READ=" + readOk + ", WRITE=" + writeOk);
            updateStatus("3. SD Read Permission", readOk ? "PASS" : "FAIL", "Legacy READ=" + readOk);
            updateStatus("4. SD Write Permission", writeOk ? "PASS" : "FAIL", "Legacy WRITE=" + writeOk);
        }
    }

    private void launchSafFolderPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQ_PICK_SD_TREE);
        } catch (RuntimeException e) {
            appendLog("ERROR launching ACTION_OPEN_DOCUMENT_TREE: " + e.getMessage());
            Toast.makeText(this, "No folder picker available: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_SD_TREE && resultCode == RESULT_OK && data != null) {
            Uri treeUri = data.getData();
            if (treeUri == null) {
                appendLog("SAF picker returned null URI");
                return;
            }
            int takeFlags = data.getFlags()
                    & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            if (takeFlags == 0) {
                takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
            }
            try {
                getContentResolver().takePersistableUriPermission(treeUri, takeFlags);
                getSharedPreferences(CompatHeartbeatService.PREFS_NAME, MODE_PRIVATE)
                        .edit()
                        .putString(PREF_TREE_URI, treeUri.toString())
                        .apply();
                appendLog("Persisted SAF tree URI: " + treeUri + " (flags=" + takeFlags + ")");
                checkPersistedPermissionState();
            } catch (RuntimeException e) {
                appendLog("FAIL takePersistableUriPermission: " + e.getMessage());
                updateStatus("9. Persistable URI Perm", "FAIL", e.getMessage());
            }
        }
    }

    private void checkPersistedPermissionState() {
        String saved = getSharedPreferences(CompatHeartbeatService.PREFS_NAME, MODE_PRIVATE)
                .getString(PREF_TREE_URI, null);
        if (saved == null) {
            selectedUriView.setText("Selected SAF Folder: None");
            return;
        }
        selectedUriView.setText("Selected SAF Folder: " + saved);
        Uri target = Uri.parse(saved);
        List<UriPermission> perms = getContentResolver().getPersistedUriPermissions();
        boolean foundRead = false;
        boolean foundWrite = false;
        for (UriPermission p : perms) {
            if (target.equals(p.getUri())) {
                foundRead = p.isReadPermission();
                foundWrite = p.isWritePermission();
                break;
            }
        }
        if (foundRead && foundWrite) {
            updateStatus("9. Persistable URI Perm", "PASS", "Persisted R+W verified");
            appendLog("Persisted URI permission active (R+W): " + saved);
        } else if (foundRead) {
            updateStatus("9. Persistable URI Perm", "WARN", "Read-only persisted");
        } else {
            updateStatus("9. Persistable URI Perm", "FAIL", "Not in persistedUriPermissions");
        }
    }

    private void runSafCrudTests() {
        final String saved = getSharedPreferences(CompatHeartbeatService.PREFS_NAME, MODE_PRIVATE)
                .getString(PREF_TREE_URI, null);
        if (saved == null) {
            Toast.makeText(this, "Select an SD card folder first (Step 2).", Toast.LENGTH_SHORT).show();
            return;
        }
        final Uri treeUri = Uri.parse(saved);
        executor.execute(new Runnable() {
            @Override
            public void run() {
                appendLog("=== SAF SD CARD CRUD TESTS ===");
                int[] childCount = new int[1];
                boolean listed = SafDocumentHelper.canListChildren(getContentResolver(), treeUri, childCount);
                if (listed) {
                    appendLog("SAF directory read OK — child count=" + childCount[0]);
                    updateStatus("3. SD Read Permission", "PASS", "SAF read (" + childCount[0] + " items)");
                } else {
                    appendLog("SAF directory read FAILED");
                    updateStatus("3. SD Read Permission", "FAIL", "SAF list failed");
                }

                boolean dirWritable = SafDocumentHelper.isDirectoryWritable(getContentResolver(), treeUri);
                appendLog("SAF FLAG_DIR_SUPPORTS_CREATE=" + dirWritable);

                long ts = System.currentTimeMillis();
                String createName = "vibra_compat_probe_" + ts + ".txt";
                String renameName = "vibra_compat_renamed_" + ts + ".txt";
                byte[] payload = ("VIBRA_COMPAT_OK_" + ts + "_ANDROID_" + Build.VERSION.SDK_INT)
                        .getBytes(StandardCharsets.UTF_8);

                Uri createdUri = null;
                Uri activeUri = null;
                try {
                    createdUri = SafDocumentHelper.createTextFile(getContentResolver(), treeUri, createName);
                    activeUri = createdUri;
                    SafDocumentHelper.writeBytes(getContentResolver(), createdUri, payload);
                    appendLog("File CREATE+WRITE OK: " + createName + " (" + payload.length + " bytes)");
                    updateStatus("4. SD Write Permission", "PASS", "SAF write verified");
                    updateStatus("5. File Creation (SAF)", "PASS", createName);
                } catch (IOException e) {
                    appendLog("File CREATE/WRITE FAIL: " + e.getMessage());
                    updateStatus("4. SD Write Permission", "FAIL", e.getMessage());
                    updateStatus("5. File Creation (SAF)", "FAIL", e.getMessage());
                    return;
                }

                try {
                    byte[] readBack = SafDocumentHelper.readBytesBounded(getContentResolver(), createdUri, 64 * 1024);
                    boolean match = SafDocumentHelper.bytesEqual(payload, readBack);
                    appendLog("File READ OK — bytes match=" + match + " (" + readBack.length + " bytes)");
                    updateStatus("6. File Reading (SAF)", match ? "PASS" : "FAIL", match ? "Exact match" : "Byte mismatch");
                } catch (IOException e) {
                    appendLog("File READ FAIL: " + e.getMessage());
                    updateStatus("6. File Reading (SAF)", "FAIL", e.getMessage());
                }

                try {
                    Uri renamedUri = SafDocumentHelper.renameFile(getContentResolver(), createdUri, renameName);
                    activeUri = renamedUri;
                    boolean existsAfterRename = SafDocumentHelper.childExists(getContentResolver(), treeUri, renameName);
                    byte[] afterRenameData = SafDocumentHelper.readBytesBounded(getContentResolver(), renamedUri, 64 * 1024);
                    boolean ok = existsAfterRename && SafDocumentHelper.bytesEqual(payload, afterRenameData);
                    appendLog("File RENAME OK=" + ok + " (exists=" + existsAfterRename + ", name=" + renameName + ")");
                    updateStatus("7. File Renaming (SAF)", ok ? "PASS" : "FAIL", ok ? "Renamed & intact" : "Rename mismatch");
                } catch (IOException e) {
                    appendLog("File RENAME FAIL: " + e.getMessage());
                    updateStatus("7. File Renaming (SAF)", "FAIL", e.getMessage());
                }

                try {
                    boolean deleted = SafDocumentHelper.deleteFile(getContentResolver(), activeUri);
                    boolean stillExists = SafDocumentHelper.childExists(getContentResolver(), treeUri, renameName)
                            || SafDocumentHelper.childExists(getContentResolver(), treeUri, createName);
                    boolean ok = deleted && !stillExists;
                    appendLog("File DELETE OK=" + ok + " (deleted=" + deleted + ", stillExists=" + stillExists + ")");
                    updateStatus("8. File Deletion (SAF)", ok ? "PASS" : "FAIL", ok ? "Deleted cleanly" : "Still present");
                } catch (IOException e) {
                    appendLog("File DELETE FAIL: " + e.getMessage());
                    updateStatus("8. File Deletion (SAF)", "FAIL", e.getMessage());
                }

                checkPersistedPermissionState();
            }
        });
    }

    private void runNetworkTests() {
        final String tlsUrl = tlsUrlInput.getText().toString().trim();
        final String wsUrl = wsUrlInput.getText().toString().trim();

        if (!tlsUrl.startsWith("https://")) {
            Toast.makeText(this, "TLS URL must start with https://", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!wsUrl.startsWith("wss://")) {
            Toast.makeText(this, "WebSocket URL must start with wss://", Toast.LENGTH_SHORT).show();
            return;
        }

        executor.execute(new Runnable() {
            @Override
            public void run() {
                appendLog("=== NETWORK: TLS 1.2+ & OKHTTP WEBSOCKET ===");
                ConnectionSpec tls12Spec = new ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
                        .tlsVersions(TlsVersion.TLS_1_2, TlsVersion.TLS_1_3)
                        .build();
                OkHttpClient client = new OkHttpClient.Builder()
                        .connectionSpecs(Collections.singletonList(tls12Spec))
                        .connectTimeout(15, TimeUnit.SECONDS)
                        .readTimeout(15, TimeUnit.SECONDS)
                        .build();

                // 10. TLS 1.2 Handshake
                try {
                    Request req = new Request.Builder().url(tlsUrl).get().build();
                    Response resp = client.newCall(req).execute();
                    try {
                        Handshake hs = resp.handshake();
                        String tlsVer = hs != null ? hs.tlsVersion().javaName() : "unknown";
                        String cipher = hs != null ? hs.cipherSuite().javaName() : "unknown";
                        String certSubject = "n/a";
                        if (hs != null && !hs.peerCertificates().isEmpty()) {
                            Certificate first = hs.peerCertificates().get(0);
                            if (first instanceof X509Certificate) {
                                certSubject = ((X509Certificate) first).getIssuerX500Principal().getName();
                            }
                        }
                        appendLog("TLS OK — HTTP " + resp.code() + " | " + tlsVer + " | " + cipher);
                        appendLog("Cert Issuer: " + certSubject);
                        boolean ok = hs != null && (hs.tlsVersion() == TlsVersion.TLS_1_2 || hs.tlsVersion() == TlsVersion.TLS_1_3);
                        updateStatus("10. TLS 1.2 Handshake", ok ? "PASS" : "FAIL", tlsVer + " / HTTP " + resp.code());
                    } finally {
                        resp.close();
                    }
                } catch (SSLHandshakeException e) {
                    appendLog("TLS HANDSHAKE FAIL: " + e.getMessage());
                    appendLog("NOTE: Android 7.0 (API 24) lacks Let's Encrypt ISRG Root X1 in its stock trust store. Do NOT disable TLS verification — bundle ISRG Root X1 or pin your relay CA.");
                    updateStatus("10. TLS 1.2 Handshake", "FAIL", "SSLHandshakeException");
                } catch (IOException e) {
                    appendLog("TLS IO FAIL: " + e.getMessage());
                    updateStatus("10. TLS 1.2 Handshake", "FAIL", e.getClass().getSimpleName());
                }

                // 11. OkHttp WebSocket
                final CountDownLatch latch = new CountDownLatch(1);
                final AtomicReference<String> wsOutcome = new AtomicReference<String>("TIMEOUT");
                final AtomicReference<String> wsDetail = new AtomicReference<String>("Timed out after 15s");
                final String pingPayload = "{\"type\":\"vibra_compat_ping\",\"api\":" + Build.VERSION.SDK_INT + "}";

                Request wsReq = new Request.Builder().url(wsUrl).build();
                WebSocket socket = client.newWebSocket(wsReq, new WebSocketListener() {
                    @Override
                    public void onOpen(WebSocket webSocket, Response response) {
                        Handshake hs = response.handshake();
                        String tlsVer = hs != null ? hs.tlsVersion().javaName() : "unknown";
                        appendLog("WS OPEN — HTTP " + response.code() + " | " + tlsVer);
                        webSocket.send(pingPayload);
                    }

                    @Override
                    public void onMessage(WebSocket webSocket, String text) {
                        appendLog("WS ECHO/MSG: " + text);
                        boolean echoed = text.contains("vibra_compat_ping");
                        wsOutcome.set("PASS");
                        wsDetail.set(echoed ? "Echo round-trip OK" : "Connected & received frame");
                        webSocket.close(1000, "Compat test done");
                        latch.countDown();
                    }

                    @Override
                    public void onFailure(WebSocket webSocket, Throwable t, Response response) {
                        appendLog("WS FAIL: " + t.getClass().getSimpleName() + ": " + t.getMessage());
                        wsOutcome.set("FAIL");
                        wsDetail.set(t.getClass().getSimpleName());
                        latch.countDown();
                    }
                });

                try {
                    if (!latch.await(15, TimeUnit.SECONDS)) {
                        socket.cancel();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    socket.cancel();
                    wsOutcome.set("FAIL");
                    wsDetail.set("Interrupted");
                }
                updateStatus("11. OkHttp WebSocket", wsOutcome.get(), wsDetail.get());
                client.dispatcher().executorService().shutdown();
            }
        });
    }

    private void refreshServiceStatus() {
        SharedPreferences prefs = getSharedPreferences(CompatHeartbeatService.PREFS_NAME, MODE_PRIVATE);
        boolean enabled = prefs.getBoolean(CompatHeartbeatService.KEY_SERVICE_ENABLED, false);
        long count = prefs.getLong(CompatHeartbeatService.KEY_HEARTBEAT_COUNT, 0L);
        long startedAt = prefs.getLong(CompatHeartbeatService.KEY_STARTED_AT, 0L);
        long lastBeatAt = prefs.getLong(CompatHeartbeatService.KEY_LAST_BEAT_AT, 0L);
        long maxGapMs = prefs.getLong(CompatHeartbeatService.KEY_MAX_GAP_MS, 0L);
        String lastLog = prefs.getString(CompatHeartbeatService.KEY_LAST_LOG, "No beats recorded yet.");
        long uptimeSec = startedAt > 0L ? (System.currentTimeMillis() - startedAt) / 1000L : 0L;

        serviceStatusView.setText(
                "Enabled: " + enabled
                        + " | Beats: " + count
                        + " | Uptime: " + uptimeSec + "s"
                        + " | Max gap: " + (maxGapMs / 1000L) + "s\n"
                        + lastLog
        );

        if (count >= 12L && maxGapMs <= 30_000L && lastBeatAt > 0L) {
            updateStatus("12. Background Service", "PASS", count + " beats, max gap " + (maxGapMs / 1000L) + "s");
        } else if (enabled && count > 0L) {
            updateStatus("12. Background Service", "WARN", count + " beats (max gap " + (maxGapMs / 1000L) + "s)");
        }
    }

    private void updateStatus(final String key, final String state, final String detail) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                statuses.put(key, state + (TextUtils.isEmpty(detail) ? "" : " (" + detail + ")"));
                TextView badge = badgeViews.get(key);
                if (badge != null) {
                    badge.setText(state);
                    if ("PASS".equals(state)) {
                        badge.setTextColor(PASS_COLOR);
                    } else if ("FAIL".equals(state)) {
                        badge.setTextColor(FAIL_COLOR);
                    } else if ("WARN".equals(state)) {
                        badge.setTextColor(WARN_COLOR);
                    } else {
                        badge.setTextColor(TEXT_SECONDARY);
                    }
                }
            }
        });
    }

    private void appendLog(final String line) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                String entry = "[" + CompatHeartbeatService.formatTime(System.currentTimeMillis()) + "] " + line + "\n";
                logBuffer.append(entry);
                if (logView != null) {
                    logView.setText(logBuffer.toString());
                }
            }
        });
    }

    private void copyReport() {
        StringBuilder report = new StringBuilder();
        report.append("=== VIBRA vivo Y69 Compatibility Report ===\n");
        for (Map.Entry<String, String> entry : statuses.entrySet()) {
            report.append(entry.getKey()).append(": ").append(entry.getValue()).append("\n");
        }
        report.append("\n").append(logBuffer);
        ClipboardManager cb = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cb != null) {
            cb.setPrimaryClip(ClipData.newPlainText("VIBRA Compatibility Report", report.toString()));
            Toast.makeText(this, "Compatibility report copied to clipboard.", Toast.LENGTH_SHORT).show();
        }
    }

    private String formatStatFs(File path) {
        try {
            StatFs sf = new StatFs(path.getAbsolutePath());
            long totalMb = (sf.getBlockCountLong() * sf.getBlockSizeLong()) / (1024L * 1024L);
            long freeMb = (sf.getAvailableBlocksLong() * sf.getBlockSizeLong()) / (1024L * 1024L);
            return String.format(Locale.US, "%d MB free / %d MB total", freeMb, totalMb);
        } catch (RuntimeException e) {
            return "unavailable (" + e.getMessage() + ")";
        }
    }

    private LinearLayout createCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundColor(CARD_COLOR);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(12));
        card.setLayoutParams(lp);
        return card;
    }

    private TextView sectionHeader(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(ACCENT_COLOR);
        tv.setTextSize(14);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(0, 0, 0, dp(6));
        return tv;
    }

    private TextView smallLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(TEXT_SECONDARY);
        tv.setTextSize(12);
        tv.setPadding(0, dp(4), 0, dp(2));
        return tv;
    }

    private EditText createInput(String defaultVal) {
        EditText et = new EditText(this);
        et.setText(defaultVal);
        et.setTextColor(TEXT_PRIMARY);
        et.setHintTextColor(TEXT_SECONDARY);
        et.setTextSize(13);
        et.setSingleLine(true);
        return et;
    }

    private Button createButton(String text, View.OnClickListener listener) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setAllCaps(false);
        btn.setTextColor(TEXT_PRIMARY);
        btn.setBackgroundColor(ACCENT_COLOR);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(4), 0, dp(4));
        btn.setLayoutParams(lp);
        btn.setOnClickListener(listener);
        return btn;
    }

    private int dp(int value) {
        float density = getResources().getDisplayMetrics().density;
        return Math.round(value * density);
    }
}
