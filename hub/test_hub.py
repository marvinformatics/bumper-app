import io
import json
import os
import re
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import hub
import push
from phones import Phones


class BreakGlassTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.environment = mock.patch.dict(os.environ, {"STATE_DIR": self.directory.name})
        self.environment.start()
        self.phones = Phones(self.directory.name)

    def tearDown(self):
        self.environment.stop()
        self.directory.cleanup()

    def run_hub(self, *args):
        out = io.StringIO()
        return hub.main(list(args), out=out), out.getvalue()

    def test_given_paired_phones_when_listed_then_shows_ids_names_and_last_use(self):
        phone_id, _ = self.phones.pair("Phone 1")

        code, out = self.run_hub("phones")

        self.assertEqual(code, 0)
        self.assertEqual(out, f"{phone_id}  Phone 1  last used never\n")

    def test_given_a_phone_when_revoked_by_id_then_its_token_stops(self):
        phone_id, token = self.phones.pair("Phone 1")

        self.assertEqual(self.run_hub("revoke", phone_id), (0, "revoked\n"))
        self.assertIsNone(Phones(self.directory.name).check(token))

    def test_given_phones_when_all_are_revoked_then_none_is_left(self):
        self.phones.pair("Phone 1")
        self.phones.pair("Phone 2")

        self.assertEqual(self.run_hub("revoke", "all"), (0, "revoked\n"))
        self.assertEqual(self.phones.listed(), [])

    def test_given_an_unknown_phone_when_revoked_then_fails(self):
        self.assertEqual(self.run_hub("revoke", "nope"), (1, "no such phone\n"))

    def test_given_no_or_a_wrong_command_when_run_then_shows_the_usage(self):
        for args in ((), ("revoke",), ("pair", "x")):
            with self.subTest(args=args):
                code, out = self.run_hub(*args)
                self.assertEqual(code, 2)
                self.assertIn("usage:", out)


class FakeRoidmi:
    id = "roidmi-1"

    def positions(self):
        return {"map": None, "robot_mm": None, "dock_mm": [0, 0]}


class RunApiTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        environment = {"STATE_DIR": self.directory.name, "BUMPER_API": "http://bumper.test", "PUBLIC_URL": "https://hub.example.test"}
        self.patches = [
            mock.patch.dict(os.environ, environment),
            mock.patch.object(hub.watcher, "main"),
            mock.patch.object(hub, "start_roidmi", return_value=[FakeRoidmi()]),
            mock.patch.object(hub.public, "serve"),
        ]
        _, self.main, self.start_roidmi, self.serve = [p.start() for p in self.patches]
        self.sent = []
        hub.run_api()
        start = self.main.call_args.args[0]
        self.runner_send = start(mock.Mock(), mock.Mock(), self.sent.append)

    def tearDown(self):
        for p in reversed(self.patches):
            p.stop()
        self.directory.cleanup()

    def alerts(self):
        return json.loads((Path(self.directory.name) / "alerts.json").read_text())

    def test_given_a_roidmi_error_when_its_poller_sends_then_the_push_carries_an_alert_kept_without_a_position(self):
        roidmi_send = self.start_roidmi.call_args.args[1]

        roidmi_send(push.error("roidmi-1", 1700000000, 20, 1766316000))

        kept = self.alerts()
        self.assertEqual([self.sent[0]["message"]["data"]["alert"]], [a["id"] for a in kept])
        self.assertEqual((None, [0, 0]), (kept[0]["robot_mm"], kept[0]["dock_mm"]))

    def test_given_a_roidmi_finish_when_its_poller_sends_then_the_push_goes_out_plain(self):
        roidmi_send = self.start_roidmi.call_args.args[1]

        roidmi_send(push.finished("roidmi-1", 1700000000, 42, 2460, 1766316000))

        self.assertNotIn("alert", self.sent[0]["message"]["data"])
        self.assertFalse((Path(self.directory.name) / "alerts.json").exists())

    def test_given_an_alert_from_the_runner_when_read_through_the_api_then_the_snapshot_is_served(self):
        self.runner_send(push.gave_up("roidmi-1", 1700000000, 20, 2, 1766316000))
        api = self.serve.call_args.args[0]

        answer = api._alerts.get(self.sent[0]["message"]["data"]["alert"])

        self.assertEqual(("roidmi-1", "gave_up"), (answer["robot"], answer["type"]))


class AlertWhereTest(unittest.TestCase):
    def test_given_a_robot_with_its_own_alert_position_when_an_alert_is_taken_then_that_is_used(self):
        robot = mock.Mock()
        robot.alert_positions.return_value = {"robot_mm": None}
        underTest = hub.alert_where(lambda: {"roidmi-1": robot})

        self.assertEqual(underTest("roidmi-1"), {"robot_mm": None})
        robot.positions.assert_not_called()

    def test_given_a_robot_without_one_when_an_alert_is_taken_then_its_positions(self):
        underTest = hub.alert_where(lambda: {"roidmi-1": FakeRoidmi()})

        self.assertEqual(underTest("roidmi-1")["dock_mm"], [0, 0])


class ScriptTest(unittest.TestCase):
    def test_given_the_hubs_modules_when_packed_then_the_config_map_carries_each(self):
        here = Path(__file__).resolve().parent
        modules = {p.name for p in here.glob("*.py") if not p.name.startswith("test_") and not p.name.endswith("_fake.py")}
        listed = set(re.findall(r"^\s+- (\S+\.py)$", (here / "kustomization.yaml").read_text(), re.MULTILINE))

        self.assertEqual(listed, modules)


if __name__ == "__main__":
    unittest.main()
