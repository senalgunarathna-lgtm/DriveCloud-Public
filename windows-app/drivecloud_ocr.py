"""Finds words inside pictures, PDFs and text files, on this PC, so a search can match what is written in them.

Nothing leaves the PC. Pictures are read with the computer's own text recognition (Windows' built-in
engine, Apple's Vision on a Mac, or Tesseract if it is installed). PDFs with a text layer are read
with pypdf when it is available, and plain text files are read directly. What was read is kept in a
small database in the app's data folder and looked up on every search.
"""

from __future__ import annotations

import contextlib
import json
import os
import re
import shutil
import sqlite3
import subprocess
import sys
import tempfile
import threading
import time

IS_WINDOWS = os.name == "nt"
IS_MAC = sys.platform == "darwin"
CREATE_NO_WINDOW = 0x08000000 if IS_WINDOWS else 0

IMAGE_TYPES = {".jpg", ".jpeg", ".png", ".bmp", ".tif", ".tiff", ".gif"}
MAC_EXTRA_IMAGE_TYPES = {".heic", ".webp"}
TEXT_TYPES = {".txt", ".md", ".csv"}
MIN_IMAGE_BYTES = 4_000
MAX_IMAGE_BYTES = 30 * 1024 * 1024
MAX_STORED = 20_000  # characters kept per file

WINDOWS_SCRIPT = r"""
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
Add-Type -AssemblyName System.Runtime.WindowsRuntime
$null = [Windows.Media.Ocr.OcrEngine, Windows.Foundation, ContentType = WindowsRuntime]
$null = [Windows.Graphics.Imaging.BitmapDecoder, Windows.Graphics.Imaging, ContentType = WindowsRuntime]
$null = [Windows.Storage.StorageFile, Windows.Storage, ContentType = WindowsRuntime]
$asTask = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
    $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' })[0]
function Await($op, $type) {
    $task = $asTask.MakeGenericMethod($type).Invoke($null, @($op))
    $task.Wait(-1) | Out-Null
    $task.Result
}
$engine = [Windows.Media.Ocr.OcrEngine]::TryCreateFromUserProfileLanguages()
if ($null -eq $engine) { exit 3 }
$paths = [System.IO.File]::ReadAllText($args[0], [System.Text.Encoding]::UTF8) | ConvertFrom-Json
foreach ($p in $paths) {
    $text = ''
    try {
        $file = Await ([Windows.Storage.StorageFile]::GetFileFromPathAsync($p)) ([Windows.Storage.StorageFile])
        $stream = Await ($file.OpenAsync([Windows.Storage.FileAccessMode]::Read)) ([Windows.Storage.Streams.IRandomAccessStream])
        $decoder = Await ([Windows.Graphics.Imaging.BitmapDecoder]::CreateAsync($stream)) ([Windows.Graphics.Imaging.BitmapDecoder])
        $bitmap = Await ($decoder.GetSoftwareBitmapAsync()) ([Windows.Graphics.Imaging.SoftwareBitmap])
        $result = Await ($engine.RecognizeAsync($bitmap)) ([Windows.Media.Ocr.OcrResult])
        $text = $result.Text
    } catch { $text = '' }
    (@{ path = $p; text = $text } | ConvertTo-Json -Compress)
}
"""

MAC_SCRIPT = r"""
ObjC.import('Foundation'); ObjC.import('Vision');
function run(argv) {
  var raw = $.NSString.stringWithContentsOfFileEncodingError($(argv[0]), $.NSUTF8StringEncoding, null);
  var list = JSON.parse(ObjC.unwrap(raw));
  var out = [];
  list.forEach(function (p) {
    var text = '';
    try {
      var url = $.NSURL.fileURLWithPath(p);
      var request = $.VNRecognizeTextRequest.alloc.init;
      var handler = $.VNImageRequestHandler.alloc.initWithURLOptions(url, $());
      handler.performRequestsError($([request]), null);
      var results = request.results, lines = [];
      for (var i = 0; i < results.count; i++) {
        lines.push(ObjC.unwrap(results.objectAtIndex(i).topCandidates(1).objectAtIndex(0).string));
      }
      text = lines.join('\n');
    } catch (e) {}
    out.push(JSON.stringify({path: p, text: text}));
  });
  return out.join('\n');
}
"""


def _run(cmd: list[str], timeout: int) -> str:
    done = subprocess.run(cmd, capture_output=True, timeout=timeout, creationflags=CREATE_NO_WINDOW)
    if done.returncode != 0:
        raise OSError(f"text recognition failed ({done.returncode})")
    return done.stdout.decode("utf-8", "replace")


def _batch_names(paths: list[str], make_cmd, timeout: int) -> dict[str, str]:
    """Runs one helper process for a batch of pictures: it reads a JSON list and prints JSON lines."""
    with tempfile.TemporaryDirectory() as tmp:
        listing = os.path.join(tmp, "paths.json")
        with open(listing, "w", encoding="utf-8") as f:
            json.dump(paths, f)
        out = _run(make_cmd(tmp, listing), timeout)
    found = {}
    for line in out.splitlines():
        try:
            item = json.loads(line)
            found[item["path"]] = item.get("text", "")
        except (ValueError, KeyError):
            continue
    return found


class WindowsEngine:
    name = "Windows text recognition"
    types = IMAGE_TYPES

    def available(self) -> bool:
        return IS_WINDOWS and bool(shutil.which("powershell"))

    def read(self, paths: list[str]) -> dict[str, str]:
        def cmd(tmp, listing):
            script = os.path.join(tmp, "ocr.ps1")
            with open(script, "w", encoding="utf-8-sig") as f:
                f.write(WINDOWS_SCRIPT)
            return ["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", script, listing]
        return _batch_names(paths, cmd, 600)


class MacEngine:
    name = "Apple Vision"
    types = IMAGE_TYPES | MAC_EXTRA_IMAGE_TYPES

    def available(self) -> bool:
        return IS_MAC and os.path.exists("/usr/bin/osascript")

    def read(self, paths: list[str]) -> dict[str, str]:
        def cmd(tmp, listing):
            script = os.path.join(tmp, "ocr.js")
            with open(script, "w", encoding="utf-8") as f:
                f.write(MAC_SCRIPT)
            return ["/usr/bin/osascript", "-l", "JavaScript", script, listing]
        return _batch_names(paths, cmd, 600)


class TesseractEngine:
    name = "Tesseract"
    types = IMAGE_TYPES

    def available(self) -> bool:
        return bool(shutil.which("tesseract"))

    def read(self, paths: list[str]) -> dict[str, str]:
        found = {}
        for p in paths:
            try:
                found[p] = _run([shutil.which("tesseract"), p, "stdout"], 120)
            except (OSError, subprocess.TimeoutExpired):
                found[p] = ""
        return found


def pick_engine():
    for engine in (WindowsEngine(), MacEngine(), TesseractEngine()):
        if engine.available():
            return engine
    return None


def read_pdf(path: str) -> str:
    try:
        import pypdf
    except ImportError:
        return ""
    try:
        reader = pypdf.PdfReader(path)
        parts = []
        for page in reader.pages[:40]:
            parts.append(page.extract_text() or "")
            if sum(len(p) for p in parts) > MAX_STORED:
                break
        return "\n".join(parts)
    except Exception:
        return ""


def read_text_file(path: str) -> str:
    try:
        with open(path, "rb") as f:
            return f.read(200_000).decode("utf-8", "replace")
    except OSError:
        return ""


def tidy(text: str) -> str:
    return re.sub(r"\s+", " ", text or "").strip()[:MAX_STORED]


class OcrIndex:
    """What the words inside each file say, kept next to the app's settings."""

    def __init__(self, data_dir: str, engine=None):
        os.makedirs(data_dir, exist_ok=True)
        self.path = os.path.join(data_dir, "ocr.db")
        self.engine = engine if engine is not None else pick_engine()
        self.lock = threading.Lock()
        self.working = False
        self.progress = (0, 0)
        with self._db() as db:
            db.execute("CREATE TABLE IF NOT EXISTS docs (drive TEXT, path TEXT, mtime REAL, size INTEGER, "
                       "text TEXT, PRIMARY KEY (drive, path))")

    @contextlib.contextmanager
    def _db(self):
        db = sqlite3.connect(self.path, timeout=30)
        try:
            with db:
                yield db
        finally:
            db.close()

    def wants(self, name: str, size: int) -> str:
        """"image", "pdf", "text" or "" for a file that is not worth reading."""
        ext = os.path.splitext(name)[1].lower()
        if ext in TEXT_TYPES and size <= 5_000_000:
            return "text"
        if ext == ".pdf" and size <= 80 * 1024 * 1024:
            return "pdf"
        if self.engine and ext in self.engine.types and MIN_IMAGE_BYTES <= size <= MAX_IMAGE_BYTES:
            return "image"
        return ""

    def status(self, drive: str) -> dict:
        with self._db() as db:
            (done,) = db.execute("SELECT COUNT(*) FROM docs WHERE drive=? AND text<>''", (drive,)).fetchone()
        return {"engine": self.engine.name if self.engine else "", "readFiles": done, "working": self.working,
                "progress": self.progress[0], "of": self.progress[1]}

    def update(self, drive: str, root: str, items, limit: int = 300, should_stop=lambda: False) -> int:
        """Reads files that are new or changed. [items] are (path, name, is_dir, size, modified), newest first."""
        with self.lock:
            if self.working:
                return 0
            self.working = True
        try:
            with self._db() as db:
                known = {p: (m, s) for p, m, s in db.execute("SELECT path, mtime, size FROM docs WHERE drive=?", (drive,))}
            todo = []
            for rel, name, is_dir, size, modified in sorted(items, key=lambda i: i[4], reverse=True):
                if is_dir:
                    continue
                kind = self.wants(name, size)
                if kind and known.get(rel) != (modified, size):
                    todo.append((rel, kind, size, modified))
                if len(todo) >= limit:
                    break
            self.progress = (0, len(todo))
            done = 0
            images = [t for t in todo if t[1] == "image"]
            others = [t for t in todo if t[1] != "image"]
            for rel, kind, size, modified in others:
                if should_stop():
                    break
                full = os.path.join(root, *rel.split("/"))
                text = read_pdf(full) if kind == "pdf" else read_text_file(full)
                self._store(drive, rel, modified, size, text)
                done += 1
                self.progress = (done, len(todo))
            for i in range(0, len(images), 12):
                if should_stop():
                    break
                chunk = images[i:i + 12]
                try:
                    read = self.engine.read([os.path.join(root, *rel.split("/")) for rel, _, _, _ in chunk])
                except (OSError, subprocess.TimeoutExpired):
                    break
                for rel, _, size, modified in chunk:
                    self._store(drive, rel, modified, size, read.get(os.path.join(root, *rel.split("/")), ""))
                    done += 1
                self.progress = (done, len(todo))
                time.sleep(0.5)  # leave the computer room for other things
            return done
        finally:
            self.working = False

    def _store(self, drive: str, rel: str, modified: float, size: int, text: str) -> None:
        with self._db() as db:
            db.execute("REPLACE INTO docs VALUES (?,?,?,?,?)", (drive, rel, modified, size, tidy(text)))

    def forget(self, drive: str, rel: str) -> None:
        with self._db() as db:
            db.execute("DELETE FROM docs WHERE drive=? AND (path=? OR path LIKE ?)", (drive, rel, rel + "/%"))

    def search(self, drive: str, words: list[str], prefix: str = "", limit: int = 200) -> list[tuple[str, str]]:
        """(path, a few words around the match) for files whose text holds every word."""
        words = [w.casefold() for w in words if len(w) >= 2]
        if not words:
            return []
        where = " AND ".join("lower(text) LIKE ? ESCAPE '\\'" for _ in words)
        args = [drive] + ["%" + w.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%" for w in words]
        sql = f"SELECT path, text FROM docs WHERE drive=? AND text<>'' AND {where}"
        if prefix:
            sql += " AND path LIKE ?"
            args.append(prefix.rstrip("/") + "/%")
        with self._db() as db:
            rows = db.execute(sql + " ORDER BY mtime DESC LIMIT ?", args + [limit]).fetchall()
        out = []
        for path, text in rows:
            at = text.casefold().find(words[0])
            start = max(0, at - 30)
            snippet = ("…" if start else "") + text[start:at + len(words[0]) + 50] + ("…" if at + 80 < len(text) else "")
            out.append((path, snippet))
        return out
