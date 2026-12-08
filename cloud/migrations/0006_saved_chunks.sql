CREATE TABLE IF NOT EXISTS saved_chunks (
 account TEXT NOT NULL REFERENCES accounts(id),
 course TEXT NOT NULL,
 sentence INTEGER NOT NULL,
 saved_at INTEGER NOT NULL,
 deleted_at INTEGER NOT NULL DEFAULT 0,
 PRIMARY KEY(account, course, sentence)
);
