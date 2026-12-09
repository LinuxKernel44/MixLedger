import os

import pytest
from fastapi.testclient import TestClient

from app import config
from app.config import Settings
from app.main import create_app

FP = ":".join(["AB"] * 32)
FP2 = ":".join(["01"] * 32)


def client(tmp_path, fingerprints=()):
    settings = Settings(
        data_dir=tmp_path, base_url="https://mixledger.example.com", cookie_secure=True, master_key=os.urandom(32),
        android_cert_sha256=tuple(fingerprints),
    )
    return TestClient(create_app(settings), base_url="https://mixledger.example.com")


def test_not_published_until_a_key_is_configured(tmp_path):
    assert client(tmp_path).get("/.well-known/assetlinks.json").status_code == 404


def test_statement_lists_the_app_and_its_fingerprints(tmp_path):
    r = client(tmp_path, [FP, FP2]).get("/.well-known/assetlinks.json")
    assert r.status_code == 200
    assert r.headers["content-type"].startswith("application/json")
    [statement] = r.json()
    assert statement["relation"] == ["delegate_permission/common.handle_all_urls"]
    assert statement["target"] == {
        "namespace": "android_app",
        "package_name": "io.github.linuxkernel44.mixledger",
        "sha256_cert_fingerprints": [FP, FP2],
    }


def test_head_works_for_verifiers(tmp_path):
    assert client(tmp_path, [FP]).head("/.well-known/assetlinks.json").status_code == 200


def test_fingerprints_are_parsed_strictly():
    assert config.parse_fingerprints("") == ()
    assert config.parse_fingerprints(f" {FP.lower()} , {FP2} ") == (FP, FP2)
    assert config.parse_fingerprints("ab" * 32) == (FP,)  # bare hex is accepted and normalized
    for bad in ("nonsense", "AB:CD", FP + ":00"):
        with pytest.raises(RuntimeError):
            config.parse_fingerprints(bad)
