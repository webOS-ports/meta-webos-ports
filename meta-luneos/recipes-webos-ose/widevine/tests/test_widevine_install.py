#!/usr/bin/env python3
"""Host tests for files/widevine-install, the on-device installer.

luna-send, curl and uname are replaced by scripts on PATH: the fake luna-send
keeps the system preferences in a JSON file and records every call, the fake
curl copies a package made here, or fails. No network, no device, no CDM.

    python3 -I tests/test_widevine_install.py
"""

import io
import json
import os
import shutil
import subprocess
import tarfile
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
INSTALLER = os.path.join(HERE, "..", "files", "widevine-install")

FAKE_LUNA = r'''#!/usr/bin/env python3
import json, os, sys
args = [a for a in sys.argv[1:] if a not in ("-n", "1", "-f")]
uri, payload = args[0], json.loads(args[1]) if len(args) > 1 else {}
with open(os.environ["FAKE_CALLS"], "a") as f:
    f.write(json.dumps({"uri": uri, "payload": payload}) + "\n")
if uri.endswith("/getPreferences"):
    print(open(os.environ["FAKE_PREFS"]).read())
elif uri.endswith("/getStatus"):
    print(os.environ["FAKE_NET"])
else:
    print('{"returnValue": true}')
'''

FAKE_CURL = r'''#!/bin/sh
[ -n "$FAKE_DEB" ] || exit 6
case "$*" in *-fsSIL*) echo "Content-Length: $(wc -c < "$FAKE_DEB")"; exit 0 ;; esac
while [ $# -gt 0 ]; do [ "$1" = -o ] && cp "$FAKE_DEB" "$2"; shift; done
'''


class Case(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="widevine-install-test.")
        self.addCleanup(shutil.rmtree, self.tmp)
        os.makedirs(self.p("bin"))
        for name, text in (("luna-send", FAKE_LUNA), ("curl", FAKE_CURL), ("uname", "#!/bin/sh\necho aarch64\n")):
            with open(self.p("bin", name), "w") as f:
                f.write(text)
            os.chmod(self.p("bin", name), 0o755)
        cdm = "./opt/google/chrome/WidevineCdm/"
        with tarfile.open(self.p("data.tar.xz"), "w:xz") as tf:
            for name, data in (("_platform_specific/linux_arm64/libwidevinecdm.so", b"cdm"),
                               ("manifest.json", b'{"version": "1.2.3"}')):
                ti = tarfile.TarInfo(cdm + name)
                ti.size = len(data)
                tf.addfile(ti, io.BytesIO(data))
        subprocess.run(["ar", "rc", "chrome.deb", "data.tar.xz"], cwd=self.tmp, check=True)
        self.deb = self.p("chrome.deb")

    def p(self, *a):
        return os.path.join(self.tmp, *a)

    def prefs(self, **kw):
        with open(self.p("prefs.json"), "w") as f:
            json.dump(kw, f)

    def run_installer(self):
        if os.path.exists(self.p("calls")):
            os.unlink(self.p("calls"))
        with open(INSTALLER) as f:
            text = f.read()
        # /run is root's; everything else can be told where to go.
        self.assertIn('RUN="/run/widevine-install"', text)
        with open(self.p("installer"), "w") as f:
            f.write(text.replace('RUN="/run/widevine-install"', 'RUN="%s"' % self.p("run")))
        env = dict(os.environ, PATH=self.p("bin") + ":" + os.environ["PATH"], TMPDIR=self.tmp,
                   WIDEVINE_DIR=self.p("WidevineCdm"), FAKE_PREFS=self.p("prefs.json"),
                   FAKE_CALLS=self.p("calls"), FAKE_DEB=self.deb)
        env.setdefault("FAKE_NET", json.dumps(self.WIFI))
        r = subprocess.run(["sh", self.p("installer")], env=env, capture_output=True, text=True, timeout=60,
                           check=False)
        calls = []
        if os.path.exists(self.p("calls")):
            with open(self.p("calls")) as f:
                calls = [json.loads(l) for l in f]
        return r, calls

    @staticmethod
    def methods(calls):
        return [c["uri"].rsplit("/", 1)[-1] for c in calls]

    @staticmethod
    def toasts(calls):
        return [c["payload"]["message"] for c in calls if c["uri"].endswith("/createToast")]

    def test_not_opted_in(self):
        self.prefs()
        r, calls = self.run_installer()
        self.assertEqual(r.returncode, 0)
        self.assertEqual(self.toasts(calls), [])

    def test_waits_for_the_shared_confirmation(self):
        self.prefs(enableWidevineCdm=True)
        r, _ = self.run_installer()
        self.assertEqual(r.returncode, 0)
        self.assertIn("waiting", r.stdout)

    def test_installs_then_nothing_to_do(self):
        self.prefs(enableWidevineCdm=True, widevineDownloadConfirmed=True)
        self.deb = self.p("chrome.deb")
        r, _ = self.run_installer()
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertIn("CDM 1.2.3", r.stdout)
        self.assertIn("already installed", self.run_installer()[0].stdout)

    # --- retries: exit status 75 has the unit run it again later
    def retry_file(self):
        with open(self.p("run/retry")) as f:
            return f.read().split()

    def with_net(self, net):
        os.environ["FAKE_NET"] = json.dumps(net)
        self.addCleanup(os.environ.pop, "FAKE_NET", None)

    WIFI = {"isInternetConnectionAvailable": True, "wifi": {"state": "connected"}, "wan": {"connected": True}}
    MOBILE = {"isInternetConnectionAvailable": True, "wifi": {"state": "disconnected"}, "wan": {"connected": True}}
    OFFLINE = {"isInternetConnectionAvailable": False, "wifi": {"state": "disconnected"}, "wan": {"connected": False}}

    def test_a_dropped_download_is_tried_again(self):
        self.prefs(enableWidevineCdm=True, widevineDownloadConfirmed=True)
        self.with_net(self.WIFI)
        self.deb = ""
        r, calls = self.run_installer()
        self.assertEqual(r.returncode, 75, r.stdout + r.stderr)
        self.assertEqual(len(self.toasts(calls)), 1)
        self.assertEqual(self.retry_file(), ["1", "wifi"])
        r, calls = self.run_installer()
        self.assertEqual(r.returncode, 75)
        self.assertEqual(self.toasts(calls), [], "one toast, not one per try")
        self.deb = self.p("chrome.deb")
        r, calls = self.run_installer()
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual(len(self.toasts(calls)), 1)
        self.assertFalse(os.path.exists(self.p("run/retry")))

    def test_a_retry_does_not_move_to_mobile_data(self):
        self.prefs(enableWidevineCdm=True, widevineDownloadConfirmed=True)
        self.with_net(self.WIFI)
        self.deb = ""
        self.assertEqual(self.run_installer()[0].returncode, 75)
        self.deb = self.p("chrome.deb")
        self.with_net(self.MOBILE)
        r, calls = self.run_installer()
        self.assertEqual(r.returncode, 75)
        self.assertNotIn("launch", self.methods(calls))
        self.assertIn("waiting for Wi-Fi", r.stdout)
        self.with_net(self.WIFI)
        self.assertEqual(self.run_installer()[0].returncode, 0)

    def test_a_retry_on_mobile_data_that_was_agreed_to(self):
        self.prefs(enableWidevineCdm=True, widevineDownloadConfirmed=True)
        self.with_net(self.MOBILE)
        self.deb = ""
        self.assertEqual(self.run_installer()[0].returncode, 75)
        self.deb = self.p("chrome.deb")
        self.assertEqual(self.run_installer()[0].returncode, 0)

    def test_offline_waits_in_silence(self):
        self.prefs(enableWidevineCdm=True, widevineDownloadConfirmed=True)
        self.with_net(self.OFFLINE)
        for _ in range(3):
            r, calls = self.run_installer()
            self.assertEqual(r.returncode, 75)
            self.assertEqual(self.toasts(calls), [])
            self.assertNotIn("launch", self.methods(calls))
        self.assertEqual(self.retry_file()[0], "0", "being offline is not a failed try")
        self.with_net(self.WIFI)
        self.assertEqual(self.run_installer()[0].returncode, 0)

    def test_gives_up_in_the_end(self):
        self.prefs(enableWidevineCdm=True, widevineDownloadConfirmed=True)
        self.with_net(self.WIFI)
        self.deb = ""
        os.makedirs(self.p("run"))
        with open(self.p("run/retry"), "w") as f:
            f.write("9 wifi\n")
        self.assertEqual(self.run_installer()[0].returncode, 1)
        self.assertFalse(os.path.exists(self.p("run/retry")))


if __name__ == "__main__":
    unittest.main(verbosity=1)
