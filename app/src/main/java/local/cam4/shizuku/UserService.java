package local.cam4.shizuku;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.hardware.camera2.*;
import android.hardware.camera2.params.*;
import android.media.Image;
import android.media.ImageReader;
import android.os.*;
import android.util.Size;
import android.util.SizeF;
import android.view.Surface;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;

/**
 * Runs inside a process that Shizuku starts with the shell UID (2000), which holds
 * android.permission.SYSTEM_CAMERA. So the camera calls here reach IDs that a normal
 * app is refused. The app process only ever sees the text report and JPEG frames.
 */
public final class UserService extends ICam4.Stub {
    private static final int MAX_ID = 60;
    private final CameraManager cm;
    private final Handler bg;
    private int gen;
    private CameraDevice device;
    private CameraCaptureSession session;
    private ImageReader reader;
    private long lastSent;
    private final Map<String,String> parents = new HashMap<>();   // physical id -> logical parent, filled by scan()

    @Keep public UserService() { this(null); }
    @Keep public UserService(Context context) {
        Context c = context != null ? context : systemContext();
        cm = (CameraManager) c.getSystemService(Context.CAMERA_SERVICE);
        HandlerThread t = new HandlerThread("cam4"); t.start(); bg = new Handler(t.getLooper());
    }

    private static Context systemContext() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object thread = at.getMethod("systemMain").invoke(null);
            return (Context) at.getMethod("getSystemContext").invoke(thread);
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    @interface Keep {}

    private static String msg(Throwable e) {
        String m = e.getMessage(); return e.getClass().getSimpleName() + (m == null ? "" : ": " + m);
    }
    private static String modeName(int f) {
        switch (f) {
            case ImageFormat.YUV_420_888: return "YUV";
            case ImageFormat.Y8: return "Y8";
            case ImageFormat.RAW_SENSOR: return "RAW16";
            case ImageFormat.RAW10: return "RAW10";
            case ImageFormat.RAW12: return "RAW12";
            default: return "fmt" + f;
        }
    }
    private static final int[] FMTS = { ImageFormat.YUV_420_888, ImageFormat.RAW_SENSOR, ImageFormat.RAW10, ImageFormat.RAW12, ImageFormat.Y8 };

    private StreamConfigurationMap mapOf(CameraCharacteristics ch) {
        // Reading this key builds a StreamConfigurationMap; a vendor HAL format the AOSP
        // framework doesn't know (seen as 0x1000 on some units) makes the getter throw.
        try { return ch == null ? null : ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP); }
        catch (Throwable e) { return null; }
    }
    private List<Integer> formatsOf(CameraCharacteristics ch) {
        List<Integer> out = new ArrayList<>();
        StreamConfigurationMap m = mapOf(ch);
        if (m == null) { out.add(ImageFormat.YUV_420_888); return out; }
        for (int f : FMTS) { Size[] s; try { s = m.getOutputSizes(f); } catch (Throwable e) { s = null; }
            if (s != null && s.length > 0) out.add(f); }
        if (out.isEmpty()) out.add(ImageFormat.YUV_420_888);
        return out;
    }
    private Size pick(CameraCharacteristics ch, int fmt) {
        StreamConfigurationMap m = mapOf(ch);
        Size[] all;
        try { all = m == null ? null : m.getOutputSizes(fmt); } catch (Throwable e) { all = null; }
        if (all == null || all.length == 0) return new Size(640, 480);
        Size best = null, min = all[0];
        for (Size s : all) {
            long a = (long) s.getWidth() * s.getHeight();
            if (a < (long) min.getWidth() * min.getHeight()) min = s;
            if (a <= 1600L * 1200 && (best == null || a > (long) best.getWidth() * best.getHeight())) best = s;
        }
        return best != null ? best : min;
    }

    /** One line per readable camera: id \u0001 tappable \u0001 title \u0001 subtitle. */
    @Override public List<String> scan() {
        List<String> out = new ArrayList<>();
        Set<String> ids = new LinkedHashSet<>();
        Map<String, String> parent = parents; parent.clear();
        try { ids.addAll(Arrays.asList(cm.getCameraIdList())); } catch (Exception ignored) {}
        try {
            java.lang.reflect.Method nl = CameraManager.class.getMethod("getCameraIdListNoLazy");
            for (String s : (String[]) nl.invoke(cm)) ids.add(s);
        } catch (Throwable ignored) {}
        for (String l : new ArrayList<>(ids)) try {
            for (String p : cm.getCameraCharacteristics(l).getPhysicalCameraIds()) { ids.add(p); parent.putIfAbsent(p, l); }
        } catch (Exception ignored) {}
        for (int i = 0; i <= MAX_ID; i++) ids.add(String.valueOf(i));
        StringBuilder head = new StringBuilder("Cam4 Shizuku 1.0 (shell uid)\n" + Build.MANUFACTURER + " " + Build.MODEL
                + ", Android " + Build.VERSION.RELEASE + "\n");
        for (String id : ids) {
            CameraCharacteristics ch;
            try { ch = cm.getCameraCharacteristics(id); }
            catch (IllegalArgumentException e) { continue; }   // truly no such camera
            catch (Throwable e) { out.add(id + "\u0001" + 0 + "\u0001Camera " + id + "\u0001still refused: " + msg(e)); continue; }
            try {
            Integer face = ch.get(CameraCharacteristics.LENS_FACING);
            Size arr = ch.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE);
            Integer cfa = ch.get(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT);
            float[] fl = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
            SizeF phys = ch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
            int[] caps = ch.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
            boolean sys = false, depth = false, logical = false;
            if (caps != null) for (int c : caps) {
                if (c == CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA) logical = true;
                if (c == CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_DEPTH_OUTPUT) depth = true;
                if (c == CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_SYSTEM_CAMERA) sys = true;
            }
            boolean front = face != null && face == CameraCharacteristics.LENS_FACING_FRONT;
            boolean mono = cfa != null && (cfa == 5 || cfa == 6);
            double mp = arr == null ? 0 : arr.getWidth() * (double) arr.getHeight() / 1e6;
            List<Integer> fmts = formatsOf(ch);
            StringBuilder sub = new StringBuilder(front ? "front" : "rear");
            if (arr != null) sub.append(String.format(Locale.US, ", %dx%d (%.1f MP)", arr.getWidth(), arr.getHeight(), mp));
            if (fl != null && fl.length > 0) sub.append(String.format(Locale.US, ", %.2f mm", fl[0]));
            if (phys != null) sub.append(String.format(Locale.US, ", sensor %.2fx%.2f mm", phys.getWidth(), phys.getHeight()));
            if (cfa != null) sub.append(", CFA ").append(cfa).append(mono ? " (mono/NIR)" : "");
            if (sys) sub.append(", SYSTEM"); if (depth) sub.append(", depth"); if (logical) sub.append(", combined");
            if (parent.get(id) != null) sub.append(", part of ").append(parent.get(id));
            sub.append("\nformats:"); for (int f : fmts) sub.append(' ').append(modeName(f)).append(' ').append(pick(ch, f));
            boolean spectral = sys || mono || (mp > 0 && mp <= 5 && !front && !logical);
            String title = "Camera " + id + (sys ? "  · system" : "") + (spectral ? "  · likely spectral/4th" : "");
            out.add(id + "\u0001" + (logical ? 0 : 1) + "\u0001" + title + "\u0001" + sub);
            } catch (Throwable e) {
                out.add(id + "\u0001" + 1 + "\u0001Camera " + id + "  · readable\u0001specs partly failed (" + msg(e) + ") — tap to try anyway");
            }
        }
        out.add(0, "\u0000" + head);   // header line, not a camera
        return out;
    }

    @SuppressLint("MissingPermission")
    @Override public void stream(String id, int fmtIndex, ICam4Cb cb) {
        bg.post(() -> {
            close(); final int g = ++gen;
            CameraCharacteristics ch;
            try { ch = cm.getCameraCharacteristics(id); } catch (Exception e) { info(cb, id, "cannot read: " + msg(e)); return; }
            List<Integer> fmts = formatsOf(ch);
            int fmt = fmts.get(((fmtIndex % fmts.size()) + fmts.size()) % fmts.size());
            Size size = pick(ch, fmt);
            final int rot; Integer o = ch.get(CameraCharacteristics.SENSOR_ORIENTATION); rot = o == null ? 0 : o;
            info(cb, id, "opening, " + modeName(fmt) + " " + size);
            reader = ImageReader.newInstance(size.getWidth(), size.getHeight(), fmt, 3);
            reader.setOnImageAvailableListener(r -> onFrame(r, fmt, rot, cb, g, id), bg);
            open(id, false, fmt, size, rot, cb, g);
        });
    }

    /** Opens the camera. viaParent opens the logical parent and asks it for this lens only,
     *  the way some devices require for a physical sub-camera. Falls back to it on error. */
    @SuppressLint("MissingPermission")
    private void open(String id, boolean viaParent, int fmt, Size size, int rot, ICam4Cb cb, int g) {
        if (g != gen || reader == null) return;
        final Surface surface = reader.getSurface();
        final String parent = parents.get(id);
        final String openId = viaParent && parent != null ? parent : id;
        try {
            cm.openCamera(openId, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice d) {
                    if (g != gen) { d.close(); return; } device = d;
                    try {
                        OutputConfiguration oc = new OutputConfiguration(surface);
                        if (viaParent) oc.setPhysicalCameraId(id);
                        CaptureRequest.Builder rb = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                        rb.addTarget(surface);
                        d.createCaptureSession(new SessionConfiguration(SessionConfiguration.SESSION_REGULAR,
                            Collections.singletonList(oc), r -> bg.post(r),
                            new CameraCaptureSession.StateCallback() {
                                @Override public void onConfigured(CameraCaptureSession s) {
                                    if (g != gen) return; session = s;
                                    try { s.setRepeatingRequest(rb.build(), null, bg);
                                          info(cb, id, "live, " + modeName(fmt) + " " + size + (viaParent ? " via " + parent : "")); }
                                    catch (Exception e) { info(cb, id, "configured but no feed: " + msg(e)); }
                                }
                                @Override public void onConfigureFailed(CameraCaptureSession s) {
                                    retryOrFail(id, viaParent, fmt, size, rot, cb, g, modeName(fmt) + " rejected, tap Format");
                                }
                            }));
                    } catch (Exception e) { retryOrFail(id, viaParent, fmt, size, rot, cb, g, "session failed: " + msg(e)); }
                }
                @Override public void onDisconnected(CameraDevice d) { d.close(); if (g == gen) info(cb, id, "disconnected"); }
                @Override public void onError(CameraDevice d, int e) {
                    d.close(); retryOrFail(id, viaParent, fmt, size, rot, cb, g, "camera error " + e);
                }
            }, bg);
        } catch (Throwable e) { retryOrFail(id, viaParent, fmt, size, rot, cb, g, "refused: " + msg(e)); }
    }

    private void retryOrFail(String id, boolean viaParent, int fmt, Size size, int rot, ICam4Cb cb, int g, String why) {
        if (g != gen) return;
        if (!viaParent && parents.get(id) != null) { if (device != null) { device.close(); device = null; } open(id, true, fmt, size, rot, cb, g); }
        else info(cb, id, why);
    }

    private void onFrame(ImageReader r, int fmt, int rot, ICam4Cb cb, int g, String id) {
        Image im = null;
        try {
            im = r.acquireLatestImage();
            if (im == null || g != gen) return;
            long now = SystemClock.uptimeMillis(); if (now - lastSent < 90) return; lastSent = now;
            Image.Plane[] p = im.getPlanes(); int w = im.getWidth(), h = im.getHeight();
            Frames f;
            if (fmt == ImageFormat.YUV_420_888)
                f = Frames.yuv(p[0].getBuffer(), p[0].getRowStride(), p[0].getPixelStride(), p[1].getBuffer(), p[2].getBuffer(),
                        p[1].getRowStride(), p[1].getPixelStride(), w, h, 1000);
            else {
                ByteBuffer d = p[0].getBuffer().order(ByteOrder.LITTLE_ENDIAN);
                int bits = fmt == ImageFormat.RAW_SENSOR ? 16 : fmt == ImageFormat.RAW10 ? 10 : fmt == ImageFormat.RAW12 ? 12 : 8;
                f = Frames.gray(d, p[0].getRowStride(), bits, w, h, 1000);
            }
            Bitmap b = Bitmap.createBitmap(f.px, f.w, f.h, Bitmap.Config.ARGB_8888);
            if (rot != 0) { Matrix m = new Matrix(); m.postRotate(rot); b = Bitmap.createBitmap(b, 0, 0, f.w, f.h, m, false); }
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.JPEG, 85, bos);
            try { cb.frame(bos.toByteArray()); } catch (Exception ignored) {}
        } catch (Throwable e) { info(cb, id, "frame error: " + msg(e)); }
        finally { if (im != null) im.close(); }
    }

    private void info(ICam4Cb cb, String id, String s) { try { cb.info(id, s); } catch (Exception ignored) {} }

    @Override public void stop() { bg.post(this::close); }
    private void close() {
        gen++;
        if (session != null) try { session.close(); } catch (RuntimeException ignored) {} session = null;
        if (device != null) device.close(); device = null;
        if (reader != null) reader.close(); reader = null;
    }
    @Override public void destroy() { try { close(); } catch (Throwable ignored) {} System.exit(0); }
}
