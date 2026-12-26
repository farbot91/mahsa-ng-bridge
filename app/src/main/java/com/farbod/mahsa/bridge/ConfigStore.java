package com.farbod.mahsa.bridge;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

final class ConfigStore extends SQLiteOpenHelper {
    private static final String DB_NAME = "mahsa_configs.db";
    private static final int DB_VERSION = 4;

    ConfigStore(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE configs (url TEXT PRIMARY KEY NOT NULL, alias TEXT NOT NULL, hash TEXT, updated_at INTEGER NOT NULL)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        db.execSQL("CREATE TABLE configs_clean (url TEXT PRIMARY KEY NOT NULL, alias TEXT NOT NULL, hash TEXT, updated_at INTEGER NOT NULL)");
        db.execSQL("INSERT INTO configs_clean (url, alias, hash, updated_at) SELECT url, alias, hash, updated_at FROM configs");
        db.execSQL("DROP TABLE configs");
        db.execSQL("ALTER TABLE configs_clean RENAME TO configs");
    }

    synchronized int upsert(List<ConfigItem> items) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        int inserted = 0;
        try {
            long now = System.currentTimeMillis();
            for (ConfigItem item : items) {
                if (item.url == null || item.url.trim().isEmpty()) continue;
                String url = item.url.trim();
                ContentValues values = new ContentValues();
                values.put("url", url);
                values.put("alias", item.alias == null || item.alias.trim().isEmpty() ? "Config" : item.alias.trim());
                values.put("hash", item.hash);
                values.put("updated_at", now);
                long rowId = db.insertWithOnConflict("configs", null, values, SQLiteDatabase.CONFLICT_IGNORE);
                if (rowId == -1L) {
                    ContentValues update = new ContentValues();
                    update.put("alias", values.getAsString("alias"));
                    update.put("hash", item.hash);
                    update.put("updated_at", now);
                    db.update("configs", update, "url = ?", new String[]{url});
                } else {
                    inserted++;
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return inserted;
    }

    synchronized List<ConfigItem> getAll() {
        ArrayList<ConfigItem> result = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().query("configs",
                new String[]{"url", "alias", "hash"},
                null, null, null, null, "alias COLLATE NOCASE ASC, url ASC")) {
            while (cursor.moveToNext()) {
                result.add(new ConfigItem(cursor.getString(0), cursor.getString(1), cursor.getString(2)));
            }
        }
        return result;
    }

    synchronized int delete(String url) {
        return getWritableDatabase().delete("configs", "url = ?", new String[]{url});
    }

    synchronized int clearAll() {
        return getWritableDatabase().delete("configs", null, null);
    }
}
