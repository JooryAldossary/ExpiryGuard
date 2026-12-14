package com.expiryguard.app;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class DialogUtils {
    private DialogUtils() { }

    private static Dialog base(Activity a, int layout) {
        Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(layout);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int margin = (int) (24 * a.getResources().getDisplayMetrics().density);
            int width = a.getResources().getDisplayMetrics().widthPixels - 2 * margin;
            w.setLayout(Math.min(width, (int) (420 * a.getResources().getDisplayMetrics().density)),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        return d;
    }

    public static void showDelete(Activity a, Product p, Runnable onConfirm) {
        Dialog d = base(a, R.layout.dialog_delete);
        ((TextView) d.findViewById(R.id.tvDeleteMessage))
                .setText(a.getString(R.string.delete_message, p.name));
        d.findViewById(R.id.btnCancel).setOnClickListener(v -> d.dismiss());
        d.findViewById(R.id.btnConfirmDelete).setOnClickListener(v -> {
            d.dismiss();
            onConfirm.run();
        });
        d.show();
    }

    public static void showPhoto(Activity a, Product p) {
        Bitmap full = p.hasPhoto() ? PhotoUtils.load(p.photoPath, 2048) : null;
        if (full != null) {
            Dialog viewer = new Dialog(a, android.R.style.Theme_Material_NoActionBar);
            viewer.requestWindowFeature(Window.FEATURE_NO_TITLE);
            viewer.setContentView(R.layout.dialog_photo_fullscreen);
            ((TextView) viewer.findViewById(R.id.tvFullPhotoTitle)).setText(p.name);
            ImageView image = viewer.findViewById(R.id.ivFullPhoto);
            image.setContentDescription(a.getString(R.string.view_photo_of, p.name));
            image.setImageBitmap(full);
            viewer.findViewById(R.id.btnFullPhotoClose).setOnClickListener(v -> viewer.dismiss());
            viewer.show();
            Window window = viewer.getWindow();
            if (window != null) {
                window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
                window.setBackgroundDrawable(new ColorDrawable(Color.BLACK));
                window.setStatusBarColor(Color.BLACK);
                window.setNavigationBarColor(Color.BLACK);
            }
            return;
        }
        Dialog d = base(a, R.layout.dialog_photo);
        ((TextView) d.findViewById(R.id.tvPhotoTitle)).setText(p.name);
        ImageView big = d.findViewById(R.id.ivPhotoLarge);
        LinearLayout none = d.findViewById(R.id.noPhotoGroup);
        ImageView icon = d.findViewById(R.id.ivPhotoIcon);

        big.setVisibility(View.GONE);
        none.setVisibility(View.VISIBLE);
        icon.setImageResource(ExpiryUtils.categoryIcon(p.category));
        if (p.hasPhoto()) ((TextView) d.findViewById(R.id.tvNoPhoto)).setText(R.string.msg_photo_failed);
        d.findViewById(R.id.btnClose).setOnClickListener(v -> d.dismiss());
        d.show();
    }
}
