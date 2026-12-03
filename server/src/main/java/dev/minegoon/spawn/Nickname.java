package dev.minegoon.spawn;

import dev.minegoon.Database;

/**
 * The name a player gave the helper, kept across restarts. The account is the
 * name in config.yml and never changes: the game saves the helper's inventory
 * and position under it, so a renamed helper keeps both.
 */
public record Nickname(Database db, String account) {

    /** The account name until someone renames the helper. */
    public String read() {
        return db.first("SELECT name FROM nicknames WHERE account = ?", row -> row.getString("name"), account)
            .orElse(account);
    }

    public void write(String name) {
        db.update("INSERT INTO nicknames (account, name) VALUES (?, ?) "
            + "ON CONFLICT (account) DO UPDATE SET name = excluded.name", account, name);
    }
}
