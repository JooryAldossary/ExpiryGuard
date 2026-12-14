package com.expiryguard.app;

import android.app.DatePickerDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;


import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneId;

public class AddEditProductActivity extends AppCompatActivity {
    public static final String EXTRA_PRODUCT_ID = "product_id";

    private DatabaseHelper db;
    private Product editing;          // null in Add mode
    private String originalPhoto;     // photo already saved with the product
    private String currentPhoto;      // photo currently shown (may be new, unsaved)
    private File pendingCameraFile;
    private String pendingRemoteId;   // cloud ID reserved for a new product, reused on retry
    // Values the form opened with, used to detect unsaved changes.
    private String initialName = "", initialCategory, initialDate;
    private LocalDate selectedDate;
    private boolean saved = false;
    private boolean saving = false;

    private EditText etName, etDate;
    private TextView tvNameError, tvDateError, tvNoPhoto;
    private ImageView ivPhoto;
    private EditText etCategory;
    private TextView tvCategoryError;
    private String category;          // one of ExpiryUtils.CATEGORIES, or null until chosen

    private final ActivityResultLauncher<Intent> cameraLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), r -> {
                if (pendingCameraFile == null) return;
                String path = pendingCameraFile.getAbsolutePath();
                pendingCameraFile = null;
                // On any failure the temporary file is removed and the current photo is kept.
                if (r.getResultCode() != RESULT_OK) {     // cancelled: nothing to report
                    PhotoUtils.delete(path);
                } else if (!PhotoUtils.hasContent(path)) { // camera did not write the photo
                    PhotoUtils.delete(path);
                    Toast.makeText(this, R.string.err_photo_access, Toast.LENGTH_SHORT).show();
                } else if (PhotoUtils.isReadableImage(path)) {
                    setPhoto(path);
                } else {                                   // written but cannot be decoded
                    PhotoUtils.delete(path);
                    Toast.makeText(this, R.string.err_photo_unprocessable, Toast.LENGTH_SHORT).show();
                }
            });

    private final ActivityResultLauncher<Intent> galleryLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), r -> {
                if (r.getResultCode() != RESULT_OK) return;   // cancelled: keep the current photo
                Uri uri = r.getData() != null ? r.getData().getData() : null;
                if (uri == null) {
                    Toast.makeText(this, R.string.err_photo_access, Toast.LENGTH_SHORT).show();
                    return;
                }
                String path;
                try {
                    // copyToPrivate removes its partial copy if reading fails.
                    path = PhotoUtils.copyToPrivate(this, uri).getAbsolutePath();
                } catch (IOException | RuntimeException e) { // missing, empty, revoked or not permitted
                    Toast.makeText(this, R.string.err_photo_access, Toast.LENGTH_SHORT).show();
                    return;
                }
                if (PhotoUtils.isReadableImage(path)) {
                    setPhoto(path);
                } else {                                     // not an image, or corrupted
                    PhotoUtils.delete(path);
                    Toast.makeText(this, R.string.err_photo_unprocessable, Toast.LENGTH_SHORT).show();
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Prefs.isLoggedIn(this)) { finish(); return; }
        setContentView(R.layout.activity_add_edit_product);
        db = new DatabaseHelper(this);
        long id = getIntent().getLongExtra(EXTRA_PRODUCT_ID, -1);
        if (id >= 0) {
            boolean loadFailed = false;
            try {
                editing = db.getProduct(id);
            } catch (RuntimeException e) {
                android.util.Log.e("AddEditProduct", "Unable to load product", e);
                loadFailed = true;
            }
            if (editing == null) {
                Toast.makeText(this, loadFailed ? R.string.err_load_failed : R.string.msg_product_unavailable,
                        Toast.LENGTH_SHORT).show();
                finish();
                return;
            }
        }

        etName = findViewById(R.id.etName);
        etDate = findViewById(R.id.etDate);
        tvNameError = findViewById(R.id.tvNameError);
        tvDateError = findViewById(R.id.tvDateError);
        tvNoPhoto = findViewById(R.id.tvNoPhoto);
        ivPhoto = findViewById(R.id.ivPhoto);
        etCategory = findViewById(R.id.etCategory);
        tvCategoryError = findViewById(R.id.tvCategoryError);
        tvNameError.setVisibility(View.GONE);
        tvDateError.setVisibility(View.GONE);

        if (editing != null) {
            ((TextView) findViewById(R.id.tvTitle)).setText(R.string.title_edit);
            originalPhoto = editing.photoPath;
            currentPhoto = editing.photoPath;
            etName.setText(editing.name);
            selectedDate = ExpiryUtils.parse(editing.expiryDate);
            category = editing.category; // the saved category is shown when editing
        }
        initialName = etName.getText().toString().trim();
        initialCategory = category; // null for a new product: no default category
        initialDate = selectedDate == null ? null : ExpiryUtils.store(selectedDate);

        if (savedInstanceState != null) {
            etName.setText(savedInstanceState.getString("name", etName.getText().toString()));
            String d = savedInstanceState.getString("date");
            if (d != null) selectedDate = ExpiryUtils.parse(d);
            // The key is always saved, so a removed photo (null) survives rotation too.
            if (savedInstanceState.containsKey("photo")) currentPhoto = savedInstanceState.getString("photo");
            String cam = savedInstanceState.getString("camera");
            if (cam != null) pendingCameraFile = new File(cam);
            pendingRemoteId = savedInstanceState.getString("remote_id");
            if (savedInstanceState.containsKey("category")) category = savedInstanceState.getString("category");
        }

        showCategory();
        showDate();
        showPhoto();

        findViewById(R.id.btnBack).setOnClickListener(v -> attemptClose());
        findViewById(R.id.btnCancel).setOnClickListener(v -> attemptClose());
        getOnBackPressedDispatcher().addCallback(this, new androidx.activity.OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { attemptClose(); }
        });
        findViewById(R.id.btnRemovePhoto).setOnClickListener(v -> removePhoto());
        findViewById(R.id.btnSave).setOnClickListener(v -> save());
        findViewById(R.id.btnCamera).setOnClickListener(v -> openCamera());
        findViewById(R.id.btnGallery).setOnClickListener(v -> openGallery());
        etDate.setOnClickListener(v -> pickDate());
        etCategory.setOnClickListener(v -> pickCategory());
        ivPhoto.setOnClickListener(v -> {
            if (currentPhoto != null && !saving) DialogUtils.showPhoto(this,
                    new Product(0, etName.getText().toString(), category, "", currentPhoto));
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (etName == null || etCategory == null) return;
        out.putString("name", etName.getText().toString());
        out.putString("category", category); // null = not chosen yet
        if (selectedDate != null) out.putString("date", ExpiryUtils.store(selectedDate));
        out.putString("photo", currentPhoto); // null means "no photo" (for example, removed)
        if (pendingCameraFile != null) out.putString("camera", pendingCameraFile.getAbsolutePath());
        if (pendingRemoteId != null) out.putString("remote_id", pendingRemoteId);
    }

    @Override
    protected void onDestroy() {
        // Leaving without saving: remove a newly taken photo so it does not pile up
        if (!saved && !saving && isFinishing() && currentPhoto != null && !currentPhoto.equals(originalPhoto)) {
            PhotoUtils.delete(currentPhoto);
        }
        // A camera capture that never returned leaves an unused temporary file.
        if (isFinishing() && pendingCameraFile != null) discardPendingCameraFile();
        super.onDestroy();
    }

    // ---- leaving the screen ----
    private boolean hasUnsavedChanges() {
        String date = selectedDate == null ? null : ExpiryUtils.store(selectedDate);
        return !etName.getText().toString().trim().equals(initialName)
                || !java.util.Objects.equals(category, initialCategory)
                || !java.util.Objects.equals(date, initialDate)
                || !java.util.Objects.equals(currentPhoto, originalPhoto);
    }

    /** Back, the toolbar arrow and Cancel: confirm only when something was changed. */
    private void attemptClose() {
        if (saving) return; // never leave during an active save
        if (!hasUnsavedChanges()) { finish(); return; }
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(R.string.discard_title)
                .setMessage(R.string.discard_message)
                .setNegativeButton(R.string.keep_editing, null)   // form stays as it is
                .setPositiveButton(R.string.discard, (d, w) -> {
                    // Nothing is written; onDestroy removes only an unsaved new photo.
                    if (!saving) finish();
                })
                .show();
    }

    // ---- category ----
    /** Labels shown in the dropdown, in the same order as ExpiryUtils.CATEGORIES. */
    private String[] categoryLabels() {
        return new String[]{getString(R.string.cat_food), getString(R.string.cat_cosmetics),
                getString(R.string.cat_medication), getString(R.string.cat_skincare), getString(R.string.cat_other)};
    }

    private void showCategory() {
        int i = java.util.Arrays.asList(ExpiryUtils.CATEGORIES).indexOf(category);
        // The placeholder is only a hint, so it is never saved as a category.
        etCategory.setText(category == null ? "" : i >= 0 ? categoryLabels()[i] : category);
    }

    private void pickCategory() {
        if (saving) return;
        androidx.appcompat.widget.ListPopupWindow popup = new androidx.appcompat.widget.ListPopupWindow(this);
        popup.setAnchorView(etCategory);
        popup.setModal(true);
        popup.setBackgroundDrawable(androidx.core.content.ContextCompat.getDrawable(this, R.drawable.bg_card));
        popup.setAdapter(new android.widget.ArrayAdapter<>(this,
                android.R.layout.simple_list_item_single_choice, categoryLabels()));
        popup.setOnItemClickListener((parent, view, position, id) -> {
            category = ExpiryUtils.CATEGORIES[position];
            showCategory();
            tvCategoryError.setVisibility(View.GONE);
            etCategory.setBackgroundResource(R.drawable.bg_field);
            popup.dismiss();
        });
        popup.show();
        android.widget.ListView list = popup.getListView();
        if (list != null) {
            list.setChoiceMode(android.widget.ListView.CHOICE_MODE_SINGLE);
            int i = java.util.Arrays.asList(ExpiryUtils.CATEGORIES).indexOf(category);
            if (i >= 0) list.setItemChecked(i, true);
        }
    }

    // ---- date ----
    private void showDate() {
        etDate.setText(selectedDate == null ? "" : ExpiryUtils.format(selectedDate));
    }

    private void pickDate() {
        LocalDate today = LocalDate.now();
        LocalDate start = selectedDate != null && !selectedDate.isBefore(today) ? selectedDate : today;
        DatePickerDialog dp = new DatePickerDialog(this, (view, y, m, d) -> {
            selectedDate = LocalDate.of(y, m + 1, d);
            tvDateError.setVisibility(View.GONE);
            etDate.setBackgroundResource(R.drawable.bg_field);
            showDate();
        }, start.getYear(), start.getMonthValue() - 1, start.getDayOfMonth());
        // Add and Edit: a newly chosen date must be today or later. An expired product keeps
        // its saved date unless the user picks a new one.
        dp.getDatePicker().setMinDate(
                LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli());
        dp.show();
    }

    // ---- photo ----
    private void setPhoto(String path) {
        if (currentPhoto != null && !currentPhoto.equals(originalPhoto) && !currentPhoto.equals(path)) {
            PhotoUtils.delete(currentPhoto); // replaced an unsaved photo
        }
        currentPhoto = path;
        showPhoto();
    }

    private void showPhoto() {
        Bitmap bmp = currentPhoto == null ? null : PhotoUtils.load(currentPhoto, 800);
        if (bmp != null) {
            ivPhoto.setImageBitmap(bmp);
            ivPhoto.setVisibility(View.VISIBLE);
            tvNoPhoto.setVisibility(View.GONE);
        } else {
            ivPhoto.setImageDrawable(null);
            ivPhoto.setVisibility(View.GONE);
            tvNoPhoto.setVisibility(View.VISIBLE);
        }
        // Offered whenever a photo is attached (even one that cannot be displayed).
        findViewById(R.id.btnRemovePhoto).setVisibility(currentPhoto != null ? View.VISIBLE : View.GONE);
    }

    /**
     * Detaches the photo from the form. An unsaved new photo is deleted now; the product's
     * saved photo is only deleted after the product is saved without it (see save / saveCloud).
     */
    private void removePhoto() {
        if (saving || currentPhoto == null) return;
        if (!currentPhoto.equals(originalPhoto)) PhotoUtils.delete(currentPhoto);
        currentPhoto = null;
        showPhoto();
    }

    private void openCamera() {
        try {
            pendingCameraFile = PhotoUtils.createImageFile(this);
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", pendingCameraFile);
            Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                    .putExtra(MediaStore.EXTRA_OUTPUT, uri)
                    .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            cameraLauncher.launch(i);
        } catch (ActivityNotFoundException e) {
            discardPendingCameraFile();
            Toast.makeText(this, R.string.msg_no_camera, Toast.LENGTH_SHORT).show();
        } catch (RuntimeException e) { // e.g. SecurityException, or the file could not be shared
            discardPendingCameraFile();
            Toast.makeText(this, R.string.err_camera_open, Toast.LENGTH_SHORT).show();
        }
    }

    private void discardPendingCameraFile() {
        if (pendingCameraFile != null) PhotoUtils.delete(pendingCameraFile.getAbsolutePath());
        pendingCameraFile = null;
    }

    private void openGallery() {
        try {
            galleryLauncher.launch(new Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.msg_no_gallery, Toast.LENGTH_SHORT).show();
        } catch (RuntimeException e) { // e.g. SecurityException from the gallery app
            Toast.makeText(this, R.string.err_gallery_open, Toast.LENGTH_SHORT).show();
        }
    }

    // ---- save ----
    private void save() {
        if (saving) return;
        String name = etName.getText().toString().trim();
        boolean ok = true;

        if (name.isEmpty()) {
            tvNameError.setText(R.string.err_name);
            tvNameError.setVisibility(View.VISIBLE);
            etName.setBackgroundResource(R.drawable.bg_field_error);
            ok = false;
        } else {
            tvNameError.setVisibility(View.GONE);
            etName.setBackgroundResource(R.drawable.bg_field);
        }

        if (category == null) {
            tvCategoryError.setVisibility(View.VISIBLE);
            etCategory.setBackgroundResource(R.drawable.bg_field_error);
            ok = false;
        } else {
            tvCategoryError.setVisibility(View.GONE);
            etCategory.setBackgroundResource(R.drawable.bg_field);
        }

        if (selectedDate == null) {
            showDateError(R.string.err_date_empty);
            ok = false;
        } else if (selectedDate.isBefore(LocalDate.now()) && (editing == null
                || !ExpiryUtils.store(selectedDate).equals(editing.expiryDate))) {
            // Past dates are refused, except an existing product's unchanged (already passed) date.
            showDateError(R.string.err_date_past);
            ok = false;
        } else {
            tvDateError.setVisibility(View.GONE);
            etDate.setBackgroundResource(R.drawable.bg_field);
        }
        if (!ok) return;
        if (CloudAccounts.enabled()) {
            saveCloud(name);
            return;
        }

        if (currentPhoto != null && !currentPhoto.equals(originalPhoto) && !PhotoUtils.isReadableImage(currentPhoto)) {
            Toast.makeText(this, R.string.err_photo_unprocessable, Toast.LENGTH_SHORT).show();
            return;
        }
        if (editing == null) {
            long newId;
            try {
                newId = db.addProduct(new Product(0, name, category,
                        ExpiryUtils.store(selectedDate), currentPhoto));
            } catch (RuntimeException e) {
                android.util.Log.e("AddEditProduct", "Unable to add product", e);
                newId = -1;
            }
            if (newId < 0) {
                Toast.makeText(this, R.string.err_save_failed, Toast.LENGTH_SHORT).show();
                return;
            }
            Toast.makeText(this, R.string.msg_saved, Toast.LENGTH_SHORT).show();
        } else {
            Product changed = new Product(editing.id, name, category,
                    ExpiryUtils.store(selectedDate), currentPhoto);
            int rows;
            try {
                rows = db.updateProduct(changed);
            } catch (RuntimeException e) {
                android.util.Log.e("AddEditProduct", "Unable to update product", e);
                rows = -1;
            }
            if (rows == 0) {               // deleted while this screen was open
                Toast.makeText(this, R.string.msg_product_unavailable, Toast.LENGTH_SHORT).show();
                finish();
                return;
            }
            if (rows != 1) {
                Toast.makeText(this, R.string.err_save_failed, Toast.LENGTH_SHORT).show();
                return;
            }
            if (originalPhoto != null && !originalPhoto.equals(currentPhoto)) {
                PhotoUtils.delete(originalPhoto);
            }
            Toast.makeText(this, R.string.msg_changes_saved, Toast.LENGTH_SHORT).show();
        }
        saved = true;
        finish();
    }

    private void setSaving(boolean value) {
        saving = value;
        for (int id : new int[]{R.id.btnSave, R.id.btnCancel, R.id.btnBack, R.id.btnCamera, R.id.btnGallery,
                R.id.btnRemovePhoto})
            findViewById(id).setEnabled(!value);
        etName.setEnabled(!value);
        etDate.setEnabled(!value);
        etCategory.setEnabled(!value);
    }

    private void saveCloud(String name) {
        if (CloudAccounts.isOffline(this)) { // confirmed offline: do not start the save
            Toast.makeText(this, R.string.err_no_internet, Toast.LENGTH_SHORT).show();
            return;
        }
        Product p = new Product(editing == null ? 0 : editing.id, name, category,
                ExpiryUtils.store(selectedDate), currentPhoto);
        if (editing != null) {
            p.remoteId = editing.remoteId;
        } else {
            try {
                if (pendingRemoteId == null) pendingRemoteId = CloudProducts.newProductId(this);
            } catch (RuntimeException e) {
                Toast.makeText(this, R.string.err_save_failed, Toast.LENGTH_SHORT).show();
                return;
            }
            p.remoteId = pendingRemoteId;
        }
        String chosenPhoto = currentPhoto;
        boolean photoChanged = !java.util.Objects.equals(originalPhoto, currentPhoto);
        setSaving(true);
        Toast.makeText(this, R.string.sync_saving, Toast.LENGTH_SHORT).show();
        try {
            CloudProducts.save(this, db, p, editing != null, photoChanged, (committed, cached, error) -> {
                saving = false;
                if (committed) {
                    saved = true;
                    // The uploaded image now lives in Firestore; the cache has its own file.
                    if (chosenPhoto != null && !java.util.Objects.equals(originalPhoto, chosenPhoto))
                        PhotoUtils.delete(chosenPhoto);
                }
                if (isFinishing() || isDestroyed()) return;
                setSaving(false);
                int message = committed
                        ? (!cached ? R.string.sync_cache_failed : editing == null ? R.string.msg_saved : R.string.msg_changes_saved)
                        : (error != 0 ? error : R.string.err_save_failed);
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
                if (committed || error == R.string.msg_product_unavailable) finish();
            });
        } catch (CloudProducts.PhotoException e) {
            setSaving(false);
            Toast.makeText(this, R.string.err_photo_unprocessable, Toast.LENGTH_SHORT).show();
        } catch (CloudProducts.MissingProductException e) {
            setSaving(false);
            Toast.makeText(this, R.string.msg_product_unavailable, Toast.LENGTH_SHORT).show();
            finish();
        } catch (IOException | RuntimeException e) {
            setSaving(false);
            Toast.makeText(this, R.string.err_save_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void showDateError(int res) {
        tvDateError.setText(res);
        tvDateError.setVisibility(View.VISIBLE);
        etDate.setBackgroundResource(R.drawable.bg_field_error);
    }
}
