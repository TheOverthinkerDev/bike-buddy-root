package ovtk.bikebuddy;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * One payment QR: its name and the square cut out of a picture the driver chose. With no id in
 * the intent this adds a new one and goes straight to the picture chooser.
 */
public class QrEditActivity extends Activity {
    static final String EX_ID = "id";
    private static final int PICK = 1;
    /** Longest side a chosen picture is decoded at: plenty for a 1080px square, light on memory. */
    private static final int MAX_DECODE = 2400;

    private String id;
    private EditText name;
    private CropView crop;
    private TextView save;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        id = getIntent().getStringExtra(EX_ID);
        final int variant = Dyn.col(this, R.color.on_surface_variant);

        final Screen sc = new Screen(this, id == null ? "Thêm mã QR" : "Sửa mã QR", true);
        ScrollView sv = new ScrollView(this);
        LinearLayout root = Ui.column(this);
        root.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 24));
        sv.addView(root);
        sv.setOnScrollChangeListener((v, x, y, ox, oy) -> sc.setLifted(y > 0));

        TextView label = Ui.text(this, "Tên hiện trên nút chọn mã", Ui.LABEL_L, variant);
        label.setPadding(0, 0, 0, Ui.dp(this, 8));
        root.addView(label);
        name = Ui.field(this, "Ví dụ: Vietcombank", Qr.NAME_LEN);
        if (id != null && b == null) name.setText(Qr.name(id));
        root.addView(name, Ui.lp(Ui.MATCH, Ui.WRAP, 0));

        TextView how = Ui.text(this,
                "Kéo để dời ảnh, chụm hai ngón để phóng to. Đặt mã QR vừa khít trong khung vuông.",
                Ui.BODY_M, variant);
        how.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 12));
        root.addView(how);

        crop = new CropView(this);
        crop.setBackgroundColor(Dyn.col(this, R.color.surface_container_highest));
        root.addView(crop, Ui.lp(Ui.MATCH, Ui.WRAP, 0));

        TextView pick = Ui.button(this, "Chọn ảnh khác", Ui.B_OUTLINED, 56);
        pick.setOnClickListener(v -> pick());
        LinearLayout.LayoutParams pp = Ui.lp(Ui.MATCH, Ui.WRAP, 0);
        pp.topMargin = Ui.dp(this, 16);
        root.addView(pick, pp);

        save = Ui.button(this, "Lưu mã QR", Ui.B_FILLED, 56);
        save.setEnabled(false);
        save.setOnClickListener(v -> save());
        LinearLayout.LayoutParams sp = Ui.lp(Ui.MATCH, Ui.WRAP, 0);
        sp.topMargin = Ui.dp(this, 8);
        root.addView(save, sp);

        sc.show(sv, root);

        if (id != null) {
            new Thread(() -> {
                final Bitmap bmp = Qr.load(id);
                runOnUiThread(() -> setPicture(bmp));
            }).start();
        } else if (b == null) {
            pick();
        }
    }

    private void pick() {
        try {
            startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), PICK);
        } catch (Throwable t) {
            App.toast("Máy không có ứng dụng nào để chọn ảnh");
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK) return;
        final Uri uri = result == RESULT_OK && data != null ? data.getData() : null;
        if (uri == null) {
            if (!crop.hasBitmap() && id == null) finish(); // nothing chosen for a new code
            return;
        }
        new Thread(() -> {
            Bitmap bmp = null;
            try {
                bmp = ImageDecoder.decodeBitmap(
                        ImageDecoder.createSource(getContentResolver(), uri), (d, info, src) -> {
                            int longest = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                            int n = 1;
                            while (longest / n > MAX_DECODE) n *= 2;
                            d.setTargetSampleSize(n);
                            d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                        });
            } catch (Throwable ignored) { }
            final Bitmap got = bmp;
            runOnUiThread(() -> {
                if (got == null) App.toast("Không đọc được ảnh này");
                setPicture(got);
            });
        }).start();
    }

    private void setPicture(Bitmap bmp) {
        if (isDestroyed()) return;
        if (bmp != null) crop.setBitmap(bmp);
        save.setEnabled(crop.hasBitmap());
        if (!crop.hasBitmap() && id == null) finish();
    }

    private void save() {
        final Bitmap out = crop.crop(Qr.SIDE);
        if (out == null) return;
        String n = name.getText().toString().trim();
        if (n.isEmpty()) n = id == null ? "Mã QR " + (Qr.list().size() + 1) : "Mã QR";
        final String label = n;
        save.setEnabled(false);
        new Thread(() -> {
            final String saved = Qr.save(id, label, out);
            runOnUiThread(() -> {
                if (saved == null) {
                    App.toast("Không lưu được mã QR");
                    save.setEnabled(true);
                    return;
                }
                if (id == null) Qr.setLast(saved);
                finish();
            });
        }).start();
    }
}
