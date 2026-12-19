package com.amresh.cortex;

import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

/** A saved fact or piece of info. It only sends a notification when a reminder time was told or set. */
@Entity(tableName = "memories")
public class Memory {
    @PrimaryKey(autoGenerate = true)
    public long id;

    public String title;

    /** The info itself, e.g. the Wi-Fi password. May be empty. */
    public String content;

    /** Optional category such as "Home" or "Work". May be null or empty. */
    public String tag;

    public boolean pinned;

    /** Epoch millis. */
    public long createdAt;

    /** Epoch millis. Used to sort, newest first. */
    public long updatedAt;

    /** When to send a one-time notification (epoch millis), or 0 for no reminder. */
    @ColumnInfo(defaultValue = "0")
    public long remindAt;
}
