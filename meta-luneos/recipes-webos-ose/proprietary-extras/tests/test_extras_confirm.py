#!/usr/bin/env python3
"""Host tests for the extras-confirm coordinator (files/extras-confirm).

luna-send is replaced by a script on PATH: the fake keeps the system
preferences in a JSON file, records every call, and answers getStatus from
$FAKE_CONN (wifi, mobile or none), so a test can see the one prompt, the Wi-Fi
auto-confirm, and which preferences each would set.

    python3 -I tests/test_extras_confirm.py
"""

import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
SCRIPT = os.path.join(HERE, "..", "files", "extras-confirm")
ARCH = os.uname().machine

FAKE_LUNA = r'''#!/usr/bin/env python3
import json, os, sys
prefs_file, calls_file = os.environ["FAKE_PREFS"], os.environ["FAKE_CALLS"]
conn = os.environ.get("FAKE_CONN", "none")
args = [a for a in sys.argv[1:] if a not in ("-n", "1", "-f")]
uri, payload = args[0], json.loads(args[1]) if len(args) > 1 else {}
with open(calls_file, "a") as f:
    f.write(json.dumps({"uri": uri, "payload": payload}) + "\n")
prefs = json.load(open(prefs_file)) if os.path.exists(prefs_file) else {}
if uri.endswith("/getPreferences"):
    print(json.dumps({k: prefs[k] for k in payload.get("keys", []) if k in prefs} | {"returnValue": True}))
elif uri.endswith("/setPreferences"):
    prefs.update(payload)
    json.dump(prefs, open(prefs_file, "w"))
    print('{"returnValue": true}')
elif uri.endswith("/createAlert"):
    print('{"returnValue": true, "alertId": "a1"}')
elif uri.endswith("/closeAlert"):
    print('{"returnValue": true}')
elif uri.endswith("/getStatus"):
    if conn == "wifi":
        print('{"returnValue": true, "wifi": {"state": "connected"}}')
    elif conn == "mobile":
        print('{"returnValue": true, "wan": {"connected": true}, "wifi": {"state": "disconnected"}}')
    else:
        print('{"returnValue": true}')
else:
    print('{"returnValue": true}')
'''


class ConfirmCase(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="extras-confirm-test.")
        self.addCleanup(shutil.rmtree, self.tmp)
        self.bin = self.p("bin")
        self.conf_dir = self.p("conf.d")
        os.makedirs(self.bin)
        os.makedirs(self.conf_dir)
        self.prefs_file = self.p("prefs.json")
        self.calls_file = self.p("calls.jsonl")
        luna = os.path.join(self.bin, "luna-send")
        with open(luna, "w") as f:
            f.write(FAKE_LUNA)
        os.chmod(luna, 0o755)

    def p(self, *parts):
        return os.path.join(self.tmp, *parts)

    def descriptor(self, key, title, enable, confirm, size_mb=None, archs=None):
        lines = [f"TITLE='{title}'", f"ENABLE_PREF='{enable}'", f"CONFIRM_PREF='{confirm}'"]
        if size_mb is not None:
            lines.append(f"SIZE_MB='{size_mb}'")
        if archs is not None:
            lines.append(f"ARCHS='{archs}'")
        with open(os.path.join(self.conf_dir, key + ".conf"), "w") as f:
            f.write("\n".join(lines) + "\n")

    def prefs(self, **kw):
        cur = json.load(open(self.prefs_file)) if os.path.exists(self.prefs_file) else {}
        cur.update(kw)
        json.dump(cur, open(self.prefs_file, "w"))

    def invoke(self, conn="none"):
        env = dict(os.environ)
        env["PATH"] = self.bin + os.pathsep + env["PATH"]
        env["FAKE_PREFS"] = self.prefs_file
        env["FAKE_CALLS"] = self.calls_file
        env["FAKE_CONN"] = conn
        env["EXTRAS_CONF_DIR"] = self.conf_dir
        env["EXTRAS_RUN"] = self.p("run")
        subprocess.run(["sh", SCRIPT], env=env, check=True,
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        if not os.path.exists(self.calls_file):
            return []
        return [json.loads(line) for line in open(self.calls_file) if line.strip()]

    @staticmethod
    def methods(calls):
        return [c["uri"].rsplit("/", 1)[-1] for c in calls]

    def saved(self):
        return json.load(open(self.prefs_file)) if os.path.exists(self.prefs_file) else {}

    def alerts(self, calls):
        return [c for c in calls if c["uri"].endswith("/createAlert")]

    def sets(self, calls):
        return [c for c in calls if c["uri"].endswith("/setPreferences")]

    # --- the three everyday extras -------------------------------------------
    def three(self):
        self.descriptor("widevine", "Streaming DRM (Widevine)",
                        "enableWidevineCdm", "widevineDownloadConfirmed", 140, ARCH)
        self.descriptor("mojo", "Classic webOS apps",
                        "enableLegacyMojo", "mojoDownloadConfirmed", 20)
        self.descriptor("pdk", "Legacy webOS games",
                        "enableLegacyPdk", "pdkDownloadConfirmed")

    def test_nothing_opted_in_asks_nothing(self):
        self.three()
        self.prefs(returnValue=True)
        calls = self.invoke("mobile")
        self.assertEqual(self.alerts(calls), [])
        self.assertEqual(self.sets(calls), [])

    def test_wifi_confirms_without_asking(self):
        self.three()
        self.prefs(enableWidevineCdm=True, enableLegacyMojo=True)
        calls = self.invoke("wifi")
        self.assertEqual(self.alerts(calls), [], "it asked on Wi-Fi")
        sets = self.sets(calls)
        self.assertEqual(len(sets), 1, "it did not confirm in one call")
        self.assertEqual(sets[0]["payload"],
                         {"widevineDownloadConfirmed": True, "mojoDownloadConfirmed": True})

    def test_mobile_asks_once_for_all(self):
        self.three()
        self.prefs(enableWidevineCdm=True, enableLegacyMojo=True, enableLegacyPdk=True)
        calls = self.invoke("mobile")
        self.assertEqual(self.sets(calls), [], "mobile set a preference without asking")
        alert = self.alerts(calls)
        self.assertEqual(len(alert), 1, "not exactly one prompt")
        buttons = alert[0]["payload"]["buttons"]
        self.assertEqual(buttons[0]["params"],
                         {"widevineDownloadConfirmed": True,
                          "mojoDownloadConfirmed": True,
                          "pdkDownloadConfirmed": True})
        self.assertEqual(buttons[1]["params"],
                         {"enableWidevineCdm": False,
                          "enableLegacyMojo": False,
                          "enableLegacyPdk": False})
        msg = alert[0]["payload"]["message"]
        self.assertIn("Streaming DRM (Widevine)", msg)
        self.assertIn("Classic webOS apps", msg)
        self.assertIn("Legacy webOS games", msg)
        self.assertIn("mobile data", msg)
        # Each extra's own size where known; the PDK runtime has none, so there
        # is no (wrong) grand total.
        self.assertIn("about 140 MB", msg)
        self.assertIn("about 20 MB", msg)
        self.assertNotIn("160 MB", msg)

    def test_already_confirmed_is_not_pending(self):
        self.three()
        self.prefs(enableWidevineCdm=True, widevineDownloadConfirmed=True)
        calls = self.invoke("mobile")
        self.assertEqual(self.alerts(calls), [])
        self.assertEqual(self.sets(calls), [])

    def test_only_the_unconfirmed_are_offered(self):
        self.three()
        self.prefs(enableWidevineCdm=True, widevineDownloadConfirmed=True,
                   enableLegacyMojo=True)
        calls = self.invoke("mobile")
        alert = self.alerts(calls)
        self.assertEqual(len(alert), 1)
        self.assertEqual(alert[0]["payload"]["buttons"][0]["params"],
                         {"mojoDownloadConfirmed": True})

    def test_offline_waits(self):
        self.three()
        self.prefs(enableWidevineCdm=True)
        calls = self.invoke("none")
        self.assertEqual(self.alerts(calls), [])
        self.assertEqual(self.sets(calls), [])

    def test_arch_mismatch_is_skipped(self):
        # Widevine is arm64 only; on another arch it is not offered.
        self.descriptor("widevine", "Streaming DRM (Widevine)",
                        "enableWidevineCdm", "widevineDownloadConfirmed", 140,
                        "some-other-arch")
        self.prefs(enableWidevineCdm=True)
        calls = self.invoke("wifi")
        self.assertEqual(self.alerts(calls), [])
        self.assertEqual(self.sets(calls), [])

    def test_a_choice_withdrawn_takes_the_prompt_down(self):
        # A prompt was up; the owner cleared every opt-in: nothing pending now,
        # so the stale alert is closed.
        self.three()
        os.makedirs(self.p("run"))
        with open(self.p("run", "alert"), "w") as f:
            f.write("a1")
        self.prefs(returnValue=True)
        calls = self.invoke("mobile")
        self.assertIn("closeAlert", self.methods(calls))
        self.assertEqual(self.alerts(calls), [])


if __name__ == "__main__":
    unittest.main()
