"""Sends messages through Firebase Cloud Messaging's HTTP v1 API with a service account."""

import json
import time
import urllib.error
import urllib.parse
import urllib.request

TOKEN_URL = "https://oauth2.googleapis.com/token"
SCOPE = "https://www.googleapis.com/auth/firebase.messaging"
TOKEN_LIFETIME = 3600
TOKEN_MARGIN = 300
RETRY_PAUSE = 5


def _sign_with_pyjwt(claims, private_key):
    import jwt

    return jwt.encode(claims, private_key, algorithm="RS256")


def _post(url, body, headers):
    request = urllib.request.Request(url, data=body, headers=headers, method="POST")
    with urllib.request.urlopen(request, timeout=30) as response:
        return json.loads(response.read())


class Fcm:
    """One service account's sender; its access token is reused until shortly before it expires."""

    def __init__(self, key, sign=_sign_with_pyjwt, post=_post, clock=time.time, sleep=time.sleep):
        self._key = key
        self._sign = sign
        self._post = post
        self._clock = clock
        self._sleep = sleep
        self._token = None
        self._expires = 0

    def send(self, message):
        """Sends once more after a 401 with a new token, or after a pause on a 5xx or no connection."""
        try:
            return self._send_once(message)
        except urllib.error.HTTPError as e:
            if e.code == 401:
                self._token = None
            elif e.code >= 500:
                self._sleep(RETRY_PAUSE)
            else:
                raise
        except urllib.error.URLError:
            self._sleep(RETRY_PAUSE)
        return self._send_once(message)

    def _send_once(self, message):
        url = f"https://fcm.googleapis.com/v1/projects/{self._key['project_id']}/messages:send"
        headers = {"Authorization": f"Bearer {self._access_token()}", "Content-Type": "application/json"}
        return self._post(url, json.dumps(message).encode(), headers)

    def _access_token(self):
        now = int(self._clock())
        if self._token is None or now >= self._expires - TOKEN_MARGIN:
            claims = {
                "iss": self._key["client_email"],
                "scope": SCOPE,
                "aud": TOKEN_URL,
                "iat": now,
                "exp": now + TOKEN_LIFETIME,
            }
            body = urllib.parse.urlencode(
                {
                    "grant_type": "urn:ietf:params:oauth:grant-type:jwt-bearer",
                    "assertion": self._sign(claims, self._key["private_key"]),
                }
            ).encode()
            answer = self._post(TOKEN_URL, body, {"Content-Type": "application/x-www-form-urlencoded"})
            self._token = answer["access_token"]
            self._expires = now + int(answer.get("expires_in", TOKEN_LIFETIME))
        return self._token
