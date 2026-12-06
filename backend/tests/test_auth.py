import base64
import os
import time

import pyotp
import pytest
from fastapi.testclient import TestClient

from app import auth, db
from app.config import Settings
from app.main import create_app

PASSWORD = "correct horse battery staple"


@pytest.fixture()
def env(tmp_path):
    settings = Settings(
        data_dir=tmp_path,
        base_url="https://mixledger.test",
        cookie_secure=True,
        master_key=base64.urlsafe_b64decode(base64.urlsafe_b64encode(os.urandom(32))),
    )
    app = create_app(settings)
    with db.open_db(settings.db_path) as conn:
        secret, codes = auth.create_admin(conn, settings, "david", PASSWORD)
    client = TestClient(app, base_url="https://mixledger.test")
    return client, settings, secret, codes


def totp_now(secret, offset=0):
    t = pyotp.TOTP(secret)
    return t.at(int(time.time()) + offset * t.interval)


def login(client, code, password=PASSWORD, username="david"):
    return client.post("/api/auth/login", json={"username": username, "password": password, "code": code})


def test_health_is_public(env):
    client, *_ = env
    assert client.get("/api/health").json()["status"] == "ok"


def test_login_flow_and_csrf(env):
    client, _, secret, _ = env
    assert client.get("/api/auth/me").status_code == 401
    res = login(client, totp_now(secret))
    assert res.status_code == 200
    csrf = res.json()["csrf"]
    assert client.get("/api/auth/me").json()["username"] == "david"
    assert client.post("/api/auth/logout").status_code == 403  # missing CSRF token
    assert client.post("/api/auth/logout", headers={"X-CSRF-Token": csrf}).status_code == 200
    assert client.get("/api/auth/me").status_code == 401


def test_cross_origin_rejected(env):
    client, _, secret, _ = env
    res = client.post(
        "/api/auth/login",
        json={"username": "david", "password": PASSWORD, "code": totp_now(secret)},
        headers={"Origin": "https://evil.example"},
    )
    assert res.status_code == 403


def test_wrong_password_and_unknown_user_look_identical(env):
    client, _, secret, _ = env
    a = login(client, totp_now(secret), password="wrong password here")
    b = login(client, totp_now(secret), username="nobody")
    assert (a.status_code, a.json()) == (b.status_code, b.json()) == (401, {"detail": "Invalid credentials."})


def test_totp_code_cannot_be_replayed(env):
    client, _, secret, _ = env
    code = totp_now(secret)
    assert login(client, code).status_code == 200
    assert login(client, code).status_code == 401


def test_recovery_code_is_single_use(env):
    client, _, _, codes = env
    assert login(client, codes[0]).status_code == 200
    assert login(client, codes[0]).status_code == 401


def test_lockout_after_repeated_failures(env):
    client, _, secret, _ = env
    for _ in range(5):
        assert login(client, "000000").status_code == 401
    # Even the correct credentials are refused while the window is hot.
    assert login(client, totp_now(secret)).status_code == 429


def test_secrets_are_encrypted_at_rest(env):
    _, settings, secret, _ = env
    with db.open_db(settings.db_path) as conn:
        blob = conn.execute("SELECT totp_secret_enc FROM admin").fetchone()[0]
        assert secret.encode() not in blob


def test_security_headers_and_no_docs(env):
    client, *_ = env
    res = client.get("/")
    assert res.status_code == 200
    assert "frame-ancestors 'none'" in res.headers["content-security-policy"]
    assert res.headers["referrer-policy"] == "no-referrer"
    assert client.get("/docs").status_code == 200  # served by the SPA fallback, not Swagger
    assert "swagger" not in client.get("/docs").text.lower()
    assert client.get("/api/nope").status_code == 404


def test_path_traversal_blocked(env):
    client, *_ = env
    res = client.get("/..%2f..%2fetc/passwd")
    assert "root:" not in res.text
