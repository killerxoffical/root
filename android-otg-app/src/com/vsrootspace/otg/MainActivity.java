package com.vsrootspace.otg;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * VS ROOT OTG Host Application (for Customer's 2nd Helper Phone).
 * Black-box OTG bridge: reads Target Phone specs, creates live operator session,
 * and securely executes Operator-authorized ADB/Fastboot steps over USB Host OTG.
 */
public class MainActivity extends Activity {
    private static final String ACTION_USB_PERMISSION = "com.vsrootspace.otg.USB_PERMISSION";
    private static final String PREFS = "vs_root_otg_prefs";
    private static final String KEY_SERVER = "relay_url";
    private static final String KEY_LANG = "lang";
    private static final String DEFAULT_SERVER = "https://root-w8ub.onrender.com";
    private static final String TELEGRAM_HANDLE = "Blackmoney54";

    private UsbManager usbManager;
    private AdbCrypto adbCrypto;
    private SharedPreferences prefs;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ExecutorService poller = Executors.newSingleThreadExecutor();
    private final AtomicBoolean pollingActive = new AtomicBoolean(false);
    private final AtomicBoolean waitingUsbPermission = new AtomicBoolean(false);

    private String lang = "bn";
    private String sessionId = null;
    private String sessionSecret = null;
    private JSONObject lastDeviceInfo = new JSONObject();
    private String lastConnectionMode = "NONE";
    private String lastVerdict = "";
    private String lastVerdictHeadline = "";

    // UI elements
    private LinearLayout rootLayout;
    private TextView txtTitle, txtSub, txtUsbState, txtSessionLabel, txtSessionCode, txtVerdict, txtProgressTitle, txtStatusMessage, txtDeviceSummary, txtFooterServer;
    private Button btnBn, btnEn, btnAr, btnConnect, btnSendTg, btnServerConfig;
    private ProgressBar progressBar;
    private LinearLayout sessionCard, progressCard;

    private final BroadcastReceiver usbReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (ACTION_USB_PERMISSION.equals(action)) {
                waitingUsbPermission.set(false);
                boolean granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false);
                if (granted) {
                    connectAndVerify();
                } else {
                    setStatus(t("usbDenied"), 0);
                }
            } else if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(action)) {
                refreshUsbLabel();
                if (sessionId != null) {
                    // Auto-reconnect silently when phone switches ADB <-> Fastboot
                    worker.execute(() -> reprobeSilently());
                }
            } else if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)) {
                refreshUsbLabel();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        lang = prefs.getString(KEY_LANG, "bn");
        usbManager = (UsbManager) getSystemService(Context.USB_SERVICE);

        try {
            adbCrypto = AdbCrypto.loadOrGenerate(getFilesDir());
        } catch (Exception e) {
            adbCrypto = null;
        }

        buildUi();
        applyTranslations();
        registerUsbReceiver();
        refreshUsbLabel();
    }

    @Override
    protected void onDestroy() {
        pollingActive.set(false);
        try { unregisterReceiver(usbReceiver); } catch (Exception ignored) {}
        worker.shutdownNow();
        poller.shutdownNow();
        super.onDestroy();
    }

    private void registerUsbReceiver() {
        IntentFilter f = new IntentFilter();
        f.addAction(ACTION_USB_PERMISSION);
        f.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        f.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(usbReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(usbReceiver, f);
        }
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#F6F7F9"));
        scroll.setFillViewport(true);

        rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(18);
        rootLayout.setPadding(pad, dp(16), pad, dp(24));
        scroll.addView(rootLayout);

        // Top Bar (Brand + Lang Pills)
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        rootLayout.addView(topBar);

        LinearLayout brandCol = new LinearLayout(this);
        brandCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lpBrand = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        topBar.addView(brandCol, lpBrand);

        txtTitle = new TextView(this);
        txtTitle.setText("VS ROOT OTG");
        txtTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        txtTitle.setTypeface(Typeface.DEFAULT_BOLD);
        txtTitle.setTextColor(Color.parseColor("#0F172A"));
        brandCol.addView(txtTitle);

        txtSub = new TextView(this);
        txtSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        txtSub.setTextColor(Color.parseColor("#64748B"));
        brandCol.addView(txtSub);

        LinearLayout langBox = new LinearLayout(this);
        langBox.setOrientation(LinearLayout.HORIZONTAL);
        topBar.addView(langBox);

        btnBn = makeMiniLangBtn("বাংলা", "bn");
        btnEn = makeMiniLangBtn("EN", "en");
        btnAr = makeMiniLangBtn("عربي", "ar");
        langBox.addView(btnBn);
        langBox.addView(btnEn);
        langBox.addView(btnAr);

        addSpacer(rootLayout, 14);

        // Connect & Check Card
        LinearLayout connectCard = makeCard();
        rootLayout.addView(connectCard);

        txtUsbState = new TextView(this);
        txtUsbState.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        txtUsbState.setTextColor(Color.parseColor("#334155"));
        connectCard.addView(txtUsbState);

        addSpacer(connectCard, 12);

        btnConnect = makeButton("#0F766E", "#FFFFFF");
        btnConnect.setOnClickListener(v -> connectAndVerify());
        connectCard.addView(btnConnect);

        addSpacer(rootLayout, 14);

        // Session & Auto Verdict Card (shown after check)
        sessionCard = makeCard();
        sessionCard.setVisibility(View.GONE);
        rootLayout.addView(sessionCard);

        txtSessionLabel = new TextView(this);
        txtSessionLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        txtSessionLabel.setTextColor(Color.parseColor("#64748B"));
        sessionCard.addView(txtSessionLabel);

        txtSessionCode = new TextView(this);
        txtSessionCode.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        txtSessionCode.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        txtSessionCode.setTextColor(Color.parseColor("#0F766E"));
        sessionCard.addView(txtSessionCode);

        addSpacer(sessionCard, 8);

        txtDeviceSummary = new TextView(this);
        txtDeviceSummary.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        txtDeviceSummary.setTextColor(Color.parseColor("#0F172A"));
        sessionCard.addView(txtDeviceSummary);

        addSpacer(sessionCard, 8);

        txtVerdict = new TextView(this);
        txtVerdict.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        txtVerdict.setPadding(dp(12), dp(10), dp(12), dp(10));
        txtVerdict.setBackground(makeRoundedBg("#F0FDF4", "#BBF7D0", 8));
        txtVerdict.setTextColor(Color.parseColor("#15803D"));
        sessionCard.addView(txtVerdict);

        addSpacer(sessionCard, 12);

        btnSendTg = makeButton("#0F172A", "#FFFFFF");
        btnSendTg.setOnClickListener(v -> openTelegramWithSession());
        sessionCard.addView(btnSendTg);

        addSpacer(rootLayout, 14);

        // Remote Progress Card (Black-box execution status)
        progressCard = makeCard();
        progressCard.setVisibility(View.GONE);
        rootLayout.addView(progressCard);

        txtProgressTitle = new TextView(this);
        txtProgressTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        txtProgressTitle.setTypeface(Typeface.DEFAULT_BOLD);
        txtProgressTitle.setTextColor(Color.parseColor("#0F172A"));
        progressCard.addView(txtProgressTitle);

        addSpacer(progressCard, 8);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgress(0);
        progressCard.addView(progressBar);

        addSpacer(progressCard, 8);

        txtStatusMessage = new TextView(this);
        txtStatusMessage.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        txtStatusMessage.setTextColor(Color.parseColor("#334155"));
        progressCard.addView(txtStatusMessage);

        addSpacer(rootLayout, 18);

        // Footer Server Setting
        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        rootLayout.addView(footer);

        txtFooterServer = new TextView(this);
        txtFooterServer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        txtFooterServer.setTextColor(Color.parseColor("#64748B"));
        txtFooterServer.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        footer.addView(txtFooterServer);

        btnServerConfig = makeButton("#FFFFFF", "#334155");
        btnServerConfig.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        btnServerConfig.setPadding(dp(10), dp(6), dp(10), dp(6));
        btnServerConfig.setOnClickListener(v -> showServerDialog());
        footer.addView(btnServerConfig);

        setContentView(scroll);
    }

    private void refreshUsbLabel() {
        boolean hasHost = getPackageManager().hasSystemFeature(PackageManager.FEATURE_USB_HOST);
        if (!hasHost) {
            txtUsbState.setText(t("noOtgSupport"));
            return;
        }
        UsbTransport.Match match = UsbTransport.findDevice(usbManager);
        if (match == null) {
            txtUsbState.setText(t("plugOtgPrompt"));
        } else {
            String modeStr = match.mode == UsbTransport.Mode.FASTBOOT ? "Fastboot" : "ADB";
            txtUsbState.setText(t("usbDetectedPrefix") + " " + modeStr);
        }
    }

    private void connectAndVerify() {
        UsbTransport.Match match = UsbTransport.findDevice(usbManager);
        if (match == null) {
            setStatus(t("plugOtgFirst"), 0);
            refreshUsbLabel();
            return;
        }
        if (!usbManager.hasPermission(match.device)) {
            requestUsbPermission(match.device);
            return;
        }

        btnConnect.setEnabled(false);
        progressCard.setVisibility(View.VISIBLE);
        setStatus(t("scanningPhone"), 15);

        worker.execute(() -> {
            UsbTransport tr = null;
            try {
                tr = UsbTransport.open(usbManager, match);
                JSONObject info = new JSONObject();

                if (tr.mode == UsbTransport.Mode.ADB) {
                    lastConnectionMode = "ADB";
                    AdbUsbClient adb = new AdbUsbClient(tr, adbCrypto);
                    adb.connect(() -> runOnUiThread(() -> setStatus(t("acceptUsbDebug"), 25)));
                    Map<String, String> props = adb.readDeviceTelemetry();
                    info.put("brand", props.getOrDefault("BRAND", ""));
                    info.put("manufacturer", props.getOrDefault("MFG", ""));
                    info.put("model", props.getOrDefault("MODEL", ""));
                    info.put("device", props.getOrDefault("DEVICE", ""));
                    info.put("buildId", props.getOrDefault("BUILD", ""));
                    info.put("androidVersion", props.getOrDefault("REL", ""));
                    info.put("sdk", props.getOrDefault("SDK", ""));
                    info.put("hardware", props.getOrDefault("HW", ""));
                    info.put("platform", props.getOrDefault("PLAT", ""));
                    info.put("bootloaderLocked", props.getOrDefault("LOCKED", ""));
                    info.put("slotSuffix", props.getOrDefault("SLOT", ""));
                    info.put("hasInitBoot", "1".equals(props.get("INITBOOT")));
                } else if (tr.mode == UsbTransport.Mode.FASTBOOT) {
                    lastConnectionMode = "FASTBOOT";
                    FastbootUsbClient fb = new FastbootUsbClient(tr);
                    Map<String, String> vars = fb.readDeviceVars();
                    info.put("device", vars.getOrDefault("product", ""));
                    info.put("fastbootUnlocked", vars.getOrDefault("unlocked", ""));
                    String curSlot = vars.getOrDefault("current-slot", "");
                    if (!curSlot.isEmpty() && !curSlot.startsWith("_")) curSlot = "_" + curSlot;
                    info.put("slotSuffix", curSlot);
                    info.put("hasInitBoot", "yes".equalsIgnoreCase(vars.get("has-slot:init_boot")));
                    if (!lastDeviceInfo.has("model")) info.put("model", vars.getOrDefault("product", "Fastboot Device"));
                }

                // Merge with prior info if already collected in ADB before rebooting to Fastboot
                for (java.util.Iterator<String> it = info.keys(); it.hasNext(); ) {
                    String k = it.next();
                    lastDeviceInfo.put(k, info.get(k));
                }

                setStatus(t("syncingRelay"), 65);
                RelayClient relay = new RelayClient(getServerUrl());
                RelayClient.SessionInfo res = relay.syncSession(sessionId, sessionSecret, lastConnectionMode, lastDeviceInfo);
                sessionId = res.sessionId;
                sessionSecret = res.secret;
                lastVerdict = res.verdict;
                lastVerdictHeadline = "bn".equals(lang) ? res.headlineBn : res.headlineEn;

                runOnUiThread(() -> {
                    sessionCard.setVisibility(View.VISIBLE);
                    txtSessionCode.setText("#" + sessionId);
                    txtDeviceSummary.setText(
                        lastDeviceInfo.optString("brand", "") + " " +
                        lastDeviceInfo.optString("model", "") + "\n" +
                        "Build: " + lastDeviceInfo.optString("buildId", "-")
                    );
                    styleVerdictBox(lastVerdict, lastVerdictHeadline);
                    setStatus(t("waitingOperator"), 100);
                    btnConnect.setEnabled(true);
                });

                startPollingLoop();
            } catch (Exception e) {
                final String msg = e.getMessage();
                runOnUiThread(() -> {
                    setStatus(t("errorPrefix") + " " + msg, 0);
                    btnConnect.setEnabled(true);
                });
            } finally {
                if (tr != null) tr.close();
            }
        });
    }

    private void reprobeSilently() {
        try {
            Thread.sleep(1000);
            UsbTransport.Match match = UsbTransport.findDevice(usbManager);
            if (match == null) return;
            if (!usbManager.hasPermission(match.device)) {
                requestUsbPermission(match.device);
                return;
            }
            UsbTransport tr = UsbTransport.open(usbManager, match);
            try {
                JSONObject update = new JSONObject();
                String mode = tr.mode == UsbTransport.Mode.FASTBOOT ? "FASTBOOT" : "ADB";
                if (tr.mode == UsbTransport.Mode.FASTBOOT) {
                    FastbootUsbClient fb = new FastbootUsbClient(tr);
                    Map<String, String> vars = fb.readDeviceVars();
                    update.put("fastbootUnlocked", vars.getOrDefault("unlocked", ""));
                    String curSlot = vars.getOrDefault("current-slot", "");
                    if (!curSlot.isEmpty() && !curSlot.startsWith("_")) curSlot = "_" + curSlot;
                    if (!curSlot.isEmpty()) update.put("slotSuffix", curSlot);
                } else if (tr.mode == UsbTransport.Mode.ADB) {
                    AdbUsbClient adb = new AdbUsbClient(tr, adbCrypto);
                    adb.connect(null);
                    Map<String, String> props = adb.readDeviceTelemetry();
                    update.put("bootloaderLocked", props.getOrDefault("LOCKED", ""));
                }
                for (java.util.Iterator<String> it = update.keys(); it.hasNext(); ) {
                    String k = it.next();
                    lastDeviceInfo.put(k, update.get(k));
                }
                lastConnectionMode = mode;
                new RelayClient(getServerUrl()).postEvent(
                    sessionId, sessionSecret, "USB_RECONNECTED", null, true, 100,
                    "Connected (" + mode + ")", "Target reconnected in " + mode, mode, lastDeviceInfo
                );
            } finally {
                tr.close();
            }
        } catch (Exception ignored) {}
    }

    private void startPollingLoop() {
        if (!pollingActive.compareAndSet(false, true)) return;
        poller.execute(() -> {
            RelayClient relay = new RelayClient(getServerUrl());
            while (pollingActive.get()) {
                if (sessionId == null || sessionSecret == null) break;
                try {
                    JSONObject resp = relay.pollCommand(sessionId, sessionSecret);
                    if (resp.optBoolean("hasCommand", false)) {
                        JSONObject cmd = resp.getJSONObject("command");
                        handleRemoteCommand(relay, cmd);
                    }
                } catch (Exception e) {
                    try { Thread.sleep(2500); } catch (InterruptedException ie) { break; }
                }
            }
            pollingActive.set(false);
        });
    }

    private void handleRemoteCommand(RelayClient relay, JSONObject cmd) {
        String jobId = cmd.optString("jobId", "");
        String action = cmd.optString("action", "");
        JSONObject params = cmd.optJSONObject("params");
        if (params == null) params = new JSONObject();

        try {
            if ("ui_message".equals(action)) {
                String msg = params.optString("message", "");
                setStatus(msg, -1);
                relay.postEvent(sessionId, sessionSecret, "UI_UPDATED", jobId, true, -1, msg, "Displayed notice", null, null);
                return;
            }

            UsbTransport.Match match = UsbTransport.findDevice(usbManager);
            if (match == null) {
                throw new IllegalStateException("Target phone not connected via OTG");
            }
            if (!usbManager.hasPermission(match.device)) {
                requestUsbPermission(match.device);
                throw new IllegalStateException("Waiting for Host USB permission popup on 2nd phone");
            }

            UsbTransport tr = UsbTransport.open(usbManager, match);
            try {
                switch (action) {
                    case "adb_probe": {
                        if (tr.mode != UsbTransport.Mode.ADB) throw new IllegalStateException("Phone not in ADB mode");
                        setStatus(t("scanningPhone"), 20);
                        AdbUsbClient adb = new AdbUsbClient(tr, adbCrypto);
                        adb.connect(() -> runOnUiThread(() -> setStatus(t("acceptUsbDebug"), 25)));
                        Map<String, String> p = adb.readDeviceTelemetry();
                        lastDeviceInfo.put("brand", p.getOrDefault("BRAND", ""));
                        lastDeviceInfo.put("model", p.getOrDefault("MODEL", ""));
                        lastDeviceInfo.put("buildId", p.getOrDefault("BUILD", ""));
                        lastDeviceInfo.put("bootloaderLocked", p.getOrDefault("LOCKED", ""));
                        lastDeviceInfo.put("slotSuffix", p.getOrDefault("SLOT", ""));
                        lastDeviceInfo.put("hasInitBoot", "1".equals(p.get("INITBOOT")));
                        relay.postEvent(sessionId, sessionSecret, "JOB_RESULT", jobId, true, 100, "Verified", "ADB probe completed", "ADB", lastDeviceInfo);
                        setStatus(t("waitingOperator"), 100);
                        break;
                    }
                    case "adb_reboot_bootloader": {
                        if (tr.mode != UsbTransport.Mode.ADB) throw new IllegalStateException("Phone not in ADB mode");
                        setStatus(t("enteringFastboot"), 40);
                        AdbUsbClient adb = new AdbUsbClient(tr, adbCrypto);
                        adb.connect(null);
                        adb.rebootBootloader();
                        relay.postEvent(sessionId, sessionSecret, "JOB_RESULT", jobId, true, 100, "Rebooting to Fastboot", "Sent reboot:bootloader", "FASTBOOT_PENDING", null);
                        setStatus(t("acceptOtgPopup"), 50);
                        break;
                    }
                    case "fastboot_probe": {
                        if (tr.mode != UsbTransport.Mode.FASTBOOT) throw new IllegalStateException("Phone not in Fastboot mode");
                        FastbootUsbClient fb = new FastbootUsbClient(tr);
                        Map<String, String> vars = fb.readDeviceVars();
                        lastDeviceInfo.put("fastbootUnlocked", vars.getOrDefault("unlocked", ""));
                        String curSlot = vars.getOrDefault("current-slot", "");
                        if (!curSlot.isEmpty() && !curSlot.startsWith("_")) curSlot = "_" + curSlot;
                        if (!curSlot.isEmpty()) lastDeviceInfo.put("slotSuffix", curSlot);
                        relay.postEvent(sessionId, sessionSecret, "JOB_RESULT", jobId, true, 100, "Fastboot Ready", vars.toString(), "FASTBOOT", lastDeviceInfo);
                        break;
                    }
                    case "fastboot_unlock":
                    case "fastboot_oem_unlock": {
                        if (tr.mode != UsbTransport.Mode.FASTBOOT) throw new IllegalStateException("Phone not in Fastboot mode");
                        setStatus(t("confirmUnlockVolUp"), 50);
                        FastbootUsbClient fb = new FastbootUsbClient(tr);
                        FastbootUsbClient.Response res = fb.unlock("fastboot_oem_unlock".equals(action));
                        relay.postEvent(sessionId, sessionSecret, "JOB_RESULT", jobId, res.ok, res.ok ? 100 : 0,
                            res.ok ? "Unlock confirmed" : "Unlock failed", (res.ok ? "OK: " : "FAIL: ") + res.payload, "FASTBOOT", null);
                        setStatus(res.ok ? t("unlockDone") : (t("errorPrefix") + " " + res.payload), res.ok ? 100 : 0);
                        break;
                    }
                    case "fastboot_flash_vbmeta":
                    case "fastboot_flash_boot": {
                        if (tr.mode != UsbTransport.Mode.FASTBOOT) throw new IllegalStateException("Phone not in Fastboot mode");
                        String payloadId = params.getString("payloadId");
                        String partition = params.optString("partition", "boot");
                        String sha256 = params.optString("sha256", "");
                        setStatus(t("flashingRoot") + " (0%)", 5);

                        RelayClient.PayloadDownload dl = relay.openPayload(sessionId, sessionSecret, payloadId);
                        try {
                            FastbootUsbClient fb = new FastbootUsbClient(tr);
                            FastbootUsbClient.Response res = fb.flashFromStream(partition, dl.stream, dl.length, sha256, pct -> {
                                setStatus(t("flashingRoot") + " (" + pct + "%)", pct);
                            });
                            relay.postEvent(sessionId, sessionSecret, "JOB_RESULT", jobId, res.ok, res.ok ? 100 : 0,
                                res.ok ? "Flashed successfully" : "Flash failed",
                                (res.ok ? "Flashed " : "Failed ") + partition + ": " + res.payload, "FASTBOOT", null);
                            setStatus(res.ok ? t("flashDone") : (t("errorPrefix") + " " + res.payload), res.ok ? 100 : 0);
                        } finally {
                            dl.close();
                        }
                        break;
                    }
                    case "fastboot_reboot": {
                        if (tr.mode != UsbTransport.Mode.FASTBOOT) throw new IllegalStateException("Phone not in Fastboot mode");
                        FastbootUsbClient fb = new FastbootUsbClient(tr);
                        FastbootUsbClient.Response res = fb.reboot();
                        relay.postEvent(sessionId, sessionSecret, "JOB_RESULT", jobId, res.ok, 100, "Rebooting Phone", "Reboot sent", "REBOOTING", null);
                        setStatus(t("rebootingPhone"), 100);
                        break;
                    }
                    case "adb_install_apk": {
                        if (tr.mode != UsbTransport.Mode.ADB) throw new IllegalStateException("Phone not in ADB mode");
                        String payloadId = params.getString("payloadId");
                        setStatus(t("installingManager"), 60);
                        RelayClient.PayloadDownload dl = relay.openPayload(sessionId, sessionSecret, payloadId);
                        try {
                            AdbUsbClient adb = new AdbUsbClient(tr, adbCrypto);
                            adb.connect(null);
                            String out = adb.pushAndInstallApk(dl.stream, dl.length);
                            boolean ok = out.toLowerCase(Locale.US).contains("success");
                            relay.postEvent(sessionId, sessionSecret, "JOB_RESULT", jobId, ok, 100,
                                ok ? "Completed!" : "Install check: " + out, "APK install output: " + out, "ADB", null);
                            setStatus(ok ? t("allComplete") : (t("errorPrefix") + " " + out), 100);
                        } finally {
                            dl.close();
                        }
                        break;
                    }
                    default:
                        relay.postEvent(sessionId, sessionSecret, "JOB_RESULT", jobId, false, 0, "Unknown action", "Unsupported action: " + action, null, null);
                }
            } finally {
                tr.close();
            }
        } catch (Exception e) {
            try {
                relay.postEvent(sessionId, sessionSecret, "JOB_ERROR", jobId, false, 0, "Step paused", e.getMessage(), null, null);
            } catch (Exception ignored) {}
            setStatus(t("errorPrefix") + " " + e.getMessage(), 0);
        }
    }

    private void requestUsbPermission(UsbDevice dev) {
        if (!waitingUsbPermission.compareAndSet(false, true)) return;
        int flags = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;
        Intent permIntent = new Intent(ACTION_USB_PERMISSION);
        permIntent.setPackage(getPackageName());
        PendingIntent pi = PendingIntent.getBroadcast(this, 0, permIntent, flags);
        usbManager.requestPermission(dev, pi);
    }

    private void openTelegramWithSession() {
        if (sessionId == null) return;
        String msg = "VS ROOT OTG Session: #" + sessionId + "\n"
            + "Brand: " + lastDeviceInfo.optString("brand", "-") + "\n"
            + "Model: " + lastDeviceInfo.optString("model", "-") + "\n"
            + "Build: " + lastDeviceInfo.optString("buildId", "-") + "\n"
            + "Mode: " + lastConnectionMode + " | Verdict: " + lastVerdict;
        try {
            String url = "https://t.me/" + TELEGRAM_HANDLE + "?text=" + URLEncoder.encode(msg, "UTF-8");
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception ignored) {}
    }

    private void showServerDialog() {
        EditText input = new EditText(this);
        input.setText(getServerUrl());
        input.setSingleLine(true);
        new AlertDialog.Builder(this)
            .setTitle("Relay Server URL")
            .setView(input)
            .setPositiveButton("Save", (d, w) -> {
                String u = input.getText().toString().trim();
                if (!u.isEmpty()) {
                    prefs.edit().putString(KEY_SERVER, u).apply();
                    applyTranslations();
                }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private String getServerUrl() {
        return prefs.getString(KEY_SERVER, DEFAULT_SERVER);
    }

    private void styleVerdictBox(String verdict, String text) {
        if ("MOBILE_OTG_READY".equals(verdict)) {
            txtVerdict.setBackground(makeRoundedBg("#F0FDF4", "#BBF7D0", 8));
            txtVerdict.setTextColor(Color.parseColor("#15803D"));
        } else if ("NEEDS_PC".equals(verdict)) {
            txtVerdict.setBackground(makeRoundedBg("#FFFBEB", "#FDE68A", 8));
            txtVerdict.setTextColor(Color.parseColor("#B45309"));
        } else {
            txtVerdict.setBackground(makeRoundedBg("#FEF2F2", "#FECACA", 8));
            txtVerdict.setTextColor(Color.parseColor("#B91C1C"));
        }
        txtVerdict.setText(text);
    }

    private void setStatus(String text, int progress) {
        runOnUiThread(() -> {
            progressCard.setVisibility(View.VISIBLE);
            txtStatusMessage.setText(text);
            if (progress >= 0) progressBar.setProgress(progress);
        });
    }

    private void applyTranslations() {
        rootLayout.setLayoutDirection("ar".equals(lang) ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        styleLangBtn(btnBn, "bn".equals(lang));
        styleLangBtn(btnEn, "en".equals(lang));
        styleLangBtn(btnAr, "ar".equals(lang));

        txtSub.setText(t("sub"));
        btnConnect.setText(t("btnConnect"));
        txtSessionLabel.setText(t("sessionLabel"));
        btnSendTg.setText(t("btnSendTg"));
        txtProgressTitle.setText(t("progressTitle"));
        txtFooterServer.setText("Server: " + getServerUrl());
        btnServerConfig.setText(t("btnServer"));
        if (!TextUtils.isEmpty(lastVerdict)) {
            styleVerdictBox(lastVerdict, lastVerdictHeadline);
        }
        refreshUsbLabel();
    }

    private String t(String key) {
        Map<String, String> m = new HashMap<>();
        if ("bn".equals(lang)) {
            m.put("sub", "হোস্ট মোবাইল OTG রিমোট ব্রিজ");
            m.put("noOtgSupport", "এই ফোনটি USB Host (OTG) সাপোর্ট করে না।");
            m.put("plugOtgPrompt", "টার্গেট ফোনে USB Debugging অন করে ২টি ফোন OTG ও ডাটা কেবল দিয়ে কানেক্ট করুন।");
            m.put("plugOtgFirst", "কোনো ফোন কানেক্ট পাওয়া যায়নি। আগে OTG ও কেবল ভালোভাবে লাগান।");
            m.put("usbDetectedPrefix", "ডিভাইস পাওয়া গেছে:");
            m.put("usbDenied", "USB পারমিশন দেওয়া হয়নি। আবার চেষ্টা করুন।");
            m.put("btnConnect", "ফোন কানেক্ট ও যাচাই করুন");
            m.put("scanningPhone", "টার্গেট ফোনের তথ্য যাচাই হচ্ছে...");
            m.put("acceptUsbDebug", "টার্গেট ফোনে \"Allow USB Debugging\" পপআপে Allow চাপুন...");
            m.put("syncingRelay", "সেশনের সাথে যুক্ত হচ্ছে...");
            m.put("waitingOperator", "যাচাই সম্পন্ন! আপনার সেশন কোড তৈরি — @Blackmoney54-এ পাঠিয়ে অপেক্ষা করুন।");
            m.put("sessionLabel", "লাইভ সেশন কোড");
            m.put("btnSendTg", "সেশন কোড Telegram (@Blackmoney54)-এ পাঠান");
            m.put("progressTitle", "কাজের অগ্রগতি");
            m.put("btnServer", "সার্ভার সেটিং");
            m.put("enteringFastboot", "ফোনকে Fastboot মোডে নেওয়া হচ্ছে...");
            m.put("acceptOtgPopup", "২য় ফোনে \"Allow USB?\" এলে OK চাপুন এবং অ্যাডমিনের নির্দেশের জন্য অপেক্ষা করুন।");
            m.put("confirmUnlockVolUp", "টার্গেট ফোনের স্ক্রিনে আনলক নিশ্চিত করতে Volume Up বাটন চাপুন।");
            m.put("unlockDone", "বুটলোডার আনলক সম্পন্ন! ফোন চালু হওয়া পর্যন্ত অপেক্ষা করুন।");
            m.put("flashingRoot", "রুট প্যাকেজ ইনস্টল হচ্ছে, কেবল খুলবেন না...");
            m.put("flashDone", "ফ্ল্যাশ সম্পন্ন! ফোন রিবুটের জন্য প্রস্তুত।");
            m.put("rebootingPhone", "ফোন রিবুট হচ্ছে...");
            m.put("installingManager", "ম্যানেজার অ্যাপ ইনস্টল হচ্ছে...");
            m.put("allComplete", "সব কাজ সফলভাবে সম্পন্ন হয়েছে!");
            m.put("errorPrefix", "সমস্যা:");
        } else if ("ar".equals(lang)) {
            m.put("sub", "جسر OTG للهاتف المساعد");
            m.put("noOtgSupport", "هذا الهاتف لا يدعم وضع USB Host (OTG).");
            m.put("plugOtgPrompt", "فعّل تصحيح USB على الهاتف المستهدف ووصل الهاتفين بكابل OTG.");
            m.put("plugOtgFirst", "لم يتم اكتشاف هاتف. تأكد من توصيل OTG وكابل البيانات.");
            m.put("usbDetectedPrefix", "تم اكتشاف الجهاز:");
            m.put("usbDenied", "تم رفض إذن USB. حاول مرة أخرى.");
            m.put("btnConnect", "توصيل وفحص الهاتف");
            m.put("scanningPhone", "جارٍ فحص بيانات الهاتف...");
            m.put("acceptUsbDebug", "اضغط السماح (Allow) على نافذة USB Debugging في الهاتف المستهدف...");
            m.put("syncingRelay", "جارٍ إنشاء الجلسة...");
            m.put("waitingOperator", "اكتمل الفحص! أرسل رمز الجلسة إلى @Blackmoney54 وانتظر التنفيذ.");
            m.put("sessionLabel", "رمز الجلسة المباشرة");
            m.put("btnSendTg", "إرسال الرمز إلى تيليجرام (@Blackmoney54)");
            m.put("progressTitle", "تقدم العملية");
            m.put("btnServer", "إعداد السيرفر");
            m.put("enteringFastboot", "جارٍ الدخول إلى وضع Fastboot...");
            m.put("acceptOtgPopup", "اضغط موافق على نافذة USB ثم انتظر تعليمات المشرف.");
            m.put("confirmUnlockVolUp", "اضغط زر رفع الصوت (Volume Up) على الهاتف المستهدف لتأكيد الفتح.");
            m.put("unlockDone", "تم فتح البوتلودر! انتظر إعادة تشغيل الهاتف.");
            m.put("flashingRoot", "جارٍ تثبيت حزمة الروت، لا تفصل الكابل...");
            m.put("flashDone", "اكتمل التفليش! جاهز لإعادة التشغيل.");
            m.put("rebootingPhone", "جارٍ إعادة تشغيل الهاتف...");
            m.put("installingManager", "جارٍ تثبيت تطبيق الإدارة...");
            m.put("allComplete", "تمت العملية بنجاح!");
            m.put("errorPrefix", "ملاحظة:");
        } else {
            m.put("sub", "Host Mobile OTG Remote Bridge");
            m.put("noOtgSupport", "This phone does not support USB Host (OTG).");
            m.put("plugOtgPrompt", "Enable USB Debugging on Target Phone and connect both phones via OTG + Data Cable.");
            m.put("plugOtgFirst", "No phone detected. Check OTG adapter and data cable connection.");
            m.put("usbDetectedPrefix", "Device detected:");
            m.put("usbDenied", "USB permission denied. Tap Connect again.");
            m.put("btnConnect", "Connect & Verify Phone");
            m.put("scanningPhone", "Reading target phone telemetry...");
            m.put("acceptUsbDebug", "Tap Allow on 'Allow USB Debugging?' prompt on Target Phone...");
            m.put("syncingRelay", "Creating live session...");
            m.put("waitingOperator", "Scan complete! Send Session Code to @Blackmoney54 and wait for operator.");
            m.put("sessionLabel", "Live Session Code");
            m.put("btnSendTg", "Send Session to Telegram (@Blackmoney54)");
            m.put("progressTitle", "Progress");
            m.put("btnServer", "Server URL");
            m.put("enteringFastboot", "Rebooting target phone into Fastboot...");
            m.put("acceptOtgPopup", "Tap OK on any 'Allow USB?' prompt and wait for operator.");
            m.put("confirmUnlockVolUp", "Press Volume Up on Target Phone to confirm bootloader unlock.");
            m.put("unlockDone", "Unlock confirmed! Wait for phone reset/boot.");
            m.put("flashingRoot", "Applying root package, do not unplug cable...");
            m.put("flashDone", "Package applied! Ready to reboot.");
            m.put("rebootingPhone", "Rebooting target phone...");
            m.put("installingManager", "Installing manager app...");
            m.put("allComplete", "All steps completed successfully!");
            m.put("errorPrefix", "Notice:");
        }
        return m.getOrDefault(key, key);
    }

    // Small UI helpers
    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.setBackground(makeRoundedBg("#FFFFFF", "#E2E6EC", 12));
        return card;
    }

    private Button makeButton(String bgHex, String textHex) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setTextColor(Color.parseColor(textHex));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setPadding(dp(16), dp(12), dp(16), dp(12));
        b.setBackground(makeRoundedBg(bgHex, "#CBD2DC", 9));
        return b;
    }

    private Button makeMiniLangBtn(String label, String code) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText(label);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        b.setMinimumWidth(0);
        b.setMinWidth(0);
        b.setPadding(dp(10), dp(6), dp(10), dp(6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMarginStart(dp(4));
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> {
            lang = code;
            prefs.edit().putString(KEY_LANG, code).apply();
            applyTranslations();
        });
        return b;
    }

    private void styleLangBtn(Button b, boolean active) {
        b.setBackground(makeRoundedBg(active ? "#0F172A" : "#FFFFFF", "#CBD2DC", 7));
        b.setTextColor(Color.parseColor(active ? "#FFFFFF" : "#334155"));
    }

    private GradientDrawable makeRoundedBg(String fillHex, String strokeHex, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.parseColor(fillHex));
        d.setCornerRadius(dp(radiusDp));
        d.setStroke(dp(1), Color.parseColor(strokeHex));
        return d;
    }

    private void addSpacer(LinearLayout parent, int heightDp) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(heightDp)));
        parent.addView(v);
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }
}
