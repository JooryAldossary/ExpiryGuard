"""Regression smoke check for the v3-to-v4 migration and scoped SQLite statements.
Runs with Python 3. This exercises SQLite SQL, not the Android application or Firebase.
"""
import sqlite3
from pathlib import Path
src=(Path(__file__).resolve().parents[1]/'app/src/main/java/com/expiryguard/app/DatabaseHelper.java').read_text()
assert src.count('"id = ? AND user_id = ?"') == 3
assert 'if (!hasActiveOwner()' in src
conn=sqlite3.connect(':memory:')
conn.executescript('''
CREATE TABLE products(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL,
 category TEXT NOT NULL, expiry_date TEXT NOT NULL, photo_path TEXT, user_id INTEGER NOT NULL DEFAULT 0);
CREATE TABLE users(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL,
 email TEXT NOT NULL UNIQUE COLLATE NOCASE, password_hash TEXT NOT NULL);
INSERT INTO users VALUES(1,'Alice','a@example.test','hash1'),(2,'Bob','b@example.test','hash2');
INSERT INTO products VALUES(1,'Milk','Food & beverages','2026-12-20',NULL,1),
 (2,'Cream','Skin care','2026-12-22',NULL,2);
''')
conn.execute('ALTER TABLE products ADD COLUMN remote_id TEXT')
conn.execute('ALTER TABLE users ADD COLUMN cloud_uid TEXT')
conn.execute('CREATE UNIQUE INDEX products_owner_remote ON products(user_id, remote_id)')
conn.execute('CREATE UNIQUE INDEX users_cloud_uid ON users(cloud_uid)')
where='id = ? AND user_id = ?'
assert conn.execute(f'SELECT name FROM products WHERE {where}',(1,2)).fetchone() is None
assert conn.execute(f'UPDATE products SET name=? WHERE {where}',('tampered',1,2)).rowcount == 0
assert conn.execute(f'DELETE FROM products WHERE {where}',(1,2)).rowcount == 0
assert conn.execute(f'SELECT name FROM products WHERE {where}',(1,1)).fetchone() == ('Milk',)
assert conn.execute(f'UPDATE products SET name=? WHERE {where}',('Fresh milk',1,1)).rowcount == 1
assert conn.execute(f'DELETE FROM products WHERE {where}',(1,1)).rowcount == 1
assert conn.execute('SELECT name FROM products WHERE user_id=?',(2,)).fetchall() == [('Cream',)]
assert conn.execute('SELECT name FROM products WHERE user_id=?',(0,)).fetchall() == []
# Remote identifiers are unique per owner (but are allowed for different owners).
conn.execute('UPDATE products SET remote_id=? WHERE id=?',('abc',2))
conn.execute("INSERT INTO products(name,category,expiry_date,user_id,remote_id) VALUES('New','Other','2026-12-23',1,'abc')")
try:
 conn.execute("INSERT INTO products(name,category,expiry_date,user_id,remote_id) VALUES('Duplicate','Other','2026-12-23',2,'abc')")
 raise AssertionError('duplicate remote ID allowed')
except sqlite3.IntegrityError: pass
# Renaming an account only touches the signed-in account's row (checked in Java), by id.
rename=src[src.index('public boolean updateUserName'):]
rename=rename[:rename.index('\n    }\n')]
assert 'if (!hasActiveOwner() || id != ownerId' in rename and '"id = ?"' in rename and 'password' not in rename and 'email' not in rename
assert conn.execute('UPDATE users SET name=? WHERE id=?',('Alice B.',1)).rowcount == 1
assert conn.execute('SELECT name,email,password_hash FROM users ORDER BY id').fetchall() == [('Alice B.','a@example.test','hash1'),('Bob','b@example.test','hash2')]
print('PASS: migration preserves data, cross-account reads/updates/deletes denied, owner CRUD succeeds, remote IDs scoped, rename limited to the signed-in account.')
