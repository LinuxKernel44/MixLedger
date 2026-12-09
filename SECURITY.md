# Security policy

## Reporting a vulnerability

Please **do not open a public issue** for a security problem.

Use GitHub's private reporting: **Security → Report a vulnerability** on this repository.
Include what you found, how to reproduce it, and the impact you expect. You will get an acknowledgment within a few days.

If the repository is not yet public and you were given access, contact the owner directly.

## Scope

In scope: the application in `backend/`, the deployment files in `deploy/`, and the documented configuration.
Out of scope: Dropbox, OVH, nginx and other third-party services themselves; denial of service by traffic volume;
findings that require an already-compromised admin account.

## Supported versions

Only the latest commit on `main` is supported.

## Design notes

The threat model, controls and known limitations are described in [docs/SECURITY-MODEL.md](docs/SECURITY-MODEL.md).
