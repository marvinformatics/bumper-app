"""A small miio client: the hello handshake, AES-128-CBC keyed from the token, one request at a time."""

import hashlib
import json
import logging
import os
import random
import socket
import struct
import threading
import time
from contextlib import contextmanager

from cryptography.hazmat.primitives import padding
from cryptography.hazmat.primitives.ciphers import Cipher, algorithms, modes

import errors
from phones import _write_atomically

log = logging.getLogger("hub.miot")

PORT = 54321
MAGIC = 0x2131
HEADER = 32
HELLO = bytes.fromhex("21310020") + b"\xff" * 28
TIMEOUT = 2.0
SLICE = 0.05
SAFETY_NET = 30.0
ID_BLOCK = 100
ID_LIMIT = 9999 - ID_BLOCK
REST_WAIT = 5.0
UNKNOWN_OUTCOME = -9999


class NoAnswer(Exception):
    pass


class MiioError(Exception):
    def __init__(self, code, message):
        super().__init__(f"{code} {message}")
        self.code = code
        self.message = message


class MessageIds:
    """Message ids from a random start, with the next block saved ahead so a restart never reuses a recent one."""

    def __init__(self, path, rng=random.SystemRandom()):
        self._path = path
        try:
            with open(path) as f:
                start = int(json.load(f)["next"])
        except FileNotFoundError:
            start = rng.randrange(1, ID_LIMIT)
        except (OSError, ValueError, KeyError, TypeError):
            log.warning("%s is unreadable, message ids start afresh", path)
            start = rng.randrange(1, ID_LIMIT)
        self._next = start if 0 < start < ID_LIMIT else 1
        self._reserved = self._next

    def next(self):
        if self._next >= self._reserved:
            if self._next >= ID_LIMIT:
                self._next = 1
            self._reserved = self._next + ID_BLOCK
            _write_atomically(self._path, {"next": self._reserved})
        value = self._next
        self._next += 1
        return value


class Gate:
    """One request at a time; a REST call waits ahead of the poller, which skips its tick instead of waiting."""

    def __init__(self, wait=REST_WAIT):
        self._lock = threading.Lock()
        self._count = threading.Lock()
        self._waiting = 0
        self._wait = wait

    @contextmanager
    def rest(self):
        with self._count:
            self._waiting += 1
        try:
            got = self._lock.acquire(timeout=self._wait)
        finally:
            with self._count:
                self._waiting -= 1
        if not got:
            raise errors.busy("the robot is answering another request")
        try:
            yield
        finally:
            self._lock.release()

    @contextmanager
    def poll(self):
        with self._count:
            free = self._waiting == 0 and self._lock.acquire(blocking=False)
        try:
            yield free
        finally:
            if free:
                self._lock.release()


class Miio:
    """One robot's miio endpoint. Callers hold the Gate; each call is one attempt, with no retry."""

    def __init__(self, host, token, ids, port=PORT, timeout=TIMEOUT, clock=time.monotonic):
        self._address = (host, port)
        self._token = bytes.fromhex(token)
        self._key = hashlib.md5(self._token).digest()
        self._iv = hashlib.md5(self._key + self._token).digest()
        self._ids = ids
        self._timeout = timeout
        self._clock = clock
        self._socket = None
        self._device = None

    def close(self):
        if self._socket is not None:
            self._socket.close()
            self._socket = None
        self._device = None

    def _cipher(self):
        return Cipher(algorithms.AES(self._key), modes.CBC(self._iv))

    def _encrypt(self, data):
        padder = padding.PKCS7(128).padder()
        encryptor = self._cipher().encryptor()
        return encryptor.update(padder.update(data) + padder.finalize()) + encryptor.finalize()

    def _decrypt(self, data):
        decryptor = self._cipher().decryptor()
        unpadder = padding.PKCS7(128).unpadder()
        return unpadder.update(decryptor.update(data) + decryptor.finalize()) + unpadder.finalize()

    def _receive(self, deadline):
        started = time.monotonic()
        while True:
            left = deadline - self._clock()
            late = left <= 0 or time.monotonic() - started > SAFETY_NET
            self._socket.settimeout(0 if late else min(left, SLICE))
            try:
                packet = self._socket.recv(4096)
            except (socket.timeout, BlockingIOError) as e:
                if late:
                    raise NoAnswer("no answer in time") from e
                continue
            if len(packet) >= HEADER and struct.unpack(">H", packet[:2])[0] == MAGIC:
                return packet

    def _handshake(self):
        if self._socket is None:
            self._socket = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            self._socket.connect(self._address)
        deadline = self._clock() + self._timeout
        self._socket.send(HELLO)
        while True:
            packet = self._receive(deadline)
            if len(packet) == HEADER:
                _, _, _, device, stamp = struct.unpack(">HHIII", packet[:16])
                self._device = (device, stamp, self._clock())
                return

    def _packet(self, payload):
        device, stamp, at = self._device
        data = self._encrypt(payload)
        head = struct.pack(">HHIII", MAGIC, HEADER + len(data), 0, device, stamp + int(self._clock() - at))
        return head + hashlib.md5(head + self._token + data).digest() + data

    def _answer(self, packet, message_id):
        data = packet[HEADER:]
        if hashlib.md5(packet[:16] + self._token + data).digest() != packet[16:HEADER]:
            return None
        try:
            answer = json.loads(self._decrypt(data).rstrip(b"\x00"))
        except ValueError:
            return None
        if not isinstance(answer, dict) or answer.get("id") != message_id:
            log.debug("a stale or foreign reply was dropped")
            return None
        return answer

    def call(self, method, params):
        try:
            if self._device is None:
                self._handshake()
            message_id = self._ids.next()
            packet = self._packet(json.dumps({"id": message_id, "method": method, "params": params}).encode() + b"\x00")
            deadline = self._clock() + self._timeout
            self._socket.send(packet)
            while True:
                answer = self._answer(self._receive(deadline), message_id)
                if answer is not None:
                    break
        except NoAnswer:
            self._device = None
            raise
        except OSError as e:
            self.close()
            raise NoAnswer(f"the robot can't be reached: {e}") from e
        error = answer.get("error")
        if isinstance(error, dict):
            raise MiioError(error.get("code"), str(error.get("message", "")))
        return answer.get("result")
