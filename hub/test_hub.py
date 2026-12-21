import io
import os
import re
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import hub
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


class ScriptTest(unittest.TestCase):
    def test_given_the_hubs_modules_when_packed_then_the_config_map_carries_each(self):
        here = Path(__file__).resolve().parent
        modules = {p.name for p in here.glob("*.py") if not p.name.startswith("test_") and not p.name.endswith("_fake.py")}
        listed = set(re.findall(r"^\s+- (\S+\.py)$", (here / "kustomization.yaml").read_text(), re.MULTILINE))

        self.assertEqual(listed, modules)


if __name__ == "__main__":
    unittest.main()
