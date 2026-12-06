"""Authenticated encryption for secrets stored at rest (TOTP seeds, Dropbox tokens)."""

from __future__ import annotations

import os

from cryptography.hazmat.primitives.ciphers.aead import AESGCM


def encrypt(key: bytes, plaintext: str, context: str) -> bytes:
    """AES-256-GCM. `context` is authenticated but not stored (binds a value to its purpose)."""
    nonce = os.urandom(12)
    return nonce + AESGCM(key).encrypt(nonce, plaintext.encode(), context.encode())


def decrypt(key: bytes, blob: bytes, context: str) -> str:
    nonce, ciphertext = blob[:12], blob[12:]
    return AESGCM(key).decrypt(nonce, ciphertext, context.encode()).decode()
