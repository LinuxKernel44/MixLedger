"""Server-side administration: python -m app.cli <command>."""

from __future__ import annotations

import argparse
import base64
import getpass
import os
import sys

import segno

from . import auth, db
from .config import load_settings


def cmd_generate_master_key(_: argparse.Namespace) -> int:
    print(base64.urlsafe_b64encode(os.urandom(32)).decode())
    return 0


def cmd_create_admin(args: argparse.Namespace) -> int:
    settings = load_settings()
    settings.data_dir.mkdir(parents=True, exist_ok=True)
    password = getpass.getpass("New admin password (min 12 characters): ")
    if password != getpass.getpass("Repeat password: "):
        print("Passwords do not match.", file=sys.stderr)
        return 1
    with db.open_db(settings.db_path) as conn:
        db.migrate(conn)
        try:
            secret, codes = auth.create_admin(conn, settings, args.username.strip().lower(), password)
        except (ValueError, RuntimeError) as exc:
            print(str(exc), file=sys.stderr)
            return 1
    uri = auth.provisioning_uri(secret, args.username)
    print("\nScan this QR code with your authenticator app:\n")
    segno.make(uri).terminal(compact=True)
    print(f"Manual entry key: {secret}\n")
    print("Recovery codes (each works once; store them somewhere safe, they are NOT shown again):")
    for code in codes:
        print(f"  {code}")
    return 0


def cmd_reset_totp(args: argparse.Namespace) -> int:
    """Lost authenticator and recovery codes: replaces the TOTP seed and issues fresh recovery codes."""
    import pyotp

    from . import crypto

    settings = load_settings()
    username = args.username.strip().lower()
    with db.open_db(settings.db_path) as conn:
        admin = conn.execute("SELECT id FROM admin WHERE username = ?", (username,)).fetchone()
        if not admin:
            print("No such admin.", file=sys.stderr)
            return 1
        secret, codes = pyotp.random_base32(), auth.new_recovery_codes()
        conn.execute("BEGIN")
        conn.execute(
            "UPDATE admin SET totp_secret_enc = ?, totp_last_step = 0 WHERE id = ?",
            (crypto.encrypt(settings.master_key, secret, auth.TOTP_CONTEXT), admin["id"]),
        )
        conn.execute("DELETE FROM recovery_code WHERE admin_id = ?", (admin["id"],))
        conn.executemany(
            "INSERT INTO recovery_code(admin_id, code_hash) VALUES (?,?)", [(admin["id"], auth.sha256(c)) for c in codes]
        )
        conn.execute("DELETE FROM session WHERE admin_id = ?", (admin["id"],))
        conn.execute("INSERT INTO audit_log(actor, action) VALUES ('cli', 'totp.reset')")
        conn.execute("COMMIT")
    segno.make(auth.provisioning_uri(secret, username)).terminal(compact=True)
    print(f"Manual entry key: {secret}\nRecovery codes:")
    for code in codes:
        print(f"  {code}")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(prog="mixledger")
    sub = parser.add_subparsers(dest="command", required=True)
    sub.add_parser("generate-master-key").set_defaults(func=cmd_generate_master_key)
    p = sub.add_parser("create-admin")
    p.add_argument("--username", required=True)
    p.set_defaults(func=cmd_create_admin)
    p = sub.add_parser("reset-totp")
    p.add_argument("--username", required=True)
    p.set_defaults(func=cmd_reset_totp)
    args = parser.parse_args()
    return args.func(args)


if __name__ == "__main__":
    raise SystemExit(main())
