package com.vibra.phoneserver;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * VIBRA Music Server dashboard (Pure Java, Android 7.0 API 24+).
 * Uses Shared Internal Storage/VIBRA_MUSIC as primary storage (no SD card required).
 */
public class MainActivity extends Activity {

    private static final int REQ_STORAGE_PERMS = 2001;
    private static final int REQ_IMPORT_SAF = 2002;

    private static final int BG_COLOR = Color.parseColor("#10151B");
    private static final int CARD_COLOR = Color.parseColor("#19222A");
    private static final int ACCENT_COLOR = Color.parseColor("#4E95FB");
    private static final int OK_COLOR = Color.parseColor("#3DD6C0");
    private static final int WARN_COLOR = Color.parseColor("#FFA73A");
    private static final int TEXT_PRIMARY = Color.WHITE;
    private static final int TEXT_SECONDARY = Color.parseColor("#8E99A6");

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private StorageManagerHelper storage;
    private ServerDatabaseHelper dbHelper;
    private MediaIndexer indexer;
    private RelayConnectionManager pairingHelper;

    private TextView statusView;
    private TextView storageView;
    private TextView pairCodeView;
    private TextView logView;
    private EditText relayUrlInput;
    private EditText reserveMbInput;
    private CheckBox permUpload;
    private CheckBox permEdit;
    private CheckBox permDelete;
    private final StringBuilder logBuf = new StringBuilder();

    private final Runnable refreshRunnable = new Runnable() {
        @Override
        public void run() {
            refreshDashboard();
            mainHandler.postDelayed(this, 4000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        storage = new StorageManagerHelper(this);
        dbHelper = new ServerDatabaseHelper(this);
        indexer = new MediaIndexer(this, storage, dbHelper);
        pairingHelper = new RelayConnectionManager(this, storage, dbHelper, indexer, null);
        setContentView(buildUi());
        refreshDashboard();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshDashboard();
        mainHandler.postDelayed(refreshRunnable, 4000L);
    }

    @Override
    protected void onPause() {
        mainHandler.removeCallbacks(refreshRunnable);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        pairingHelper.shutdown();
        dbHelper.close();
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
        title.setText("VIBRA Music Server");
        title.setTextColor(TEXT_PRIMARY);
        title.setTextSize(22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Internal Storage Primary • " + Build.MANUFACTURER + " " + Build.MODEL + " (API " + Build.VERSION.SDK_INT + ")");
        sub.setTextColor(TEXT_SECONDARY);
        sub.setTextSize(12);
        sub.setPadding(0, dp(4), 0, dp(12));
        root.addView(sub);

        // 1. Server Status & Controls
        LinearLayout serverCard = createCard();
        serverCard.addView(sectionHeader("Server & Relay Connection"));
        statusView = bodyText("Status: Stopped");
        serverCard.addView(statusView);

        SharedPreferences prefs = getSharedPreferences(StorageManagerHelper.PREFS_NAME, MODE_PRIVATE);
        relayUrlInput = createInput(prefs.getString(RelayConnectionManager.KEY_RELAY_URL, "https://your-relay.example.com"));
        serverCard.addView(smallLabel("Relay Server URL (https:// or local http://):"));
        serverCard.addView(relayUrlInput);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        Button startBtn = createButton("Start Server", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveRelayUrl();
                VibraServerService.startServer(MainActivity.this);
                appendLog("Started VibraServerService (START_STICKY).");
                refreshDashboard();
            }
        });
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp1.setMargins(0, dp(4), dp(6), dp(4));
        btnRow.addView(startBtn, lp1);

        Button stopBtn = createButton("Stop Server", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                VibraServerService.stopServer(MainActivity.this);
                appendLog("Stopped VibraServerService.");
                refreshDashboard();
            }
        });
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp2.setMargins(dp(6), dp(4), 0, dp(4));
        btnRow.addView(stopBtn, lp2);
        serverCard.addView(btnRow);

        TextView ftsTip = new TextView(this);
        ftsTip.setText("Funtouch OS 3.2: Enable High background power consumption & Autostart in i Manager for continuous screen-off operation.");
        ftsTip.setTextColor(WARN_COLOR);
        ftsTip.setTextSize(11);
        ftsTip.setPadding(0, dp(6), 0, 0);
        serverCard.addView(ftsTip);
        root.addView(serverCard);

        // 2. Device Pairing
        LinearLayout pairCard = createCard();
        pairCard.addView(sectionHeader("Device Pairing (One-Time Code)"));
        permUpload = createCheck("Allow Upload Music", true);
        permEdit = createCheck("Allow Edit Metadata / Lyrics / Artwork", true);
        permDelete = createCheck("Allow Delete Songs", false);
        pairCard.addView(permUpload);
        pairCard.addView(permEdit);
        pairCard.addView(permDelete);

        pairCodeView = new TextView(this);
        pairCodeView.setTextColor(OK_COLOR);
        pairCodeView.setTextSize(20);
        pairCodeView.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        pairCodeView.setPadding(0, dp(6), 0, dp(6));
        pairCard.addView(pairCodeView);

        pairCard.addView(createButton("Generate One-Time Pairing Code", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                generatePairingCode();
            }
        }));
        root.addView(pairCard);

        // 3. Internal Storage Dashboard
        LinearLayout storageCard = createCard();
        storageCard.addView(sectionHeader("Internal Storage Dashboard"));
        storageView = bodyText("Loading storage stats...");
        storageCard.addView(storageView);

        storageCard.addView(smallLabel("Minimum Free Space Reserve (MB):"));
        long reserveMb = storage.getReserveBytes() / (1024L * 1024L);
        reserveMbInput = createInput(String.valueOf(reserveMb));
        storageCard.addView(reserveMbInput);

        storageCard.addView(createButton("Save Reserve Threshold", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    long mb = Long.parseLong(reserveMbInput.getText().toString().trim());
                    storage.setReserveMb(mb);
                    appendLog("Saved free-space reserve: " + Math.max(64L, mb) + " MB");
                    refreshDashboard();
                } catch (NumberFormatException e) {
                    Toast.makeText(MainActivity.this, "Enter a valid number in MB", Toast.LENGTH_SHORT).show();
                }
            }
        }));
        storageCard.addView(createButton("Request Storage Permissions & Setup VIBRA_MUSIC", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (hasStoragePerms()) {
                    runStorageSelfTest();
                } else {
                    requestPermissions(new String[]{
                            Manifest.permission.READ_EXTERNAL_STORAGE,
                            Manifest.permission.WRITE_EXTERNAL_STORAGE
                    }, REQ_STORAGE_PERMS);
                }
            }
        }));
        storageCard.addView(createButton("Clean Temporary / Incomplete Uploads", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int removed = storage.cleanupTempFiles(0L);
                appendLog("Cleaned " + removed + " temporary file(s).");
                refreshDashboard();
            }
        }));
        root.addView(storageCard);

        // 4. Library Scanning & Import (Never Deletes Originals)
        LinearLayout libCard = createCard();
        libCard.addView(sectionHeader("Library Scanning & Safe Import"));
        libCard.addView(createButton("Rescan VIBRA_MUSIC/Music", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                executor.execute(new Runnable() {
                    @Override
                    public void run() {
                        MediaIndexer.ScanStats s = indexer.rescanManagedMusic();
                        appendLog("Rescan: discovered=" + s.discovered + " added=" + s.added
                                + " updated=" + s.updated + " unchanged=" + s.skippedUnchanged
                                + " dup=" + s.duplicates + " missing=" + s.missingMarked);
                        refreshDashboardAsync();
                    }
                });
            }
        }));
        libCard.addView(createButton("Import Existing Music (MediaStore Copy)", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                executor.execute(new Runnable() {
                    @Override
                    public void run() {
                        MediaIndexer.ImportStats s = indexer.importFromMediaStore();
                        appendLog("MediaStore import (originals kept): copied=" + s.copied
                                + " dup=" + s.duplicates + " lowSpace=" + s.skippedLowSpace + " errors=" + s.errors);
                        refreshDashboardAsync();
                    }
                });
            }
        }));
        libCard.addView(createButton("Import from Folder (SAF Copy)", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                try {
                    startActivityForResult(i, REQ_IMPORT_SAF);
                } catch (RuntimeException e) {
                    appendLog("SAF picker unavailable: " + e.getMessage());
                }
            }
        }));
        root.addView(libCard);

        // 5. Log
        LinearLayout logCard = createCard();
        logCard.addView(sectionHeader("Activity & Diagnostics"));
        logView = new TextView(this);
        logView.setTextColor(Color.parseColor("#CFD8DC"));
        logView.setTextSize(11);
        logView.setTypeface(Typeface.MONOSPACE);
        logCard.addView(logView);
        root.addView(logCard);

        return scroll;
    }

    private boolean hasStoragePerms() {
        return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_STORAGE_PERMS) {
            if (hasStoragePerms()) {
                runStorageSelfTest();
            } else {
                appendLog("FAIL: Storage permission denied by user.");
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_IMPORT_SAF && resultCode == RESULT_OK && data != null && data.getData() != null) {
            final Uri tree = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (RuntimeException ignored) {}
            executor.execute(new Runnable() {
                @Override
                public void run() {
                    MediaIndexer.ImportStats s = indexer.importFromSafTree(tree);
                    appendLog("SAF import (originals kept): copied=" + s.copied
                            + " dup=" + s.duplicates + " lowSpace=" + s.skippedLowSpace + " errors=" + s.errors);
                    refreshDashboardAsync();
                }
            });
        }
    }

    private void runStorageSelfTest() {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                StorageManagerHelper.SelfTestResult res = storage.initializeAndVerifyStorage();
                appendLog("=== INTERNAL STORAGE SETUP ===");
                for (String step : res.steps) appendLog(step);
                appendLog("RESULT: " + res.summary);
                refreshDashboardAsync();
            }
        });
    }

    private void saveRelayUrl() {
        String url = relayUrlInput.getText().toString().trim().replaceAll("/+$", "");
        getSharedPreferences(StorageManagerHelper.PREFS_NAME, MODE_PRIVATE)
                .edit()
                .putString(RelayConnectionManager.KEY_RELAY_URL, url)
                .apply();
    }

    private void generatePairingCode() {
        final String url = relayUrlInput.getText().toString().trim().replaceAll("/+$", "");
        if (!url.startsWith("https://") && !url.startsWith("http://")) {
            Toast.makeText(this, "Enter a valid https:// (or local http://) relay URL", Toast.LENGTH_SHORT).show();
            return;
        }
        saveRelayUrl();
        final JSONArray scopes = new JSONArray();
        scopes.put("PLAYBACK_ONLY");
        scopes.put("READ_LIBRARY");
        if (permUpload.isChecked()) scopes.put("UPLOAD_MUSIC");
        if (permEdit.isChecked()) scopes.put("EDIT_METADATA");
        if (permDelete.isChecked()) scopes.put("DELETE_MUSIC");

        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final String code = pairingHelper.registerAndIssuePairingCode(
                            url,
                            Build.MANUFACTURER + " " + Build.MODEL,
                            scopes
                    );
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            pairCodeView.setText("CODE: " + code);
                            appendLog("Issued 5-minute one-time pairing code: " + code);
                        }
                    });
                } catch (final Exception e) {
                    appendLog("Pairing failed: " + e.getMessage());
                }
            }
        });
    }

    private void refreshDashboardAsync() {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                refreshDashboard();
            }
        });
    }

    private void refreshDashboard() {
        SharedPreferences prefs = getSharedPreferences(StorageManagerHelper.PREFS_NAME, MODE_PRIVATE);
        boolean running = prefs.getBoolean(VibraServerService.KEY_SERVER_RUNNING, false);
        String conn = prefs.getString(RelayConnectionManager.KEY_CONNECTION_STATE, "Disconnected");
        String code = prefs.getString(RelayConnectionManager.KEY_PAIR_CODE, "");
        statusView.setText("Service: " + (running ? "Running (START_STICKY)" : "Stopped") + "\nRelay: " + conn);
        if (!code.isEmpty() && pairCodeView.getText().length() == 0) {
            pairCodeView.setText("Last code: " + code);
        }

        StorageManagerHelper.StorageReport rep = storage.getStorageReport();
        List<String> largest = dbHelper.getLargestFiles(3);
        int songs = dbHelper.countSongs();
        int legacySd = dbHelper.countLegacySdRecords();
        StringBuilder sb = new StringBuilder();
        sb.append("Total internal: ").append(StorageManagerHelper.formatMb(rep.internalTotalBytes)).append('\n');
        sb.append("Used: ").append(StorageManagerHelper.formatMb(rep.internalUsedBytes))
                .append(" | Free: ").append(StorageManagerHelper.formatMb(rep.internalFreeBytes)).append('\n');
        sb.append("VIBRA Music: ").append(StorageManagerHelper.formatMb(rep.vibraMusicBytes))
                .append(" (").append(songs).append(" songs)\n");
        sb.append("Temp files: ").append(StorageManagerHelper.formatMb(rep.vibraTempBytes))
                .append(" | Reserve: ").append(StorageManagerHelper.formatMb(rep.reserveBytes)).append('\n');
        if (rep.lowStorage) sb.append("WARNING: Low internal storage!\n");
        if (legacySd > 0) sb.append("Legacy SD records found: ").append(legacySd).append(" (preserved)\n");
        if (!largest.isEmpty()) {
            sb.append("Largest: ").append(largest.get(0));
        }
        storageView.setText(sb.toString());
    }

    private void appendLog(final String msg) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                logBuf.append(msg).append('\n');
                if (logView != null) logView.setText(logBuf.toString());
            }
        });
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

    private TextView bodyText(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(TEXT_PRIMARY);
        tv.setTextSize(12);
        tv.setPadding(0, dp(2), 0, dp(6));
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

    private EditText createInput(String value) {
        EditText et = new EditText(this);
        et.setText(value);
        et.setTextColor(TEXT_PRIMARY);
        et.setHintTextColor(TEXT_SECONDARY);
        et.setSingleLine(true);
        et.setTextSize(13);
        return et;
    }

    private CheckBox createCheck(String label, boolean checked) {
        CheckBox cb = new CheckBox(this);
        cb.setText(label);
        cb.setTextColor(TEXT_PRIMARY);
        cb.setChecked(checked);
        return cb;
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

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
