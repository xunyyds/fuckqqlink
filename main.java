import android.app.Activity;
import android.app.Dialog;
import android.app.*;
import android.content.ComponentName;
import android.content.*;
import android.content.Intent;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.view.animation.*;
import android.widget.*;
import com.tencent.mobileqq.activity.QQBrowserDelegationActivity;
import java.lang.reflect.Method;
import java.net.*;
import java.util.*;
import me.yxp.qfun.utils.hook.HookExtensionsKt;
import me.yxp.qfun.utils.ui.ThemeHelper;
import me.yxp.qfun.plugin.loader.PluginManager;

Object browserHook;
Handler mainHandler = new Handler(Looper.getMainLooper());
String currentMenuLabel = "当前模式：每次询问";

void initBrowserHook() {
    Class instr = android.app.Instrumentation.class;
    Method exec = instr.getDeclaredMethod("execStartActivity",
            Context.class, IBinder.class, IBinder.class,
            Activity.class, Intent.class, int.class, Bundle.class);
    browserHook = HookExtensionsKt.hookBefore(exec, null, para -> {
        Intent intent = (Intent) para.args[4];
        if (intent == null) return;
        if ("qfun_internal".equals(intent.getStringExtra("from"))) return;
        String url = intent.getStringExtra("url");
        if (url == null) url = intent.getDataString();
        if (url == null) return;
        ComponentName component = intent.getComponent();
        if (component == null) return;
        String className = component.getShortClassName();
        if (!className.contains("QQBrowserActivity") && !className.contains("QQBrowserDelegationActivity")) return;
        if (!url.matches("(?i)^(https?|ftp)://.*|^www\\..*\\..*$")) return;
        String mode = getString("browser_config", "default_mode", "ask");
        para.setResult(null);
        if (mode.equals("internal")) {
            openInternal(url);
        } else if (mode.equals("external")) {
            openExternal(url);
        } else if (!mode.equals("block")) {
            showOpenDialog(url);
        }
    });
}

int dp2px(float dp) {
    return (int) (dp * context.getResources().getDisplayMetrics().density + 0.5f);
}

GradientDrawable cornerBg(int color, float radius) {
    GradientDrawable gd = new GradientDrawable();
    gd.setColor(color);
    gd.setCornerRadius(dp2px(radius));
    return gd;
}

GradientDrawable gradientBg(int c1, int c2, float radius) {
    GradientDrawable gd = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{c1, c2});
    gd.setCornerRadius(dp2px(radius));
    return gd;
}

void addPressFeedback(View view) {
    view.setOnTouchListener((v, event) -> {
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            v.animate().scaleX(0.93f).scaleY(0.93f).alpha(0.76f).setDuration(90).setInterpolator(new DecelerateInterpolator()).start();
        } else if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) {
            v.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(230).setInterpolator(new OvershootInterpolator(1.8f)).start();
        }
        return false;
    });
}

String getStatusText(int code) {
    if (code == 200) return "正常(200)";
    if (code == 204) return "无内容(204)";
    if (code == 206) return "部分内容(206)";
    if (code == 301) return "永久重定向(301)";
    if (code == 302) return "临时重定向(302)";
    if (code == 304) return "未修改(304)";
    if (code == 400) return "请求错误(400)";
    if (code == 401) return "需要授权(401)";
    if (code == 403) return "禁止访问(403)";
    if (code == 404) return "页面不存在(404)";
    if (code == 408) return "请求超时(408)";
    if (code == 429) return "请求过多(429)";
    if (code == 500) return "服务器内部错误(500)";
    if (code == 502) return "网关错误(502)";
    if (code == 503) return "服务不可用(503)";
    if (code == 504) return "网关超时(504)";
    return String.valueOf(code);
}

String formatSize(long bytes) {
    if (bytes <= 0) return "未知";
    if (bytes < 1024) return bytes + " B";
    if (bytes < 1048576) return String.format("%.1f KB", bytes / 1024.0);
    return String.format("%.2f MB", bytes / 1048576.0);
}

Map fetchUrlInfo(String rawUrl) {
    Map info = new LinkedHashMap();
    try {
        String full = rawUrl.startsWith("http") ? rawUrl : "http://" + rawUrl;
        URL url = new URL(full);
        info.put("协议", url.getProtocol().toUpperCase());
        info.put("域名", url.getHost());
        int port = url.getPort();
        if (port > 0) info.put("端口", String.valueOf(port));
        String path = url.getPath();
        if (path != null && path.length() > 1) info.put("路径", path);
        String query = url.getQuery();
        if (query != null && !query.isEmpty()) info.put("URL 参数", query.length() > 50 ? query.substring(0, 50) + "…" : query);
        String ref = url.getRef();
        if (ref != null && !ref.isEmpty()) info.put("锚点", "#" + ref);
        try {
            info.put("IP 地址", InetAddress.getByName(url.getHost()).getHostAddress());
        } catch (Exception ignored) {
            info.put("IP 地址", "解析失败");
        }
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("HEAD");
        conn.setConnectTimeout(6000);
        conn.setReadTimeout(6000);
        conn.setInstanceFollowRedirects(false);
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Android)");
        conn.connect();
        int code = conn.getResponseCode();
        info.put("HTTP 状态", getStatusText(code));
        info.put("页面大小", formatSize(conn.getContentLengthLong()));
        String ct = conn.getHeaderField("Content-Type");
        if (ct != null) info.put("内容类型", ct.contains(";") ? ct.substring(0, ct.indexOf(";")).trim() : ct.trim());
        String charset = null;
        if (ct != null && ct.contains("charset=")) charset = ct.substring(ct.indexOf("charset=") + 8).trim();
        if (charset != null && !charset.isEmpty()) info.put("字符编码", charset.toUpperCase());
        String server = conn.getHeaderField("Server");
        if (server != null) info.put("服务器", server);
        String powered = conn.getHeaderField("X-Powered-By");
        if (powered != null) info.put("技术栈", powered);
        String location = conn.getHeaderField("Location");
        if (location != null) info.put("重定向至", location.length() > 50 ? location.substring(0, 50) + "…" : location);
        String lastMod = conn.getHeaderField("Last-Modified");
        if (lastMod != null) info.put("最后修改", lastMod);
        String encoding = conn.getHeaderField("Content-Encoding");
        if (encoding != null) info.put("传输编码", encoding.toUpperCase());
        String cache = conn.getHeaderField("Cache-Control");
        if (cache != null) info.put("缓存策略", cache);
        String xframe = conn.getHeaderField("X-Frame-Options");
        if (xframe != null) info.put("内嵌限制", xframe);
        String strict = conn.getHeaderField("Strict-Transport-Security");
        if (strict != null) info.put("HSTS", "已启用");
        conn.disconnect();
    } catch (Exception e) {
        if (!info.containsKey("HTTP 状态")) info.put("HTTP 状态", "连接失败");
    }
    return info;
}

View makeDivider(Activity act, boolean dark) {
    View v = new View(act);
    v.setBackgroundColor(dark ? Color.parseColor("#2C2C2E") : Color.parseColor("#E5E5EA"));
    return v;
}

void addInfoRow(Activity act, LinearLayout parent, String label, String value, boolean dark) {
    LinearLayout row = new LinearLayout(act);
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setPadding(0, dp2px(7), 0, dp2px(7));
    TextView lv = new TextView(act);
    lv.setText(label);
    lv.setTextSize(14f);
    lv.setTextColor(dark ? Color.parseColor("#8E8E93") : Color.parseColor("#6C6C70"));
    TextView rv = new TextView(act);
    rv.setText(value);
    rv.setTextSize(14f);
    rv.setTextColor(dark ? Color.parseColor("#EBEBF5") : Color.parseColor("#1C1C1E"));
    rv.setGravity(Gravity.RIGHT);
    rv.setSingleLine(true);
    rv.setEllipsize(TextUtils.TruncateAt.END);
    LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, -2, 1f);
    llp.rightMargin = dp2px(8);
    row.addView(lv, llp);
    row.addView(rv, new LinearLayout.LayoutParams(0, -2, 1.4f));
    parent.addView(row);
}

TextView makeButton(Activity act, String text, int c1, int c2) {
    TextView btn = new TextView(act);
    btn.setText(text);
    btn.setTextSize(15.5f);
    btn.setTextColor(Color.WHITE);
    btn.setGravity(Gravity.CENTER);
    btn.setTypeface(Typeface.DEFAULT_BOLD);
    btn.setLetterSpacing(0.015f);
    btn.setBackground(gradientBg(c1, c2, 15));
    btn.setElevation(dp2px(3));
    addPressFeedback(btn);
    return btn;
}

void animateDismiss(View card, View dimView, Dialog dlg) {
    dimView.animate().alpha(0f).setDuration(200).setInterpolator(new AccelerateInterpolator()).start();
    card.animate().alpha(0f).scaleX(0.90f).scaleY(0.90f).setDuration(220).setInterpolator(new AccelerateInterpolator(1.5f))
            .withEndAction(() -> { try { dlg.dismiss(); } catch (Exception ignored) {} }).start();
}

void showOpenDialog(String rawUrl) {
    Activity act = getNowActivity();
    if (act == null) {
        openExternal(rawUrl);
        return;
    }
    new Thread(() -> {
        Map info = fetchUrlInfo(rawUrl);
        mainHandler.post(() -> {
            boolean dark = ThemeHelper.INSTANCE.isNightMode();
            String blurCfg = getString("browser_config", "blur_enabled", "true");
            boolean blurEnabled = "true".equals(blurCfg);

            Dialog dlg = new Dialog(act, android.R.style.Theme_Translucent_NoTitleBar);
            FrameLayout root = new FrameLayout(act);
            View dimView = new View(act);
            dimView.setBackgroundColor(dark ? Color.parseColor("#A8000000") : Color.parseColor("#88000000"));
            dimView.setOnClickListener(v -> dlg.dismiss());
            root.addView(dimView, new FrameLayout.LayoutParams(-1, -1));

            LinearLayout card = new LinearLayout(act);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp2px(18), dp2px(18), dp2px(18), dp2px(20));
            card.setBackground(cornerBg(dark ? Color.parseColor("#EC1C1C1E") : Color.parseColor("#F2FFFFFF"), 26));
            card.setElevation(dp2px(24));
            card.setClickable(true);
            card.setFocusable(true);
            int sw = act.getResources().getDisplayMetrics().widthPixels;
            FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams((int) (sw * 0.90f), -2);
            cardLp.gravity = Gravity.CENTER;
            root.addView(card, cardLp);

            LinearLayout titleRow = new LinearLayout(act);
            titleRow.setGravity(Gravity.CENTER_VERTICAL);
            titleRow.setPadding(0, 0, 0, dp2px(12));
            TextView titleTv = new TextView(act);
            titleTv.setText("打开链接");
            titleTv.setTextSize(18f);
            titleTv.setTypeface(Typeface.DEFAULT_BOLD);
            titleTv.setTextColor(dark ? Color.WHITE : Color.parseColor("#1C1C1E"));
            titleRow.addView(titleTv, new LinearLayout.LayoutParams(0, -2, 1f));

            TextView settingBtn = new TextView(act);
            settingBtn.setText("设置");
            settingBtn.setTextSize(15f);
            settingBtn.setTextColor(dark ? Color.parseColor("#ffffff") : Color.parseColor("#000000"));
            settingBtn.setGravity(Gravity.CENTER);
            settingBtn.setPadding(dp2px(8), 0, 0, 0);
            addPressFeedback(settingBtn);
            titleRow.addView(settingBtn);
            card.addView(titleRow);

            card.addView(makeDivider(act, dark), new LinearLayout.LayoutParams(-1, 1));

            TextView urlTv = new TextView(act);
            urlTv.setText(rawUrl);
            urlTv.setTextSize(12.5f);
            urlTv.setTextColor(dark ? Color.WHITE : Color.parseColor("#1C1C1E"));
            urlTv.setPadding(0, dp2px(10), 0, dp2px(10));
            urlTv.setMaxLines(3);
            urlTv.setTextIsSelectable(true);
            card.addView(urlTv);

            card.addView(makeDivider(act, dark), new LinearLayout.LayoutParams(-1, 1));

            LinearLayout infoSection = new LinearLayout(act);
            infoSection.setOrientation(LinearLayout.VERTICAL);
            infoSection.setPadding(0, dp2px(6), 0, 0);
            List allEntries = new ArrayList(info.entrySet());
            int alwaysShowCount = Math.min(4, allEntries.size());
            for (int j = 0; j < alwaysShowCount; j++) {
                Map.Entry en = (Map.Entry) allEntries.get(j);
                addInfoRow(act, infoSection, (String) en.getKey(), (String) en.getValue(), dark);
            }

            LinearLayout moreContent = new LinearLayout(act);
            moreContent.setOrientation(LinearLayout.VERTICAL);
            moreContent.setVisibility(View.GONE);
            moreContent.setAlpha(0f);
            for (int j = alwaysShowCount; j < allEntries.size(); j++) {
                Map.Entry en = (Map.Entry) allEntries.get(j);
                addInfoRow(act, moreContent, (String) en.getKey(), (String) en.getValue(), dark);
            }

            if (allEntries.size() > alwaysShowCount) {
                TextView moreTv = new TextView(act);
                moreTv.setText("更多信息  ▾");
                moreTv.setTextSize(13f);
                moreTv.setTextColor(Color.parseColor("#0A84FF"));
                moreTv.setPadding(0, dp2px(6), 0, dp2px(2));
                moreTv.setTypeface(Typeface.DEFAULT_BOLD);
                boolean[] expanded = {false};
                moreTv.setOnClickListener(v -> {
                    expanded[0] = !expanded[0];
                    if (expanded[0]) {
                        moreContent.setVisibility(View.VISIBLE);
                        moreContent.animate().alpha(1f).setDuration(260).setInterpolator(new DecelerateInterpolator()).start();
                        moreTv.setText("收起信息  ▴");
                    } else {
                        moreContent.animate().alpha(0f).setDuration(180).withEndAction(() -> moreContent.setVisibility(View.GONE)).start();
                        moreTv.setText("更多信息  ▾");
                    }
                });
                infoSection.addView(moreTv);
                infoSection.addView(moreContent);
            }
            card.addView(infoSection);

            LinearLayout.LayoutParams div2lp = new LinearLayout.LayoutParams(-1, 1);
            div2lp.topMargin = dp2px(8);
            card.addView(makeDivider(act, dark), div2lp);

            LinearLayout btnArea = new LinearLayout(act);
            btnArea.setOrientation(LinearLayout.VERTICAL);
            btnArea.setPadding(0, dp2px(14), 0, 0);

            TextView btnIn = makeButton(act, "在 QQ 内部打开", Color.parseColor("#0A84FF"), Color.parseColor("#0055D0"));
            TextView btnEx = makeButton(act, "使用外部浏览器", Color.parseColor("#30D158"), Color.parseColor("#1A9E40"));

            btnArea.addView(btnIn, new LinearLayout.LayoutParams(-1, dp2px(52)));
            LinearLayout.LayoutParams exLp = new LinearLayout.LayoutParams(-1, dp2px(52));
            exLp.topMargin = dp2px(10);
            btnArea.addView(btnEx, exLp);
            card.addView(btnArea);

            btnIn.setOnClickListener(v -> {
                animateDismiss(card, dimView, dlg);
                openInternal(rawUrl);
            });
            btnEx.setOnClickListener(v -> {
                animateDismiss(card, dimView, dlg);
                openExternal(rawUrl);
            });
            settingBtn.setOnClickListener(v -> showSettingsPanel(act, dlg, dark));

            dlg.setContentView(root);
            Window window = dlg.getWindow();
            if (window != null) {
                window.setBackgroundDrawable(new ColorDrawable(0));
                WindowManager.LayoutParams wlp = window.getAttributes();
                wlp.width = -1;
                wlp.height = -1;
                wlp.dimAmount = 0f;
                window.setAttributes(wlp);
                if (blurEnabled && Build.VERSION.SDK_INT >= 31) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
                    wlp = window.getAttributes();
                    wlp.setBlurBehindRadius(dp2px(35));
                    window.setAttributes(wlp);
                }
            }
            dlg.show();

            card.setAlpha(0f);
            card.setScaleX(0.85f);
            card.setScaleY(0.85f);
            card.setTranslationY(dp2px(22));
            dimView.setAlpha(0f);
            dimView.animate().alpha(1f).setDuration(300).setInterpolator(new DecelerateInterpolator()).start();
            card.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(450).setInterpolator(new OvershootInterpolator(1.1f)).start();
        });
    }).start();
}

void showSettingsPanel(Activity act, Dialog parentDlg, boolean dark) {
    Dialog sd = new Dialog(act, android.R.style.Theme_Translucent_NoTitleBar);
    FrameLayout root = new FrameLayout(act);

    View sdDim = new View(act);
    sdDim.setBackgroundColor(Color.parseColor("#78000000"));
    root.addView(sdDim, new FrameLayout.LayoutParams(-1, -1));
    sdDim.setOnClickListener(v -> sd.dismiss());

    LinearLayout sheet = new LinearLayout(act);
    sheet.setOrientation(LinearLayout.VERTICAL);
    sheet.setPadding(dp2px(20), dp2px(12), dp2px(20), dp2px(42));
    GradientDrawable sheetBg = new GradientDrawable();
    sheetBg.setColor(dark ? Color.parseColor("#1C1C1E") : Color.WHITE);
    sheetBg.setCornerRadii(new float[]{dp2px(22), dp2px(22), dp2px(22), dp2px(22), 0, 0, 0, 0});
    sheet.setBackground(sheetBg);
    sheet.setElevation(dp2px(16));
    sheet.setClickable(true);
    sheet.setFocusable(true);
    FrameLayout.LayoutParams sheetLp = new FrameLayout.LayoutParams(-1, -2);
    sheetLp.gravity = Gravity.BOTTOM;
    root.addView(sheet, sheetLp);

    View handle = new View(act);
    handle.setBackground(cornerBg(dark ? Color.parseColor("#48484A") : Color.parseColor("#C7C7CC"), 3));
    LinearLayout.LayoutParams handleLp = new LinearLayout.LayoutParams(dp2px(40), dp2px(5));
    handleLp.gravity = Gravity.CENTER_HORIZONTAL;
    handleLp.bottomMargin = dp2px(18);
    sheet.addView(handle, handleLp);

    TextView stitle = new TextView(act);
    stitle.setText("打开方式偏好");
    stitle.setTextSize(17f);
    stitle.setTypeface(Typeface.DEFAULT_BOLD);
    stitle.setTextColor(dark ? Color.WHITE : Color.parseColor("#1C1C1E"));
    stitle.setPadding(dp2px(2), 0, 0, dp2px(4));
    sheet.addView(stitle);

    TextView modeSubtitle = new TextView(act);
    modeSubtitle.setText("设置后将不再询问，直接按偏好打开");
    modeSubtitle.setTextSize(12.5f);
    modeSubtitle.setTextColor(dark ? Color.parseColor("#8E8E93") : Color.parseColor("#6C6C70"));
    modeSubtitle.setPadding(dp2px(2), 0, 0, dp2px(16));
    sheet.addView(modeSubtitle);

    String currentMode = getString("browser_config", "default_mode", "ask");
    String[] modeKeys = {"ask", "internal", "external", "block"};
    String[] modeLabels = {"每次询问", "内部打开", "外部打开", "禁止访问"};
    int[] modeColors = {Color.parseColor("#636366"), Color.parseColor("#0A84FF"), Color.parseColor("#30D158"), Color.parseColor("#FF453A")};

    LinearLayout modeRow = new LinearLayout(act);
    for (int i = 0; i < modeKeys.length; i++) {
        String mk = modeKeys[i];
        String ml = modeLabels[i];
        int mc = modeColors[i];
        boolean sel = currentMode.equals(mk);

        LinearLayout cell = new LinearLayout(act);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER);
        cell.setPadding(dp2px(4), dp2px(16), dp2px(4), dp2px(16));
        cell.setBackground(cornerBg(sel ? mc : (dark ? Color.parseColor("#2C2C2E") : Color.parseColor("#F2F2F7")), 14));

        TextView cellLabel = new TextView(act);
        cellLabel.setText(ml);
        cellLabel.setTextSize(13f);
        cellLabel.setGravity(Gravity.CENTER);
        cellLabel.setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        cellLabel.setTextColor(sel ? Color.WHITE : (dark ? Color.parseColor("#EBEBF5") : Color.parseColor("#1C1C1E")));
        cell.addView(cellLabel);
        LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(0, -2, 1f);
        if (i > 0) cellLp.leftMargin = dp2px(8);
        modeRow.addView(cell, cellLp);

        addPressFeedback(cell);
        cell.setOnClickListener(v -> {
            putString("browser_config", "default_mode", mk);
            updateMenuState();
            for (int j = 0; j < modeRow.getChildCount(); j++) {
                View child = modeRow.getChildAt(j);
                if (child instanceof LinearLayout) {
                    LinearLayout cl = (LinearLayout) child;
                    TextView label = (TextView) cl.getChildAt(0);
                    String key = modeKeys[j];
                    boolean isSelected = key.equals(mk);
                    cl.setBackground(cornerBg(isSelected ? modeColors[j] : (dark ? Color.parseColor("#2C2C2E") : Color.parseColor("#F2F2F7")), 14));
                    label.setTextColor(isSelected ? Color.WHITE : (dark ? Color.parseColor("#EBEBF5") : Color.parseColor("#1C1C1E")));
                    label.setTypeface(isSelected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                }
            }
        });
    }
    sheet.addView(modeRow, new LinearLayout.LayoutParams(-1, dp2px(70)));

    if (Build.VERSION.SDK_INT >= 31) {
        View sep = new View(act);
        sep.setBackgroundColor(dark ? Color.parseColor("#2C2C2E") : Color.parseColor("#E5E5EA"));
        LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(-1, 1);
        sepLp.topMargin = dp2px(22);
        sheet.addView(sep, sepLp);

        LinearLayout blurRow = new LinearLayout(act);
        blurRow.setGravity(Gravity.CENTER_VERTICAL);
        blurRow.setPadding(dp2px(2), dp2px(14), dp2px(2), dp2px(6));

        LinearLayout blurLeft = new LinearLayout(act);
        blurLeft.setOrientation(LinearLayout.VERTICAL);
        TextView blurTitle = new TextView(act);
        blurTitle.setText("背景模糊");
        blurTitle.setTextSize(16f);
        blurTitle.setTextColor(dark ? Color.WHITE : Color.parseColor("#1C1C1E"));
        TextView blurSub = new TextView(act);
        blurSub.setText("弹窗毛玻璃效果");
        blurSub.setTextSize(12f);
        blurSub.setTextColor(dark ? Color.parseColor("#8E8E93") : Color.parseColor("#6C6C70"));
        blurSub.setPadding(0, dp2px(2), 0, 0);
        blurLeft.addView(blurTitle);
        blurLeft.addView(blurSub);
        blurRow.addView(blurLeft, new LinearLayout.LayoutParams(0, -2, 1f));

        boolean blurOn = "true".equals(getString("browser_config", "blur_enabled", "true"));
        View customSwitch = makeToggle(act, blurOn, dark);
        blurRow.addView(customSwitch);
        sheet.addView(blurRow);
    }

    sd.setContentView(root);
    Window w = sd.getWindow();
    if (w != null) {
        w.setBackgroundDrawable(new ColorDrawable(0));
        WindowManager.LayoutParams wlp = w.getAttributes();
        wlp.width = -1;
        wlp.height = -1;
        wlp.dimAmount = 0f;
        w.setAttributes(wlp);
    }
    sd.show();

    int sh = act.getResources().getDisplayMetrics().heightPixels;
    sheet.setTranslationY(sh);
    sdDim.setAlpha(0f);
    sdDim.animate().alpha(1f).setDuration(280).setInterpolator(new DecelerateInterpolator()).start();
    sheet.animate().translationY(0).setDuration(400).setInterpolator(new DecelerateInterpolator(2.5f)).start();
}

View makeToggle(Activity act, boolean checked, boolean dark) {
    FrameLayout toggle = new FrameLayout(act);
    int width = dp2px(52);
    int height = dp2px(28);
    FrameLayout.LayoutParams toggleLp = new FrameLayout.LayoutParams(width, height);
    toggle.setLayoutParams(toggleLp);
    toggle.setClickable(true);

    GradientDrawable trackBg = new GradientDrawable();
    trackBg.setCornerRadius(dp2px(14));
    trackBg.setColor(Color.parseColor("#34C759"));
    toggle.setBackground(trackBg);

    View thumb = new View(act);
    int thumbSize = dp2px(24);
    FrameLayout.LayoutParams thumbLp = new FrameLayout.LayoutParams(thumbSize, thumbSize);
    thumbLp.gravity = Gravity.CENTER_VERTICAL | Gravity.LEFT;
    int margin = dp2px(2);
    thumbLp.setMargins(margin, 0, margin, 0);
    thumb.setBackground(cornerBg(Color.WHITE, 12));
    toggle.addView(thumb, thumbLp);

    updateToggleInternal(toggle, thumb, checked, dark);

    toggle.setOnClickListener(v -> {
        boolean cur = v.getTag() instanceof Boolean && (Boolean) v.getTag();
        boolean next = !cur;
        putString("browser_config", "blur_enabled", next ? "true" : "false");
        updateToggleInternal(toggle, thumb, next, dark);
    });

    return toggle;
}

void updateToggleInternal(View toggle, View thumb, boolean checked, boolean dark) {
    GradientDrawable trackBg = (GradientDrawable) toggle.getBackground();
    trackBg.setColor(checked ? Color.parseColor("#34C759") : (dark ? Color.parseColor("#48484A") : Color.parseColor("#E0E0E0")));

    FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) thumb.getLayoutParams();
    lp.gravity = Gravity.CENTER_VERTICAL | (checked ? Gravity.RIGHT : Gravity.LEFT);
    thumb.setLayoutParams(lp);

    toggle.setTag(checked);
}

void openInternal(String url) {
    Intent intent = new Intent(context, QQBrowserDelegationActivity.class);
    intent.putExtra("fling_action_key", 2);
    intent.putExtra("fling_code_key", context.hashCode());
    intent.putExtra("useDefBackText", true);
    intent.putExtra("param_force_internal_browser", true);
    intent.putExtra("url", url);
    intent.putExtra("from", "qfun_internal");
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    context.startActivity(intent);
}

void openExternal(String url) {
    if (url == null || url.isEmpty()) return;
    String fullUrl = url;
    if (!fullUrl.startsWith("http://") && !fullUrl.startsWith("https://") && !fullUrl.startsWith("ftp://")) {
        fullUrl = "http://" + fullUrl;
    }
    Uri uri = Uri.parse(fullUrl);
    Intent intent = new Intent(Intent.ACTION_VIEW, uri);
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
    context.startActivity(intent);
}

void updateMenuItemText(String oldName, String newName) {
    PluginManager manager = PluginManager.INSTANCE;
    Object currentPlugin = manager.getPlugins().stream()
            .filter(p -> p.getId().equals(pluginId))
            .findFirst().orElse(null);
    if (currentPlugin != null) {
        Map items = currentPlugin.getCompiler().getMenuItems();
        if (items.containsKey(oldName)) {
            Object callback = items.remove(oldName);
            items.put(newName, callback);
        }
    }
}

void updateMenuState() {
    String mode = getString("browser_config", "default_mode", "ask");
    String label;
    if (mode.equals("internal")) label = "当前模式：内部打开";
    else if (mode.equals("external")) label = "当前模式：外部打开";
    else if (mode.equals("block")) label = "当前模式：禁止访问";
    else label = "当前模式：每次询问";
    updateMenuItemText(currentMenuLabel, label);
    currentMenuLabel = label;
}

void menuBrowserMode(int type, String uin, String name) {
    putString("browser_config", "default_mode", "ask");
    updateMenuItemText(currentMenuLabel, "当前模式：每次询问");
    currentMenuLabel = "当前模式：每次询问";
    qqToast(2, "已重置为每次询问");
}

addItem(currentMenuLabel, "menuBrowserMode");
updateMenuState();

initBrowserHook();

void unLoadPlugin() {
	browserHook?.unhook();
}