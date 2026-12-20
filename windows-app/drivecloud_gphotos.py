"""Import photos and videos from Google Photos onto this computer's disk.

Google only lets an app read the photos the user picks, so the flow is:

1. Sign in with Google once (read-only Picker scope). The sign-in opens in the browser and
   comes back to a small server on this computer; the refresh token is kept in a local file.
2. Open a Picker session. Google's own page opens in the browser, where the user selects
   photos (or "select all") and presses Done.
3. The originals are downloaded into the chosen folder. Anything already imported is skipped,
   so running it again only brings new items.

The client ID and secret come from the user's own Google Cloud project (OAuth client type
"Desktop app", with the Google Photos Picker API enabled). Nothing here talks to any other host.
"""

from __future__ import annotations

import base64
import hashlib
import http.server
import json
import os
import re
import secrets
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import webbrowser

AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth"
TOKEN_URL = "https://oauth2.googleapis.com/token"
PICKER_URL = "https://photospicker.googleapis.com/v1"
SCOPE = "https://www.googleapis.com/auth/photospicker.mediaitems.readonly"
IMPORTED_FILE = "imported.json"  # ids already downloaded, kept next to the photos
CHUNK = 1024 * 1024


class GooglePhotosError(RuntimeError):
    """A problem the user can read in the app: wrong client, sign-in cancelled, time ran out."""


# ---------------------------------------------------------------- small helpers

def safe_name(name: str) -> str:
    """A file name that is safe on Windows and Mac."""
    cleaned = re.sub(r'[<>:"/\\|?*\x00-\x1f]', "_", name or "").strip(" .")
    return cleaned[:150] or "photo"


def unique_path(folder: str, name: str) -> str:
    base, ext = os.path.splitext(safe_name(name))
    full = os.path.join(folder, base + ext)
    n = 1
    while os.path.exists(full):
        full = os.path.join(folder, f"{base} ({n}){ext}")
        n += 1
    return full


def load_imported(folder: str) -> set[str]:
    try:
        with open(os.path.join(folder, IMPORTED_FILE), encoding="utf-8") as f:
            return set(json.load(f))
    except (OSError, ValueError):
        return set()


def save_imported(folder: str, ids: set[str]) -> None:
    os.makedirs(folder, exist_ok=True)
    tmp = os.path.join(folder, IMPORTED_FILE + ".tmp")
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(sorted(ids), f)
    os.replace(tmp, os.path.join(folder, IMPORTED_FILE))


def _pkce() -> tuple[str, str]:
    verifier = base64.urlsafe_b64encode(secrets.token_bytes(40)).decode().rstrip("=")
    digest = hashlib.sha256(verifier.encode()).digest()
    return verifier, base64.urlsafe_b64encode(digest).decode().rstrip("=")


def _request(method: str, url: str, token: str | None = None, body: dict | None = None,
             form: dict | None = None, timeout: int = 60) -> tuple[bytes, dict]:
    headers = {"User-Agent": "DriveCloud"}
    data = None
    if token:
        headers["Authorization"] = f"Bearer {token}"
    if form is not None:
        data = urllib.parse.urlencode(form).encode()
        headers["Content-Type"] = "application/x-www-form-urlencoded"
    elif body is not None:
        data = json.dumps(body).encode()
        headers["Content-Type"] = "application/json"
    req = urllib.request.Request(url, data=data, method=method, headers=headers)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return resp.read(), dict(resp.headers)
    except urllib.error.HTTPError as e:
        detail = e.read(500).decode("utf-8", "replace")
        raise GooglePhotosError(f"Google said {e.code}: {detail}") from None
    except urllib.error.URLError as e:
        raise GooglePhotosError(f"Could not reach Google: {e.reason}") from None


# ---------------------------------------------------------------- sign-in

def auth_link(client_id: str, redirect: str, challenge: str, state: str) -> str:
    return AUTH_URL + "?" + urllib.parse.urlencode({
        "client_id": client_id,
        "redirect_uri": redirect,
        "response_type": "code",
        "scope": SCOPE,
        "code_challenge": challenge,
        "code_challenge_method": "S256",
        "state": state,
        "access_type": "offline",
        "prompt": "consent",
    })


def sign_in(client_id: str, client_secret: str, timeout: int = 300, open_browser=webbrowser.open) -> dict:
    """Ask Google for access and return the token data (including a refresh token)."""
    verifier, challenge = _pkce()
    state = secrets.token_urlsafe(16)
    result: dict = {}
    done = threading.Event()

    class Callback(http.server.BaseHTTPRequestHandler):
        def do_GET(self):  # noqa: N802
            params = dict(urllib.parse.parse_qsl(urllib.parse.urlsplit(self.path).query))
            if params.get("state") == state:
                result.update(params)
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.end_headers()
            self.wfile.write(b"<p>Signed in. You can close this tab and go back to Drive Cloud.</p>")
            done.set()

        def log_message(self, *args):  # keep the console quiet
            pass

    server = http.server.HTTPServer(("127.0.0.1", 0), Callback)
    redirect = f"http://127.0.0.1:{server.server_address[1]}/callback"
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    try:
        open_browser(auth_link(client_id, redirect, challenge, state))
        if not done.wait(timeout):
            raise GooglePhotosError("Sign-in took too long. Try again.")
    finally:
        server.shutdown()
        server.server_close()
    if "error" in result:
        raise GooglePhotosError("Sign-in was cancelled.")
    if "code" not in result:
        raise GooglePhotosError("Sign-in did not finish.")
    body, _ = _request("POST", TOKEN_URL, form={
        "client_id": client_id,
        "client_secret": client_secret,
        "code": result["code"],
        "code_verifier": verifier,
        "grant_type": "authorization_code",
        "redirect_uri": redirect,
    })
    return json.loads(body)


def refresh_access(client_id: str, client_secret: str, refresh_token: str) -> str:
    body, _ = _request("POST", TOKEN_URL, form={
        "client_id": client_id,
        "client_secret": client_secret,
        "refresh_token": refresh_token,
        "grant_type": "refresh_token",
    })
    data = json.loads(body)
    if "access_token" not in data:
        raise GooglePhotosError("Google sign-in has expired. Sign in again.")
    return data["access_token"]


# ---------------------------------------------------------------- picker

def create_session(token: str) -> dict:
    body, _ = _request("POST", f"{PICKER_URL}/sessions", token=token, body={})
    return json.loads(body)


def session_state(token: str, session_id: str) -> dict:
    body, _ = _request("GET", f"{PICKER_URL}/sessions/{session_id}", token=token)
    return json.loads(body)


def delete_session(token: str, session_id: str) -> None:
    try:
        _request("DELETE", f"{PICKER_URL}/sessions/{session_id}", token=token)
    except GooglePhotosError:
        pass  # the session expires on its own


def list_picked(token: str, session_id: str) -> list[dict]:
    items: list[dict] = []
    page = None
    while True:
        query = {"sessionId": session_id, "pageSize": 100}
        if page:
            query["pageToken"] = page
        body, _ = _request("GET", f"{PICKER_URL}/mediaItems?" + urllib.parse.urlencode(query), token=token)
        data = json.loads(body)
        items.extend(data.get("mediaItems", []))
        page = data.get("nextPageToken")
        if not page:
            return items


def download(token: str, item: dict, folder: str) -> str | None:
    """Save one picked item. Returns the path, or None if the item has no file to download."""
    media = item.get("mediaFile") or {}
    base = media.get("baseUrl")
    if not base:
        return None
    name = media.get("filename") or f"{item.get('id', 'photo')}"
    path = unique_path(folder, name)
    # "=d" asks for the original file, not a compressed copy
    req = urllib.request.Request(base + "=d", headers={"Authorization": f"Bearer {token}",
                                                       "User-Agent": "DriveCloud"})
    tmp = path + ".part"
    with urllib.request.urlopen(req, timeout=300) as resp, open(tmp, "wb") as out:
        while True:
            chunk = resp.read(CHUNK)
            if not chunk:
                break
            out.write(chunk)
    os.replace(tmp, path)
    return path


def run_import(client_id: str, client_secret: str, folder: str, token_file: str, log=print,
               ask_user=webbrowser.open, poll_timeout: int = 1800, sleep=time.sleep) -> dict:
    """Full import: sign in if needed, let the user pick, then download what is new.

    Returns counts: {"found": n, "imported": n, "skipped": n, "failed": n}.
    """
    os.makedirs(folder, exist_ok=True)
    stored = {}
    try:
        with open(token_file, encoding="utf-8") as f:
            stored = json.load(f)
    except (OSError, ValueError):
        pass
    refresh = stored.get("refresh_token")
    if refresh:
        token = refresh_access(client_id, client_secret, refresh)
    else:
        log("Opening Google sign-in in your browser...")
        data = sign_in(client_id, client_secret, open_browser=ask_user)
        refresh = data.get("refresh_token")
        token = data["access_token"]
        if not refresh:
            raise GooglePhotosError("Google did not give a long-term sign-in. Sign in again.")
        os.makedirs(os.path.dirname(token_file) or ".", exist_ok=True)
        with open(token_file, "w", encoding="utf-8") as f:
            json.dump({"refresh_token": refresh}, f)

    session = create_session(token)
    session_id = session["id"]
    log("Choose the photos in the browser, then press Done.")
    ask_user(session["pickerUri"])
    try:
        wait = float(str(session.get("pollingConfig", {}).get("pollInterval", "5")).rstrip("s"))
    except ValueError:
        wait = 5.0
    deadline = time.time() + poll_timeout
    try:
        while True:
            state = session_state(token, session_id)
            if state.get("mediaItemsSet"):
                break
            if time.time() > deadline:
                raise GooglePhotosError("No selection was made in time. Start the import again.")
            sleep(max(wait, 2))

        items = list_picked(token, session_id)
        done = load_imported(folder)
        counts = {"found": len(items), "imported": 0, "skipped": 0, "failed": 0}
        for item in items:
            item_id = item.get("id", "")
            if item_id in done:
                counts["skipped"] += 1
                continue
            try:
                path = download(token, item, folder)
            except (OSError, GooglePhotosError) as e:
                counts["failed"] += 1
                log(f"Could not save one item: {e}")
                continue
            if path is None:
                counts["failed"] += 1
                continue
            done.add(item_id)
            save_imported(folder, done)
            counts["imported"] += 1
        log(f"Imported {counts['imported']} of {counts['found']} "
            f"({counts['skipped']} already done, {counts['failed']} failed).")
        return counts
    finally:
        delete_session(token, session_id)
