#!/usr/bin/env python3
"""Generates the README graphics in docs/assets (banner, flow, language bar).

Run from the repository root:  python3 scripts/build_readme_assets.py
The SVGs embed the app's own fonts as data URIs so they render the same everywhere,
including inside <img> tags on GitHub where web fonts cannot be loaded.
"""
from __future__ import annotations

import base64
import math
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
FONTS = ROOT / "backend/app/static/assets/fonts"
OUT = ROOT / "docs/assets"


def font_css() -> str:
    def face(family: str, file: str, style: str = "normal") -> str:
        data = base64.b64encode((FONTS / file).read_bytes()).decode()
        return (f"@font-face{{font-family:'{family}';font-style:{style};"
                f"src:url(data:font/woff2;base64,{data}) format('woff2')}}")
    return (face("Instrument Serif", "instrument-serif-latin-400-normal.woff2")
            + face("Instrument Serif", "instrument-serif-latin-400-italic.woff2", "italic")
            + face("JetBrains Mono", "jetbrains-mono-latin-400-normal.woff2"))


def envelope(n: int) -> list[float]:
    """Deterministic, song-like loudness envelope in 0.12..1."""
    out = []
    for i in range(n):
        t = i / n
        v = 0.45 + 0.35 * math.sin(t * 9.0) * math.cos(t * 23.0) + 0.2 * math.sin(t * 61.0 + 1.3)
        section = 0.65 if t < 0.12 else 1.0 if t < 0.5 else 0.8 if t < 0.62 else 1.0
        out.append(max(0.12, min(1.0, abs(v) * section + 0.12)))
    return out


def banner() -> str:
    """One SVG for both themes: light colors by default, dark ones through prefers-color-scheme."""
    bg, ink, muted, rest, accent = "var(--bg)", "var(--ink)", "var(--muted)", "var(--rest)", "var(--accent)"
    w, h = 1280, 380
    bars = envelope(78)
    x0, step, mid, maxh = 84, 14.2, 318, 64
    played = int(len(bars) * 0.36)
    rects = []
    for i, v in enumerate(bars):
        bh = round(v * maxh, 1)
        fill = ink if i < played else rest
        rects.append(f'<rect class="b" style="animation-delay:{i * 55}ms" x="{x0 + i * step:.1f}" y="{mid - bh / 2:.1f}" '
                     f'width="8" height="{bh}" rx="4" fill="{fill}"/>')
    head_x = x0 + played * step - 3
    mark = (f'<g transform="translate(84 74) scale(4)"><rect x="2" y="8" width="3" height="6" rx="1.5" fill="{ink}"/>'
            f'<rect x="7" y="3" width="3" height="16" rx="1.5" fill="{ink}"/><rect x="12" y="6" width="3" height="10" rx="1.5" fill="{ink}"/>'
            f'<rect x="17" y="9" width="3" height="4" rx="1.5" fill="{accent}"/></g>')
    return f'''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w} {h}" width="{w}" height="{h}" role="img" aria-label="MixLedger: private mix review for audio engineers">
<title>MixLedger</title>
<style>{font_css()}
:root{{--bg:#F5F4EF;--ink:#14130F;--muted:#6B685F;--rest:#CFCABB;--accent:#B5340F}}
@media (prefers-color-scheme:dark){{:root{{--bg:#14130F;--ink:#F5F4EF;--muted:#A19D90;--rest:#4A473F;--accent:#F0623A}}}}
.b{{transform-box:fill-box;transform-origin:center}}
@media (prefers-reduced-motion:no-preference){{.b{{animation:p 2.6s ease-in-out infinite}}}}
@keyframes p{{0%,100%{{transform:scaleY(1)}}50%{{transform:scaleY(.62)}}}}
</style>
<rect width="{w}" height="{h}" fill="{bg}"/>
{mark}
<text x="190" y="170" font-family="'Instrument Serif',Georgia,serif" font-size="118" fill="{ink}" letter-spacing="-1.5">MixLedger</text>
<text x="86" y="226" font-family="'Instrument Serif',Georgia,serif" font-style="italic" font-size="34" fill="{muted}">Private mix review for audio engineers.</text>
<text x="86" y="264" font-family="'JetBrains Mono',monospace" font-size="17" fill="{muted}" letter-spacing=".4">Dropbox in  ·  timestamped feedback  ·  one private link out</text>
{"".join(rects)}
<rect x="{head_x:.1f}" y="{mid - 44}" width="3" height="88" rx="1.5" fill="{accent}"/>
</svg>
'''


def card_open(w: int, h: int, label: str) -> str:
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w} {h}" width="{w}" height="{h}" role="img" aria-label="{label}">'
            f'<style>{font_css()}</style><rect width="{w}" height="{h}" rx="20" fill="#F5F4EF"/>'
            f'<rect x=".5" y=".5" width="{w - 1}" height="{h - 1}" rx="19.5" fill="none" stroke="#D9D5C8"/>')


def flow() -> str:
    w, h = 1280, 300
    steps = [
        ("1", "Dropbox", "Drop a mix in the", "project folder."),
        ("2", "MixLedger", "Detects the new version,", "builds the waveform."),
        ("3", "Private link", "Client listens, compares", "A/B, comments, decides."),
        ("4", "Final delivery", "One link per client with", "the approved files."),
    ]
    cw, gap, x0, y0, ch = 270, 42, 40, 40, 220
    parts = [card_open(w, h, "How MixLedger works: Dropbox, MixLedger, private link, final delivery")]
    for i, (n, title, l1, l2) in enumerate(steps):
        x = x0 + i * (cw + gap)
        parts.append(f'<rect x="{x}" y="{y0}" width="{cw}" height="{ch}" rx="16" fill="#FFFFFF" stroke="#E3E0D6"/>')
        parts.append(f'<circle cx="{x + 36}" cy="{y0 + 40}" r="16" fill="#14130F"/>'
                     f'<text x="{x + 36}" y="{y0 + 46}" text-anchor="middle" font-family="\'JetBrains Mono\',monospace" font-size="16" fill="#fff">{n}</text>')
        parts.append(f'<text x="{x + 28}" y="{y0 + 118}" font-family="\'Instrument Serif\',Georgia,serif" font-size="40" fill="#14130F">{title}</text>')
        parts.append(f'<text x="{x + 28}" y="{y0 + 156}" font-family="\'JetBrains Mono\',monospace" font-size="14.5" fill="#4A473F">{l1}</text>')
        parts.append(f'<text x="{x + 28}" y="{y0 + 180}" font-family="\'JetBrains Mono\',monospace" font-size="14.5" fill="#4A473F">{l2}</text>')
        if i < len(steps) - 1:
            ax = x + cw + 6
            parts.append(f'<path d="M{ax} {y0 + ch // 2} h{gap - 12}" stroke="#B5340F" stroke-width="2.5" stroke-linecap="round"/>'
                         f'<path d="M{ax + gap - 20} {y0 + ch // 2 - 6} l8 6 l-8 6" fill="none" stroke="#B5340F" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round"/>')
    parts.append("</svg>\n")
    return "".join(parts)


LANGS = [  # name, extensions, colour
    ("Python", (".py",), "#3776AB"),
    ("JavaScript", (".js",), "#E8C81C"),
    ("CSS", (".css",), "#1572B6"),
    ("HTML", (".html",), "#E44D26"),
    ("Shell", (".sh", "mixledger-cli", "mixledger-backup"), "#4EAA25"),
    ("nginx / systemd", (".conf", ".service", ".timer"), "#009639"),
]


def count_lines() -> list[tuple[str, int, str]]:
    files = subprocess.run(["git", "ls-files"], cwd=ROOT, capture_output=True, text=True, check=True).stdout.split()
    totals = {name: 0 for name, _, _ in LANGS}
    for f in files:
        for name, exts, _ in LANGS:
            if f.endswith(exts) or Path(f).name in exts:
                try:
                    totals[name] += len((ROOT / f).read_text(encoding="utf-8").splitlines())
                except (UnicodeDecodeError, FileNotFoundError):
                    pass
                break
    return [(n, totals[n], c) for n, _, c in LANGS if totals[n]]


def languages() -> str:
    data = count_lines()
    total = sum(v for _, v, _ in data)
    w, h = 1280, 210
    parts = [card_open(w, h, "Lines of code by language")]
    x, bx, bw = 40, 40, w - 80
    parts.append('<clipPath id="r"><rect x="40" y="36" width="%d" height="22" rx="11"/></clipPath><g clip-path="url(#r)">' % bw)
    for name, v, c in data:
        seg = bw * v / total
        parts.append(f'<rect x="{x:.1f}" y="36" width="{seg + 0.5:.1f}" height="22" fill="{c}"/>')
        x += seg
    parts.append("</g>")
    cols = 3
    for i, (name, v, c) in enumerate(data):
        cx = bx + (i % cols) * 410
        cy = 108 + (i // cols) * 44
        parts.append(f'<circle cx="{cx + 8}" cy="{cy - 5}" r="7" fill="{c}"/>'
                     f'<text x="{cx + 26}" y="{cy}" font-family="\'JetBrains Mono\',monospace" font-size="17" fill="#14130F">{name}</text>'
                     f'<text x="{cx + 26 + 190}" y="{cy}" font-family="\'JetBrains Mono\',monospace" font-size="17" fill="#6B685F">{100 * v / total:.1f}%</text>')
    parts.append("</svg>\n")
    return "".join(parts)


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    (OUT / "banner.svg").write_text(banner(), encoding="utf-8")
    (OUT / "how-it-works.svg").write_text(flow(), encoding="utf-8")
    (OUT / "languages.svg").write_text(languages(), encoding="utf-8")
    print("wrote", ", ".join(sorted(p.name for p in OUT.glob("*.svg"))))
