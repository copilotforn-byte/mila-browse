#!/usr/bin/env python3
"""Local-only HTTP fixture for the Android WebView smoke suite."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import json
import sys
import threading
from urllib.parse import parse_qs, urlsplit

PORT = int(sys.argv[1])
REQUEST_LOG = Path(sys.argv[2])
INDEX = Path(__file__).with_name("index.html").read_bytes()
SECOND_PAGE = b'''<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>Mila second history page</title></head><body><h1>HTTP_SECOND_PAGE_OK</h1><a href="/">Back to first test page</a></body></html>'''
WRITE_LOCK = threading.Lock()

STORAGE_PAGE = b'''<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>Mila profile storage isolation check</title>
</head>
<body>
  <main>
    <h1>PROFILE_STORAGE_CHECK</h1>
    <p id="storage-status">PROFILE_STORAGE_PENDING</p>
  </main>
  <script>
    (function () {
      // Keep the test value in the path so Android shell text input does not need
      // to synthesize query punctuation on old emulator keyboard layouts.
      const pathSegments = location.pathname.split('/').filter(Boolean);
      const valueToWrite = pathSegments.length > 1 ? decodeURIComponent(pathSegments[1]) : '';
      const storageKey = 'mila-profile-storage-smoke';
      if (valueToWrite) {
        localStorage.setItem(storageKey, valueToWrite);
        document.cookie = 'mila_profile_marker=' + encodeURIComponent(valueToWrite) + '; Path=/; SameSite=Lax';
        document.cookie = 'mila_profile_js=' + encodeURIComponent(valueToWrite) + '; Path=/; SameSite=Lax';
      }
      function readCookie(name) {
        const entry = document.cookie.split(';').map(value => value.trim())
          .find(value => value.startsWith(name + '='));
        return entry ? decodeURIComponent(entry.substring(name.length + 1)) : 'EMPTY';
      }
      const localValue = localStorage.getItem(storageKey) || 'EMPTY';
      const profileCookie = readCookie('mila_profile_marker');
      const jsCookie = readCookie('mila_profile_js');
      document.getElementById('storage-status').textContent =
        'LOCAL:' + localValue + ';COOKIE:' + profileCookie + ';JSCOOKIE:' + jsCookie;
      fetch('/report?local=' + encodeURIComponent(localValue) +
        '&profileCookie=' + encodeURIComponent(profileCookie) +
        '&jsCookie=' + encodeURIComponent(jsCookie), {cache: 'no-store'}).catch(function () {});
    })();
  </script>
</body>
</html>
'''


class Handler(BaseHTTPRequestHandler):
    def log_message(self, _format, *_args):
        return

    def _send(self, status, content_type, body):
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Cache-Control", "no-store, no-cache, must-revalidate")
        self.send_header("Pragma", "no-cache")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        parsed = urlsplit(self.path)
        params = parse_qs(parsed.query)
        if parsed.path == "/":
            self._send(200, "text/html; charset=utf-8", INDEX)
            return
        if parsed.path == "/second":
            self._send(200, "text/html; charset=utf-8", SECOND_PAGE)
            return
        if parsed.path == "/storage-check" or parsed.path.startswith("/storage-check/"):
            self._send(200, "text/html; charset=utf-8", STORAGE_PAGE)
            return
        if parsed.path == "/report":
            record = {
                "path": parsed.path,
                "local": params.get("local", [""])[0],
                "profileCookie": params.get("profileCookie", [""])[0],
                "jsCookie": params.get("jsCookie", [""])[0],
                "requestCookie": self.headers.get("Cookie", ""),
            }
            REQUEST_LOG.parent.mkdir(parents=True, exist_ok=True)
            with WRITE_LOCK:
                with REQUEST_LOG.open("a", encoding="utf-8") as output:
                    output.write(json.dumps(record, separators=(",", ":")) + "\n")
            self._send(200, "text/plain; charset=utf-8", b"PROFILE_STORAGE_REPORTED")
            return
        if parsed.path == "/input-report":
            record = {
                "path": parsed.path,
                "value": params.get("value", [""])[0],
            }
            REQUEST_LOG.parent.mkdir(parents=True, exist_ok=True)
            with WRITE_LOCK:
                with REQUEST_LOG.open("a", encoding="utf-8") as output:
                    output.write(json.dumps(record, separators=(",", ":")) + "\n")
            self._send(200, "text/plain; charset=utf-8", b"WEB_INPUT_REPORTED")
            return
        self._send(404, "text/plain; charset=utf-8", b"not found")


ThreadingHTTPServer(("0.0.0.0", PORT), Handler).serve_forever()
