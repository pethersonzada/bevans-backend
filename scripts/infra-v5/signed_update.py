"""Offline transaction engine for a dedicated non-root updater. No RPC or shell."""
from contextlib import contextmanager
import fcntl
import hashlib
import json
import os
from pathlib import Path
import re
import secrets
import sqlite3
import stat
import tempfile
import time

from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PublicKey


def require(value):
    if not value:
        raise ValueError("update refused")


def digest(data):
    return hashlib.sha256(data).hexdigest()


def payload(domain, fields):
    return b"bevans/mcp/v5/" + domain + b"\0" + json.dumps(
        fields, sort_keys=True, separators=(",", ":"), allow_nan=False).encode("ascii")


class Updater:
    """Configuration comes from the supervisor. Keys and paths never come from MCP."""
    def __init__(self, directory, keys, restart):
        self.root = Path(directory)
        self.restart = restart
        require(os.geteuid() != 0 and self.root.is_absolute() and self.root.resolve() == self.root)
        for path in [self.root, self.root / "private", self.root / "service"]:
            st = path.lstat()
            require(stat.S_ISDIR(st.st_mode) and st.st_uid == os.geteuid() and not st.st_mode & 0o022)
        self.private = self.root / "private"
        require(not self.private.stat().st_mode & 0o077)
        self.server = self.root / "service/server.py"
        require(len(set(keys)) == len(keys) == 3)
        self.release, self.owner, self.verifier = map(Ed25519PublicKey.from_public_bytes, keys)

    @contextmanager
    def locked(self):
        with (self.private / "lock").open("a") as guard:
            fcntl.flock(guard, fcntl.LOCK_EX | fcntl.LOCK_NB)
            db = sqlite3.connect(self.private / "ledger.db")
            try:
                db.execute("PRAGMA synchronous=FULL")
                db.execute("""CREATE TABLE IF NOT EXISTS updates (
                    nonce TEXT PRIMARY KEY, version INTEGER UNIQUE, old TEXT, new TEXT,
                    challenge TEXT, expires INTEGER, state TEXT, created INTEGER, ended INTEGER)""")
                yield db
            finally:
                db.close()

    @staticmethod
    def replace(path, data, mode):
        with tempfile.NamedTemporaryFile(dir=path.parent, delete=False) as f:
            f.write(data)
            os.fchmod(f.fileno(), mode)
            f.flush()
            os.fsync(f.fileno())
        os.replace(f.name, path)
        fd = os.open(path.parent, os.O_DIRECTORY)
        try:
            os.fsync(fd)
        finally:
            os.close(fd)

    @staticmethod
    def pending(db):
        return db.execute("SELECT nonce,old,new,challenge,expires,state FROM updates WHERE ended IS NULL").fetchone()

    def stage(self, data, ticket, artifact_signature, approval):
        require(type(data) is bytes and 0 < len(data) <= 2**20)
        ticket = dict(ticket)
        require(set(ticket) == {"version", "old", "new", "nonce", "expires"})
        version, nonce, expires = ticket["version"], ticket["nonce"], ticket["expires"]
        require(type(version) is int and 0 < version < 2**63 and type(expires) is int)
        require(re.fullmatch("[0-9a-f]{64}", nonce) and ticket["new"] == digest(data))
        self.release.verify(artifact_signature, payload(b"artifact", [version, digest(data)]))
        self.owner.verify(approval, payload(b"approve", ticket))
        with self.locked() as db:
            require(not self.pending(db))
            require(version > db.execute("SELECT coalesce(max(version),0) FROM updates").fetchone()[0])
            require(not db.execute("SELECT 1 FROM updates WHERE nonce=?", (nonce,)).fetchone())
            st = self.server.lstat()
            require(stat.S_ISREG(st.st_mode) and st.st_nlink == 1 and st.st_uid == os.geteuid()
                    and stat.S_IMODE(st.st_mode) == 0o644 and 0 < st.st_size <= 2**20)
            old = self.server.read_bytes()
            require(digest(old) == ticket["old"] != ticket["new"])
            now = int(time.time())
            require(now + 15 <= expires <= now + 900)
            challenge = secrets.token_hex(32)
            self.replace(self.private / nonce, old, 0o600)
            db.execute("INSERT INTO updates VALUES(?,?,?,?,?,?,'pending',?,NULL)",
                       (nonce, version, digest(old), digest(data), challenge, expires, now))
            db.commit()
            try:
                self.replace(self.server, data, 0o644)
                self.restart()
            except BaseException:
                self.rollback(db)
                raise
            return [nonce, digest(data), challenge, expires]

    def confirm(self, signature):
        with self.locked() as db:
            row = self.pending(db)
            require(row and row[-1] == "pending")
            nonce, _, new, challenge, expires, _ = row
            self.verifier.verify(signature, payload(b"authenticated-probe", [nonce, new, challenge, expires]))
            require(digest(self.server.read_bytes()) == new and time.time() < expires)
            db.execute("UPDATE updates SET state='confirmed',ended=? WHERE nonce=?", (int(time.time()), nonce))
            db.commit()

    def rollback(self, db):
        nonce, old, new, *_ = self.pending(db)
        db.execute("UPDATE updates SET state='recovering' WHERE nonce=?", (nonce,))
        db.commit()
        backup = (self.private / nonce).read_bytes()
        require(digest(backup) == old and digest(self.server.read_bytes()) in (old, new))
        self.replace(self.server, backup, 0o644)
        self.restart()
        db.execute("UPDATE updates SET state='restored',ended=? WHERE nonce=?", (int(time.time()), nonce))
        db.commit()

    def watchdog(self):
        with self.locked() as db:
            row = self.pending(db)
            if row and (row[-1] == "recovering" or time.time() >= row[4]):
                self.rollback(db)
