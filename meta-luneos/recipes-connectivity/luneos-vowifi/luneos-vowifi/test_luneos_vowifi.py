#!/usr/bin/env python3
# Unit tests for luneos-vowifi's tunnel decisions, on the build host:
#     python3 -m unittest test_luneos_vowifi -v
# run from this directory. Not installed. gi is replaced by a stub, oFono,
# connman and swanctl by fakes, and time.monotonic by a clock the tests move.
import importlib.machinery
import importlib.util
import os
import sys
import tempfile
import types
import unittest
from unittest import mock

HERE = os.path.dirname(os.path.abspath(__file__))


def load_daemon():
    gi = types.ModuleType("gi")
    repo = types.ModuleType("gi.repository")
    repo.Gio = mock.MagicMock()
    repo.GLib = mock.MagicMock()
    repo.GLib.Error = type("GLibError", (Exception,), {})
    gi.repository = repo
    with mock.patch.dict(sys.modules, {"gi": gi, "gi.repository": repo}):
        loader = importlib.machinery.SourceFileLoader("luneos_vowifi", os.path.join(HERE, "luneos-vowifi"))
        spec = importlib.util.spec_from_loader("luneos_vowifi", loader)
        mod = importlib.util.module_from_spec(spec)
        loader.exec_module(mod)
    return mod


vw = load_daemon()

SIM = ("/ril_0", "001010123456789", "001", "01")
OTHER_SIM = ("/ril_0", "001010987654321", "001", "01")
WIFI = ("/net/connman/service/wifi_x", "wlan0", "192.168.1.2", "192.168.1.1")


class Proc:
    def __init__(self, rc=0, out=""):
        self.returncode, self.stdout, self.stderr = rc, out, ""


class Harness(unittest.TestCase):
    """A daemon whose tunnel is up for SIM over WIFI at t=1000."""

    def setUp(self):
        self.now = 1000.0
        self.sim, self.wifi = SIM, WIFI
        self.usim = True
        self.cmds = []
        self.logs = []
        self.wakes = []
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        patches = [
            mock.patch.object(vw, "RUN", self.tmp.name),
            mock.patch.object(vw, "PRIVATE", os.path.join(self.tmp.name, "charon")),
            mock.patch.object(vw, "SIMAKA_CONF", os.path.join(self.tmp.name, "charon", "simaka.conf")),
            mock.patch.object(vw, "HOLD", os.path.join(self.tmp.name, "hold")),
            mock.patch.object(vw, "HANDOVER", os.path.join(self.tmp.name, "handover")),
            mock.patch.object(vw, "PENDING", os.path.join(self.tmp.name, "pending")),
            mock.patch.object(vw, "MODEM", os.path.join(self.tmp.name, "modem")),
            mock.patch.object(vw, "RESTART", os.path.join(self.tmp.name, "restart")),
            mock.patch.object(vw, "ENV", os.path.join(self.tmp.name, "ims.env")),
            mock.patch.object(vw, "PROC_COMM", os.path.join(self.tmp.name, "proc-%d-comm")),
            mock.patch.object(vw.time, "monotonic", lambda: self.now),
            mock.patch.object(vw, "sim_state", lambda: self.sim),
            mock.patch.object(vw, "wifi_state", lambda: self.wifi),
            mock.patch.object(vw, "usim_ready", lambda path: self.usim),
            mock.patch.object(vw, "run", self.fake_run),
            mock.patch.object(vw, "resolve", lambda name: ["192.0.2.1"]),
            mock.patch.object(vw, "write_conf", lambda *a: None),
            mock.patch.object(vw, "log", self.logs.append),
            mock.patch.object(vw.VoWiFi, "forget_env", lambda s: self.cmds.append(("forget_env",))),
        ]
        for p in patches:
            p.start()
            self.addCleanup(p.stop)
        self.v = vw.VoWiFi()
        self.v.wake_in = self.wakes.append
        self.v.tick()
        self.assertIsNotNone(self.v.up_key, "tunnel did not come up: %s" % self.logs)
        self.cmds.clear()
        self.logs.clear()

    def fake_run(self, *cmd, quiet=False):
        self.cmds.append(cmd)
        if cmd[:2] == ("swanctl", "--list-sas"):
            return Proc(0, "ESTABLISHED INSTALLED")
        return Proc(0)

    def terminated(self):
        return any(c[:2] == ("swanctl", "--terminate") for c in self.cmds)

    def initiated(self):
        return any(c[:2] == ("swanctl", "--initiate") for c in self.cmds)


class SimGrace(Harness):
    def test_short_loss_keeps_the_tunnel(self):
        self.sim = None
        self.v.tick()
        self.now += 10
        self.v.tick()
        self.assertFalse(self.terminated())
        self.assertNotIn(("forget_env",), self.cmds)
        self.assertEqual(self.wakes, [vw.SIM_GRACE])
        self.sim = SIM
        self.now += 5
        self.v.tick()
        self.assertFalse(self.terminated())
        self.assertFalse(self.initiated(), "a kept tunnel must not be set up again")
        self.assertIn("SIM back, tunnel kept", self.logs)
        self.assertIsNone(self.v.sim_lost_at)

    def test_loss_past_the_grace_takes_it_down(self):
        self.sim = None
        self.v.tick()
        self.now += vw.SIM_GRACE - 1
        self.v.tick()
        self.assertFalse(self.terminated())
        self.now += 1
        self.v.tick()
        self.assertTrue(self.terminated())
        self.assertIsNone(self.v.up_key)
        self.assertIn("taking the ePDG tunnel down: no SIM", self.logs)

    def test_a_new_grace_after_the_sim_came_back(self):
        self.sim = None
        self.v.tick()
        self.now += vw.SIM_GRACE - 1
        self.sim = SIM
        self.v.tick()
        self.sim = None
        self.now += 1
        self.v.tick()
        self.now += vw.SIM_GRACE - 1
        self.v.tick()
        self.assertFalse(self.terminated(), "the second loss got the first loss's clock")

    def test_a_different_sim_takes_it_down_at_once(self):
        self.sim = None
        self.v.tick()
        self.sim = OTHER_SIM
        self.now += 3
        self.v.tick()
        self.assertTrue(self.terminated())
        self.assertIn("taking the ePDG tunnel down: SIM or Wi-Fi changed", self.logs)
        self.assertNotIn("SIM back, tunnel kept", self.logs)

    def test_wifi_loss_takes_it_down_at_once_even_in_a_grace(self):
        self.sim = None
        self.v.tick()
        self.wifi = None
        self.now += 1
        self.v.tick()
        self.assertTrue(self.terminated())
        self.assertIn(("swanctl", "--terminate", "--ike", vw.CONN, "--force"), self.cmds)
        self.assertIsNone(self.v.sim_lost_at)

    def test_no_tunnel_no_grace(self):
        self.v.down("test")
        self.cmds.clear()
        self.logs.clear()
        self.sim = None
        self.v.tick()
        self.assertIsNone(self.v.sim_lost_at)
        self.assertEqual(self.wakes, [])
        self.assertFalse(self.initiated())


class Hold(Harness):
    """luneos-imsd holds the tunnel down while IMS is registered over LTE."""

    def write(self, path, text):
        with open(path, "w") as f:
            f.write(text)

    def hold(self, pid=4242, comm="luneos-imsd\n"):
        Hold.write(self, vw.HOLD, "%d\n" % pid)
        if comm is not None:
            Hold.write(self, vw.PROC_COMM % pid, comm)

    def test_hold_takes_the_tunnel_down_and_keeps_it_down(self):
        self.hold()
        self.v.tick()
        self.assertTrue(self.terminated())
        self.assertIn(("forget_env",), self.cmds)
        self.assertIsNone(self.v.up_key)
        self.assertIn("taking the ePDG tunnel down: IMS goes over LTE", self.logs)
        self.cmds.clear()
        self.now += 3600
        self.v.tick()
        self.assertFalse(self.initiated())

    def test_up_again_once_released(self):
        self.hold()
        self.v.tick()
        os.remove(vw.HOLD)
        self.cmds.clear()
        self.now += vw.MIN_INTERVAL
        self.v.tick()
        self.assertTrue(self.initiated())
        self.assertIsNotNone(self.v.up_key)

    def test_up_again_seconds_after_the_last_tunnel(self):
        """IMS goes to LTE and back within a minute: no waiting out a minute"""
        # as Android's QNS (30 s hysteresis): longer kept IMS off Wi-Fi for
        # nothing; much shorter and the ePDG refused (Odido, 5 s apart)
        self.assertEqual(vw.MIN_INTERVAL, 30)
        # the harness's tunnel came up at t=1000
        self.now += vw.MIN_INTERVAL - 5
        self.hold()
        self.v.tick()
        self.assertTrue(self.terminated())
        os.remove(vw.HOLD)
        self.cmds.clear()
        self.wakes.clear()
        self.v.tick()
        # too soon after the last initiate: a wake for when it may go, once
        self.assertFalse(self.initiated())
        self.assertEqual(self.wakes, [5])
        self.v.tick()
        self.assertEqual(self.wakes, [5])
        self.now += 5
        self.v.tick()
        self.assertTrue(self.initiated())
        self.assertIsNotNone(self.v.up_key)

    def test_held_while_the_sim_is_missing(self):
        self.sim = None
        self.v.tick()
        self.assertIsNotNone(self.v.sim_lost_at)
        self.hold()
        self.now += 1
        self.v.tick()
        self.assertTrue(self.terminated(), "a hold must not wait out the SIM grace")
        self.assertIsNone(self.v.sim_lost_at)

    def test_no_imsd_running_is_no_hold(self):
        self.hold(comm=None)
        self.v.tick()
        self.assertFalse(self.terminated())
        self.assertIsNotNone(self.v.up_key)

    def test_another_process_with_that_pid_is_no_hold(self):
        self.hold(comm="sh\n")
        self.v.tick()
        self.assertFalse(self.terminated())

    def pending(self):
        return os.path.exists(vw.PENDING)

    def test_pending_while_held_with_wifi_and_sim(self):
        self.assertFalse(self.pending())
        self.hold()
        self.v.tick()
        self.assertTrue(self.pending())
        # released: gone at once, before the tunnel is tried again
        os.remove(vw.HOLD)
        self.v.tick()
        self.assertFalse(self.pending())

    def test_not_pending_without_wifi_or_sim(self):
        self.hold()
        self.v.tick()
        self.wifi = None
        self.v.tick()
        self.assertFalse(self.pending())
        self.wifi = WIFI
        self.sim = None
        self.v.tick()
        self.assertFalse(self.pending())

    def test_not_pending_in_a_back_off(self):
        self.hold()
        self.v.next_try = self.now + 100
        self.v.tick()
        self.assertFalse(self.pending())
        self.now += 100
        self.v.tick()
        self.assertTrue(self.pending())

    def test_stale_pending_removed(self):
        self.write(vw.PENDING, "")
        v = vw.VoWiFi()
        v.wake_in = self.wakes.append
        v.tick()
        self.assertFalse(self.pending())

    def test_garbage_is_no_hold(self):
        for text in ("", "\n", "imsd\n", "-\n"):
            self.write(vw.HOLD, text)
            self.assertFalse(vw.held(), repr(text))

    def test_no_file_is_no_hold(self):
        self.assertFalse(vw.held())


class Restart(Harness):
    """luneos-imsd got no answer over the tunnel: set up again, at once."""

    VIP = "10.11.252.8"

    def write(self, path, text):
        with open(path, "w") as f:
            f.write(text)

    def ask(self, pid=4242, comm="luneos-imsd\n", vip=VIP, env_vip=VIP):
        self.write(vw.RESTART, "%d\n%s\n" % (pid, vip))
        if comm is not None:
            self.write(vw.PROC_COMM % pid, comm)
        self.write(vw.ENV, "VOWIFI_REQID=1\nVOWIFI_VIP6_1=2001:db8::1\nVOWIFI_VIP4_1=%s\n" % env_vip)

    def test_restart_takes_it_down_then_up_after_the_wait(self):
        self.ask()
        self.now += 5          # well inside MIN_INTERVAL of the last initiate
        self.v.tick()
        self.assertTrue(self.terminated())
        self.assertFalse(self.initiated())
        self.assertIsNone(self.v.up_key)
        self.assertIn("taking the ePDG tunnel down: IMS gets no answer over it", self.logs)
        self.assertFalse(os.path.exists(vw.RESTART))
        self.assertEqual(self.wakes, [vw.RESTART_WAIT])
        # not before the wait
        self.cmds.clear()
        self.now += vw.RESTART_WAIT - 1
        self.v.tick()
        self.assertFalse(self.initiated())
        # then
        self.now += 1
        self.v.tick()
        self.assertTrue(self.initiated())
        self.assertIsNotNone(self.v.up_key)
        # done once: the next tick leaves the new tunnel be
        self.cmds.clear()
        self.now += 5
        self.v.tick()
        self.assertFalse(self.terminated())
        self.assertFalse(self.initiated())

    def restart_cycle(self):
        """Ask, tick down, return the wait; then up again after it."""
        self.wakes.clear()
        self.ask()
        self.v.tick()
        self.assertTrue(self.terminated())
        wait = self.wakes[-1]
        self.cmds.clear()
        self.now += wait
        self.v.tick()
        self.assertTrue(self.initiated())
        self.cmds.clear()
        return wait

    def test_restarts_in_a_row_back_off(self):
        waits = [self.restart_cycle() for _ in range(5)]
        self.assertEqual(waits, [30, 120, 480, 480, 480])
        # a while without: from the start again
        self.now += vw.RESTART_STREAK
        self.assertEqual(self.restart_cycle(), vw.RESTART_WAIT)

    def test_for_an_older_tunnel_is_dropped(self):
        self.ask(vip="10.11.252.7")
        self.v.tick()
        self.assertFalse(self.terminated())
        self.assertFalse(os.path.exists(vw.RESTART))

    def test_not_from_imsd_is_dropped(self):
        for comm in (None, "sh\n"):
            self.ask(comm=comm)       # None first: no such process yet
            self.v.tick()
            self.assertFalse(self.terminated(), comm)
            self.assertFalse(os.path.exists(vw.RESTART))

    def test_garbage_is_dropped(self):
        for text in ("", "\n", "4242\n", "x 10.11.252.8\n"):
            self.write(vw.RESTART, text)
            self.assertFalse(vw.restart_asked(), repr(text))
            self.assertFalse(os.path.exists(vw.RESTART))

    def test_no_env_no_restart(self):
        self.ask()
        os.remove(vw.ENV)
        self.assertFalse(vw.restart_asked())

    def test_held_wins(self):
        self.ask()
        self.write(vw.HOLD, "4242\n")
        self.v.tick()
        self.assertTrue(self.terminated())
        self.assertFalse(self.initiated())


class Modem(Harness):
    """Which modem's SIM the tunnel is for, for a phone with two."""

    def modem(self):
        with open(vw.MODEM) as f:
            return f.read()

    def test_named_once_the_sim_is_known(self):
        self.assertEqual(self.modem(), "/ril_0\n")
        self.assertEqual(os.stat(vw.MODEM).st_mode & 0o777, 0o644)
        self.assertFalse(os.path.exists(vw.MODEM + ".tmp"))

    def test_not_written_again_while_the_same(self):
        os.remove(vw.MODEM)
        self.v.tick()
        self.assertFalse(os.path.exists(vw.MODEM))

    def test_follows_the_sim_to_another_modem(self):
        self.sim = ("/ril_1",) + OTHER_SIM[1:]
        self.v.tick()
        self.assertEqual(self.modem(), "/ril_1\n")

    def test_named_while_held_and_without_wifi(self):
        self.sim = ("/ril_1",) + SIM[1:]
        Hold.hold(self)
        self.v.tick()
        self.assertEqual(self.modem(), "/ril_1\n")
        self.sim, self.wifi = SIM, None
        self.v.tick()
        self.assertEqual(self.modem(), "/ril_0\n")

    def test_kept_while_the_sim_is_missing(self):
        self.sim = None
        self.v.tick()
        self.now += vw.SIM_GRACE + 1
        self.v.tick()
        self.assertEqual(self.modem(), "/ril_0\n")

    def test_named_before_the_tunnel_is_asked_for(self):
        seen = []
        self.v.down("test")
        self.sim = ("/ril_1",) + SIM[1:]
        self.now += 3600
        with mock.patch.object(vw.VoWiFi, "initiate",
                               lambda s, *a, **k: (seen.append(self.modem()), (True, ""))[1]):
            self.v.tick()
        self.assertEqual(seen, ["/ril_1\n"])

    def test_a_failed_write_is_tried_again(self):
        self.sim = ("/ril_1",) + SIM[1:]
        with mock.patch.object(vw.os, "replace", mock.Mock(side_effect=OSError("full"))):
            self.v.tick()
        self.assertIn("modem: full", self.logs)
        self.assertEqual(self.modem(), "/ril_0\n")
        self.v.tick()
        self.assertEqual(self.modem(), "/ril_1\n")


class SimState(unittest.TestCase):
    def calls(self, modems, sims):
        def call(dest, path, iface, method, sig=None, args=None, timeout=10000):
            if method == "GetModems":
                return (modems,)
            return (sims[path],) if path in sims else None
        return mock.patch.object(vw, "call", call)

    SIMPROPS = {"Present": True, "SubscriberIdentity": SIM[1], "MobileCountryCode": "001",
                "MobileNetworkCode": "01"}

    def test_offline_powered_modem_counts(self):
        with self.calls([("/ril_0", {"Powered": True, "Online": False})], {"/ril_0": self.SIMPROPS}):
            self.assertEqual(vw.sim_state(), SIM)

    def test_unpowered_modem_does_not(self):
        with self.calls([("/ril_0", {"Powered": False, "Online": False})], {"/ril_0": self.SIMPROPS}):
            self.assertIsNone(vw.sim_state())

    def test_sim_without_imsi_does_not(self):
        props = dict(self.SIMPROPS, SubscriberIdentity="")
        with self.calls([("/ril_0", {"Powered": True, "Online": True})], {"/ril_0": props}):
            self.assertIsNone(vw.sim_state())

    def test_no_ofono(self):
        with mock.patch.object(vw, "call", lambda *a, **k: None):
            self.assertIsNone(vw.sim_state())

    TWO = [("/ril_1", {"Powered": True}), ("/ril_0", {"Powered": True})]

    def two(self, voice, sims=None):
        if sims is None:
            sims = {"/ril_0": self.SIMPROPS, "/ril_1": self.SIMPROPS}

        def call(dest, path, iface, method, sig=None, args=None, timeout=10000):
            if method == "GetModems":
                return (self.TWO,)
            if method == "GetAll":
                return voice
            return (sims[path],) if path in sims else None
        return mock.patch.object(vw, "call", call)

    def test_two_sims_the_first_by_path_not_as_listed(self):
        with self.two(None):
            self.assertEqual(vw.sim_state()[0], "/ril_0")

    def test_two_sims_the_voice_modem(self):
        with self.two((8, [], [], "auto", "auto", "/ril_0", "/ril_1")):
            self.assertEqual(vw.sim_state()[0], "/ril_1")

    def test_voice_modem_without_a_sim(self):
        with self.two((8, [], [], "auto", "auto", "/ril_0", "/ril_1"), {"/ril_0": self.SIMPROPS}):
            self.assertEqual(vw.sim_state()[0], "/ril_0")

    def test_no_voice_modem_named(self):
        for answer in ((8, [], [], "auto", "auto", "/ril_1", ""), (8, []), (8, [], [], "", "", "", 7)):
            with self.two(answer):
                self.assertEqual(vw.sim_state()[0], "/ril_0")


class UsimReady(unittest.TestCase):
    """usim_ready(): oFono's SimAuthentication lists a USIM ("Umts")."""

    def apps(self, reply):
        def call(dest, path, iface, method, sig=None, args=None, timeout=10000):
            self.assertEqual((path, iface, method),
                             ("/ril_0", "org.ofono.SimAuthentication", "GetApplications"))
            return reply
        return mock.patch.object(vw, "call", call)

    def test_usim_listed(self):
        with self.apps(({"/ril_0/A0000000871002": {"Type": "Umts", "Name": "USim"}},)):
            self.assertTrue(vw.usim_ready("/ril_0"))

    def test_only_an_isim(self):
        with self.apps(({"/ril_0/A0000000871004": {"Type": "Ims", "Name": "ISim"}},)):
            self.assertFalse(vw.usim_ready("/ril_0"))

    def test_no_applications(self):
        with self.apps(({},)):
            self.assertFalse(vw.usim_ready("/ril_0"))

    def test_no_interface_yet(self):
        with self.apps(None):
            self.assertFalse(vw.usim_ready("/ril_0"))


class WaitForUsim(Harness):
    """No attempt, and no back-off, until oFono can run AKA on the USIM."""

    def setUp(self):
        super().setUp()
        # the tunnel goes down; the next attempt would be due
        self.v.down("test")
        self.cmds.clear()
        self.logs.clear()
        self.now += vw.MIN_INTERVAL

    def test_no_attempt_while_the_usim_is_not_there(self):
        self.usim = False
        self.v.tick()
        self.assertFalse(self.initiated())
        self.assertEqual(self.v.backoff, vw.BACKOFF_MIN)
        self.assertIn("waiting for oFono's USIM application", self.logs)

    def test_logged_once(self):
        self.usim = False
        self.v.tick()
        self.now += 30
        self.v.tick()
        self.assertEqual(self.logs.count("waiting for oFono's USIM application"), 1)

    def test_attempt_at_once_when_it_comes(self):
        self.usim = False
        self.v.tick()
        self.usim = True
        self.now += 2
        self.v.tick()
        self.assertTrue(self.initiated())
        self.assertIsNotNone(self.v.up_key)


if __name__ == "__main__":
    unittest.main()


class ModemHolder(Harness):
    """ofonod (ext-slsi) holds the tunnel down like luneos-imsd."""

    def test_ofonod_holds(self):
        Hold.hold(self, comm="ofonod\n")
        self.v.tick()
        self.assertTrue(self.terminated())
        self.assertIsNone(self.v.up_key)


class ModemConf(unittest.TestCase):
    """The connection modem mode writes."""

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        for name, value in (("RUN", self.tmp.name),
                            ("PRIVATE", os.path.join(self.tmp.name, "charon")),
                            ("CONF", os.path.join(self.tmp.name, "charon", "swanctl.conf")),
                            ("HANDOVER", os.path.join(self.tmp.name, "handover"))):
            p = mock.patch.object(vw, name, value)
            p.start()
            self.addCleanup(p.stop)

    def conf(self, modem):
        vw.write_conf("001010123456789", "001", "01", ["192.0.2.1"], modem)
        with open(vw.CONF) as f:
            return f.read()

    def test_userspace_unchanged(self):
        c = self.conf(False)
        self.assertIn("vips = 0.0.0.0\n", c)
        self.assertIn("remote_ts = 0.0.0.0/0\n", c)
        self.assertNotIn("if_id", c)

    def test_modem_both_families_route_based(self):
        c = self.conf(True)
        self.assertIn("vips = 0.0.0.0,::\n", c)
        self.assertIn("remote_ts = 0.0.0.0/0,::/0\n", c)
        self.assertIn("if_id_in = 42\n", c)
        self.assertIn("if_id_out = 42\n", c)

    def test_modem_handover_asks_for_lte_addresses(self):
        with open(vw.HANDOVER, "w") as f:
            f.write("VOWIFI_HO_VIP4=10.20.30.40\nVOWIFI_HO_VIP6=2607:fb90:1:2::3\n")
        self.assertIn("vips = 10.20.30.40,2607:fb90:1:2::3\n", self.conf(True))
        # Not in userspace mode: that handover is luneos-imsd's business
        self.assertIn("vips = 0.0.0.0\n", self.conf(False))

    def test_handover_garbage_ignored(self):
        with open(vw.HANDOVER, "w") as f:
            f.write("VOWIFI_HO_VIP4=10.20.30\nVOWIFI_HO_VIP6=zz::1\njunk\n")
        self.assertEqual(vw.handover_vips(), (None, None))
        self.assertIn("vips = 0.0.0.0,::\n", self.conf(True))

    def test_handover_v4_only(self):
        with open(vw.HANDOVER, "w") as f:
            f.write("VOWIFI_HO_VIP4=10.20.30.40\n")
        self.assertIn("vips = 10.20.30.40\n", self.conf(True))

    def test_handover_v6_only_asks_for_no_ipv4(self):
        # T-Mobile US: the LTE IMS PDN is IPv6 only
        with open(vw.HANDOVER, "w") as f:
            f.write("VOWIFI_HO_VIP6=2607:fb90:1:2::3\n")
        c = self.conf(True)
        self.assertIn("vips = 2607:fb90:1:2::3\n", c)
        self.assertNotIn("0.0.0.0,", c)

    def test_handover_addresses_left_out(self):
        with open(vw.HANDOVER, "w") as f:
            f.write("VOWIFI_HO_VIP6=2607:fb90:1:2::3\n")
        self.assertEqual(vw.write_conf("001010123456789", "001", "01", ["192.0.2.1"], True,
                                       keep=False), "0.0.0.0,::")
        with open(vw.CONF) as f:
            self.assertIn("vips = 0.0.0.0,::\n", f.read())

    def test_returns_vips(self):
        self.assertEqual(vw.write_conf("001010123456789", "001", "01", ["192.0.2.1"], True),
                         "0.0.0.0,::")
        with open(vw.HANDOVER, "w") as f:
            f.write("VOWIFI_HO_VIP6=2607:fb90:1:2::3\n")
        self.assertEqual(vw.write_conf("001010123456789", "001", "01", ["192.0.2.1"], True),
                         "2607:fb90:1:2::3")
        self.assertEqual(vw.write_conf("001010123456789", "001", "01", ["192.0.2.1"], False),
                         "0.0.0.0")


# swanctl --initiate --loglevel 2, the message lines charon logged on the
# tester's Pixel 6a (T-Mobile US, 7 Dec 2026, round 15): a handover the ePDG
# refused, and a tunnel with new addresses
REFUSED = """[ENC] generating IKE_SA_INIT request 0 [ SA KE No N(NATD_S_IP) N(NATD_D_IP) N(FRAG_SUP) N(HASH_ALG) N(REDIR_SUP) ]
[ENC] parsed IKE_SA_INIT response 0 [ SA KE No N(NATD_S_IP) N(NATD_D_IP) ]
[IKE] building INTERNAL_IP6_DNS attribute
[IKE] building P_CSCF_IP6_ADDRESS attribute
[ENC] generating IKE_AUTH request 1 [ IDi N(INIT_CONTACT) IDr CPRQ(ADDR6 DNS6 PCSCF6) SA TSi TSr N(EAP_ONLY) N(MSG_ID_SYN_SUP) ]
[ENC] parsed IKE_AUTH response 1 [ IDr EAP/REQ/AKA ]
[ENC] generating IKE_AUTH request 2 [ EAP/RES/AKA ]
[ENC] parsed IKE_AUTH response 2 [ EAP/SUCC ]
[ENC] generating IKE_AUTH request 3 [ AUTH ]
[ENC] parsed IKE_AUTH response 3 [ N(INT_ADDR_FAIL) ]
[IKE] AUTH payload missing
[ENC] generating INFORMATIONAL request 4 [ N(AUTH_FAILED) ]
"""

UP = """[ENC] generating IKE_SA_INIT request 0 [ SA KE No N(NATD_S_IP) N(NATD_D_IP) N(FRAG_SUP) N(HASH_ALG) N(REDIR_SUP) ]
[ENC] parsed IKE_SA_INIT response 0 [ SA KE No N(NATD_S_IP) N(NATD_D_IP) ]
[ENC] generating IKE_AUTH request 1 [ IDi N(INIT_CONTACT) IDr CPRQ(ADDR ADDR6 DNS DNS6 PCSCF4 PCSCF6) SA TSi TSr N(EAP_ONLY) N(MSG_ID_SYN_SUP) ]
[ENC] parsed IKE_AUTH response 1 [ IDr EAP/REQ/AKA ]
[ENC] generating IKE_AUTH request 2 [ EAP/RES/AKA ]
[ENC] parsed IKE_AUTH response 2 [ EAP/SUCC ]
[ENC] generating IKE_AUTH request 3 [ AUTH ]
[ENC] parsed IKE_AUTH response 3 [ AUTH CPRP(ADDR6 DNS6 DNS6 PCSCF6 PCSCF6 PCSCF6) SA TSi TSr ]
"""


class Report(unittest.TestCase):
    def test_refused_handover(self):
        self.assertEqual(vw.ike_report(REFUSED), [
            "asked for ADDR6 DNS6 PCSCF6",
            "got no attributes",
            "ePDG sent N(INT_ADDR_FAIL) in IKE_AUTH 3: it could not assign the inner "
            "address asked for"])
        # neither the NAT detection status nor our own AUTH_FAILED

    def test_up(self):
        self.assertEqual(vw.ike_report(UP), [
            "asked for ADDR ADDR6 DNS DNS6 PCSCF4 PCSCF6",
            "got ADDR6 DNS6 DNS6 PCSCF6 PCSCF6 PCSCF6"])

    def test_first_request_is_what_was_asked(self):
        # charon goes on to the next of the ePDG's addresses: the same CPRQ
        self.assertEqual(vw.ike_report(REFUSED + UP)[0], "asked for ADDR6 DNS6 PCSCF6")

    def test_error_without_meaning(self):
        r = vw.ike_report("[ENC] parsed IKE_AUTH response 3 [ N(TEMP_FAIL) ]\n")
        self.assertEqual(r, ["got no attributes", "ePDG sent N(TEMP_FAIL) in IKE_AUTH 3"])

    def test_status_notify_left_out(self):
        r = vw.ike_report("[ENC] parsed IKE_AUTH response 3 [ N(MOBIKE_SUP) N(ADD_6_ADDR) ]\n")
        self.assertEqual(r, ["got no attributes"])

    def test_3gpp_notify_kept_as_is(self):
        r = vw.ike_report("[ENC] parsed IKE_AUTH response 1 [ N((41041)) ]\n")
        self.assertEqual(r, ["got no attributes", "ePDG sent N((41041)) in IKE_AUTH 1"])

    def test_describe_vips(self):
        self.assertEqual(vw.describe_vips("0.0.0.0,::"), "any IPv4 address, any IPv6 address")
        self.assertEqual(vw.describe_vips("2607:fb90:1:2::3"),
                         "IPv6 2607:fb90:1:2::3 (kept from LTE)")
        self.assertEqual(vw.describe_vips("10.20.30.40"), "IPv4 10.20.30.40 (kept from LTE)")


class ModemTunnel(Harness):
    """Modem mode: the XFRM interface comes and goes with the tunnel."""

    def setUp(self):
        p = mock.patch.object(vw, "modem_mode", lambda: True)
        p.start()
        self.addCleanup(p.stop)
        p = mock.patch.object(vw, "wifi_bssid", lambda iface: "aa:bb:cc:dd:ee:0f")
        p.start()
        self.addCleanup(p.stop)
        run_dir = tempfile.TemporaryDirectory()
        self.addCleanup(run_dir.cleanup)
        # Harness points RUN and PRIVATE at its own directory
        for name, value in (("ACCESS", os.path.join(run_dir.name, "access.env")),):
            p = mock.patch.object(vw, name, value)
            p.start()
            self.addCleanup(p.stop)
        super().setUp()

    def test_xfrm_interface_made_on_the_wifi(self):
        self.v.down("test")
        self.cmds.clear()
        self.now += vw.MIN_INTERVAL
        os.remove(vw.ACCESS)
        self.v.tick()
        with open(vw.ACCESS) as f:
            access = f.read()
        self.assertIn(("ip", "link", "add", "ipsec42", "type", "xfrm", "dev", "wlan0",
                       "if_id", "42"), self.cmds)
        self.assertIn(("ip", "link", "set", "ipsec42", "mtu", "1280", "up"), self.cmds)
        self.assertIn("VOWIFI_BSSID=aa:bb:cc:dd:ee:0f\n", access)
        self.assertIn("VOWIFI_MTU=1280\n", access)
        add = self.cmds.index(("ip", "link", "add", "ipsec42", "type", "xfrm", "dev", "wlan0",
                               "if_id", "42"))
        init = [i for i, c in enumerate(self.cmds) if c[:2] == ("swanctl", "--initiate")][0]
        self.assertLess(add, init, "the interface must be there before the tunnel")

    def test_xfrm_interface_goes_with_the_tunnel(self):
        self.assertEqual(self.v.xfrm_dev, "wlan0")
        self.v.down("test")
        self.assertIn(("ip", "link", "del", "ipsec42"), self.cmds)
        self.assertIsNone(self.v.xfrm_dev)

    def test_failed_interface_is_a_failed_attempt(self):
        self.v.down("test")
        self.cmds.clear()
        self.now += vw.MIN_INTERVAL

        def failing(*cmd, quiet=False):
            self.cmds.append(cmd)
            return Proc(1 if cmd[:3] == ("ip", "link", "add") else 0)

        with mock.patch.object(vw, "run", failing):
            self.v.tick()
        self.assertFalse(self.initiated())
        self.assertIsNone(self.v.up_key)
        self.assertGreater(self.v.next_try, self.now)

    def test_refused_handover_is_logged(self):
        self.v.down("test")
        self.cmds.clear()
        self.logs.clear()
        self.now += vw.MIN_INTERVAL

        def refused(*cmd, quiet=False):
            self.cmds.append(cmd)
            if cmd[:2] == ("swanctl", "--initiate"):
                return Proc(1, REFUSED)
            return Proc(0)

        with mock.patch.object(vw, "run", refused), \
                mock.patch.object(vw, "write_conf", lambda *a: "2607:fb90:1:2::3"):
            self.v.tick()
        init = [c for c in self.cmds if c[:2] == ("swanctl", "--initiate")][0]
        self.assertEqual(init[-2:], ("--loglevel", "2"))
        self.assertIn("initiating the ePDG tunnel to epdg.epc.mnc001.mcc001.pub.3gppnetwork.org "
                      "over wlan0, asking for IPv6 2607:fb90:1:2::3 (kept from LTE)", self.logs)
        self.assertIn("  asked for ADDR6 DNS6 PCSCF6",
                      self.logs)
        self.assertIn("  ePDG sent N(INT_ADDR_FAIL) in IKE_AUTH 3: it could not assign the inner "
                      "address asked for", self.logs)
        self.assertIsNone(self.v.up_key)

    def handover_attempt(self, answers, ho=(None, "2607:fb90:1:2::3")):
        """A new attempt while ofonod's handover file holds ho; answers: the
        swanctl --initiate results in turn. Returns the keep= of each
        write_conf."""
        self.v.down("test")
        self.cmds.clear()
        self.logs.clear()
        self.now += vw.MIN_INTERVAL
        self.now = max(self.now, self.v.next_try)
        answers = list(answers)
        keeps = []

        def run(*cmd, quiet=False):
            self.cmds.append(cmd)
            if cmd[:2] == ("swanctl", "--initiate"):
                return answers.pop(0)
            if cmd[:2] == ("swanctl", "--list-sas"):
                return Proc(0, "ESTABLISHED INSTALLED")
            return Proc(0)

        def write_conf(imsi, mcc, mnc, addrs, modem=False, keep=True):
            keeps.append(keep)
            return ho[1] if keep and ho[1] else "0.0.0.0,::"

        with mock.patch.object(vw, "run", run), \
                mock.patch.object(vw, "write_conf", write_conf), \
                mock.patch.object(vw, "handover_vips", lambda: ho):
            self.v.tick()
        self.assertEqual(answers, [], "not every answer was used")
        return keeps

    def test_refused_handover_gets_new_addresses(self):
        keeps = self.handover_attempt([Proc(1, REFUSED), Proc(0, UP)])
        self.assertEqual(keeps, [True, False])
        self.assertIn("the ePDG did not keep the LTE address: asking for new ones", self.logs)
        self.assertIn("initiating the ePDG tunnel to epdg.epc.mnc001.mcc001.pub.3gppnetwork.org "
                      "over wlan0, asking for any IPv4 address, any IPv6 address", self.logs)
        self.assertIsNotNone(self.v.up_key)
        # the refused IKE SA is gone before the next one
        term = [i for i, c in enumerate(self.cmds) if c[:2] == ("swanctl", "--terminate")]
        init = [i for i, c in enumerate(self.cmds) if c[:2] == ("swanctl", "--initiate")]
        self.assertLess(term[0], init[1])

    def test_refused_addresses_not_asked_again(self):
        self.assertEqual(self.handover_attempt([Proc(1, REFUSED), Proc(1, REFUSED)]),
                         [True, False])
        self.assertIsNone(self.v.up_key)
        # refused again with new addresses: one try, no more
        self.assertEqual(self.handover_attempt([Proc(1, REFUSED)]), [False])
        self.assertIsNone(self.v.up_key)
        self.assertEqual(self.handover_attempt([Proc(0, UP)]), [False])
        self.assertIsNotNone(self.v.up_key)

    def test_a_new_handover_asks_again(self):
        self.handover_attempt([Proc(1, REFUSED), Proc(1, REFUSED)])
        self.assertEqual(self.handover_attempt([Proc(0, UP)], ho=(None, "2607:fb90:1:2::4")),
                         [True])

    def test_other_refusal_no_new_addresses(self):
        auth = REFUSED.replace("N(INT_ADDR_FAIL)", "N(AUTH_FAILED)")
        self.assertEqual(self.handover_attempt([Proc(1, auth)]), [True])
        self.assertIsNone(self.v.up_key)

    def test_no_handover_no_second_try(self):
        self.assertEqual(self.handover_attempt([Proc(1, REFUSED)], ho=(None, None)), [True])

    def test_xfrm_interface_follows_the_wifi(self):
        self.cmds.clear()
        self.assertTrue(self.v.xfrm_up("wlan0"))
        self.assertEqual(self.cmds, [], "already there on that Wi-Fi")
        self.assertTrue(self.v.xfrm_up("wlan1"))
        self.assertIn(("ip", "link", "add", "ipsec42", "type", "xfrm", "dev", "wlan1",
                       "if_id", "42"), self.cmds)
        self.assertEqual(self.v.xfrm_dev, "wlan1")


class SimakaModem(Harness):
    """eap-simaka-ofono is pointed at the modem whose SIM is ready."""

    def reloads(self):
        return [c for c in self.cmds if c[:2] == ("swanctl", "--reload-settings")]

    def again(self):
        """The tunnel is lost and set up again."""
        self.v.up_key = None
        self.now += vw.MIN_INTERVAL
        self.v.tick()

    def test_first_attempt_writes_the_modem(self):
        with open(vw.SIMAKA_CONF) as f:
            self.assertEqual(f.read(), "modem = /ril_0\n")
        self.assertEqual(os.stat(vw.SIMAKA_CONF).st_mode & 0o777, 0o600)

    def test_same_modem_no_reload(self):
        self.again()
        self.assertTrue(self.initiated())
        self.assertEqual(self.reloads(), [])

    def test_other_modem_rewritten_and_reloaded_before_initiate(self):
        self.sim = ("/ril_1",) + SIM[1:]
        self.again()
        with open(vw.SIMAKA_CONF) as f:
            self.assertEqual(f.read(), "modem = /ril_1\n")
        verbs = [c[1] for c in self.cmds if c[0] == "swanctl"]
        self.assertLess(verbs.index("--reload-settings"), verbs.index("--initiate"))


class MakeRun(unittest.TestCase):
    """The run directory ofonod shares, and the private one it may not see."""

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.run_dir = os.path.join(self.tmp.name, "run")
        for name, value in (("RUN", self.run_dir),
                            ("PRIVATE", os.path.join(self.run_dir, "charon"))):
            p = mock.patch.object(vw, name, value)
            p.start()
            self.addCleanup(p.stop)

    def modes(self):
        return (os.stat(vw.RUN).st_mode & 0o7777, os.stat(vw.PRIVATE).st_mode & 0o7777)

    def test_radio_group_sticky_and_group_writable(self):
        gid = os.getgid()
        with mock.patch.object(vw.grp, "getgrnam", lambda n: mock.Mock(gr_gid=gid)):
            vw.make_run()
        self.assertEqual(self.modes(), (0o1770, 0o700))
        self.assertEqual(os.stat(vw.RUN).st_gid, gid)

    def test_no_radio_group_private(self):
        def missing(name):
            raise KeyError(name)
        with mock.patch.object(vw.grp, "getgrnam", missing):
            vw.make_run()
        self.assertEqual(self.modes(), (0o700, 0o700))

    def test_tightens_a_loose_private_dir(self):
        os.makedirs(vw.PRIVATE, mode=0o777)
        os.chmod(vw.PRIVATE, 0o777)
        with mock.patch.object(vw.grp, "getgrnam", lambda n: mock.Mock(gr_gid=os.getgid())):
            vw.make_run()
        self.assertEqual(self.modes()[1], 0o700)

    def test_rundir_option_only_makes_the_directories(self):
        with mock.patch.object(vw.sys, "argv", ["luneos-vowifi", "--rundir"]), \
                mock.patch.object(vw, "VoWiFi", side_effect=AssertionError("daemon started")):
            self.assertEqual(vw.main(), 0)
        self.assertTrue(os.path.isdir(vw.PRIVATE))


class Updown(unittest.TestCase):
    """The strongSwan updown hook, run with its paths moved into a temporary
    directory and with ip and iptables recorded instead of run."""

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        d = self.tmp.name
        self.run_dir = os.path.join(d, "run")
        self.flag = os.path.join(d, "vowifi-modem")
        self.log = os.path.join(d, "cmds")
        bin_dir = os.path.join(d, "bin")
        os.makedirs(bin_dir)
        for tool in ("ip", "iptables", "ip6tables", "chgrp"):
            path = os.path.join(bin_dir, tool)
            with open(path, "w") as f:
                f.write('#!/bin/sh\necho "%s $*" >> "%s"\nexit 1\n' % (tool, self.log))
            os.chmod(path, 0o755)
        with open(os.path.join(HERE, "luneos-vowifi-updown")) as f:
            hook = f.read()
        hook = hook.replace("RUN=/run/luneos-vowifi", "RUN=" + self.run_dir)
        hook = hook.replace("/run/luneos-device/vowifi-modem", self.flag)
        self.hook = os.path.join(d, "updown")
        with open(self.hook, "w") as f:
            f.write(hook)
        self.path = bin_dir + ":" + os.environ.get("PATH", "/usr/bin:/bin")
        self.env_file = os.path.join(self.run_dir, "ims.env")

    def run_hook(self, verb, uniqueid, vip):
        env = {"PATH": self.path, "PLUTO_VERB": verb, "PLUTO_UNIQUEID": str(uniqueid),
               "PLUTO_REQID": "2", "PLUTO_ME": "192.168.1.2", "PLUTO_PEER": "192.0.2.1",
               "PLUTO_MY_SOURCEIP4_1": vip, "PLUTO_P_CSCF4_1": "10.0.0.1"}
        import subprocess
        subprocess.run(["/bin/sh", self.hook], env=env, check=True)

    def published(self):
        with open(self.env_file) as f:
            return dict(line.rstrip("\n").split("=", 1) for line in f)

    def cmds(self):
        if not os.path.exists(self.log):
            return []
        with open(self.log) as f:
            return f.read().splitlines()

    def test_up_then_down(self):
        self.run_hook("up-client", 46, "10.0.0.46")
        self.assertEqual(self.published()["VOWIFI_UNIQUEID"], "46")
        self.assertEqual(self.published()["VOWIFI_VIP4_1"], "10.0.0.46")
        self.run_hook("down-client", 46, "10.0.0.46")
        self.assertFalse(os.path.exists(self.env_file))

    def test_replaced_sa_going_down_late_keeps_the_new_one(self):
        self.run_hook("up-client", 46, "10.0.0.46")
        self.run_hook("up-client", 48, "10.0.0.48")
        self.run_hook("down-client", 46, "10.0.0.46")
        self.assertEqual(self.published()["VOWIFI_UNIQUEID"], "48")
        self.run_hook("down-client", 48, "10.0.0.48")
        self.assertFalse(os.path.exists(self.env_file))

    def test_down_with_nothing_published(self):
        self.run_hook("down-client", 46, "10.0.0.46")
        self.assertFalse(os.path.exists(self.env_file))

    def test_modem_mode_keeps_an_address_the_new_sa_was_given(self):
        open(self.flag, "w").close()
        self.run_hook("up-client", 46, "10.0.0.7")
        self.run_hook("up-client", 48, "10.0.0.7")
        before = len(self.cmds())
        self.run_hook("down-client", 46, "10.0.0.7")
        self.assertEqual(self.cmds()[before:], [])
        self.run_hook("down-client", 48, "10.0.0.7")
        self.assertIn("ip -4 addr del 10.0.0.7/32 dev ipsec42", self.cmds())

    def test_modem_mode_drops_the_old_sa_address(self):
        open(self.flag, "w").close()
        self.run_hook("up-client", 46, "10.0.0.46")
        self.run_hook("up-client", 48, "10.0.0.48")
        before = len(self.cmds())
        self.run_hook("down-client", 46, "10.0.0.46")
        self.assertIn("ip -4 addr del 10.0.0.46/32 dev ipsec42", self.cmds()[before:])
        self.assertEqual(self.published()["VOWIFI_UNIQUEID"], "48")
