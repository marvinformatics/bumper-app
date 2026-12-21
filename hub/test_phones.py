import json
import os
import stat
import tempfile
import threading
import unittest
from unittest import mock

import phones
from phones import Phones


def _read_usage(directory):
    with open(os.path.join(directory, "usage.json")) as f:
        return json.load(f)


class Clock:
    def __init__(self, now=1766316000):
        self.now = now

    def __call__(self):
        return self.now


class PhonesTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.clock = Clock()
        self.underTest = Phones(self.directory.name, clock=self.clock)

    def tearDown(self):
        self.directory.cleanup()

    def stored(self):
        with open(os.path.join(self.directory.name, "phones.json")) as f:
            return json.load(f)

    def test_given_a_phone_when_paired_then_only_the_tokens_hash_is_stored_owner_only(self):
        previous = os.umask(0o022)
        try:
            phone_id, token = self.underTest.pair("  Phone 1 ")
        finally:
            os.umask(previous)

        stored = self.stored()["phones"]
        self.assertEqual([(p["id"], p["name"], p["paired_at"]) for p in stored], [(phone_id, "Phone 1", 1766316000)])
        self.assertNotIn(token, json.dumps(stored))
        self.assertEqual(len(token), 43)
        mode = os.stat(os.path.join(self.directory.name, "phones.json")).st_mode
        self.assertEqual(stat.S_IMODE(mode), 0o600)

    def test_given_a_paired_phone_when_its_token_is_checked_then_gives_its_id(self):
        phone_id, token = self.underTest.pair("Phone 1")

        self.assertEqual(self.underTest.check(token), phone_id)
        self.assertIsNone(self.underTest.check(token + "x"))
        self.assertIsNone(self.underTest.check(""))

    def test_given_another_process_revokes_when_checked_then_the_token_stops_at_once(self):
        _, token = self.underTest.pair("Phone 1")
        reader = Phones(self.directory.name, clock=self.clock)
        self.assertIsNotNone(reader.check(token))

        Phones(self.directory.name).revoke(self.stored()["phones"][0]["id"])

        self.assertIsNone(reader.check(token))

    def test_given_another_process_pairs_when_checked_then_the_new_token_works(self):
        reader = Phones(self.directory.name, clock=self.clock)
        self.assertIsNone(reader.check("nothing"))

        _, token = self.underTest.pair("Phone 1")

        self.assertIsNotNone(reader.check(token))

    def test_given_two_phones_when_one_is_revoked_then_the_other_stays(self):
        first, first_token = self.underTest.pair("Phone 1")
        second, second_token = self.underTest.pair("Phone 2")

        self.assertTrue(self.underTest.revoke(first))

        self.assertIsNone(self.underTest.check(first_token))
        self.assertEqual(self.underTest.check(second_token), second)
        self.assertFalse(self.underTest.revoke(first))

    def test_given_phones_when_all_are_revoked_then_none_is_left(self):
        self.underTest.pair("Phone 1")
        self.underTest.pair("Phone 2")

        self.assertTrue(self.underTest.revoke("all"))

        self.assertEqual(self.underTest.listed(), [])

    def test_given_a_name_that_is_empty_or_too_long_when_paired_then_refused(self):
        for name in ("", "   ", "x" * 65):
            with self.subTest(name=name), self.assertRaises(ValueError):
                self.underTest.pair(name)

    def test_given_a_phone_used_when_listed_then_shows_when_at_most_once_a_minute(self):
        phone_id, token = self.underTest.pair("Phone 1")
        reader = Phones(self.directory.name, clock=self.clock)
        reader.check(token)
        self.clock.now += 59
        reader.check(token)

        self.assertEqual(self.underTest.listed()[0]["last_used"], 1766316000)

        self.clock.now += 1
        reader.check(token)

        self.assertEqual(self.underTest.listed(), [
            {"id": phone_id, "name": "Phone 1", "paired_at": 1766316000, "last_used": 1766316060}
        ])

    def test_given_a_restarted_reader_when_a_phone_is_used_then_other_phones_last_use_is_kept(self):
        first, first_token = self.underTest.pair("Phone 1")
        second, second_token = self.underTest.pair("Phone 2")
        Phones(self.directory.name, clock=self.clock).check(first_token)

        self.clock.now += 120
        Phones(self.directory.name, clock=self.clock).check(second_token)

        used = {p["id"]: p["last_used"] for p in self.underTest.listed()}
        self.assertEqual(used, {first: 1766316000, second: 1766316120})

    def test_given_one_check_writing_usage_when_another_check_comes_then_it_waits_for_the_write(self):
        _, first = self.underTest.pair("Phone 1")
        _, second = self.underTest.pair("Phone 2")
        reader = Phones(self.directory.name, clock=self.clock)
        write = phones._write_atomically
        other = threading.Thread(target=reader.check, args=(second,))
        overlapped = []

        def slow_write(path, data):
            if not other.is_alive() and not overlapped:
                other.start()
                other.join(0.3)
                overlapped.append(other.is_alive())
            write(path, data)

        with mock.patch.object(phones, "_write_atomically", slow_write):
            reader.check(first)
        other.join(5)

        self.assertEqual(overlapped, [True])
        self.assertEqual(len(_read_usage(self.directory.name)), 2)

    def test_given_an_unreadable_file_when_checked_then_no_token_works(self):
        with open(os.path.join(self.directory.name, "phones.json"), "w") as f:
            f.write("{")

        with self.assertLogs("hub.phones", "ERROR"):
            self.assertIsNone(self.underTest.check("anything"))


if __name__ == "__main__":
    unittest.main()
