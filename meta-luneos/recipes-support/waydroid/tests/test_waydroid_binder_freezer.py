#!/usr/bin/env python3
"""Host tests for tools/helpers/binder_freezer.py, which the recipe adds to
Waydroid with 0036-lxc-tell-binder-when-the-container-is-frozen.patch: which
processes of the container it sends BINDER_FREEZE for, and what it counts.

The file is taken out of the patch, and run against a made-up /proc and
cgroup with the ioctl replaced.

    python3 -I tests/test_waydroid_binder_freezer.py
"""

import errno
import os
import shutil
import struct
import subprocess
import sys
import tempfile
import types
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
PATCH = os.path.join(HERE, "..", "waydroid",
                     "0036-lxc-tell-binder-when-the-container-is-frozen.patch")
NAME = "tools/helpers/binder_freezer.py"


def source():
    """binder_freezer.py as the patch creates it."""
    lines = []
    inside = False
    with open(PATCH) as f:
        for line in f:
            if line.startswith("diff --git "):
                inside = line.split()[-1] == "b/" + NAME
            elif inside and line.startswith("+") and not line.startswith("+++"):
                lines.append(line[1:])
    if not lines:
        raise AssertionError("%s is not in %s" % (NAME, PATCH))
    return "".join(lines)


class Case(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="waydroid-binder-freezer-test.")
        self.addCleanup(shutil.rmtree, self.tmp)
        self.script = os.path.join(self.tmp, "binder_freezer.py")
        with open(self.script, "w") as f:
            f.write(source())

        self.bf = types.ModuleType("binder_freezer")
        with open(self.script) as f:
            exec(compile(f.read(), self.script, "exec"), self.bf.__dict__)

        self.cgroup = os.path.join(self.tmp, "cgroup")
        self.proc = os.path.join(self.tmp, "proc")
        self.users = os.path.join(self.tmp, "users")
        self.device = os.path.join(self.tmp, "binder")
        os.makedirs(self.cgroup)
        os.makedirs(self.proc)
        open(self.device, "w").close()
        self.bf.CGROUPS = [os.path.join(self.tmp, "no-such-cgroup"), self.cgroup]
        self.bf.PROC = self.proc
        self.bf.USERS = [os.path.join(self.tmp, "no-such-listing"), self.users]
        self.bf.DEVICES = [os.path.join(self.tmp, "no-such-device"), self.device]

        # What the driver would say to each pid; the calls it got.
        self.errors = {}
        self.calls = []

        def ioctl(fd, request, arg):
            self.assertEqual(os.readlink("/proc/self/fd/%d" % fd), self.device)
            self.assertEqual(request, 0x400c620e)
            pid, enable, timeout = struct.unpack("III", arg)
            self.assertEqual(timeout, 0)
            self.calls.append((pid, enable))
            if pid in self.errors:
                raise OSError(self.errors[pid], os.strerror(self.errors[pid]))
            return 0

        self.bf.fcntl = types.SimpleNamespace(ioctl=ioctl)

    def process(self, pid, *links, cgroup=""):
        """A process of the container with these descriptors open."""
        fds = os.path.join(self.proc, str(pid), "fd")
        os.makedirs(fds)
        for n, target in enumerate(links):
            os.symlink(target, os.path.join(fds, str(n)))
        self.member(pid, cgroup)

    def member(self, pid, cgroup=""):
        d = os.path.join(self.cgroup, cgroup)
        os.makedirs(d, exist_ok=True)
        with open(os.path.join(d, "cgroup.procs"), "a") as f:
            f.write("%d\n" % pid)

    def asked(self):
        return [pid for pid, _enable in self.calls]

    def test_only_the_users_of_binder_are_asked(self):
        self.process(100, "/dev/null", "socket:[4711]", "/dev/binder")
        self.process(101, "/dev/null", "/dev/kmsg", "socket:[4712]")    # logd
        self.process(102)                                               # a zombie
        self.process(103, "/dev/hwbinder", cgroup="system/sub")
        self.assertEqual(self.bf.set_frozen(True), (2, 0))
        self.assertEqual(self.calls, [(100, 1), (103, 1)])

    def test_thaw_clears_the_mark(self):
        self.process(100, "/dev/binder")
        self.assertEqual(self.bf.set_frozen(False), (1, 0))
        self.assertEqual(self.calls, [(100, 0)])

    def test_device_names(self):
        yes = ["/dev/binder", "/dev/hwbinder", "/dev/vndbinder",
               "/dev/host_binder", "/dev/host_hwbinder",
               "/dev/binderfs/anbox-binder", "/dev/binderfs/anbox-vndbinder",
               "/dev/puddlejumper", "/dev/hwpuddlejumper", "/dev/vndbonder",
               "/dev/binderfs/binder (deleted)"]
        no = ["/system/lib64/libbinder.so", "/apex/com.android.vndk/libhwbinder.so",
              "/dev/__properties__/u:object_r:binder_cache_system_server_prop:s0",
              "/dev/binderfs/binder-control", "/dev/ashmem", "anon_inode:[eventpoll]",
              "pipe:[99]", "/data/misc/binder.log", "/dev/binderfs"]
        for n, target in enumerate(yes):
            self.process(1000 + n, "/dev/null", target)
        for n, target in enumerate(no):
            self.process(2000 + n, "/dev/null", target)
        self.assertEqual(self.bf.set_frozen(True), (len(yes), 0))
        self.assertEqual(self.asked(), [1000 + n for n in range(len(yes))])

    def test_a_process_that_is_gone_is_not_asked(self):
        self.member(100)
        self.process(101, "/dev/binder")
        self.assertEqual(self.bf.set_frozen(True), (1, 0))
        self.assertEqual(self.asked(), [101])

    def test_a_process_that_cannot_be_read_is_asked(self):
        # The driver knows: better a line in the kernel log than a caller
        # that waits for a frozen process.
        os.makedirs(os.path.join(self.proc, "100"))
        os.symlink("fd", os.path.join(self.proc, "100", "fd"))     # ELOOP
        self.member(100)
        self.errors[100] = errno.EINVAL
        self.process(101, "/dev/binder")
        self.assertEqual(self.bf.set_frozen(True), (1, 0))
        self.assertEqual(self.asked(), [100, 101])

    def test_a_descriptor_that_cannot_be_read_is_taken_for_binder(self):
        self.process(100, "/dev/null")
        loop = os.path.join(self.proc, "100", "fd", "7")
        os.mkdir(loop)      # readlink: EINVAL, as for anything but a link
        self.assertEqual(self.bf.set_frozen(True), (1, 0))
        self.assertEqual(self.asked(), [100])

    def test_the_driver_s_own_list_saves_the_look(self):
        os.makedirs(self.users)
        for name in ("100", "4", "README"):
            open(os.path.join(self.users, name), "w").close()
        self.member(100)                        # listed: not looked at
        self.process(101, "/dev/hwbinder")      # not listed, and a user
        self.process(102, "/dev/null")          # not listed, and none
        self.assertEqual(self.bf.set_frozen(True), (2, 0))
        self.assertEqual(self.asked(), [100, 101])

    def test_busy_and_refused_are_not_marked(self):
        for pid in (100, 101, 102, 103):
            self.process(pid, "/dev/binder")
        self.errors[101] = errno.EAGAIN     # a call into it is under way
        self.errors[102] = errno.EINVAL     # the fd is its parent's
        self.assertEqual(self.bf.set_frozen(True), (2, 1))
        self.assertEqual(self.asked(), [100, 101, 102, 103])

    def test_a_kernel_without_the_ioctl_is_asked_once(self):
        for pid in (100, 101, 102):
            self.process(pid, "/dev/binder")
            self.errors[pid] = errno.ENOTTY
        self.assertEqual(self.bf.set_frozen(True), (0, 0))
        self.assertEqual(self.asked(), [100])

    def test_no_binder_device(self):
        self.process(100, "/dev/binder")
        self.bf.DEVICES = [os.path.join(self.tmp, "no-such-device")]
        self.assertEqual(self.bf.set_frozen(True), (0, 0))
        self.assertEqual(self.calls, [])

    def test_no_container(self):
        shutil.rmtree(self.cgroup)
        self.assertEqual(self.bf.set_frozen(True), (0, 0))
        self.assertEqual(self.calls, [])

    def test_usage(self):
        for args in ([], ["melt"], ["freeze", "thaw"]):
            r = subprocess.run([sys.executable, "-I", self.script] + args,
                               capture_output=True, text=True)
            self.assertEqual(r.returncode, 1, args)
            self.assertIn("usage: binder_freezer.py freeze|thaw", r.stderr)


if __name__ == "__main__":
    unittest.main()
