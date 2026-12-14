package com.expiryguard.app;

import android.content.ContentValues;
import android.content.Context;
import android.database.sqlite.SQLiteConstraintException;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

public class DatabaseHelper extends SQLiteOpenHelper {
    private static final String DB_NAME = "expiryguard.db";
    private static final int DB_VERSION = 4;
    private static final String TABLE = "products";
    private static final String USERS = "users";

    private final Context appContext;
    private final long ownerId;

    public DatabaseHelper(Context context) {
        super(context.getApplicationContext(), CloudAccounts.enabled() ? "expiryguard_cloud.db" : DB_NAME, null, DB_VERSION);
        this.appContext = context.getApplicationContext();
        this.ownerId = Prefs.getUserId(appContext);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + TABLE + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "name TEXT NOT NULL, "
                + "category TEXT NOT NULL, "
                + "expiry_date TEXT NOT NULL, "
                + "photo_path TEXT, "
                + "user_id INTEGER NOT NULL DEFAULT 0, "
                + "remote_id TEXT)");
        createUsersTable(db);
        createCloudIndexes(db);
        if (!CloudAccounts.enabled()) seedIfEmpty(db);
    }

    private void createUsersTable(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS " + USERS + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "name TEXT NOT NULL, "
                + (CloudAccounts.enabled() ? "email TEXT NOT NULL COLLATE NOCASE, " : "email TEXT NOT NULL UNIQUE COLLATE NOCASE, ")
                + "password_hash TEXT NOT NULL, cloud_uid TEXT)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            db.execSQL("UPDATE " + TABLE + " SET category = 'Food & beverages' WHERE category = 'Food'");
            db.execSQL("UPDATE " + TABLE + " SET category = 'Medications' WHERE category = 'Medication'");
        }
        if (oldVersion < 3) {
            // Existing products get user_id = 0; the first account created adopts them.
            db.execSQL("ALTER TABLE " + TABLE + " ADD COLUMN user_id INTEGER NOT NULL DEFAULT 0");
            createUsersTable(db);
        }
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE " + TABLE + " ADD COLUMN remote_id TEXT");
            // Versions 1 and 2 have just created the current users schema above.
            if (oldVersion >= 3) db.execSQL("ALTER TABLE " + USERS + " ADD COLUMN cloud_uid TEXT");
            createCloudIndexes(db);
        }
        // Do not recreate sample products after all real products were deleted.
    }

    private void createCloudIndexes(SQLiteDatabase db) {
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS products_owner_remote ON products(user_id, remote_id)");
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS users_cloud_uid ON users(cloud_uid)");
    }

    private void seedIfEmpty(SQLiteDatabase db) {
        try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM " + TABLE, null)) {
            if (c.moveToFirst() && c.getInt(0) > 0) return;
        }
        String[][] samples = {
                {"Fresh milk", ExpiryUtils.FOOD, "3"},
                {"Greek yogurt", ExpiryUtils.FOOD, "5"},
                {"Orange juice", ExpiryUtils.FOOD, "21"},
                {"Paracetamol", ExpiryUtils.MEDICATION, "120"},
                {"Vitamin C", ExpiryUtils.MEDICATION, "-10"},
                {"Face moisturizer", ExpiryUtils.SKIN_CARE, "60"},
                {"Mascara", ExpiryUtils.COSMETICS, "-30"},
        };
        LocalDate today = LocalDate.now();
        for (String[] s : samples) {
            ContentValues v = new ContentValues();
            v.put("name", s[0]);
            v.put("category", s[1]);
            v.put("expiry_date", ExpiryUtils.store(today.plusDays(Long.parseLong(s[2]))));
            db.insert(TABLE, null, v);
        }
    }

    private ContentValues values(Product p) {
        ContentValues v = new ContentValues();
        v.put("name", p.name);
        v.put("category", p.category);
        v.put("expiry_date", p.expiryDate);
        v.put("photo_path", p.photoPath);
        return v; // user_id is added only when inserting (see addProduct)
    }

    private boolean hasActiveOwner() {
        return ownerId > 0 && ownerId == Prefs.getUserId(appContext);
    }

    /** True if this helper reads and writes the given signed-in account's rows. */
    public boolean belongsTo(long owner) {
        return owner > 0 && ownerId == owner && hasActiveOwner();
    }

    private String[] ownedArgs(long id) {
        return new String[]{String.valueOf(id), String.valueOf(ownerId)};
    }

    public long addProduct(Product p) {
        if (!hasActiveOwner() || CloudAccounts.enabled()) return -1;
        ContentValues v = values(p);
        v.put("user_id", ownerId);
        return getWritableDatabase().insert(TABLE, null, v);
    }

    public int updateProduct(Product p) {
        if (!hasActiveOwner() || CloudAccounts.enabled()) return 0;
        return getWritableDatabase().update(TABLE, values(p), "id = ? AND user_id = ?",
                ownedArgs(p.id));
    }

    public int deleteProduct(long id) {
        if (!hasActiveOwner() || CloudAccounts.enabled()) return 0;
        return getWritableDatabase().delete(TABLE, "id = ? AND user_id = ?", ownedArgs(id));
    }

    public Product getProduct(long id) {
        if (!hasActiveOwner()) return null;
        try (Cursor c = getReadableDatabase().query(TABLE, null, "id = ? AND user_id = ?",
                ownedArgs(id), null, null, null)) {
            return c.moveToFirst() ? fromCursor(c) : null;
        }
    }

    public List<Product> getAllProducts() {
        List<Product> list = new ArrayList<>();
        if (!hasActiveOwner()) return list;
        try (Cursor c = getReadableDatabase().query(TABLE, null, "user_id = ?",
                new String[]{String.valueOf(ownerId)}, null, null, "id ASC")) {
            while (c.moveToNext()) list.add(fromCursor(c));
        }
        return list;
    }

    // ---------- Accounts ----------

    /** Creates an account. Returns the new id, or -1 if the email is already used. */
    public long addUser(String name, String email, String password) {
        if (CloudAccounts.enabled()) return -1;
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("name", name);
        v.put("email", email);
        v.put("password_hash", PasswordUtils.hash(password));
        db.beginTransaction();
        try {
            long id = db.insertOrThrow(USERS, null, v);
            // The sample / pre-login products (user_id = 0) go to the first account.
            db.execSQL("UPDATE " + TABLE + " SET user_id = ? WHERE user_id = 0", new Object[]{id});
            db.setTransactionSuccessful();
            return id;
        } catch (SQLiteConstraintException e) {
            return -1;
        } finally {
            db.endTransaction();
        }
    }

    /** Returns the account if the email and password match, otherwise null. */
    public User login(String email, String password) {
        if (CloudAccounts.enabled()) return null;
        try (Cursor c = getReadableDatabase().query(USERS, null, "email = ?",
                new String[]{email}, null, null, null)) {
            if (!c.moveToFirst()) return null;
            User u = userFromCursor(c);
            return PasswordUtils.verify(password, u.passwordHash) ? u : null;
        }
    }

    public User getUser(long id) {
        if (!hasActiveOwner() || id != ownerId) return null;
        try (Cursor c = getReadableDatabase().query(USERS, null, "id = ?",
                new String[]{String.valueOf(id)}, null, null, null)) {
            return c.moveToFirst() ? userFromCursor(c) : null;
        }
    }

    /**
     * Changes the display name of the signed-in account only. Email, password and the
     * cloud identity are not touched; another account's row can never be changed.
     */
    public boolean updateUserName(long id, String name) {
        if (!hasActiveOwner() || id != ownerId || name == null || name.trim().isEmpty()) return false;
        ContentValues v = new ContentValues();
        v.put("name", name.trim());
        return getWritableDatabase().update(USERS, v, "id = ?", new String[]{String.valueOf(id)}) == 1;
    }

    private User userFromCursor(Cursor c) {
        return new User(
                c.getLong(c.getColumnIndexOrThrow("id")),
                c.getString(c.getColumnIndexOrThrow("name")),
                c.getString(c.getColumnIndexOrThrow("email")),
                c.getString(c.getColumnIndexOrThrow("password_hash")));
    }

    /** Cache a Firebase identity by UID, never by a matching email or local password. */
    public long bindCloudUser(String uid, String name, String email) {
        if (!CloudAccounts.enabled() || uid == null || uid.isEmpty()) return -1;
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("name", name == null || name.isEmpty() ? email : name);
        v.put("email", email);
        v.put("cloud_uid", uid);
        v.put("password_hash", ""); // Firebase owns credentials; no cloud password in SQLite.
        try (Cursor c = db.query(USERS, new String[]{"id"}, "cloud_uid = ?",
                new String[]{uid}, null, null, null)) {
            if (c.moveToFirst()) {
                long id = c.getLong(0);
                db.update(USERS, v, "id = ? AND cloud_uid = ?", new String[]{String.valueOf(id), uid});
                return id;
            }
        }
        return db.insertOrThrow(USERS, null, v);
    }

    private void upsertCloud(SQLiteDatabase db, Product p) {
        ContentValues v = values(p);
        v.put("user_id", ownerId);
        v.put("remote_id", p.remoteId);
        String[] args = {String.valueOf(ownerId), p.remoteId};
        if (db.update(TABLE, v, "user_id = ? AND remote_id = ?", args) == 0) {
            db.insertOrThrow(TABLE, null, v);
        }
    }

    // Only the authenticated user's confirmed Firestore data may enter this SQLite cache.
    public void applyCloudProduct(Product p) {
        if (CloudAccounts.enabled() && hasActiveOwner() && p.remoteId != null) {
            upsertCloud(getWritableDatabase(), p);
        }
    }

    public void removeCloudProduct(String remoteId) {
        if (CloudAccounts.enabled() && hasActiveOwner() && remoteId != null) {
            getWritableDatabase().delete(TABLE, "user_id = ? AND remote_id = ?",
                    new String[]{String.valueOf(ownerId), remoteId});
        }
    }

    public void replaceCloudProducts(List<Product> products) {
        if (!CloudAccounts.enabled() || !hasActiveOwner()) return;
        SQLiteDatabase db = getWritableDatabase();
        java.util.HashSet<String> incoming = new java.util.HashSet<>();
        db.beginTransaction();
        try {
            for (Product p : products) {
                if (p.remoteId == null) throw new IllegalArgumentException("Missing remote ID");
                incoming.add(p.remoteId);
                upsertCloud(db, p);
            }
            List<String> missing = new ArrayList<>();
            try (Cursor c = db.query(TABLE, new String[]{"remote_id"}, "user_id = ?",
                    new String[]{String.valueOf(ownerId)}, null, null, null)) {
                while (c.moveToNext()) if (!incoming.contains(c.getString(0))) missing.add(c.getString(0));
            }
            for (String id : missing) {
                if (id == null) db.delete(TABLE, "user_id = ? AND remote_id IS NULL", new String[]{String.valueOf(ownerId)});
                else db.delete(TABLE, "user_id = ? AND remote_id = ?", new String[]{String.valueOf(ownerId), id});
            }
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    private Product fromCursor(Cursor c) {
        Product p = new Product(
                c.getLong(c.getColumnIndexOrThrow("id")),
                c.getString(c.getColumnIndexOrThrow("name")),
                c.getString(c.getColumnIndexOrThrow("category")),
                c.getString(c.getColumnIndexOrThrow("expiry_date")),
                c.getString(c.getColumnIndexOrThrow("photo_path")));
        p.remoteId = c.getString(c.getColumnIndexOrThrow("remote_id"));
        return p;
    }
}
