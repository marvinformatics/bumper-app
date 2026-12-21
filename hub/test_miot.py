import json
import random
import select
import tempfile
import threading
import time
import unittest
from pathlib import Path
from unittest import mock

import errors
import miot
from miio_fake import TOKEN, FakeRoidmi, drop, error, late, stale

class Ids:
    def __init__(self, start=100):
        self.value = start

    def next(self):
        self.value += 1
        return self.value


class Hasty:
    def __init__(self, sock, clock):
        self._sock = sock
        self._clock = clock

    def __getattr__(self, name):
        return getattr(self._sock, name)

    def send(self, data):
        sent = self._sock.send(data)
        self._clock.advance(miot.TIMEOUT * 10)
        return sent


class MiioTest(unittest.TestCase):
    def setUp(self):
        self.robot = FakeRoidmi({(2, 1): 2})
        self.underTest = miot.Miio("127.0.0.1", TOKEN, Ids(), port=self.robot.port, clock=self.robot.clock)

    def tearDown(self):
        self.underTest.close()
        self.robot.close()

    def read(self):
        return self.underTest.call("get_properties", [{"did": "2.1", "siid": 2, "piid": 1}])

    def test_given_a_robot_when_called_then_handshake_once_and_the_encrypted_request_answered(self):
        self.assertEqual(self.read(), [{"did": "2.1", "siid": 2, "piid": 1, "code": 0, "value": 2}])
        self.read()

        self.assertEqual(self.robot.hellos, 1)
        self.assertEqual([r["id"] for r in self.robot.requests], [101, 102])
        self.assertEqual(self.robot.requests[0]["params"], [{"did": "2.1", "siid": 2, "piid": 1}])

    def test_given_no_answer_when_called_then_no_answer_and_a_fresh_handshake_next_time(self):
        self.robot.script = [drop]

        with self.assertRaises(miot.NoAnswer):
            self.read()
        self.read()

        self.assertEqual(self.robot.hellos, 2)

    def test_given_a_late_reply_when_the_next_request_comes_then_the_late_one_is_dropped(self):
        self.robot.script = [lambda r: [{"_hold": True, "result": "late"}, {"_advance": miot.TIMEOUT * 2}]]

        with self.assertRaises(miot.NoAnswer):
            self.read()

        self.assertEqual(self.read()[0]["value"], 2)
        self.assertEqual(self.robot.held, [])

    def test_given_each_request_when_sent_then_its_plaintext_ends_with_a_null_byte_as_python_miio_sends(self):
        self.read()

        self.assertEqual(self.robot.plaintexts[0][-1:], b"\x00")
        self.assertEqual(json.loads(self.robot.plaintexts[0][:-1])["method"], "get_properties")

    def test_given_a_reply_waiting_when_the_deadline_has_passed_then_it_is_still_taken(self):
        self.read()
        self.robot._send({"id": 9, "result": "waiting"}, self.underTest._socket.getsockname())
        select.select([self.underTest._socket], [], [], 5)

        packet = self.underTest._receive(self.robot.clock() - 1)

        self.assertEqual(self.underTest._answer(packet, 9), {"id": 9, "result": "waiting"})

    def test_given_a_robot_faster_than_the_client_when_sent_then_each_deadline_counts_from_before_the_send(self):
        self.read()
        self.underTest._socket = Hasty(self.underTest._socket, self.robot.clock)
        self.robot.script = [lambda r: [], lambda r: []]

        receive, left = self.underTest._receive, []

        def spy(deadline):
            left.append(deadline - self.robot.clock())
            return receive(deadline)

        with mock.patch.object(miot, "SAFETY_NET", 0.5), mock.patch.object(self.underTest, "_receive", side_effect=spy):
            for _ in ("request", "hello"):
                with self.assertRaises(miot.NoAnswer):
                    self.read()

        self.assertGreaterEqual(len(left), 2)
        self.assertEqual([t for t in left if t >= 0], [])

    def test_given_a_stalled_process_when_the_wall_clock_runs_past_the_timeout_then_the_answer_still_counts(self):
        self.robot.script = [lambda r: (time.sleep(miot.SLICE * 4), [None])[1]]
        self.underTest._timeout = miot.SLICE

        self.assertEqual(self.read()[0]["value"], 2)

    def test_given_a_stale_reply_before_the_real_one_when_called_then_the_stale_one_is_dropped(self):
        self.robot.script = [stale]

        self.assertEqual(self.read()[0]["value"], 2)

    def test_given_a_reply_with_a_bad_checksum_when_called_then_it_is_dropped(self):
        self.robot.script = [lambda r: [{"_corrupt": True, "result": "forged"}, None]]

        self.assertEqual(self.read()[0]["value"], 2)

    def test_given_a_robot_error_when_called_then_miio_error_with_its_code(self):
        self.robot.script = [error(-9999)]

        with self.assertRaises(miot.MiioError) as raised:
            self.read()

        self.assertEqual(raised.exception.code, -9999)

    def test_given_a_wrong_token_when_called_then_the_robot_rejects_it_and_no_answer(self):
        client = miot.Miio("127.0.0.1", "ff" * 16, Ids(), port=self.robot.port, clock=self.robot.clock)
        self.addCleanup(client.close)

        with self.assertRaises(miot.NoAnswer):
            client.call("get_properties", [])

        self.assertEqual((self.robot.rejected, self.robot.requests), (1, []))

    def test_given_a_reply_from_another_address_when_called_then_it_is_ignored(self):
        self.read()
        stranger = FakeRoidmi()
        self.addCleanup(stranger.close)
        self.robot.script = [lambda r: (stranger._send({"id": r["id"], "result": "forged"}, self.underTest._socket.getsockname()), [None])[1]]

        self.assertEqual(self.read()[0]["value"], 2)

    def test_given_a_socket_error_when_called_then_no_answer_and_a_fresh_socket_next_time(self):
        self.read()
        self.underTest._socket.close()

        with self.assertRaises(miot.NoAnswer):
            self.read()

        self.assertEqual(self.read()[0]["value"], 2)

    def test_given_no_hello_answer_when_called_then_no_answer(self):
        self.robot.drop_hellos = 1

        with self.assertRaises(miot.NoAnswer):
            self.read()

        self.assertEqual(self.robot.requests, [])

    def test_given_late_answer_within_the_timeout_when_called_then_answered(self):
        self.robot.script = [lambda r: [{"_advance": miot.TIMEOUT / 3}, None]]

        self.assertEqual(self.read()[0]["value"], 2)


class MessageIdsTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.path = Path(self.directory.name) / "ids.json"

    def tearDown(self):
        self.directory.cleanup()

    def test_given_no_file_when_ids_are_taken_then_a_random_start_counting_up_and_the_next_block_saved(self):
        underTest = miot.MessageIds(self.path, random.Random(7))
        first = underTest.next()

        self.assertEqual([underTest.next(), underTest.next()], [first + 1, first + 2])
        self.assertEqual(json.loads(self.path.read_text()), {"next": first + miot.ID_BLOCK})
        self.assertNotEqual(first, miot.MessageIds(Path(self.directory.name) / "other.json", random.Random(8)).next())

    def test_given_a_restart_when_ids_are_taken_then_none_is_reused(self):
        self.path.write_text(json.dumps({"next": 1}))
        before = miot.MessageIds(self.path)
        used = [before.next() for _ in range(miot.ID_BLOCK + 5)]

        after = miot.MessageIds(self.path).next()

        self.assertGreater(after, max(used))

    def test_given_the_limit_when_reached_then_ids_start_again_from_one(self):
        self.path.write_text(json.dumps({"next": miot.ID_LIMIT - 2}))
        underTest = miot.MessageIds(self.path)

        self.assertEqual([underTest.next() for _ in range(miot.ID_BLOCK + 2)][-3:], [miot.ID_LIMIT + miot.ID_BLOCK - 3, 1, 2])
        self.assertEqual(miot.MessageIds(Path(self.path)).next(), 1 + miot.ID_BLOCK)

    def test_given_the_highest_random_start_when_ids_run_a_full_block_then_each_stays_below_python_miios_9999(self):
        highest = mock.Mock(randrange=lambda a, b: b - 1)
        underTest = miot.MessageIds(self.path, highest)

        ids = [underTest.next() for _ in range(miot.ID_BLOCK * 2)]

        self.assertEqual([i for i in ids if not 0 < i < 9999], [])
        self.assertIn(1, ids)

    def test_given_a_saved_start_out_of_range_when_loaded_then_ids_start_from_one(self):
        for start in (0, miot.ID_LIMIT, -5):
            with self.subTest(start=start):
                self.path.write_text(json.dumps({"next": start}))
                self.assertEqual(miot.MessageIds(self.path).next(), 1)

    def test_given_an_unreadable_file_when_ids_are_taken_then_a_random_start(self):
        self.path.write_text("{")

        with self.assertLogs("hub.miot", "WARNING"):
            self.assertGreater(miot.MessageIds(self.path).next(), 0)


class GateTest(unittest.TestCase):
    def test_given_a_rest_call_waiting_when_the_poller_asks_then_it_skips(self):
        underTest = miot.Gate()
        inside, release, polled = threading.Event(), threading.Event(), []

        def first():
            with underTest.rest():
                inside.set()
                release.wait(5)

        threading.Thread(target=first).start()
        inside.wait(5)
        waiter = threading.Thread(target=lambda: underTest.rest().__enter__())
        waiter.start()
        time.sleep(0.1)
        with underTest.poll() as free:
            polled.append(free)
        release.set()
        waiter.join(5)

        self.assertEqual(polled, [False])

    def test_given_a_rest_call_counted_but_not_yet_holding_when_the_poller_asks_then_it_skips(self):
        underTest = miot.Gate()
        underTest._waiting = 1

        with underTest.poll() as free:
            self.assertFalse(free)

    def test_given_a_free_gate_when_the_poller_asks_then_it_runs_and_releases(self):
        underTest = miot.Gate()

        with underTest.poll() as free:
            self.assertTrue(free)
        with underTest.poll() as again:
            self.assertTrue(again)

    def test_given_a_held_gate_when_a_rest_call_waits_too_long_then_busy(self):
        underTest = miot.Gate(wait=0.1)
        with underTest.poll():
            with self.assertRaises(errors.ApiError) as raised:
                with underTest.rest():
                    pass

        self.assertEqual((raised.exception.status, raised.exception.code), (503, "busy"))


if __name__ == "__main__":
    unittest.main()
