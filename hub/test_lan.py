import base64
import http.client
import ipaddress
import json
import logging
import os
import socket
import ssl
import subprocess
import tempfile
import threading
import time
import unittest
from pathlib import Path
from unittest import mock

import lan
from phones import Phones

CONTRACT = Path(__file__).resolve().parent.parent / "contract" / "lan" / "v1"
USER, PASSWORD = "owner", "right horse battery"


def fixture(name):
    return json.loads((CONTRACT / f"{name}.json").read_text())


def basic(user=USER, password=PASSWORD):
    return "Basic " + base64.b64encode(f"{user}:{password}".encode()).decode()


def fake_check(password, password_hash):
    return password == PASSWORD.encode() and password_hash == b"hash"


class Clock:
    def __init__(self):
        self.now = 1000.0

    def __call__(self):
        return self.now


class SourcesTest(unittest.TestCase):
    def setUp(self):
        self.underTest = lan.Sources(lan.networks("192.0.2.0/24, 198.51.100.0/25"), lan.networks("192.0.2.10/32,192.0.2.128/26"))

    def test_given_a_client_in_a_home_subnet_when_checked_then_allowed(self):
        for address in ("192.0.2.1", "192.0.2.127", "198.51.100.5"):
            with self.subTest(address=address):
                self.assertTrue(self.underTest.allows(address))

    def test_given_a_node_or_cluster_address_inside_a_home_subnet_when_checked_then_refused(self):
        for address in ("192.0.2.10", "192.0.2.130"):
            with self.subTest(address=address):
                self.assertFalse(self.underTest.allows(address))

    def test_given_an_address_outside_every_home_subnet_when_checked_then_refused(self):
        for address in ("203.0.113.1", "198.51.100.200", "127.0.0.1", "::1"):
            with self.subTest(address=address):
                self.assertFalse(self.underTest.allows(address))

    def test_given_no_home_subnet_when_checked_then_everyone_is_refused(self):
        self.assertFalse(lan.Sources([], []).allows("192.0.2.1"))


class LimiterTest(unittest.TestCase):
    def setUp(self):
        self.clock = Clock()
        self.underTest = lan.Limiter(clock=self.clock)

    def fail_login(self, times=1, gap=0):
        for _ in range(times):
            self.clock.now += gap
            self.assertEqual(self.underTest.wait("192.0.2.1"), 0)
            self.underTest.done("192.0.2.1", False)

    def test_given_two_failures_when_tried_again_then_no_wait(self):
        self.fail_login(times=2)

        self.assertEqual(self.underTest.wait("192.0.2.1"), 0)

    def test_given_failures_in_a_row_from_the_third_when_tried_again_then_waits_double_up_to_fifteen_minutes(self):
        self.fail_login(times=3)
        self.assertEqual(self.underTest.wait("192.0.2.1"), 1)
        for count, expected in ((4, 2), (5, 4), (6, 8)):
            self.fail_login(gap=900)
            with self.subTest(count=count):
                self.assertEqual(self.underTest.wait("192.0.2.1"), expected)
        self.fail_login(times=20, gap=900)
        self.assertEqual(self.underTest.wait("192.0.2.1"), 900)

    def test_given_a_wait_when_it_has_passed_then_the_address_may_try(self):
        self.fail_login(times=3)
        self.clock.now += 1

        self.assertEqual(self.underTest.wait("192.0.2.1"), 0)

    def test_given_a_failing_address_when_another_tries_then_the_other_is_not_held(self):
        self.fail_login(times=10, gap=900)

        self.assertEqual(self.underTest.wait("192.0.2.2"), 0)

    def test_given_a_check_that_could_not_run_when_done_then_it_is_not_a_failure(self):
        for _ in range(5):
            self.assertEqual(self.underTest.wait("192.0.2.1"), 0)
            self.underTest.done("192.0.2.1", None)

        self.assertEqual(self.underTest.wait("192.0.2.1"), 0)

    def test_given_a_success_when_it_failed_before_then_its_count_starts_over(self):
        self.fail_login(times=3)
        self.clock.now += 1
        self.assertEqual(self.underTest.wait("192.0.2.1"), 0)
        self.underTest.done("192.0.2.1", True)

        self.fail_login(times=2)

        self.assertEqual(self.underTest.wait("192.0.2.1"), 0)

    def test_given_a_check_in_flight_when_the_same_address_tries_then_it_waits(self):
        self.assertEqual(self.underTest.wait("192.0.2.1"), 0)

        self.assertEqual(self.underTest.wait("192.0.2.1"), 1)
        self.assertEqual(self.underTest.wait("192.0.2.2"), 0)

        self.underTest.done("192.0.2.1", True)
        self.assertEqual(self.underTest.wait("192.0.2.1"), 0)

    def test_given_an_address_quiet_for_long_when_it_fails_again_then_it_starts_over(self):
        self.fail_login(times=8, gap=900)

        self.fail_login(gap=lan.FORGET_AFTER + lan.LONGEST_WAIT + 1)

        self.assertEqual(self.underTest.wait("192.0.2.1"), 0)


class LoginTest(unittest.TestCase):
    def test_given_the_right_username_and_password_when_checked_then_true(self):
        underTest = lan.Login(USER, "hash", fake_check)

        self.assertTrue(underTest.check(USER, PASSWORD))
        self.assertFalse(underTest.check(USER, "wrong"))
        self.assertFalse(underTest.check("someone", PASSWORD))

    def test_given_an_unknown_username_when_checked_then_the_password_is_still_hashed(self):
        checked = []
        underTest = lan.Login(USER, "hash", lambda password, password_hash: checked.append(password) or True)

        self.assertFalse(underTest.check("someone", PASSWORD))
        self.assertEqual(checked, [PASSWORD.encode()])

    def test_given_both_checkers_busy_when_a_third_check_comes_then_none_after_the_wait(self):
        release = threading.Event()
        started = threading.Barrier(lan.CHECKERS + 1)

        def slow(password, password_hash):
            started.wait()
            release.wait()
            return True

        underTest = lan.Login(USER, "hash", slow)
        threads = [threading.Thread(target=underTest.check, args=(USER, PASSWORD)) for _ in range(lan.CHECKERS)]
        for thread in threads:
            thread.start()
        started.wait()
        try:
            with mock.patch.object(lan, "CHECKER_WAIT", 0.05):
                self.assertIsNone(underTest.check(USER, PASSWORD))
        finally:
            release.set()
            for thread in threads:
                thread.join()

    def test_given_a_real_bcrypt_hash_when_checked_then_bcrypt_decides(self):
        import bcrypt

        underTest = lan.Login(USER, bcrypt.hashpw(PASSWORD.encode(), bcrypt.gensalt(4)).decode())

        self.assertTrue(underTest.check(USER, PASSWORD))
        self.assertFalse(underTest.check(USER, "wrong"))

    def test_given_a_malformed_hash_when_checked_with_bcrypt_then_false(self):
        self.assertFalse(lan.Login(USER, "not a hash").check(USER, PASSWORD))


class LanTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.phones = Phones(self.directory.name, clock=lambda: 1766316000)
        self.clock = Clock()
        self.limiter = lan.Limiter(clock=self.clock)
        self.underTest = lan.Lan(self.phones, lan.Login(USER, "hash", fake_check), self.limiter, "https://hub.example.test")

    def tearDown(self):
        self.directory.cleanup()

    def handle(self, method, path, body=b"", authorization=None, address="192.0.2.1"):
        return self.underTest.handle(method, path, basic() if authorization is None else authorization, body, address)

    def pair(self, name="Phone 1"):
        return self.handle("POST", "/lan/v1/pair", json.dumps({"phone": name}).encode())

    def test_given_the_right_login_when_a_phone_pairs_then_matches_the_contract(self):
        expected = fixture("pair_response")
        with mock.patch("phones.secrets.token_urlsafe", return_value=expected["token"]), mock.patch(
            "phones.secrets.token_hex", return_value=expected["phone_id"]
        ), self.assertLogs("hub.lan", "INFO") as logs:
            status, body, _ = self.handle("POST", "/lan/v1/pair", json.dumps(fixture("pair_request")).encode())

        self.assertEqual((status, body), (201, expected))
        self.assertEqual(self.phones.check(expected["token"]), expected["phone_id"])
        self.assertNotIn(expected["token"], "\n".join(logs.output))
        self.assertIn("as owner from 192.0.2.1", "\n".join(logs.output))

    def test_given_a_paired_phone_when_phones_are_listed_then_matches_the_contract(self):
        expected = fixture("phones")
        with mock.patch("phones.secrets.token_hex", return_value=expected["phones"][0]["id"]):
            _, token, = self.phones.pair("Phone 1")
        Phones(self.directory.name, clock=lambda: 1766319600).check(token)

        status, body, _ = self.handle("GET", "/lan/v1/phones")

        self.assertEqual((status, body), (200, expected))

    def test_given_a_paired_phone_when_revoked_then_204_and_its_token_stops(self):
        _, body, _ = self.pair()

        status, answer, _ = self.handle("DELETE", f"/lan/v1/phones/{body['phone_id']}")

        self.assertEqual((status, answer), (204, None))
        self.assertIsNone(self.phones.check(body["token"]))

    def test_given_an_unknown_phone_or_all_when_revoked_over_the_lan_then_404(self):
        self.pair()

        for phone_id in ("nope", "all"):
            with self.subTest(phone_id=phone_id):
                self.assertEqual(self.handle("DELETE", f"/lan/v1/phones/{phone_id}")[0], 404)
        self.assertEqual(len(self.phones.listed()), 1)

    def test_given_no_or_a_malformed_login_when_asked_then_401_without_a_check(self):
        for authorization in ("", "Bearer x", "Basic !!!", "Basic " + base64.b64encode(b"\xff").decode()):
            with self.subTest(authorization=authorization):
                status, _, headers = self.handle("GET", "/lan/v1/phones", authorization=authorization)
                self.assertEqual(status, 401)
                self.assertIn("WWW-Authenticate", headers)
        self.assertEqual(self.limiter.wait("192.0.2.1"), 0)

    def test_given_a_wrong_password_when_asked_then_401_logged_with_the_username(self):
        with self.assertLogs("hub.lan", "WARNING") as logs:
            status, _, _ = self.handle("GET", "/lan/v1/phones", authorization=basic(password="wrong"))

        self.assertEqual(status, 401)
        self.assertIn("failed login as owner from 192.0.2.1", logs.output[0])
        self.assertNotIn("wrong", logs.output[0])

    def test_given_an_unknown_username_when_asked_then_logged_as_unknown(self):
        with self.assertLogs("hub.lan", "WARNING") as logs:
            self.handle("GET", "/lan/v1/phones", authorization=basic(user="guess-me"))

        self.assertIn("failed login as unknown", logs.output[0])
        self.assertNotIn("guess-me", logs.output[0])

    def test_given_three_failed_logins_when_the_right_one_comes_then_429_until_the_wait_passes(self):
        with self.assertLogs("hub.lan", "WARNING"):
            for _ in range(3):
                self.handle("GET", "/lan/v1/phones", authorization=basic(password="wrong"))

        status, _, headers = self.pair()
        self.assertEqual((status, headers), (429, {"Retry-After": "1"}))
        self.assertEqual(self.phones.listed(), [])

        self.clock.now += 1
        self.assertEqual(self.pair()[0], 201)

    def test_given_failed_pairings_when_revoking_then_the_same_backoff_applies(self):
        with self.assertLogs("hub.lan", "WARNING"):
            for _ in range(3):
                self.handle("POST", "/lan/v1/pair", authorization=basic(password="wrong"))

        self.assertEqual(self.handle("DELETE", "/lan/v1/phones/any")[0], 429)

    def test_given_no_free_checker_when_asked_then_503_and_not_counted_as_a_failure(self):
        with mock.patch.object(lan.Login, "check", return_value=None):
            for _ in range(5):
                self.assertEqual(self.handle("GET", "/lan/v1/phones")[0], 503)

        self.assertEqual(self.handle("GET", "/lan/v1/phones")[0], 200)

    def test_given_a_bad_pairing_body_when_paired_then_400_and_nothing_stored(self):
        for body in (b"not json", b"[]", json.dumps({"phone": ""}).encode(), json.dumps({"phone": 3}).encode()):
            with self.subTest(body=body):
                self.assertEqual(self.handle("POST", "/lan/v1/pair", body)[0], 400)
        self.assertEqual(self.phones.listed(), [])

    def test_given_an_unknown_path_when_asked_with_the_login_then_unsupported(self):
        self.assertEqual(self.handle("GET", "/api/v1/robots")[:2], (404, {"error": "unsupported"}))


def make_certificate(directory, name):
    subprocess.run(
        [
            "openssl", "req", "-x509", "-newkey", "ec", "-pkeyopt", "ec_paramgen_curve:P-256", "-nodes", "-days", "1",
            "-subj", f"/CN={name}", "-addext", f"subjectAltName=DNS:{name}",
            "-keyout", os.path.join(directory, "tls.key"), "-out", os.path.join(directory, "tls.crt"),
        ],
        check=True,
        capture_output=True,
    )


def publish_like_kubelet(tls, version):
    """Lays the files out as the kubelet does for a Secret volume, and swaps `..data` atomically."""
    target = f"..{version}"
    os.mkdir(os.path.join(tls, target))
    make_certificate(os.path.join(tls, target), "lan.example.test")
    os.symlink(target, os.path.join(tls, "..data_tmp"))
    os.replace(os.path.join(tls, "..data_tmp"), os.path.join(tls, "..data"))
    for name in ("tls.crt", "tls.key"):
        if not os.path.islink(os.path.join(tls, name)):
            os.symlink(os.path.join("..data", name), os.path.join(tls, name))


def read_to_end(connection):
    data = b""
    try:
        while chunk := connection.recv(4096):
            data += chunk
    except (ConnectionResetError, ssl.SSLEOFError):
        pass
    return data


class Records(logging.Handler):
    def __init__(self):
        super().__init__()
        self.messages = []
        self.changed = threading.Condition()

    def emit(self, record):
        with self.changed:
            self.messages.append(record.getMessage())
            self.changed.notify_all()

    def wait_for(self, text, count=1, seconds=5):
        with self.changed:
            return self.changed.wait_for(lambda: sum(text in m for m in self.messages) >= count, seconds)


class ServeTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.tls = os.path.join(self.directory.name, "tls")
        os.mkdir(self.tls)
        publish_like_kubelet(self.tls, 1)
        self.phones = Phones(self.directory.name)
        self.checked = []
        self.records = Records()
        logger = logging.getLogger("hub.lan")
        logger.addHandler(self.records)
        self.addCleanup(logger.setLevel, logger.level)
        logger.setLevel(logging.INFO)
        self.server = self.serve()

    def serve(self):
        def check(password, password_hash):
            self.checked.append(password)
            return fake_check(password, password_hash)

        handler = lan.Lan(self.phones, lan.Login(USER, "hash", check), lan.Limiter(), "https://hub.example.test")
        sources = lan.Sources([ipaddress.ip_network("127.0.0.0/8")], [ipaddress.ip_network("127.0.0.2/32")])
        server = lan.serve(handler, sources, lan.Certificate(self.tls), 0)
        self.port = server.server_address[1]
        return server

    def tearDown(self):
        logging.getLogger("hub.lan").removeHandler(self.records)
        self.server.shutdown()
        self.server.server_close()
        self.directory.cleanup()

    def tls_connection(self, source="127.0.0.1", timeout=5):
        context = ssl.create_default_context(cafile=os.path.join(self.tls, "tls.crt"))
        raw = socket.create_connection(("127.0.0.1", self.port), timeout=timeout, source_address=(source, 0))
        return context.wrap_socket(raw, server_hostname="lan.example.test")

    def request(self, method, path, body=None, source="127.0.0.1"):
        connection = http.client.HTTPConnection("lan.example.test", self.port)
        connection.sock = self.tls_connection(source)
        try:
            connection.request(method, path, body=body, headers={"Authorization": basic()})
            response = connection.getresponse()
            data = response.read()
            return response.status, json.loads(data) if data else None
        finally:
            connection.close()

    def test_given_a_home_client_when_it_pairs_over_tls_then_gets_a_token(self):
        status, body = self.request("POST", "/lan/v1/pair", json.dumps({"phone": "Phone 1"}).encode())

        self.assertEqual(status, 201)
        self.assertIsNotNone(self.phones.check(body["token"]))

    def test_given_a_refused_source_when_it_connects_then_it_is_closed_before_any_byte(self):
        with socket.create_connection(("127.0.0.1", self.port), timeout=5, source_address=("127.0.0.2", 0)) as raw:
            self.assertEqual(read_to_end(raw), b"")

        self.assertTrue(self.records.wait_for("refused 127.0.0.2, outside the home network"))

    def test_given_kubelet_swaps_in_a_renewed_certificate_when_the_next_client_connects_then_the_new_one_is_served(self):
        self.assertEqual(self.request("GET", "/lan/v1/phones")[0], 200)

        publish_like_kubelet(self.tls, 2)

        with self.tls_connection() as connection:
            served = connection.getpeercert(binary_form=True)
        renewed = ssl.PEM_cert_to_DER_cert(Path(self.tls, "..2", "tls.crt").read_text())
        self.assertEqual(served, renewed)
        self.assertIn("certificate reloaded", self.records.messages)

    def test_given_a_plain_http_client_when_it_connects_then_nothing_is_served(self):
        with socket.create_connection(("127.0.0.1", self.port), timeout=5) as raw:
            raw.sendall(b"GET /lan/v1/phones HTTP/1.0\r\n\r\n")
            answer = read_to_end(raw)

        self.assertNotIn(b"phones", answer)
        self.assertTrue(self.records.wait_for("TLS with 127.0.0.1 failed"))

    def test_given_a_negative_or_malformed_length_when_sent_then_400_before_reading_or_checking(self):
        for length in ("-1", "abc", "1e3", "+5", "0x10"):
            with self.subTest(length=length), self.tls_connection() as connection:
                connection.sendall(
                    f"POST /lan/v1/pair HTTP/1.0\r\nAuthorization: {basic()}\r\nContent-Length: {length}\r\n\r\n".encode()
                )
                answer = read_to_end(connection)
                self.assertTrue(answer.startswith(b"HTTP/1.0 400 "), answer[:40])
        self.assertEqual(self.checked, [])

    def test_given_every_connection_slot_taken_when_another_client_comes_then_it_is_closed_until_one_frees(self):
        self.server.shutdown()
        self.server.server_close()
        with mock.patch.object(lan, "CONNECTIONS", 2):
            self.server = self.serve()
        idle = [socket.create_connection(("127.0.0.1", self.port), timeout=5) for _ in range(2)]
        try:
            with socket.create_connection(("127.0.0.1", self.port), timeout=5) as third:
                self.assertEqual(read_to_end(third), b"")
            self.assertTrue(self.records.wait_for("2 connections already open"))
        finally:
            for connection in idle:
                connection.close()

        self.assertTrue(self.records.wait_for("TLS with 127.0.0.1 failed", count=2))
        self.assertEqual(self.request("GET", "/lan/v1/phones")[0], 200)

    def test_given_one_address_holding_four_connections_when_it_opens_a_fifth_then_closed_while_others_get_in(self):
        idle = [socket.create_connection(("127.0.0.1", self.port), timeout=5) for _ in range(lan.ADDRESS_CONNECTIONS)]
        try:
            with socket.create_connection(("127.0.0.1", self.port), timeout=5) as fifth:
                self.assertEqual(read_to_end(fifth), b"")
            self.assertTrue(self.records.wait_for("refused 127.0.0.1, 4 connections already open from it"))

            self.assertEqual(self.request("GET", "/lan/v1/phones", source="127.0.0.3")[0], 200)
        finally:
            for connection in idle:
                connection.close()

        self.assertTrue(self.records.wait_for("TLS with 127.0.0.1 failed", count=lan.ADDRESS_CONNECTIONS))
        self.assertEqual(self.request("GET", "/lan/v1/phones")[0], 200)

    def test_given_a_client_that_never_finishes_its_request_when_the_deadline_passes_then_it_is_cut(self):
        self.server.shutdown()
        self.server.server_close()
        with mock.patch.object(lan, "CONNECTION_SECONDS", 1):
            self.server = self.serve()
            with self.tls_connection(timeout=4) as connection:
                started = time.monotonic()
                connection.sendall(b"GET /lan/v1/phones HTTP/1.1\r\n")

                self.assertEqual(read_to_end(connection), b"")

        self.assertLess(time.monotonic() - started, lan.HANDSHAKE_SECONDS)


if __name__ == "__main__":
    unittest.main()
