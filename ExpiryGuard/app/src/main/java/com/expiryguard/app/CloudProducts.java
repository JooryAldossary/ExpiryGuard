package com.expiryguard.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.util.Log;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.Blob;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MetadataChanges;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Firestore is authoritative in cloud mode; confirmed records are mirrored into SQLite.
 * Cloud writes use transactions (network required). A local build never calls Firestore. */
public final class CloudProducts {
    private static final int PHOTO_LIMIT = 200_000;
    private CloudProducts() { }

    public interface SyncObserver { void onState(int message, boolean refreshed); }
    /** errorMessage is a string resource when !committed, or 0 for the operation's generic message. */
    public interface ChangeObserver { void onResult(boolean committed, boolean cacheUpdated, int errorMessage); }

    /** The selected photo could not be decoded or compressed for upload. */
    public static final class PhotoException extends IOException {
        PhotoException(String message) { super(message); }
    }

    /** The product being edited or deleted no longer exists locally. */
    public static final class MissingProductException extends IOException {
        MissingProductException() { super("Missing product"); }
    }

    private static FirebaseUser requireUser(Context context) {
        FirebaseUser user = CloudAccounts.currentUser();
        if (!Prefs.isLoggedIn(context) || user == null || !user.isEmailVerified()) {
            throw new IllegalStateException("No verified cloud session");
        }
        return user;
    }

    private static CollectionReference collection(String uid) {
        return FirebaseFirestore.getInstance().collection("users").document(uid).collection("products");
    }

    private static boolean sameSession(Context context, String uid, long owner) {
        FirebaseUser current = CloudAccounts.currentUser();
        return owner > 0 && owner == Prefs.getUserId(context)
                && current != null && uid.equals(current.getUid());
    }

    /** Ignore cached/pending snapshots: an empty offline cache must never delete SQLite rows. */
    public static ListenerRegistration listen(Context context, DatabaseHelper db, SyncObserver observer) {
        FirebaseUser user = requireUser(context);
        String uid = user.getUid();
        long owner = Prefs.getUserId(context);
        return collection(uid).addSnapshotListener(MetadataChanges.INCLUDE, (snapshot, error) -> {
            if (!sameSession(context, uid, owner)) return;
            if (error != null || snapshot == null) {
                // Only a confirmed lack of internet is reported as offline; other errors are sync failures.
                observer.onState(CloudAccounts.isOffline(context) ? R.string.sync_offline : R.string.sync_error, false);
                return;
            }
            if (snapshot.getMetadata().isFromCache() || snapshot.getMetadata().hasPendingWrites()) {
                // Firestore serves its cache first even when online, so this means "still syncing"
                // unless Android confirms that there is no internet connection.
                observer.onState(CloudAccounts.isOffline(context) ? R.string.sync_offline : R.string.sync_connecting, false);
                return;
            }
            try {
                List<Product> list = new ArrayList<>();
                for (DocumentSnapshot doc : snapshot.getDocuments()) list.add(fromDocument(context, owner, doc));
                db.replaceCloudProducts(list);
                cleanPhotoCache(context, db, owner);
                observer.onState(R.string.sync_ready, true);
            } catch (Exception e) {
                Log.e("CloudProducts", "Unable to mirror cloud snapshot", e);
                observer.onState(R.string.sync_error, false);
            }
        });
    }

    /** Encode a bounded photo in the document to avoid a separate Storage/billing dependency.
     * The cloud copy is compressed; its private cache uses that same copy. */
    private static Blob encodePhoto(String path) throws IOException {
        Bitmap bitmap = PhotoUtils.load(path, 1280);
        if (bitmap == null) throw new PhotoException("Unreadable photo");
        try {
            for (int quality : new int[]{85, 70, 55, 40, 25}) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)) break;
                if (out.size() <= PHOTO_LIMIT) return Blob.fromBytes(out.toByteArray());
            }
            Bitmap smaller = Bitmap.createScaledBitmap(bitmap, Math.max(1, bitmap.getWidth()/2),
                    Math.max(1, bitmap.getHeight()/2), true);
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                if (smaller.compress(Bitmap.CompressFormat.JPEG, 60, out) && out.size() <= PHOTO_LIMIT)
                    return Blob.fromBytes(out.toByteArray());
            } finally { if (smaller != bitmap) smaller.recycle(); }
            throw new PhotoException("Photo is too large");
        } finally { bitmap.recycle(); }
    }

    private static String photoCache(Context context, long owner, String id, Blob photo) throws Exception {
        if (photo == null) return null;
        byte[] bytes = photo.toBytes();
        if (bytes.length == 0 || bytes.length > PHOTO_LIMIT) throw new IOException("Invalid photo size");
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        sha.update(id.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        byte[] digest = sha.digest(bytes);
        StringBuilder key = new StringBuilder();
        for (byte b : digest) key.append(String.format(java.util.Locale.ROOT, "%02x", b & 0xff));
        File dir = new File(context.getFilesDir(), "photos");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create photo directory");
        File target = new File(dir, "cloud_" + owner + "_" + key + ".jpg");
        if (!target.isFile() || target.length() != bytes.length) {
            File temp = File.createTempFile("cloud_", ".tmp", dir);
            try {
                try (FileOutputStream out = new FileOutputStream(temp)) { out.write(bytes); }
                if (!temp.renameTo(target)) throw new IOException("Cannot save cached photo");
            } finally { if (temp.exists()) temp.delete(); }
        }
        return target.getAbsolutePath();
    }

    /**
     * Deletes this account's cached cloud photos that no product row references any more.
     * Only files named cloud_<owner>_*.jpg are considered, so other accounts' caches and
     * photos picked but not yet saved (img_*.jpg) are never touched. Runs only after a
     * successful SQLite update; if the referenced set cannot be read, nothing is deleted.
     */
    private static void cleanPhotoCache(Context context, DatabaseHelper db, long owner) {
        // An empty list from a helper bound to another account must never wipe this cache.
        if (owner <= 0 || owner != Prefs.getUserId(context) || !db.belongsTo(owner)) return;
        try {
            java.util.Set<String> referenced = new java.util.HashSet<>();
            for (Product p : db.getAllProducts()) if (p.photoPath != null) referenced.add(p.photoPath);
            File[] files = new File(context.getFilesDir(), "photos").listFiles();
            if (files == null) return;
            String prefix = "cloud_" + owner + "_";
            for (File f : files) {
                String name = f.getName();
                if (name.startsWith(prefix) && name.endsWith(".jpg") && !referenced.contains(f.getAbsolutePath())) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
        } catch (RuntimeException e) {
            Log.e("CloudProducts", "Photo cache cleanup skipped", e);
        }
    }

    /** A new document ID, generated on the device (works offline). Reused for retries of one new product. */
    public static String newProductId(Context context) {
        return collection(requireUser(context).getUid()).document().getId();
    }

    private static Product fromDocument(Context context, long owner, DocumentSnapshot doc) throws Exception {
        String name = doc.getString("name"), category = doc.getString("category"), date = doc.getString("expiry_date");
        if (name == null || name.trim().isEmpty() || !Arrays.asList(ExpiryUtils.CATEGORIES).contains(category)
                || date == null) throw new IOException("Invalid product data");
        ExpiryUtils.parse(date);
        Object rawPhoto = doc.get("photo");
        if (rawPhoto != null && !(rawPhoto instanceof Blob)) throw new IOException("Invalid photo field");
        Product p = new Product(0, name, category, date, photoCache(context, owner, doc.getId(), (Blob) rawPhoto));
        p.remoteId = doc.getId();
        return p;
    }

    /** Writes are committed online; existing remote photos are retained unless the user replaces one. */
    public static void save(Context context, DatabaseHelper db, Product p, boolean isEdit,
                            boolean photoChanged, ChangeObserver observer) throws IOException {
        FirebaseUser user = requireUser(context);
        String uid = user.getUid();
        long owner = Prefs.getUserId(context);
        boolean wasOnline = CloudAccounts.isOnline(context);
        if (isEdit && (p.remoteId == null || db.getProduct(p.id) == null)) throw new MissingProductException();
        CollectionReference products = collection(uid);
        // A new product keeps the ID chosen on its first attempt: if a "failed" save was in fact
        // committed, the retry overwrites the same document instead of creating a duplicate.
        DocumentReference doc = (isEdit || p.remoteId != null) ? products.document(p.remoteId) : products.document();
        Map<String, Object> fields = new HashMap<>();
        fields.put("name", p.name);
        fields.put("category", p.category);
        fields.put("expiry_date", p.expiryDate);
        if (!isEdit || photoChanged) {
            try {
                fields.put("photo", p.hasPhoto() ? encodePhoto(p.photoPath) : null);
            } catch (PhotoException e) {
                throw e;
            } catch (RuntimeException | OutOfMemoryError e) {
                throw new PhotoException("Photo could not be prepared");
            }
        }
        FirebaseFirestore.getInstance().runTransaction(tx -> {
            DocumentSnapshot existing = tx.get(doc);
            if (isEdit && !existing.exists()) {
                throw new FirebaseFirestoreException("Product no longer exists", FirebaseFirestoreException.Code.NOT_FOUND);
            }
            Blob finalPhoto = fields.containsKey("photo") ? (Blob) fields.get("photo") : existing.getBlob("photo");
            if (isEdit) tx.update(doc, fields); else tx.set(doc, fields);
            return finalPhoto;
        }).addOnCompleteListener(task -> {
            if (!task.isSuccessful()) {
                observer.onResult(false, false, CloudAccounts.productWriteError(context, task.getException(), wasOnline));
                return;
            }
            if (!sameSession(context, uid, owner)) { observer.onResult(true, false, 0); return; }
            boolean updated = false;
            try {
                p.remoteId = doc.getId();
                p.photoPath = photoCache(context, owner, p.remoteId, task.getResult());
                db.applyCloudProduct(p);
                updated = true;
                cleanPhotoCache(context, db, owner); // the replaced photo's cache file is now unused
            } catch (Exception e) { Log.e("CloudProducts", "Saved remotely; local mirror needs refresh", e); }
            observer.onResult(true, updated, 0);
        });
    }

    public static void delete(Context context, DatabaseHelper db, Product p, ChangeObserver observer) {
        FirebaseUser user = requireUser(context);
        String uid = user.getUid();
        long owner = Prefs.getUserId(context);
        boolean wasOnline = CloudAccounts.isOnline(context);
        if (p.remoteId == null || db.getProduct(p.id) == null) {
            observer.onResult(false, false, R.string.msg_product_unavailable);
            return;
        }
        DocumentReference doc = collection(uid).document(p.remoteId);
        FirebaseFirestore.getInstance().runTransaction(tx -> {
            tx.get(doc); // require a server transaction; deleting an already-deleted doc is harmless
            tx.delete(doc);
            return null;
        }).addOnCompleteListener(task -> {
            if (!task.isSuccessful()) {
                observer.onResult(false, false, CloudAccounts.productWriteError(context, task.getException(), wasOnline));
                return;
            }
            if (!sameSession(context, uid, owner)) { observer.onResult(true, false, 0); return; }
            boolean updated = false;
            try {
                db.removeCloudProduct(p.remoteId);
                updated = true;
                cleanPhotoCache(context, db, owner);
            }
            catch (RuntimeException e) { Log.e("CloudProducts", "Deleted remotely; local mirror needs refresh", e); }
            observer.onResult(true, updated, 0);
        });
    }
}
