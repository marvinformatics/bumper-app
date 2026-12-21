"""The LAN listener: pairing and phone management over TLS, for clients on the home network only."""

import base64
import hmac
import http.server
import ipaddress
import json
import logging
import os
import socket
import ssl
import threading
import time

from public import body_length

log = logging.getLogger("hub.lan")

BODY_LIMIT = 4 * 1024
CONNECTIONS = 16
ADDRESS_CONNECTIONS = 4
CONNECTION_SECONDS = 20
FREE_FAILURES = 2
LONGEST_WAIT = 15 * 60
CHECKERS = 2
CHECKER_WAIT = 5
HANDSHAKE_SECONDS = 10
FORGET_AFTER = 3600


def networks(text):
    return [ipaddress.ip_network(part.strip()) for part in text.split(",") if part.strip()]


class Sources:
    """Lets in only clients inside the home subnets, minus the nodes and the cluster's own ranges."""

    def __init__(self, allowed, denied):
        self._allowed = allowed
        self._denied = denied

    def allows(self, address):
        ip = ipaddress.ip_address(address)
        return any(ip in n for n in self._allowed) and not any(ip in n for n in self._denied)


class Limiter:
    """Backs off a client address after failed logins, and keeps one login check in flight per address."""

    def __init__(self, clock=time.monotonic):
        self._clock = clock
        self._lock = threading.Lock()
        self._failures = {}
        self._busy = set()

    def wait(self, address):
        """Seconds the address must still wait, or 0 after it took the address's one check slot."""
        with self._lock:
            now = self._clock()
            self._forget(now)
            count, last = self._failures.get(address, (0, now))
            if count > FREE_FAILURES:
                left = last + min(2 ** (count - FREE_FAILURES - 1), LONGEST_WAIT) - now
                if left > 0:
                    return max(1, int(left + 0.999))
            if address in self._busy:
                return 1
            self._busy.add(address)
            return 0

    def done(self, address, ok):
        with self._lock:
            self._busy.discard(address)
            if ok:
                self._failures.pop(address, None)
            elif ok is not None:
                count = self._failures.get(address, (0, 0))[0]
                self._failures[address] = (count + 1, self._clock())

    def _forget(self, now):
        for address, (_, last) in list(self._failures.items()):
            if now - last > FORGET_AFTER + LONGEST_WAIT:
                del self._failures[address]


class Login:
    """Checks the pairing username and password against the bcrypt hash, on a small pool of threads."""

    def __init__(self, user, password_hash, check_password=None):
        self._user = user.encode()
        self._hash = password_hash.encode()
        self._check_password = check_password or _bcrypt_check
        self._slots = threading.BoundedSemaphore(CHECKERS)

    def check(self, user, password):
        """True or False, or None when no checker was free within CHECKER_WAIT seconds."""
        if not self._slots.acquire(timeout=CHECKER_WAIT):
            return None
        try:
            password_ok = self._check_password(password.encode(), self._hash)
        finally:
            self._slots.release()
        return hmac.compare_digest(user.encode(), self._user) and password_ok

    def known(self, user):
        return hmac.compare_digest(user.encode(), self._user)


def _bcrypt_check(password, password_hash):
    import bcrypt

    try:
        return bcrypt.checkpw(password, password_hash)
    except ValueError:
        return False


class Certificate:
    """The TLS context for the mounted certificate, made again when kubelet updates the files."""

    def __init__(self, directory):
        self._cert = os.path.join(directory, "tls.crt")
        self._key = os.path.join(directory, "tls.key")
        self._seen = None
        self._context = None
        self._lock = threading.Lock()

    def context(self):
        seen = tuple((s.st_ino, s.st_mtime_ns) for s in map(os.stat, (self._cert, self._key)))
        with self._lock:
            if seen != self._seen:
                context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
                context.minimum_version = ssl.TLSVersion.TLSv1_2
                context.load_cert_chain(self._cert, self._key)
                if self._seen is not None:
                    log.info("certificate reloaded")
                self._context, self._seen = context, seen
            return self._context


def _basic(header):
    if not header.startswith("Basic "):
        return None
    try:
        user, _, password = base64.b64decode(header[len("Basic ") :], validate=True).decode().partition(":")
    except (ValueError, UnicodeDecodeError):
        return None
    return user, password


class Lan:
    """Answers `/lan/v1/`: pairing, and listing and revoking phones, each behind the username and password."""

    def __init__(self, phones, login, limiter, public_url):
        self._phones = phones
        self._login = login
        self._limiter = limiter
        self._public_url = public_url

    def handle(self, method, path, authorization, body, address):
        credentials = _basic(authorization)
        if credentials is None:
            return 401, {"error": "unauthorized"}, {"WWW-Authenticate": 'Basic realm="hub"'}
        wait = self._limiter.wait(address)
        if wait:
            return 429, {"error": "too_many"}, {"Retry-After": str(wait)}
        ok = False
        try:
            user, password = credentials
            ok = self._login.check(user, password)
            if ok is None:
                return 503, {"error": "busy"}, {}
            who = user if self._login.known(user) else "unknown"
            if not ok:
                log.warning("failed login as %s from %s, %s %s", who, address, method, path)
                return 401, {"error": "unauthorized"}, {"WWW-Authenticate": 'Basic realm="hub"'}
            return self._authorized(method, path, body, address, who)
        finally:
            self._limiter.done(address, ok)

    def _authorized(self, method, path, body, address, who):
        if method == "POST" and path == "/lan/v1/pair":
            try:
                name = json.loads(body or b"{}").get("phone", "")
                phone_id, token = self._phones.pair(name if isinstance(name, str) else "")
            except (ValueError, AttributeError) as e:
                return 400, {"error": "bad_request", "detail": str(e)}, {}
            log.info("paired phone %s (%s) as %s from %s", phone_id, name.strip(), who, address)
            return 201, {"token": token, "phone_id": phone_id, "public_url": self._public_url}, {}
        if method == "GET" and path == "/lan/v1/phones":
            log.info("phones listed as %s from %s", who, address)
            return 200, {"phones": self._phones.listed()}, {}
        prefix = "/lan/v1/phones/"
        if method == "DELETE" and path.startswith(prefix) and len(path) > len(prefix):
            phone_id = path[len(prefix) :]
            if phone_id == "all" or not self._phones.revoke(phone_id):
                return 404, {"error": "unknown_phone"}, {}
            log.info("revoked phone %s as %s from %s", phone_id, who, address)
            return 204, None, {}
        return 404, {"error": "unsupported"}, {}


def _cut(request):
    try:
        request.shutdown(socket.SHUT_RDWR)
    except OSError:
        pass


def serve(lan, sources, certificate, port, beat=lambda: None):
    limit, per_address = CONNECTIONS, ADDRESS_CONNECTIONS
    slots = threading.BoundedSemaphore(limit)
    counting = threading.Lock()
    open_from = {}

    class Server(http.server.ThreadingHTTPServer):
        daemon_threads = True

        def verify_request(self, request, client_address):
            address = client_address[0]
            if not sources.allows(address):
                log.warning("refused %s, outside the home network", address)
                return False
            with counting:
                if open_from.get(address, 0) >= per_address:
                    log.warning("refused %s, %d connections already open from it", address, per_address)
                    return False
                if not slots.acquire(blocking=False):
                    log.warning("refused %s, %d connections already open", address, limit)
                    return False
                open_from[address] = open_from.get(address, 0) + 1
            return True

        def process_request_thread(self, request, client_address):
            try:
                super().process_request_thread(request, client_address)
            finally:
                with counting:
                    left = open_from.pop(client_address[0]) - 1
                    if left:
                        open_from[client_address[0]] = left
                    slots.release()

        def finish_request(self, request, client_address):
            guard = request.dup()
            deadline = threading.Timer(CONNECTION_SECONDS, _cut, (guard,))
            deadline.start()
            try:
                request.settimeout(HANDSHAKE_SECONDS)
                try:
                    wrapped = certificate.context().wrap_socket(request, server_side=True)
                except (ssl.SSLError, OSError) as e:
                    log.info("TLS with %s failed: %s", client_address[0], e)
                    return
                try:
                    self.RequestHandlerClass(wrapped, client_address, self)
                finally:
                    wrapped.close()
            finally:
                deadline.cancel()
                guard.close()

        def service_actions(self):
            beat()

    class Handler(http.server.BaseHTTPRequestHandler):
        timeout = HANDSHAKE_SECONDS

        def _answer(self, method):
            length = body_length(self.headers)
            if length is None:
                status, body, headers = 400, {"error": "bad_request"}, {}
            elif length > BODY_LIMIT:
                status, body, headers = 413, {"error": "too_large"}, {}
            else:
                data = self.rfile.read(length) if length else b""
                status, body, headers = lan.handle(
                    method, self.path, self.headers.get("Authorization", ""), data, self.client_address[0]
                )
            payload = b"" if body is None else json.dumps(body).encode()
            self.send_response(status)
            for name, value in headers.items():
                self.send_header(name, value)
            if payload:
                self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(payload)))
            self.end_headers()
            self.wfile.write(payload)

        def do_GET(self):
            self._answer("GET")

        def do_POST(self):
            self._answer("POST")

        def do_DELETE(self):
            self._answer("DELETE")

        def log_message(self, *args):
            pass

    server = Server(("", port), Handler)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    return server
