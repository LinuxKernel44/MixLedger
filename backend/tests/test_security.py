"""Security regression tests: no route is reachable without the right credentials, and secrets stay out of logs/headers."""
import os
import re
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

from app.config import Settings
from app.main import create_app

BASE = "https://mixledger.test"
# Routes that are public on purpose.
PUBLIC = {
    ("GET", "/api/health"), ("HEAD", "/api/health"), ("POST", "/api/auth/login"), ("GET", "/api/auth/me"),
    ("GET", "/p/{token}"), ("GET", "/c/"), ("GET", "/d/{token}"), ("GET", "/d/"), ("GET", "/privacy"),
    ("GET", "/api/dropbox/webhook"), ("POST", "/api/dropbox/webhook"), ("GET", "/api/dropbox/callback"),
    ("GET", "/api/client/privacy-contact"), ("GET", "/{path:path}"), ("HEAD", "/{path:path}"),
}


@pytest.fixture()
def app(tmp_path):
    return create_app(Settings(data_dir=tmp_path, base_url=BASE, cookie_secure=True, master_key=os.urandom(32)))


def flatten(routes, prefix=""):
    for route in routes:
        if hasattr(route, "original_router"):  # an included router: its routes live under its prefix
            yield from flatten(route.original_router.routes, prefix + route.include_context.prefix)
        elif getattr(route, "methods", None):
            yield route.methods, prefix + route.path


def test_every_non_public_route_rejects_anonymous_requests(app):
    client = TestClient(app, base_url=BASE, follow_redirects=False)
    checked = 0
    for methods, path in flatten(app.routes):
        for method in methods - {"OPTIONS"}:
            if (method, path) in PUBLIC or path.startswith("/assets"):
                continue
            url = re.sub(r"\{[^}:]+(:path)?\}", "1", path)
            res = client.request(method, url, json={} if method in ("POST", "PUT", "PATCH") else None)
            assert res.status_code in (401, 403, 404, 405, 422), f"{method} {path} answered {res.status_code} to an anonymous request"
            checked += 1
    assert checked > 60


def test_security_headers_and_no_store(app):
    client = TestClient(app, base_url=BASE, follow_redirects=False)
    res = client.get("/api/health")
    assert res.headers["cache-control"] == "no-store"
    assert res.headers["x-frame-options"] == "DENY" and res.headers["cross-origin-resource-policy"] == "same-origin"
    assert "frame-ancestors 'none'" in res.headers["content-security-policy"] and "unsafe-inline" not in res.headers["content-security-policy"]
    assert client.get("/p/nope").headers["cache-control"] == "no-store"
    assert client.get("/d/nope").headers["cache-control"] == "no-store"


def test_static_fallback_cannot_escape_the_static_folder(app):
    client = TestClient(app, base_url=BASE)
    for path in ("/..%2f..%2fmain.py", "/%2e%2e/%2e%2e/config.py", "/assets/../../main.py", "/....//main.py"):
        res = client.get(path)
        assert "create_app" not in res.text and "class Settings" not in res.text


def test_nginx_redacts_both_link_kinds_and_rate_limits_them():
    deploy = Path(__file__).resolve().parents[2] / "deploy"
    ctx = (deploy / "nginx-mixledger-http-context.conf").read_text()
    site = (deploy / "nginx-mixledger-https.conf").read_text()
    assert "[pd]" in ctx and "[redacted]" in ctx
    assert "map $uri $mixledger_logged_uri" in ctx  # decoded path: encoded variants are redacted too
    assert "limit_req_log_level notice" in site
    for kind in ("p", "d"):  # only the token URL is rate limited, never the landing page
        block = re.search(r"location ~ \^/%s/\[\^/\]\+ \{(.*?)\}" % kind, site, re.S)
        assert block and "limit_req zone=mixledger_link" in block.group(1)
