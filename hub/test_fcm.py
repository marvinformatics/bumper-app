import json
import unittest
import urllib.error
import urllib.parse

from fcm import RETRY_PAUSE, Fcm

KEY = {"project_id": "test-project", "client_email": "sender@test.invalid", "private_key": "not-a-key"}


class FakeGoogle:
    def __init__(self):
        self.calls = []
        self.tokens = 0
        self.failures = []

    def post(self, url, body, headers):
        self.calls.append((url, body, headers))
        if url.endswith("/token"):
            self.tokens += 1
            return {"access_token": f"token-{self.tokens}", "expires_in": 3600}
        if self.failures:
            raise self.failures.pop(0)
        return {"name": "projects/test-project/messages/1"}

    def sends(self):
        return [headers["Authorization"] for url, _, headers in self.calls if url.endswith(":send")]


def http_error(code):
    return urllib.error.HTTPError("https://fcm.test", code, "failed", {}, None)


class FcmTest(unittest.TestCase):
    def setUp(self):
        self.google = FakeGoogle()
        self.now = 1_000_000
        self.signed = []
        self.slept = []
        self.underTest = Fcm(
            KEY, sign=self.sign, post=self.google.post, clock=lambda: self.now, sleep=self.slept.append
        )

    def sign(self, claims, private_key):
        self.signed.append((claims, private_key))
        return "signed-assertion"

    def test_given_a_message_when_sent_then_posts_it_to_the_projects_send_endpoint(self):
        self.underTest.send({"message": {"topic": "t", "data": {"type": "finished"}}})

        url, body, headers = self.google.calls[-1]
        self.assertEqual(url, "https://fcm.googleapis.com/v1/projects/test-project/messages:send")
        self.assertEqual(json.loads(body), {"message": {"topic": "t", "data": {"type": "finished"}}})
        self.assertEqual(headers["Authorization"], "Bearer token-1")

    def test_given_a_first_send_when_the_token_is_fetched_then_the_assertion_is_signed_for_messaging(self):
        self.underTest.send({"message": {}})

        self.assertEqual(len(self.signed), 1)
        claims, private_key = self.signed[0]
        self.assertEqual(claims["iss"], "sender@test.invalid")
        self.assertEqual(claims["scope"], "https://www.googleapis.com/auth/firebase.messaging")
        self.assertEqual(claims["exp"] - claims["iat"], 3600)
        self.assertEqual(private_key, "not-a-key")
        url, body, _ = self.google.calls[0]
        self.assertEqual(url, "https://oauth2.googleapis.com/token")
        self.assertEqual(urllib.parse.parse_qs(body.decode())["assertion"], ["signed-assertion"])

    def test_given_a_fresh_token_when_sent_again_then_it_is_reused(self):
        self.underTest.send({"message": {}})
        self.now += 3000
        self.underTest.send({"message": {}})

        self.assertEqual(self.google.tokens, 1)

    def test_given_a_token_near_expiry_when_sent_then_a_new_one_is_fetched(self):
        self.underTest.send({"message": {}})
        self.now += 3400
        self.underTest.send({"message": {}})

        self.assertEqual(self.google.tokens, 2)
        self.assertEqual(self.google.calls[-1][2]["Authorization"], "Bearer token-2")

    def test_given_a_token_google_no_longer_takes_when_sent_then_a_new_token_and_one_more_send(self):
        self.underTest.send({"message": {}})
        self.google.failures = [http_error(401)]

        self.underTest.send({"message": {}})

        self.assertEqual(self.google.sends(), ["Bearer token-1", "Bearer token-1", "Bearer token-2"])
        self.assertEqual(self.slept, [])

    def test_given_a_server_error_when_sent_then_one_more_send_after_a_pause(self):
        self.google.failures = [http_error(503)]

        self.underTest.send({"message": {}})

        self.assertEqual(len(self.google.sends()), 2)
        self.assertEqual(self.slept, [RETRY_PAUSE])

    def test_given_a_network_error_when_sent_then_one_more_send_after_a_pause(self):
        for failure in (urllib.error.URLError("unreachable"), TimeoutError("timed out"), ConnectionResetError()):
            with self.subTest(failure=type(failure).__name__):
                self.setUp()
                self.google.failures = [failure]

                self.underTest.send({"message": {}})

                self.assertEqual(len(self.google.sends()), 2)
                self.assertEqual(self.slept, [RETRY_PAUSE])

    def test_given_two_server_errors_when_sent_then_the_second_is_raised(self):
        self.google.failures = [http_error(503), http_error(502)]

        with self.assertRaises(urllib.error.HTTPError):
            self.underTest.send({"message": {}})

        self.assertEqual(len(self.google.sends()), 2)

    def test_given_a_bad_request_when_sent_then_raised_without_another_send(self):
        self.google.failures = [http_error(400)]

        with self.assertRaises(urllib.error.HTTPError):
            self.underTest.send({"message": {}})

        self.assertEqual(len(self.google.sends()), 1)


if __name__ == "__main__":
    unittest.main()
