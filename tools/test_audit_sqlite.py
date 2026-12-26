"""Host regressions for the production SQLite statements used by Jasmine."""
import os
from pathlib import Path
import re
import sqlite3
import subprocess
import sys
import tempfile
import unittest

SOURCES = Path(__file__).resolve().parents[1] / "app/src/main/java/app/jasmine/nativeclient"
DOWNLOADS = (SOURCES / "OfflineDownloads.kt").read_text()
PROGRESS = (SOURCES / "ReadingProgress.kt").read_text()


def statement(source, start):
    return re.search(r'"""(' + re.escape(start) + r'.*?)"""', source, re.S).group(1)


def insert_intent(db, chapter):
    db.execute(statement(DOWNLOADS, "INSERT OR IGNORE INTO downloads"),
               (3, 4, chapter, "fixture", f"Chapter {chapter}", 1, "https://fixture.invalid"))


def exit_after_queue_write(path, commit):
    db = sqlite3.connect(path)
    db.execute("BEGIN")
    insert_intent(db, 10)
    insert_intent(db, 11)
    if commit:
        db.commit()
    os._exit(73)


class AuditSqliteTest(unittest.TestCase):
    def test_process_exit_after_queue_commit_preserves_all_intents(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "downloads.db"
            with sqlite3.connect(path) as db:
                db.execute(statement(DOWNLOADS, "CREATE TABLE downloads"))
            before = subprocess.run([sys.executable, __file__, "--exit-during-enqueue", str(path), "rollback"],
                                    check=False).returncode
            after = subprocess.run([sys.executable, __file__, "--exit-during-enqueue", str(path), "commit"],
                                   check=False).returncode
            self.assertEqual((before, after), (73, 73))
            with sqlite3.connect(path) as db:
                recovery = re.search(r'"(SELECT account,album,chapter,state FROM downloads WHERE state IN .*?)"',
                                     DOWNLOADS).group(1)
                self.assertEqual(sorted(db.execute(recovery)), [(3, 4, 10, "queued"), (3, 4, 11, "queued")])
                self.assertEqual(db.execute("SELECT DISTINCT api_origin FROM downloads").fetchall(),
                                 [("https://fixture.invalid",)])

    def test_paused_deleting_and_damaged_are_distinct_from_runnable_work(self):
        with sqlite3.connect(":memory:") as db:
            db.execute(statement(DOWNLOADS, "CREATE TABLE downloads"))
            for chapter, state in enumerate(("queued", "running", "paused", "deleting", "damaged", "ready")):
                insert_intent(db, chapter)
                db.execute("UPDATE downloads SET state=? WHERE chapter=?", (state, chapter))
            selection = re.search(r'"(account=\? AND album=\? AND state IN .*?)"', DOWNLOADS).group(1)
            self.assertEqual(db.execute("SELECT chapter FROM downloads WHERE " + selection, (3, 4)).fetchall(),
                             [(0,), (1,)])

    def test_legacy_schema_upgrade_copies_positions_without_marking_read(self):
        with sqlite3.connect(":memory:") as db:
            db.execute(statement(PROGRESS, "CREATE TABLE reading_progress"))
            db.execute("INSERT INTO reading_progress VALUES(1,4,'legacy',10,17,123)")
            db.execute(statement(PROGRESS, "CREATE TABLE chapter_progress"))
            db.execute(statement(PROGRESS, "INSERT INTO chapter_progress(account,album,chapter,page,updated)"))
            self.assertEqual(db.execute("SELECT account,album,chapter,page,is_read,updated FROM chapter_progress")
                             .fetchall(), [(1, 4, 10, 17, 0, 123)])

    def test_first_mark_uses_legacy_page_only_for_same_account_and_chapter(self):
        with sqlite3.connect(":memory:") as db:
            db.execute(statement(PROGRESS, "CREATE TABLE reading_progress"))
            db.execute(statement(PROGRESS, "CREATE TABLE chapter_progress"))
            db.executemany("INSERT INTO reading_progress VALUES(?,?,?,?,?,?)", [
                (1, 4, "legacy", 10, 17, 1),
                (2, 4, "legacy", 10, 3, 1),
                (3, 4, "legacy", 11, 99, 1),
                (4, 4, "legacy", 10, 0, 1),
            ])
            insert = statement(PROGRESS, "INSERT OR IGNORE INTO chapter_progress")
            update = "UPDATE chapter_progress SET is_read=? WHERE account=? AND album=? AND chapter=?"
            for account in range(1, 5):
                db.execute(insert, (account, 4, 10, 1, account, 4, 10))
                db.execute(update, (1, account, 4, 10))
            db.execute("UPDATE reading_progress SET page=19 WHERE account_id=1")
            db.execute(insert, (1, 4, 10, 2, 1, 4, 10))
            db.execute(update, (-1, 1, 4, 10))
            self.assertEqual(db.execute("SELECT account,page,is_read FROM chapter_progress ORDER BY account").fetchall(),
                             [(1, 17, -1), (2, 3, 1), (3, 0, 1), (4, 0, 1)])
            save = re.search(r'"(UPDATE chapter_progress SET page=.*?)"', PROGRESS).group(1)
            db.execute(save, (17, 3, 1, 4, 10))
            self.assertEqual(db.execute("SELECT page,is_read FROM chapter_progress WHERE account=1").fetchone(),
                             (17, 0))


if __name__ == "__main__":
    if len(sys.argv) > 1 and sys.argv[1] == "--exit-during-enqueue":
        exit_after_queue_write(sys.argv[2], sys.argv[3] == "commit")
    unittest.main()
