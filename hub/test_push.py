import json
import unittest
from pathlib import Path

import push

CONTRACT = Path(__file__).resolve().parent.parent / "contract" / "push"


def fixture(name):
    return json.loads((CONTRACT / f"{name}.json").read_text())


class PushContractTest(unittest.TestCase):
    def test_given_a_finished_job_when_built_then_matches_the_contract(self):
        self.assertEqual(push.finished("did-1", "1700000000", 42, 2460, 1766316000), fixture("finished"))

    def test_given_an_error_when_built_then_matches_the_contract(self):
        self.assertEqual(push.error("did-1", "1700000000", 105, 1766316000), fixture("error"))

    def test_given_a_resume_when_built_then_matches_the_contract(self):
        self.assertEqual(push.resumed("did-1", "1700000000", 105, 1, 2, 1766316300), fixture("resumed"))

    def test_given_a_give_up_when_built_then_matches_the_contract(self):
        self.assertEqual(push.gave_up("did-1", "1700000000", 105, 2, 1766316900), fixture("gave_up"))

    def test_given_a_resume_skipped_for_battery_when_built_then_matches_the_contract(self):
        self.assertEqual(push.low_battery("did-1", "1700000000", 105, 14, 1766316300), fixture("low_battery"))

    def test_given_a_robot_no_longer_cleaning_when_built_then_matches_the_contract(self):
        self.assertEqual(push.not_resumed("did-1", "1700000000", 105, 1766316300), fixture("not_resumed"))

    def test_given_a_robot_sent_back_to_the_dock_when_built_then_matches_the_contract(self):
        self.assertEqual(push.docking("did-1", "1700000000", 102, 1, 2, 1766316300), fixture("docking"))

    def test_given_every_fixture_when_read_then_each_is_a_built_message(self):
        self.assertEqual(
            sorted(path.stem for path in CONTRACT.glob("*.json")),
            ["docking", "error", "error_alert", "finished", "gave_up", "low_battery", "not_resumed", "reachable", "resumed", "unreachable"],
        )

    def test_given_a_robot_answering_again_after_its_clean_ended_out_of_sight_when_built_then_matches_the_contract(self):
        self.assertEqual(push.reachable("did-1", "1700000000", True, 1766316900), fixture("reachable"))

    def test_given_an_unreachable_robot_with_its_alert_when_built_then_matches_the_contract(self):
        self.assertEqual(push.with_alert(push.unreachable("did-1", "1700000000", 1766316000, 1766316600), "alert-1"), fixture("unreachable"))

    def test_given_an_unreachable_robot_last_heard_at_no_known_time_when_built_then_it_has_no_last_seen(self):
        data = push.unreachable("did-1", "1700000000", None, 1766316600)["message"]["data"]

        self.assertEqual(data, {"type": "unreachable", "job": "1700000000", "at": "1766316600", "robot": "did-1"})

    def test_given_an_error_with_its_alert_when_built_then_matches_the_contract(self):
        self.assertEqual(push.with_alert(push.error("did-1", "1700000000", 105, 1766316000), "alert-1"), fixture("error_alert"))

    def test_given_any_message_when_built_then_every_data_value_is_a_string(self):
        for value in push.finished("r", "j", 1, 2, 3)["message"]["data"].values():
            self.assertIsInstance(value, str)


if __name__ == "__main__":
    unittest.main()
