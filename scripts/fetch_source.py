#!/usr/bin/env python3
from __future__ import annotations

import argparse
import html as html_lib
import http.cookiejar
import os
import re
import shutil
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
import zipfile
from html.parser import HTMLParser
from pathlib import Path

UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/152 Safari/537.36"
APK_EXTS = {".apk", ".apkm", ".apks", ".xapk"}


class LinkParser(HTMLParser):
    def __init__(self):
        super().__init__()
        self.links: list[tuple[str, str]] = []
        self.meta_refresh: list[str] = []
        self._href: str | None = None
        self._text: list[str] = []

    def handle_starttag(self, tag, attrs):
        d = dict(attrs)
        if tag == "a" and d.get("href"):
            self._href = d["href"]
            self._text = []
        if tag == "meta" and d.get("http-equiv", "").lower() == "refresh":
            content = d.get("content", "")
            m = re.search(r"url\s*=\s*['\"]?([^'\"]+)", content, re.I)
            if m:
                self.meta_refresh.append(m.group(1))

    def handle_data(self, data):
        if self._href is not None:
            self._text.append(data)

    def handle_endtag(self, tag):
        if tag == "a" and self._href is not None:
            self.links.append((self._href, " ".join(self._text).strip()))
            self._href = None
            self._text = []



class VariantRowParser(HTMLParser):
    """Collect a variant's link and format from its own APKMirror table row.

    Avoid a broad +/- character window: adjacent BUNDLE rows can otherwise
    make the standalone APK look like a split bundle (or vice versa).
    """

    def __init__(self):
        super().__init__()
        self.rows: list[tuple[str, list[str]]] = []
        self._row_tag: str | None = None
        self._depth = 0
        self._text: list[str] = []
        self._links: list[str] = []

    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
        classes = (attrs.get("class") or "").split()
        if not self._row_tag:
            if tag == "tr" or (tag == "div" and "table-row" in classes):
                self._row_tag = tag
                self._depth = 1
                self._text = []
                self._links = []
            return

        if tag == self._row_tag:
            self._depth += 1
        if tag == "a" and attrs.get("href"):
            href = html_lib.unescape(attrs["href"])
            if "-android-apk-download/" in href:
                self._links.append(href)

    def handle_data(self, data):
        if self._row_tag:
            self._text.append(data)

    def handle_endtag(self, tag):
        if tag == self._row_tag:
            self._depth -= 1
            if self._depth == 0:
                label = " ".join(self._text)
                for href in self._links:
                    self.rows.append((href, [label]))
                self._row_tag = None
                self._text = []
                self._links = []


def opener():
    jar = http.cookiejar.CookieJar()
    return urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar))


def request(op, url: str, referer: str | None = None):
    headers = {
        "User-Agent": UA,
        "Accept": "*/*",
        "Accept-Language": "en-US,en;q=0.9",
    }
    if referer:
        headers["Referer"] = referer
    for attempt in range(3):
        try:
            return op.open(urllib.request.Request(url, headers=headers), timeout=60)
        except urllib.error.HTTPError as exc:
            if exc.code not in {403, 408, 429, 500, 502, 503, 504} or attempt == 2:
                raise
            exc.close()
        except (urllib.error.URLError, TimeoutError):
            if attempt == 2:
                raise
        time.sleep(15 * (2 ** attempt))


def is_binary_response(resp, url: str) -> bool:
    ctype = (resp.headers.get("Content-Type") or "").lower()
    dispo = (resp.headers.get("Content-Disposition") or "").lower()
    path = urllib.parse.urlparse(url).path.lower()
    if any(path.endswith(ext) for ext in APK_EXTS):
        return True
    if "attachment" in dispo:
        return True
    return any(x in ctype for x in ("application/vnd.android.package-archive", "application/octet-stream", "application/zip"))


def is_release_overview(url: str) -> bool:
    path = urllib.parse.urlparse(url).path.rstrip("/").lower()
    return path.endswith("-release")


def select_release_variant(html: str, base_url: str) -> str | None:
    """Pick only a standalone APK, favoring universal/arm64 and nodpi.

    Never select an APKM bundle just because it is the first variant.
    """
    parser = VariantRowParser()
    parser.feed(html)
    seen: set[str] = set()
    candidates: list[tuple[int, int, str]] = []
    for order, (href, text) in enumerate(parser.rows):
        absolute = urllib.parse.urljoin(base_url, href)
        if absolute in seen:
            continue
        seen.add(absolute)
        label = " ".join(text).lower()
        if re.search(r"\bbundle\b", label):
            continue
        if not re.search(r"\bapk\b", label):
            continue
        score = 0
        if re.search(r"\buniversal\b", label):
            score += 1000
        if "arm64-v8a" in label:
            score += 800
        if "nodpi" in label:
            score += 250
        candidates.append((score, -order, absolute))

    if candidates:
        score, _, selected = max(candidates)
        print(f"APKMirror standalone variant selected: {selected} (score={score})",
              file=sys.stderr)
        return selected

    # If the release lists concrete variants but none can be confirmed as a
    # standalone APK, fail closed rather than downloading a random APKM.
    if re.search(r"-android-apk-download/", html, re.I):
        raise RuntimeError(
            "No confirmed standalone APK variant found on APKMirror release page; "
            "cannot patch an APKM/split bundle. Check release variants."
        )
    return None


def score_link(base: str, href: str, text: str) -> int:
    u = urllib.parse.urljoin(base, href)
    p = urllib.parse.urlparse(u)
    path = p.path.lower()
    q = p.query.lower()
    txt = text.lower()

    if not u.startswith(("http://", "https://")):
        return -1

    # Ignore same-page navigation such as "#downloads". APKMirror release
    # overview pages contain these anchors and following one would loop back
    # to the exact same page instead of selecting a real variant.
    href_parsed = urllib.parse.urlparse(href)
    if href.startswith("#"):
        return -1
    if href_parsed.fragment:
        base_no_fragment = urllib.parse.urlsplit(base)._replace(fragment="").geturl()
        target_no_fragment = urllib.parse.urlsplit(u)._replace(fragment="").geturl()
        if base_no_fragment == target_no_fragment:
            return -1

    if "premium" in u or "sign-in" in u:
        return -1
    if path.endswith((".png", ".jpg", ".jpeg", ".webp", ".gif", ".svg")):
        return -1

    if (
        p.hostname
        and p.hostname.startswith(("downloadr", "download"))
        and "apkmirror" in p.hostname
        and (
            any(path.endswith(ext) for ext in APK_EXTS)
            or "download" in path
            or "key=" in q
        )
    ):
        return 1000
    if "download.php" in path:
        return 950
    if "/download/" in path and "key=" in q:
        return 900
    if "download apk bundle" in txt or "download apk" in txt:
        return 850
    if "download" in txt and "apkmirror" in p.netloc:
        return 800
    if path.endswith("-android-apk-download/"):
        return 700
    if "android-apk-download" in path:
        return 650
    if any(path.endswith(ext) for ext in APK_EXTS):
        return 600
    return -1


def resolve_apkmirror(url: str, out_tmp: Path) -> tuple[Path, str]:
    op = opener()
    current = url
    referer = None
    seen = set()

    for _ in range(8):
        if current in seen:
            raise RuntimeError(f"APKMirror resolver looped at {current}")
        seen.add(current)

        with request(op, current, referer) as resp:
            final_url = resp.geturl()
            if is_binary_response(resp, final_url):
                with out_tmp.open("wb") as f:
                    shutil.copyfileobj(resp, f, length=1024 * 1024)
                return out_tmp, final_url

            data = resp.read(5 * 1024 * 1024)
            ctype = (resp.headers.get("Content-Type") or "").lower()
            if b"PK\x03\x04" == data[:4] and "text/html" not in ctype:
                # The probe above is intentionally bounded. Re-open and stream
                # the whole binary so we never save a truncated APK/APKM.
                with request(op, final_url, referer) as binary_resp:
                    with out_tmp.open("wb") as f:
                        shutil.copyfileobj(binary_resp, f, length=1024 * 1024)
                return out_tmp, final_url

        html = data.decode("utf-8", "replace")
        parser = LinkParser()
        parser.feed(html)

        release_page = is_release_overview(final_url)

        # Release overview pages contain same-page anchors such as #downloads
        # and multiple variants. Resolve the concrete variant deterministically
        # before generic link scoring so the page cannot loop back to itself.
        if release_page:
            selected = select_release_variant(html, final_url)
            if selected:
                referer = final_url
                current = selected
                continue

        candidates = []
        for href, text in parser.links:
            absolute = urllib.parse.urljoin(final_url, href)
            s = score_link(final_url, href, text)
            if s >= 0:
                candidates.append((s, absolute))

        for refresh in parser.meta_refresh:
            absolute = urllib.parse.urljoin(final_url, refresh)
            candidates.append((925, absolute))

        if not candidates:
            raise RuntimeError(
                "Could not find an APKMirror download link. "
                "Use a supported app release/variant/download page or a direct file URL."
            )

        candidates.sort(key=lambda x: x[0], reverse=True)
        referer = final_url
        current = candidates[0][1]

    raise RuntimeError("APKMirror resolver exceeded maximum redirect/page depth")


def download_direct(url: str, out_tmp: Path) -> tuple[Path, str]:
    op = opener()
    with request(op, url) as resp:
        final_url = resp.geturl()
        with out_tmp.open("wb") as f:
            shutil.copyfileobj(resp, f, length=1024 * 1024)
    return out_tmp, final_url


def detect_extension(path: Path, source_url: str) -> str:
    # Inspect the archive, not its URL suffix (CDN links may be misleading).
    if not zipfile.is_zipfile(path):
        raise RuntimeError("Downloaded file is not an APK/ZIP bundle")

    with zipfile.ZipFile(path) as zf:
        names = zf.namelist()
        if "AndroidManifest.xml" in names:
            return ".apk"
        if any(n.lower().endswith(".apk") for n in names):
            return ".apkm"

    raise RuntimeError("Downloaded archive has no AndroidManifest.xml or nested APKs")


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("url")
    ap.add_argument("--output-dir", default="input")
    ap.add_argument("--name", default="source-original")
    ap.add_argument("--require-standalone", action="store_true",
                    help="Reject APKM/split bundles; a single APK is required for patching")
    args = ap.parse_args()

    parsed = urllib.parse.urlparse(args.url)
    if parsed.scheme not in {"http", "https"}:
        raise SystemExit("Only http/https URLs are supported")

    out_dir = Path(args.output_dir)
    out_dir.mkdir(parents=True, exist_ok=True)

    with tempfile.TemporaryDirectory(prefix="app-source-") as td:
        tmp = Path(td) / "download.bin"
        host = (parsed.hostname or "").lower()

        if host == "apkmirror.com" or host.endswith(".apkmirror.com"):
            downloaded, final_url = resolve_apkmirror(args.url, tmp)
        else:
            downloaded, final_url = download_direct(args.url, tmp)

        if downloaded.stat().st_size < 1024 * 1024:
            raise RuntimeError(f"Downloaded file is unexpectedly small: {downloaded.stat().st_size} bytes")

        ext = detect_extension(downloaded, final_url)
        if args.require_standalone and ext != ".apk":
            raise RuntimeError(f"Downloaded {ext} split bundle; standalone APK required")
        target = out_dir / f"{args.name}{ext}"
        shutil.copy2(downloaded, target)

    print(f"SOURCE_FILE={target.resolve()}")
    print(f"SOURCE_FORMAT={ext.lstrip('.')}")
    print(f"SOURCE_SIZE={target.stat().st_size}")
    print(f"SOURCE_FINAL_URL={final_url}", file=sys.stderr)
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        raise SystemExit(1)
