#!/usr/bin/env python3
"""Host tests for the parts of the Waydroid launcher that talk to the user:
why the download could not be worked out (waydroid-luneos-download.sh), and the
notification entry while Android starts (waydroid-luneos-app.sh).

    python3 -I tests/test_waydroid_launcher.py
"""

import json
import os
import re
import shutil
import subprocess
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
FILES = os.path.join(HERE, "..", "waydroid")

FAKE_LUNA = r'''#!/usr/bin/env python3
import json, os, sys
args = [a for a in sys.argv[1:] if a not in ("-n", "1")]
with open(os.environ["FAKE_CALLS"], "a") as f:
    f.write(json.dumps({"uri": args[0], "payload": json.loads(args[1])}) + "\n")
online = os.environ.get("FAKE_ONLINE", "true")
print('{"returnValue":true,"isInternetConnectionAvailable":%s}' % online)
'''


class Case(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="waydroid-launcher-test.")
        self.addCleanup(shutil.rmtree, self.tmp)
        self.calls_file = os.path.join(self.tmp, "calls")
        with open(os.path.join(self.tmp, "luna-send"), "w") as f:
            f.write(FAKE_LUNA)
        os.chmod(os.path.join(self.tmp, "luna-send"), 0o755)

    def sh(self, script, **env):
        r = subprocess.run(["sh", "-c", "log() { echo \"$*\"; }\n. \"$FILES/waydroid-luneos-download.sh\"\n" + script],
                           env=dict(os.environ, PATH=self.tmp + ":" + os.environ["PATH"], FILES=FILES,
                                    WAYDROID_RUN=self.tmp, FAKE_CALLS=self.calls_file, **env),
                           capture_output=True, text=True, timeout=30, check=False)
        self.assertEqual(r.stderr, "")
        return r.stdout

    def calls(self):
        if not os.path.exists(self.calls_file):
            return []
        with open(self.calls_file) as f:
            return [json.loads(l) for l in f]


class PlanErrorTest(Case):
    def message(self, output, **env):
        with open(os.path.join(self.tmp, "plan.log"), "w") as f:
            f.write(output)
        return self.sh('_wd_plan_message "$(_wd_plan_error "$WAYDROID_RUN/plan.log")"', **env).strip()

    MISSING = ("[12:00:01] some progress\n"
               "[12:00:02] ERROR: Failed to get vendor OTA channel: https://ota.example/waydroid_arm64/HALIUM_12L.json\n"
               "[12:00:02] See also: <https://github.com/waydroid>\n"
               "Run 'waydroid log' for details.\n")

    def test_a_missing_channel_is_not_the_connection(self):
        m = self.message(self.MISSING)
        self.assertIn("HALIUM_12L.json", m)
        self.assertNotIn("internet", m)
        self.assertNotIn("https:", m)

    def test_the_status_code_is_left_out(self):
        m = self.message("ValueError: Failed to get system OTA channel: https://o/VANILLA.json, error: 404\n")
        self.assertIn("(VANILLA.json)", m)

    def test_offline_is_told_to_connect(self):
        self.assertIn("Connect to the internet", self.message(self.MISSING, FAKE_ONLINE="false"))

    def test_another_error_is_shown_as_it_is(self):
        self.assertIn("No space left on device", self.message("[1] ERROR: [Errno 28] No space left on device\n"))

    def test_no_reason(self):
        self.assertEqual(self.message("nothing of use\n"), "Waydroid couldn't check the Android download. Try again.")


class BootRowTest(Case):
    def script(self, body, delay):
        with open(os.path.join(FILES, "waydroid-luneos-app.sh")) as f:
            app = f.read()
        part = re.search(r"^BOOT_ROW=.*?(?=^uptime_s)", app, re.S | re.M).group(0)
        part = re.sub(r"^BOOT_ROW_DELAY=.*$", "BOOT_ROW_DELAY=%s" % delay, part, flags=re.M)
        return self.sh(part + body)

    def state(self):
        with open(os.path.join(self.tmp, "boot.json")) as f:
            return json.load(f)

    def test_a_slow_start_gets_an_entry_that_ends(self):
        out = self.script('boot_row_start; sleep 2; cat "$BOOT_ROW"; echo; boot_row_end', 0)
        st = json.loads(out)
        self.assertEqual((st["state"], st["percent"]), ("active", -1))
        self.assertIsInstance(st["pid"], int)
        launch = self.calls()[0]["payload"]
        self.assertEqual(launch["id"], "org.webosports.app.progress")
        self.assertEqual(launch["params"]["state"], os.path.join(self.tmp, "boot.json"))
        self.assertEqual(self.state()["state"], "done")

    def test_a_quick_start_gets_none(self):
        self.script("boot_row_start; sleep 1; boot_row_end", 5)
        self.assertEqual(self.calls(), [])
        self.assertFalse(os.path.exists(os.path.join(self.tmp, "boot.json")))

    def test_another_launch_keeps_its_entry(self):
        with open(os.path.join(self.tmp, "boot.json"), "w") as f:
            json.dump({"state": "active", "pid": 1}, f)
        self.script("boot_row_start; boot_row_end", 5)
        self.assertEqual(self.state()["state"], "active")


if __name__ == "__main__":
    unittest.main(verbosity=1)
