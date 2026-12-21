"""Echo diagnostics. Run one instance behind a buffering HTTPS reverse proxy."""
import http.client
import http.server
import json
import os
from pathlib import Path
import re
import sqlite3
import subprocess
import time

AREAS = set('PLAYBACK DOWNLOAD ACCOUNT SYNC CONNECTED UPDATE SEARCH LIBRARY IMPORT CANVAS UI CRASH'.split())
STEPS = set('''START FOREGROUND BACKGROUND SCREEN_OFF SCREEN_ON WIFI CELLULAR OFFLINE ONLINE PLAY PAUSE
SEEK BUFFERING RETRY READY ENDED DOWNLOAD LOGIN SYNC CONNECT UPDATE SEARCH IMPORT ERROR'''.split())
TYPES = set('''Unknown PlaybackException IOException SocketTimeoutException UnknownHostException
ConnectException SocketException SSLException FileNotFoundException SecurityException IllegalStateException
IllegalArgumentException NullPointerException IndexOutOfBoundsException ArithmeticException OutOfMemoryError
StackOverflowError RuntimeException Exception Error TimeoutException ClassCastException UnsupportedOperationException
InvalidResponseCodeException SourceResolutionException YouTubeRequestException SQLException JSONException'''.split())


def sources():
    paths = subprocess.check_output(['git', 'ls-files', '-z', '--', '*/src/main/*.kt'],
                                    cwd=Path(__file__).resolve().parents[1]).split(b'\0')
    names = {Path(os.fsdecode(p)).stem for p in paths if p}
    return {name for name in names if re.fullmatch('[A-Za-z][A-Za-z0-9_]{0,63}', name)}


def parse(data, names):
    if len(data) > 1024:
        raise ValueError
    schema, platform, version, os_major, area, code, status, errors, frames, steps = data.decode('ascii').split('|')
    if not (schema == '1' and platform in ('android', 'windows') and area in AREAS
            and re.fullmatch(r'\d{1,3}\.\d{1,3}\.\d{1,3}', version)
            and re.fullmatch(r'\d{1,3}', os_major) and re.fullmatch(r'-?\d{1,5}', code)
            and re.fullmatch(r'0|[1-5]\d\d', status)
            and errors.count(',') < 3 and set(errors.split(',')) <= TYPES
            and steps.count(',') < 16 and set(steps.split(',')) <= STEPS):
        raise ValueError
    if frames != '-':
        if frames.count(',') >= 5:
            raise ValueError
        for frame in frames.split(','):
            file, line = frame.split(':')
            if file not in names or not re.fullmatch(r'\d{1,5}', line):
                raise ValueError
    key = f'{platform} {area} {errors.split(",")[0]}'
    example = (f'Echo {version} / {platform} {os_major}\nArea: {area}  Code: {code}  HTTP: {status}\n'
               f'Types: {errors}\nLocations: {frames}\nSteps: {steps}')
    return key, example


def database(path):
    db = sqlite3.connect(path)
    db.executescript("""
        CREATE TABLE IF NOT EXISTS reports (
            signature TEXT PRIMARY KEY, example TEXT, hits INTEGER DEFAULT 1,
            published INTEGER DEFAULT 0, issue INTEGER, due INTEGER DEFAULT 0
        );
        CREATE TABLE IF NOT EXISTS limits (id INTEGER PRIMARY KEY, send_after INTEGER, create_after INTEGER);
        INSERT OR IGNORE INTO limits VALUES (1, 0, 0);
    """)
    return db


def record(db, report):
    key, example = report
    with db:
        prior = db.execute('SELECT example FROM reports WHERE signature=?', (key,)).fetchone()
        contexts = [example] + (prior[0].split('\n\n') if prior else [])
        db.execute("""INSERT INTO reports(signature, example) VALUES (?, ?)
                      ON CONFLICT(signature) DO UPDATE SET hits=hits+1, example=excluded.example""",
                   (key, '\n\n'.join(list(dict.fromkeys(contexts))[:5])))


def github(token, issue, payload):
    path = '/repos/addy1243/Echo/issues'
    if issue is not None:
        if type(issue) is not int or issue <= 0:
            raise ValueError
        path += f'/{issue}'
    conn = http.client.HTTPSConnection('api.github.com', timeout=5)
    try:
        conn.request('PATCH' if issue else 'POST', path, json.dumps(payload), {
            'Authorization': 'Bearer ' + token, 'User-Agent': 'Echo-diagnostics',
            'Content-Type': 'application/json', 'Accept': 'application/vnd.github+json'})
        response = conn.getresponse()
        if response.status != (200 if issue else 201):
            raise OSError
        number = json.loads(response.read(65536))['number']
        if type(number) is not int or not 0 < number < 2**63 or (issue and number != issue):
            raise ValueError
        return number
    finally:
        conn.close()


def flush(db, send, now):
    # Single publisher. Reserve the write before I/O; GitHub create is not idempotent.
    with db:
        send_after, create_after = db.execute('SELECT send_after, create_after FROM limits').fetchone()
        if now < send_after:
            return
        row = db.execute("""SELECT signature, example, hits, issue FROM reports
                            WHERE hits > published AND due <= ? AND (issue > 0 OR (issue IS NULL AND ?))
                            ORDER BY due, rowid LIMIT 1""", (now, now >= create_after)).fetchone()
        if not row:
            return
        key, example, hits, issue = row
        db.execute('UPDATE limits SET send_after=?, create_after=?',
                   (now + 900, create_after if issue else now + 21600))
        db.execute('UPDATE reports SET issue=?, due=? WHERE signature=?', (issue or -1, now + 86400, key))
    payload = {'body': f'Unverified anonymous reports: {hits}\n\nRecent distinct reports (newest first):\n```text\n{example}\n```'}
    if not issue:
        payload['title'] = '[Diagnostics] ' + key
    try:
        number = send(issue, payload)
    except (OSError, http.client.HTTPException, ValueError, KeyError, TypeError, RecursionError):
        return
    with db:
        db.execute('UPDATE reports SET issue=?, published=? WHERE signature=?', (number, hits, key))


class Handler(http.server.BaseHTTPRequestHandler):
    timeout = 3

    def log_message(self, *args):
        pass

    def send_error(self, code, *args, **kwargs):
        self.finish_status(code)

    def finish_status(self, code):
        self.close_connection = True
        self.send_response_only(code)
        self.send_header('Content-Length', '0')
        self.send_header('Connection', 'close')
        self.end_headers()

    def do_POST(self):
        self.finish_status(self.receive())

    def receive(self):
        if self.path != '/v1/errors' or self.requestline.split()[1] != self.path:
            return 404
        if not self.server.allow():
            return 429
        if 'Transfer-Encoding' in self.headers or 'Content-Encoding' in self.headers:
            return 400
        types = self.headers.get_all('Content-Type', [])
        if len(types) != 1 or not re.fullmatch(r'text/plain(?:; *charset=(?:utf-8|us-ascii))?', types[0], re.I | re.A):
            return 415
        lengths = self.headers.get_all('Content-Length', [])
        if len(lengths) != 1 or not re.fullmatch('[0-9]{1,10}', lengths[0]):
            return 400
        size = int(lengths[0])
        if size > 1024:
            return 413
        data = self.rfile.read(size)
        if len(data) != size:
            return 400
        try:
            record(self.server.db, parse(data, self.server.names))
        except ValueError:
            return 400
        except sqlite3.Error:
            return 503
        return 202


class Server(http.server.HTTPServer):
    def __init__(self, db, names, send, port=8787):
        self.db, self.names, self.send = db, names, send
        self.reset_at = self.next_check = 0
        self.remaining = 0
        super().__init__(('127.0.0.1', port), Handler)

    def handle_error(self, request, client_address):
        pass  # socketserver's default traceback includes peer details

    def allow(self):
        now = time.monotonic()
        if now >= self.reset_at:
            self.reset_at, self.remaining = now + 60, 60
        if not self.remaining:
            return False
        self.remaining -= 1
        return True

    def service_actions(self):
        now = time.monotonic()
        if now >= self.next_check:
            self.next_check = now + 30
            flush(self.db, self.send, int(time.time()))


if __name__ == '__main__':
    os.umask(0o077)
    token = os.environ.pop('ECHO_ISSUES_TOKEN', '')
    os.environ.pop('SSLKEYLOGFILE', None)
    names = sources()
    path = Path(os.environ.get('ECHO_RELAY_DB', ''))
    if not names or not path.is_absolute() or not re.fullmatch('[A-Za-z0-9_]+', token):
        raise SystemExit('Missing sources or invalid relay configuration')
    with Server(database(path), names, lambda issue, body: github(token, issue, body)) as server:
        server.serve_forever()
