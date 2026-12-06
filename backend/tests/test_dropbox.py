import base64
import hashlib
import hmac
import json
import os
import time
from urllib.parse import parse_qs, urlsplit

import httpx
import pyotp
import pytest
from fastapi.testclient import TestClient

from app import auth, db
from app import dropbox as dbx
from app.config import Settings
from app.main import create_app

PASSWORD = "correct horse battery staple"


@pytest.fixture()
def env(tmp_path):
    settings = Settings(
        data_dir=tmp_path,
        base_url="https://mixledger.test",
        cookie_secure=True,
        master_key=os.urandom(32),
        dropbox_app_key="appkey",
        dropbox_app_secret="appsecret",
    )
    app = create_app(settings)
    with db.open_db(settings.db_path) as conn:
        secret, _ = auth.create_admin(conn, settings, "david", PASSWORD)
    client = TestClient(app, base_url="https://mixledger.test")
    code = pyotp.TOTP(secret).at(int(time.time()))
    res = client.post("/api/auth/login", json={"username": "david", "password": PASSWORD, "code": code})
    client.headers["X-CSRF-Token"] = res.json()["csrf"]
    return client, settings


def mock_http(handler):
    return httpx.Client(transport=httpx.MockTransport(handler))


def test_oauth_url_uses_pkce_and_offline_access(env):
    client, settings = env
    url = client.post("/api/dropbox/connect").json()["url"]
    q = parse_qs(urlsplit(url).query)
    assert q["code_challenge_method"] == ["S256"] and q["token_access_type"] == ["offline"]
    assert q["redirect_uri"] == ["https://mixledger.test/api/dropbox/callback"]
    assert "appsecret" not in url


def test_finish_oauth_stores_encrypted_tokens_and_state_is_single_use(env):
    _, settings = env
    seen = {}

    def handler(request: httpx.Request) -> httpx.Response:
        if request.url.path == "/oauth2/token":
            seen["form"] = parse_qs(request.content.decode())
            return httpx.Response(200, json={"access_token": "ACCESS-123", "refresh_token": "REFRESH-456", "expires_in": 14400})
        return httpx.Response(200, json={"account_id": "dbid:1", "name": {"display_name": "David"}, "email": "x@y.z"})

    with db.open_db(settings.db_path) as conn:
        url = dbx.begin_oauth(conn, settings)
        state = parse_qs(urlsplit(url).query)["state"][0]
        dbx.finish_oauth(conn, settings, state, "the-code", http=mock_http(handler))
        assert seen["form"]["code_verifier"][0] and seen["form"]["client_secret"] == ["appsecret"]
        row = conn.execute("SELECT * FROM dropbox_connection").fetchone()
        assert row["display_name"] == "David"
        assert b"REFRESH-456" not in row["refresh_token_enc"] and b"ACCESS-123" not in row["access_token_enc"]
        assert dbx.Dropbox(conn, settings, mock_http(handler))._access_token() == "ACCESS-123"
        with pytest.raises(dbx.DropboxError):  # same state cannot be replayed
            dbx.finish_oauth(conn, settings, state, "the-code", http=mock_http(handler))


def test_unknown_state_rejected(env):
    _, settings = env
    with db.open_db(settings.db_path) as conn, pytest.raises(dbx.DropboxError):
        dbx.finish_oauth(conn, settings, "forged-state", "code", http=mock_http(lambda r: httpx.Response(500)))


def test_revoked_refresh_token_flags_reauth(env):
    _, settings = env
    with db.open_db(settings.db_path) as conn:
        conn.execute(
            "INSERT INTO dropbox_connection(id, account_id, display_name, refresh_token_enc) VALUES (1,'a','n',?)",
            (dbx.crypto.encrypt(settings.master_key, "r", dbx.REFRESH_CTX),),
        )
        client = mock_http(lambda r: httpx.Response(400, json={"error": "invalid_grant"}))
        with pytest.raises(dbx.NotConnected):
            dbx.Dropbox(conn, settings, client)._access_token()
        assert conn.execute("SELECT needs_reauth FROM dropbox_connection").fetchone()[0] == 1


def test_callback_requires_login(env):
    _, settings = env
    anonymous = TestClient(create_app(settings), base_url="https://mixledger.test")
    assert anonymous.get("/api/dropbox/callback?code=x&state=y", follow_redirects=False).status_code == 401


def test_webhook_challenge_and_signature(env):
    client, settings = env
    anon = TestClient(client.app, base_url="https://mixledger.test")
    res = anon.get("/api/dropbox/webhook?challenge=abc123")
    assert res.text == "abc123" and res.headers["x-content-type-options"] == "nosniff"
    body = json.dumps({"list_folder": {"accounts": ["dbid:1"]}}).encode()
    good = hmac.new(b"appsecret", body, hashlib.sha256).hexdigest()
    assert anon.post("/api/dropbox/webhook", content=body, headers={"X-Dropbox-Signature": good}).status_code == 200
    assert anon.post("/api/dropbox/webhook", content=body, headers={"X-Dropbox-Signature": "0" * 64}).status_code == 403
    assert anon.post("/api/dropbox/webhook", content=body).status_code == 403


def test_project_requires_connection_and_validates_path(env):
    client, _ = env
    assert client.post("/api/projects", json={"dropbox_path": "no-slash"}).status_code == 422
    assert client.post("/api/projects", json={"dropbox_path": "/a/../b"}).status_code == 422
    assert client.post("/api/projects", json={"dropbox_path": "/Client"}).status_code == 409  # not connected
    assert client.get("/api/projects").json() == []


def test_projects_and_activity_require_admin(env):
    _, settings = env
    anon = TestClient(create_app(settings), base_url="https://mixledger.test")
    for path in ("/api/projects", "/api/activity", "/api/dropbox/status", "/api/dropbox/folders"):
        assert anon.get(path).status_code == 401, path
