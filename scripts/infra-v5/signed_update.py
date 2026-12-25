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

MAX_ARTIFACT = 2**20
HEX = re.compile("[0-9a-f]{64}")
VERIFIER_DOMAIN = b"authenticated-probe"
SCHEMA = """CREATE TABLE updates (
    nonce TEXT PRIMARY KEY, version INTEGER UNIQUE, old TEXT, new TEXT,
    challenge TEXT, expires INTEGER, state TEXT, created INTEGER, ended INTEGER)"""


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
    def __init__(self, directory, keys, restart, instance):
        self.root = Path(directory)
        self.restart = restart
        self.instance = instance
        require(os.geteuid() != 0 and self.root.is_absolute() and self.root.resolve() == self.root)
        require(type(instance) is str and re.fullmatch("[a-z0-9][a-z0-9-]{0,62}", instance))
        self.private = self.root / "private"
        self.server = self.root / "service/server.py"
        self.ledger = self.private / "ledger.db"
        self.marker = self.private / "ledger.initialized"
        self.check_layout()
        require(len(set(keys)) == len(keys) == 3)
        self.release, self.owner, self.verifier = map(Ed25519PublicKey.from_public_bytes, keys)

    def check_layout(self):
        # The MCP identity must have no writable ancestor or directory in this tree.
        for path in reversed(self.root.parents):
            st = path.lstat()
            require(stat.S_ISDIR(st.st_mode) and st.st_uid in (0, os.geteuid()) and not st.st_mode & 0o022)
        for path in (self.root, self.private, self.server.parent):
            st = path.lstat()
            require(stat.S_ISDIR(st.st_mode) and st.st_uid == os.geteuid() and not st.st_mode & 0o022)
        require(stat.S_IMODE(self.private.stat().st_mode) == 0o700)

    @staticmethod
    def file_info(path, mode):
        st = path.lstat()
        require(stat.S_ISREG(st.st_mode) and st.st_nlink == 1 and st.st_uid == os.geteuid()
                and stat.S_IMODE(st.st_mode) == mode)
        return st

    @classmethod
    def read_fixed(cls, path, mode, limit=MAX_ARTIFACT):
        before = cls.file_info(path, mode)
        require(0 < before.st_size <= limit)
        fd = os.open(path, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK)
        with os.fdopen(fd, "rb") as f:
            opened = os.fstat(f.fileno())
            require((opened.st_dev, opened.st_ino) == (before.st_dev, before.st_ino))
            data = f.read(limit + 1)
            after = os.fstat(f.fileno())
        final = cls.file_info(path, mode)
        attrs = lambda st: (st.st_dev, st.st_ino, st.st_size, st.st_mtime_ns, st.st_ctime_ns)
        require(0 < len(data) <= limit and attrs(before) == attrs(after) == attrs(final))
        return data

    @staticmethod
    def sync_dir(path):
        fd = os.open(path, os.O_DIRECTORY | os.O_NOFOLLOW)
        try:
            os.fsync(fd)
        finally:
            os.close(fd)

    @contextmanager
    def guard(self):
        self.check_layout()
        fd = os.open(self.private / "lock", os.O_CREAT | os.O_RDWR | os.O_NOFOLLOW | os.O_NONBLOCK, 0o600)
        with os.fdopen(fd, "rb") as guard:
            s = self.file_info(self.private / "lock", 0o600)
            opened = os.fstat(guard.fileno())
            require((s.st_dev, s.st_ino) == (opened.st_dev, opened.st_ino))
            fcntl.flock(guard, fcntl.LOCK_EX | fcntl.LOCK_NB)
            yield

    def initialize_ledger(self):
        # Explicit provisioning only. A crash or missing ledger fails closed, never auto-recreates.
        with self.guard():
            require(not os.path.lexists(self.marker) and not os.path.lexists(self.ledger))
            fd = os.open(self.marker, os.O_CREAT | os.O_EXCL | os.O_WRONLY | os.O_NOFOLLOW, 0o600)
            with os.fdopen(fd, "wb") as marker:
                marker.write(self.instance.encode("ascii"))
                marker.flush()
                os.fsync(marker.fileno())
            self.sync_dir(self.private)
            fd = os.open(self.ledger, os.O_CREAT | os.O_EXCL | os.O_WRONLY | os.O_NOFOLLOW, 0o600)
            os.close(fd)
            db = sqlite3.connect(self.ledger.as_uri() + "?mode=rw", uri=True)
            try:
                db.execute("PRAGMA synchronous=FULL")
                db.execute(SCHEMA)
                db.execute("CREATE UNIQUE INDEX one_pending ON updates ((1)) WHERE ended IS NULL")
                db.commit()
            finally:
                db.close()
            self.sync_dir(self.private)

    @contextmanager
    def locked(self):
        with self.guard():
            require(self.read_fixed(self.marker, 0o600, 63) == self.instance.encode("ascii"))
            self.file_info(self.ledger, 0o600)
            db = sqlite3.connect(self.ledger.as_uri() + "?mode=rw", uri=True)
            try:
                db.execute("PRAGMA synchronous=FULL")
                yield db
            finally:
                db.close()

    @classmethod
    def replace(cls, path, data, mode):
        tmp = None
        try:
            with tempfile.NamedTemporaryFile(dir=path.parent, delete=False) as f:
                tmp = Path(f.name)
                f.write(data)
                os.fchmod(f.fileno(), mode)
                f.flush()
                os.fsync(f.fileno())
            os.replace(tmp, path)
            cls.sync_dir(path.parent)
        finally:
            if tmp is not None:
                tmp.unlink(missing_ok=True)

    @staticmethod
    def pending(db):
        return db.execute("SELECT nonce,old,new,challenge,expires,state FROM updates WHERE ended IS NULL").fetchone()

    def stage(self, data, ticket, artifact_signature, approval):
        require(type(data) is bytes and 0 < len(data) <= MAX_ARTIFACT)
        require(type(ticket) is dict)
        ticket = dict(ticket)
        require(set(ticket) == {"instance", "version", "old", "new", "nonce", "expires"})
        require(ticket["instance"] == self.instance)
        version, nonce, expires = ticket["version"], ticket["nonce"], ticket["expires"]
        require(type(version) is int and 0 < version < 2**63 and type(expires) is int)
        require(all(type(ticket[x]) is str and HEX.fullmatch(ticket[x]) for x in ("old", "new", "nonce")))
        require(ticket["new"] == digest(data))
        self.release.verify(artifact_signature, payload(b"artifact", [version, digest(data)]))
        self.owner.verify(approval, payload(b"approve", ticket))
        with self.locked() as db:
            require(not self.pending(db))
            require(version > db.execute("SELECT coalesce(max(version),0) FROM updates").fetchone()[0])
            require(not db.execute("SELECT 1 FROM updates WHERE nonce=?", (nonce,)).fetchone())
            old = self.read_fixed(self.server, 0o644)
            require(digest(old) == ticket["old"] != ticket["new"])
            now = int(time.time())
            require(now + 15 <= expires <= now + 900)
            challenge = secrets.token_hex(32)
            backup_path = self.private / nonce
            require(not os.path.lexists(backup_path))
            self.replace(backup_path, old, 0o600)
            db.execute("INSERT INTO updates VALUES(?,?,?,?,?,?,'staging',?,NULL)",
                       (nonce, version, digest(old), digest(data), challenge, expires, now))
            db.commit()
            try:
                self.replace(self.server, data, 0o644)
                self.restart()
                require(time.time() < expires)
                db.execute("UPDATE updates SET state='pending' WHERE nonce=?", (nonce,))
                db.commit()
            except BaseException:
                self.rollback(db)
                raise
            return [self.instance, nonce, digest(data), challenge, expires]

    def confirm(self, signature):
        with self.locked() as db:
            row = self.pending(db)
            require(row and row[-1] == "pending")
            nonce, _, new, challenge, expires, _ = row
            self.verifier.verify(signature, payload(VERIFIER_DOMAIN, [self.instance, nonce, new, challenge, expires]))
            require(digest(self.read_fixed(self.server, 0o644)) == new and time.time() < expires)
            db.execute("UPDATE updates SET state='confirmed',ended=? WHERE nonce=?", (int(time.time()), nonce))
            db.commit()

    def rollback(self, db):
        nonce, old, new, *_ = self.pending(db)
        require(type(nonce) is str and HEX.fullmatch(nonce))
        db.execute("UPDATE updates SET state='recovering' WHERE nonce=?", (nonce,))
        db.commit()
        backup = self.read_fixed(self.private / nonce, 0o600)
        require(digest(backup) == old and digest(self.read_fixed(self.server, 0o644)) in (old, new))
        self.replace(self.server, backup, 0o644)
        self.restart()
        db.execute("UPDATE updates SET state='restored',ended=? WHERE nonce=?", (int(time.time()), nonce))
        db.commit()

    def watchdog(self):
        with self.locked() as db:
            row = self.pending(db)
            if row and (row[-1] in ("staging", "recovering") or time.time() >= row[4]):
                self.rollback(db)
