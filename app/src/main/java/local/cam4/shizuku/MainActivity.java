package local.cam4.shizuku;

import android.app.Activity;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;
import java.io.OutputStream;
import java.util.*;
import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {
    private static final int BG = 0xFF0E1412, CARD = 0xFF1B2522, HOT = 0xFF1F4A40, TXT = 0xFFE8F0ED, DIM = 0xFF9DB0AA, ACC = 0xFF5EC8B0;
    private static final int REQ = 7;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private HandlerThread thread; private Handler bg;
    private ICam4 svc;
    private final List<String[]> rows = new ArrayList<>();   // {id, tappable, title, subtitle}
    private String header = "", report = "", currentId; private int fmtIdx;
    private byte[] lastJpeg;

    private ImageView img; private TextView status; private LinearLayout list; private Button bFormat, bSave;

    private final Shizuku.OnRequestPermissionResultListener permListener = (code, grant) -> {
        if (code == REQ) { if (grant == 0) bind(); else say("Shizuku permission denied. Tap Retry to ask again."); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        thread = new HandlerThread("ipc"); thread.start(); bg = new Handler(thread.getLooper());
        buildUi();
        Shizuku.addRequestPermissionResultListener(permListener);
        connect();
    }
    @Override protected void onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permListener);
        callSafe(() -> svc.stop()); thread.quitSafely(); super.onDestroy();
    }
    @Override protected void onPause() { callSafe(() -> svc.stop()); super.onPause(); }

    // ---------- Shizuku ----------
    private void connect() {
        if (!Shizuku.pingBinder()) { say("Shizuku isn't running. Start it (you already have rish, so run `sh /storage/.../start.sh` or open the Shizuku app), then tap Retry."); return; }
        if (Shizuku.isPreV11()) { say("This Shizuku version is too old. Update the Shizuku app."); return; }
        if (Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED) bind();
        else { say("Asking Shizuku for permission..."); Shizuku.requestPermission(REQ); }
    }

    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder binder) {
            if (binder == null || !binder.pingBinder()) { say("Helper didn't start. Tap Retry."); return; }
            svc = ICam4.Stub.asInterface(binder); say("Helper running with shell access. Scanning cameras...");
            scan();
        }
        @Override public void onServiceDisconnected(ComponentName n) { svc = null; }
    };

    private void bind() {
        try {
            Shizuku.UserServiceArgs args = new Shizuku.UserServiceArgs(
                    new ComponentName(getPackageName(), UserService.class.getName()))
                    .daemon(false).processNameSuffix("cam4").debuggable(false).version(1);
            Shizuku.bindUserService(args, conn);
        } catch (Throwable e) { say("Could not start helper: " + e); }
    }

    private void scan() {
        bg.post(() -> {
            List<String> raw;
            try { raw = svc.scan(); } catch (Throwable e) { say("Scan failed: " + e); return; }
            List<String[]> parsed = new ArrayList<>(); StringBuilder rep = new StringBuilder(); String head = "";
            for (String line : raw) {
                if (line.startsWith("\u0000")) { head = line.substring(1); continue; }
                String[] f = line.split("\u0001", -1);
                if (f.length >= 4) { parsed.add(f); rep.append(f[2]).append('\n').append(f[3]).append("\n\n"); }
            }
            final String fh = head, fr = rep.toString(); final List<String[]> fp = parsed;
            ui.post(() -> {
                header = fh; report = fh + "\n" + fr; rows.clear(); rows.addAll(fp); render();
                int k = 0; for (String[] r : fp) if (r[2].contains("spectral")) k++;
                status.setText(fp.size() + " cameras readable now. " + (k > 0 ? k + " look like the 4th/spectral — tap one." : "Tap a camera."));
            });
        });
    }

    // ---------- UI ----------
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private TextView text(String s, int sp, int c) { TextView t = new TextView(this); t.setText(s); t.setTextSize(sp); t.setTextColor(c); return t; }
    private Button button(String s, LinearLayout row, View.OnClickListener l) {
        Button b = new Button(this); b.setText(s); b.setAllCaps(false); b.setTextSize(13); b.setOnClickListener(l);
        row.addView(b, new LinearLayout.LayoutParams(0, dp(48), 1)); return b;
    }
    private void buildUi() {
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(BG);
        img = new ImageView(this); img.setBackgroundColor(Color.BLACK); img.setScaleType(ImageView.ScaleType.FIT_CENTER);
        root.addView(img, new LinearLayout.LayoutParams(-1, 0, 5));
        status = text("Starting", 14, TXT); status.setPadding(dp(12), dp(8), dp(12), dp(4)); status.setMaxLines(6); status.setTextIsSelectable(true);
        root.addView(status);
        LinearLayout r1 = new LinearLayout(this); r1.setPadding(dp(6), 0, dp(6), 0);
        button("Retry", r1, v -> connect());
        bFormat = button("Format", r1, v -> { if (currentId != null) open(currentId, fmtIdx + 1); });
        bSave = button("Save", r1, v -> save());
        button("Copy report", r1, v -> {
            ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Cam4", report));
            Toast.makeText(this, "Report copied", Toast.LENGTH_SHORT).show();
        });
        root.addView(r1);
        ScrollView sv = new ScrollView(this);
        list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL); list.setPadding(dp(10), dp(4), dp(10), dp(16));
        sv.addView(list); root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 4));
        setContentView(root);
    }
    private void say(String s) { ui.post(() -> status.setText(s)); }
    private void render() {
        list.removeAllViews();
        for (String[] r : rows) {
            boolean hot = r[2].contains("spectral"); boolean tappable = r[1].equals("1");
            LinearLayout c = new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL); c.setPadding(dp(12), dp(9), dp(12), dp(9));
            GradientDrawable d = new GradientDrawable(); d.setColor(hot ? HOT : CARD); d.setCornerRadius(dp(8)); c.setBackground(d);
            c.addView(text(r[2] + (r[0].equals(currentId) ? "  · selected" : ""), 15, TXT));
            c.addView(text(r[3], 12, DIM));
            if (tappable) c.setOnClickListener(v -> open(r[0], 0));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.topMargin = dp(6); list.addView(c, p);
        }
    }

    private final ICam4Cb cb = new ICam4Cb.Stub() {
        @Override public void info(String id, String s) { ui.post(() -> { if (id.equals(currentId)) status.setText("Camera " + id + ": " + s); }); }
        @Override public void frame(byte[] jpeg) {
            lastJpeg = jpeg;
            Bitmap b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
            if (b != null) ui.post(() -> img.setImageBitmap(b));
        }
    };

    private void open(String id, int idx) {
        if (svc == null) { say("Helper not ready. Tap Retry."); return; }
        currentId = id; fmtIdx = idx; render();
        bg.post(() -> { try { svc.stream(id, idx, cb); } catch (Throwable e) { say("stream failed: " + e); } });
    }

    private void save() {
        if (lastJpeg == null) { say("Nothing live to save yet"); return; }
        final byte[] data = lastJpeg; final String id = currentId;
        bg.post(() -> {
            ContentValues v = new ContentValues();
            String name = "cam" + id + "_" + System.currentTimeMillis() + ".jpg";
            v.put(MediaStore.Images.Media.DISPLAY_NAME, name); v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            v.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Cam4Viewer");
            try {
                android.net.Uri u = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                try (OutputStream o = getContentResolver().openOutputStream(u)) { o.write(data); }
                say("Saved to Pictures/Cam4Viewer/" + name);
            } catch (Exception e) { say("Could not save: " + e); }
        });
    }

    private interface Call { void run() throws Exception; }
    private void callSafe(Call c) { try { if (svc != null) c.run(); } catch (Throwable ignored) {} }
}
