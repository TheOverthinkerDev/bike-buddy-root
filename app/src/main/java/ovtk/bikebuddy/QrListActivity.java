package ovtk.bikebuddy;

import android.app.Activity;
import android.content.Intent;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/** The driver's payment QR codes: add one, rename or re-crop it, delete it. */
public class QrListActivity extends Activity {
    private LinearLayout group;
    private TextView add, show, empty;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        final int variant = Dyn.col(this, R.color.on_surface_variant);

        final Screen sc = new Screen(this, "Mã QR thanh toán", true);
        ScrollView sv = new ScrollView(this);
        LinearLayout root = Ui.column(this);
        root.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), Ui.dp(this, 24));
        sv.addView(root);
        sv.setOnScrollChangeListener((v, x, y, ox, oy) -> sc.setLifted(y > 0));

        TextView desc = Ui.text(this,
                "Ảnh mã QR nhận tiền của bạn. Mở từ nút ảo: mã hiện toàn màn hình với độ sáng "
                        + "cao nhất để khách quét. Ảnh chỉ lưu trong máy này.",
                Ui.BODY_M, variant);
        desc.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 16));
        root.addView(desc);

        group = Ui.column(this);
        root.addView(group);
        empty = Ui.text(this, "Chưa có mã nào.", Ui.BODY_L, Dyn.col(this, R.color.on_surface));
        empty.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        root.addView(empty);

        add = Ui.button(this, "Thêm mã QR", Ui.B_FILLED, 56);
        add.setOnClickListener(v -> startActivity(new Intent(this, QrEditActivity.class)));
        LinearLayout.LayoutParams ap = Ui.lp(Ui.MATCH, Ui.WRAP, 0);
        ap.topMargin = Ui.dp(this, 24);
        root.addView(add, ap);

        show = Ui.button(this, "Mở toàn màn hình", Ui.B_OUTLINED, 56);
        show.setOnClickListener(v -> startActivity(new Intent(this, QrShowActivity.class)));
        LinearLayout.LayoutParams sp = Ui.lp(Ui.MATCH, Ui.WRAP, 0);
        sp.topMargin = Ui.dp(this, 8);
        root.addView(show, sp);

        sc.show(sv, root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        group.removeAllViews();
        List<Qr.Item> items = Qr.list();
        BitmapFactory.Options small = new BitmapFactory.Options();
        small.inSampleSize = 4;
        for (final Qr.Item it : items) {
            final String name = it.name.isEmpty() ? "Chưa đặt tên" : it.name;
            ImageView del = Ui.iconButton(this, R.drawable.ic_delete, "Xoá " + name);
            del.setOnClickListener(v -> Ui.confirm(this, "Xoá mã QR này?",
                    "“" + name + "” sẽ bị xoá khỏi Bike Buddy. Ảnh gốc trong máy bạn vẫn còn nguyên.",
                    "Xoá", () -> {
                        Qr.delete(it.id);
                        render();
                    }));
            LinearLayout r = Ui.listItem(this, 0, name, "Chạm để sửa", del, null);
            ImageView thumb = new ImageView(this);
            thumb.setImageBitmap(BitmapFactory.decodeFile(Qr.file(it.id).getPath(), small));
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setBackground(Ui.shape(this, Dyn.col(this, R.color.surface_container_highest), Ui.R_SM));
            thumb.setClipToOutline(true);
            LinearLayout.LayoutParams tp = Ui.lp(Ui.dp(this, 56), Ui.dp(this, 56), 0);
            tp.setMarginEnd(Ui.dp(this, 16));
            r.addView(thumb, 0, tp);
            r.setOnClickListener(v -> startActivity(
                    new Intent(this, QrEditActivity.class).putExtra(QrEditActivity.EX_ID, it.id)));
            group.addView(r);
        }
        Ui.sealGroup(group);
        empty.setVisibility(items.isEmpty() ? TextView.VISIBLE : TextView.GONE);
        add.setEnabled(items.size() < Qr.MAX);
        show.setEnabled(!items.isEmpty());
    }
}
