package com.expiryguard.app;

import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import com.google.android.material.card.MaterialCardView;

public class ProductDetailsActivity extends AppCompatActivity {
    public static final String EXTRA_PRODUCT_ID = "product_id";

    private DatabaseHelper db;
    private long productId;
    private Product product;
    private boolean deleting;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_product_details);
        db = new DatabaseHelper(this);
        productId = getIntent().getLongExtra(EXTRA_PRODUCT_ID, -1);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnEdit).setOnClickListener(v ->
                startActivity(new Intent(this, AddEditProductActivity.class)
                        .putExtra(AddEditProductActivity.EXTRA_PRODUCT_ID, productId)));
        findViewById(R.id.btnDelete).setOnClickListener(v -> {
            if (product == null || deleting) return;
            DialogUtils.showDelete(this, product, () -> {
                Product current = findProduct();
                if (current == null) { closeUnavailable(); return; }
                if (CloudAccounts.enabled()) {
                    if (CloudAccounts.isOffline(this)) {
                        Toast.makeText(this, R.string.err_no_internet, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    deleting = true;
                    findViewById(R.id.btnDelete).setEnabled(false);
                    findViewById(R.id.btnEdit).setEnabled(false);
                    Toast.makeText(this, R.string.sync_delete, Toast.LENGTH_SHORT).show();
                    try {
                        CloudProducts.delete(this, db, current, (committed, cached, error) -> {
                            deleting = false;
                            if (isFinishing() || isDestroyed()) return;
                            findViewById(R.id.btnDelete).setEnabled(true);
                            findViewById(R.id.btnEdit).setEnabled(true);
                            int message = committed ? (cached ? R.string.msg_deleted : R.string.sync_cache_failed)
                                    : (error != 0 ? error : R.string.err_delete_failed);
                            Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
                            if (committed || error == R.string.msg_product_unavailable) finish();
                        });
                    } catch (RuntimeException e) {
                        deleting = false;
                        findViewById(R.id.btnDelete).setEnabled(true);
                        findViewById(R.id.btnEdit).setEnabled(true);
                        Toast.makeText(this, R.string.err_delete_failed, Toast.LENGTH_SHORT).show();
                    }
                    return;
                }
                int rows;
                try {
                    rows = db.deleteProduct(productId);
                } catch (RuntimeException e) {
                    android.util.Log.e("ProductDetails", "Unable to delete product", e);
                    rows = -1;
                }
                if (rows == 0) { closeUnavailable(); return; }
                if (rows != 1) {
                    Toast.makeText(this, R.string.err_delete_failed, Toast.LENGTH_SHORT).show();
                    return;
                }
                PhotoUtils.delete(current.photoPath);
                Toast.makeText(this, R.string.msg_deleted, Toast.LENGTH_SHORT).show();
                finish();
            });
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        product = findProduct(); // reload: it may have been edited or deleted
        if (product == null) { closeUnavailable(); return; }

        int days = ExpiryUtils.daysLeft(product);
        int status = ExpiryUtils.status(days, Prefs.getWarnDays(this));

        ((TextView) findViewById(R.id.tvName)).setText(product.name);
        TextView pill = findViewById(R.id.tvStatus);
        pill.setText(ExpiryUtils.statusLabel(this, status));
        pill.setBackgroundResource(ExpiryUtils.pillBackground(status));
        pill.setTextColor(ContextCompat.getColor(this, ExpiryUtils.pillTextColor(status)));

        // Display only: the countdown card and category label use the existing status / category colours.
        int statusColor = ContextCompat.getColor(this, ExpiryUtils.pillTextColor(status));
        TextView countdown = findViewById(R.id.tvCountdown);
        countdown.setText(ExpiryUtils.countdown(days));
        countdown.setTextColor(statusColor);
        findViewById(R.id.countdownCard).setBackgroundResource(status == ExpiryUtils.EXPIRED
                ? R.drawable.bg_card_status_expired
                : status == ExpiryUtils.SOON ? R.drawable.bg_card_status_soon : R.drawable.bg_card_status_safe);
        ImageView countdownIcon = findViewById(R.id.ivCountdownIcon);
        countdownIcon.setImageResource(status == ExpiryUtils.EXPIRED ? R.drawable.ic_alert
                : status == ExpiryUtils.SOON ? R.drawable.ic_clock : R.drawable.ic_hourglass);
        androidx.core.widget.ImageViewCompat.setImageTintList(countdownIcon,
                android.content.res.ColorStateList.valueOf(statusColor));
        TextView chip = findViewById(R.id.tvCategoryChip);
        chip.setText(product.category);
        chip.setTextColor(ContextCompat.getColor(this, ExpiryUtils.categoryFg(product.category)));
        chip.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(this, ExpiryUtils.categoryBgColor(product.category))));
        ((TextView) findViewById(R.id.tvCategory)).setText(product.category);
        ((TextView) findViewById(R.id.tvExpiryDate)).setText(ExpiryUtils.format(product.expiryDate));
        ((TextView) findViewById(R.id.tvPhotoState)).setText(
                product.hasPhoto() ? R.string.photo_attached : R.string.photo_none);

        ImageView categoryIcon = findViewById(R.id.ivCategoryIcon);
        categoryIcon.setImageResource(ExpiryUtils.categoryIcon(product.category));

        MaterialCardView hero = findViewById(R.id.heroCard);
        ImageView iv = findViewById(R.id.ivHero);
        Bitmap bmp = product.hasPhoto() ? PhotoUtils.load(product.photoPath, 1024) : null;
        findViewById(R.id.ivExpand).setVisibility(bmp != null ? View.VISIBLE : View.GONE);
        hero.setClickable(bmp != null);
        hero.setFocusable(bmp != null);
        hero.setContentDescription(bmp != null ? getString(R.string.view_photo_of, product.name) : null);
        hero.setOnClickListener(bmp != null ? v -> {
            Product current = findProduct();
            if (current != null) DialogUtils.showPhoto(this, current);
            else closeUnavailable();
        } : null);
        // setOnClickListener(null) can leave a previously clickable view clickable.
        hero.setClickable(bmp != null);
        if (bmp != null) {
            hero.setCardBackgroundColor(ContextCompat.getColor(this, R.color.photo_frame_bg));
            iv.setPadding(0, 0, 0, 0);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.clearColorFilter();
            iv.setImageBitmap(bmp);
            final int photoW = bmp.getWidth(), photoH = bmp.getHeight();
            View content = findViewById(R.id.detailsContent);
            // Width is only known after layout; size the card once it is.
            content.post(() -> fitHeroToPhoto(hero, iv, content, photoW, photoH));
        } else {
            setHeroSize(hero, ViewGroup.LayoutParams.MATCH_PARENT,
                    getResources().getDimensionPixelSize(R.dimen.hero_empty_height));
            int pad = (int) (56 * getResources().getDisplayMetrics().density);
            iv.setPadding(pad, pad, pad, pad);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setImageResource(ExpiryUtils.categoryIcon(product.category));
            iv.setColorFilter(ContextCompat.getColor(this, ExpiryUtils.categoryFg(product.category)));
            hero.setCardBackgroundColor(ContextCompat.getColor(this, ExpiryUtils.categoryBgColor(product.category)));
        }
    }

    private boolean loadFailed; // last lookup failed because of a database error

    private Product findProduct() {
        loadFailed = false;
        try {
            return db.getProduct(productId);
        } catch (RuntimeException e) {
            android.util.Log.e("ProductDetails", "Unable to load product", e);
            loadFailed = true;
            return null;
        }
    }

    private void closeUnavailable() {
        if (isFinishing()) return;
        Toast.makeText(this, loadFailed ? R.string.err_load_failed : R.string.msg_product_unavailable,
                Toast.LENGTH_SHORT).show();
        finish();
    }

    /**
     * Sizes the photo card to the photo's own aspect ratio, within sensible limits:
     * full content width at most, and no taller than about half the screen.
     * Very tall or very wide photos are cropped slightly to keep the card balanced;
     * the full photo is always available in the full-screen viewer.
     */
    private void fitHeroToPhoto(MaterialCardView hero, ImageView iv, View content, int photoW, int photoH) {
        if (isFinishing() || isDestroyed() || photoW <= 0 || photoH <= 0) return;
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        int maxW = content.getWidth() - content.getPaddingStart() - content.getPaddingEnd();
        if (maxW <= 0) maxW = dm.widthPixels - (int) (32 * dm.density);
        int maxH = Math.min(getResources().getDimensionPixelSize(R.dimen.hero_max_height),
                (int) (dm.heightPixels * 0.55f));
        int minH = getResources().getDimensionPixelSize(R.dimen.hero_min_height);
        int minW = (int) (maxW * 0.6f);

        float ratio = photoW / (float) photoH;
        int w = maxW;
        int h = Math.round(w / ratio);
        if (h > maxH) { h = maxH; w = Math.round(h * ratio); }
        boolean crop = false;
        if (w < minW) { w = minW; crop = true; }
        if (h < minH) { h = minH; crop = true; }
        iv.setScaleType(crop ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_CENTER);
        setHeroSize(hero, Math.min(w, maxW), h);
    }

    private static void setHeroSize(View hero, int width, int height) {
        ViewGroup.LayoutParams lp = hero.getLayoutParams();
        if (lp.width == width && lp.height == height) return;
        lp.width = width;
        lp.height = height;
        hero.setLayoutParams(lp);
    }
}
