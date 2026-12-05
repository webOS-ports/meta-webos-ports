#!/usr/bin/env python3
# Unit tests for luneos-volte-qti-modem, on the build host:
#     python3 -m unittest test_luneos_volte_qti_modem -v
# run from this directory. Not installed. The modem's EFS (over diag) and QMI
# WDS are fakes that speak the same messages; oFono's busctl is mocked.
import importlib.machinery
import importlib.util
import os
import struct
import tempfile
import unittest
from unittest import mock

HERE = os.path.dirname(os.path.abspath(__file__))


def load():
    loader = importlib.machinery.SourceFileLoader(
        'volte_qti', os.path.join(HERE, 'luneos-volte-qti-modem'))
    spec = importlib.util.spec_from_loader('volte_qti', loader)
    mod = importlib.util.module_from_spec(spec)
    loader.exec_module(mod)
    return mod


m = load()

ORIG = bytes.fromhex('c0fd1f5d')   # the Nexus 5's word
WANT = bytes.fromhex('c0fd1f7f')   # with FGI 3 and 7
O_TRUNC = 0x200


class FakeEfs:
    """EFS2 over diag: open/read/write/close and sync, on a dict of files"""

    def __init__(self, files=None):
        self.files = dict(files or {})
        self.fds = {}
        self.next_fd = 3
        self.write_errno = 0
        self.sync_errno = 0
        self.sync_never = False
        self.synced = []          # copies of the files at each completed sync
        self.closed = 0

    def efs(self, cmd, body, timeout=3.0):
        if cmd == m.EFS_OPEN:
            flags, _ = struct.unpack_from('<ii', body)
            path = body[8:].split(b'\0')[0].decode()
            if path not in self.files:          # no O_CREAT
                return struct.pack('<ii', -1, m.ENOENT)
            if flags & O_TRUNC:
                self.files[path] = b''
            fd = self.next_fd
            self.next_fd += 1
            self.fds[fd] = path
            return struct.pack('<ii', fd, 0)
        if cmd == m.EFS_READ:
            fd, n, off = struct.unpack_from('<iII', body)
            data = self.files[self.fds[fd]][off:off + n]
            return struct.pack('<iIii', fd, off, len(data), 0) + data
        if cmd == m.EFS_WRITE:
            fd, off = struct.unpack_from('<iI', body)
            data = body[8:]
            if self.write_errno:
                return struct.pack('<iIii', fd, off, -1, self.write_errno)
            path = self.fds[fd]
            cur = self.files[path]
            self.files[path] = cur[:off] + data + cur[off + len(data):]
            return struct.pack('<iIii', fd, off, len(data), 0)
        if cmd == m.EFS_CLOSE:
            fd, = struct.unpack_from('<i', body)
            self.fds.pop(fd)
            return struct.pack('<i', 0)
        if cmd == m.EFS_SYNC_NO_WAIT:
            seq, = struct.unpack_from('<H', body)
            assert body[2:] == b'/\0'
            return struct.pack('<HIi', seq, 7, self.sync_errno)
        if cmd == m.EFS_SYNC_GET_STATUS:
            seq, token = struct.unpack_from('<HI', body)
            assert token == 7 and body[6:] == b'/\0'
            if self.sync_never:
                return struct.pack('<HBi', seq, 0, 0)
            self.synced.append(dict(self.files))
            return struct.pack('<HBi', seq, 1, 0)
        raise AssertionError('unexpected EFS command %d' % cmd)

    def close(self):
        self.closed += 1


class FakeWds:
    """QMI WDS profile messages on a list of profiles"""

    def __init__(self, profiles):
        self.profiles = [dict(p) for p in profiles]
        self.sent = []

    def wds(self, msg, body=b''):
        t = m.parse_tlvs(body)
        self.sent.append((msg, t))
        ok = m.tlv(0x02, struct.pack('<HH', 0, 0))
        if msg == m.WDS_GET_PROFILE_LIST:
            lst = bytes([len(self.profiles)])
            for p in self.profiles:
                name = p['name'].encode()
                lst += bytes([0, p['index'], len(name)]) + name
            return m.parse_tlvs(ok + m.tlv(0x01, lst))
        if msg == m.WDS_GET_PROFILE_SETTINGS:
            p = next(p for p in self.profiles if p['index'] == t[0x01][1])
            return m.parse_tlvs(ok + m.tlv(m.TLV_NAME, p['name'].encode()) +
                                m.tlv(m.TLV_APN, p['apn'].encode()) +
                                m.tlv(m.TLV_PCSCF_PCO, bytes([p['pcscf_pco']])))
        if msg == m.WDS_MODIFY_PROFILE:
            p = next(p for p in self.profiles if p['index'] == t[0x01][1])
            p['pcscf_pco'] = t[m.TLV_PCSCF_PCO][0]
            return m.parse_tlvs(ok)
        if msg == m.WDS_CREATE_PROFILE:
            index = max([p['index'] for p in self.profiles] + [0]) + 1
            self.profiles.append({'index': index, 'name': t[m.TLV_NAME].decode(),
                                  'apn': t[m.TLV_APN].decode(),
                                  'pcscf_pco': t[m.TLV_PCSCF_PCO][0]})
            return m.parse_tlvs(ok + m.tlv(0x01, bytes([0, index])))
        raise AssertionError('unexpected WDS message 0x%04x' % msg)


class StateDir(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        p = mock.patch.object(m, 'STATE', os.path.join(self.tmp.name, 'state'))
        p.start()
        self.addCleanup(p.stop)
        q = mock.patch.object(m, 'log')
        self.log = q.start()
        self.addCleanup(q.stop)
        r = mock.patch.object(m.time, 'sleep')
        r.start()
        self.addCleanup(r.stop)

    def logged(self):
        return '\n'.join(' '.join(map(str, c.args)) for c in self.log.call_args_list)


class TestFgiWord(unittest.TestCase):
    def test_parse(self):
        self.assertEqual(m.parse_fgi_bits('7 3 3'), [3, 7])
        self.assertEqual(m.parse_fgi_bits(' 1 32 '), [1, 32])
        for bad in ('', '0', '33', '3 x', '-1'):
            with self.assertRaises(ValueError, msg=bad):
                m.parse_fgi_bits(bad)

    def test_fgi_one_is_the_most_significant_bit(self):
        self.assertEqual(m.fgi_mask([1]), 0x80000000)
        self.assertEqual(m.fgi_mask([32]), 0x00000001)

    def test_the_nexus_5_word(self):
        # what was written by hand on 5 Dec 2026 and gave the QCI 1 bearer
        self.assertEqual(m.fgi_missing(ORIG, [3, 7]), [3, 7])
        self.assertEqual(m.fgi_with(ORIG, [3, 7]), WANT)
        self.assertEqual(m.fgi_missing(WANT, [3, 7]), [])
        self.assertEqual(m.fgi_with(WANT, [3, 7]), WANT)

    def test_other_bits_kept(self):
        self.assertEqual(m.fgi_with(b'\0\0\0\0', [1]), bytes.fromhex('00000080'))
        with self.assertRaises(ValueError):
            m.fgi_with(b'\0\0\0', [1])


class TestFraming(unittest.TestCase):
    def test_hdlc_round_trip_with_escapes(self):
        payload = bytes([0x4B, 0x13, 0x7E, 0x00, 0x7D, 0x5E, 0x20])
        frame = m.hdlc(payload)
        self.assertEqual(frame[-1:], b'\x7e')
        self.assertNotIn(b'\x7e', frame[:-1])
        self.assertEqual(list(m.unhdlc(frame)), [payload])

    def test_bad_crc_dropped(self):
        frame = bytearray(m.hdlc(b'\x4b\x13\x02\x00abc'))
        frame[4] ^= 1
        self.assertEqual(list(m.unhdlc(bytes(frame))), [])

    def test_diag_read_chunks(self):
        a, b = m.hdlc(b'\x4b\x13\x02\x00x'), m.hdlc(b'\x4b\x13\x03\x00y')
        buf = struct.pack('<ii', m.USER_SPACE_DATA_TYPE, 2)
        buf += struct.pack('<i', len(a)) + a + struct.pack('<i', len(b)) + b
        self.assertEqual(list(m.diag_packets(buf)), [a, b])
        self.assertEqual(list(m.diag_packets(struct.pack('<ii', 0, 1) + b'xxxx')), [])
        # a count larger than what was read
        self.assertEqual(list(m.diag_packets(buf[:8 + 4 + len(a)])), [a])

    def test_qmux_round_trip(self):
        f = m.qmux_frame(m.QMI_WDS, 9, 0x123, m.WDS_GET_PROFILE_LIST, m.tlv(0x10, b'\0'))
        self.assertEqual(f[0], 1)
        self.assertEqual(struct.unpack_from('<H', f, 1)[0], len(f) - 1)
        svc, cid, txn, msg, t = m.qmux_parse(f)
        self.assertEqual((svc, cid, txn, msg, t), (m.QMI_WDS, 9, 0x123, 0x2A, {0x10: b'\0'}))
        f = m.qmux_frame(m.QMI_CTL, 0, 0x1FF, m.CTL_ALLOCATE_CID, m.tlv(0x01, b'\x01'))
        self.assertEqual(m.qmux_parse(f)[:4], (m.QMI_CTL, 0, 0xFF, 0x22))
        self.assertIsNone(m.qmux_parse(b'\x01\x05'))

    def test_tlvs_truncated(self):
        self.assertEqual(m.parse_tlvs(m.tlv(1, b'ab') + b'\x02\x09\x00x'), {1: b'ab'})

    def test_qmi_error(self):
        self.assertEqual(m.qmi_error({0x02: struct.pack('<HH', 0, 0)}), 0)
        self.assertEqual(m.qmi_error({0x02: struct.pack('<HH', 1, 41)}), 41)
        self.assertEqual(m.qmi_error({}), -1)


class TestEfs(unittest.TestCase):
    def test_read_and_write(self):
        efs = FakeEfs({m.FGI_PATH: ORIG})
        self.assertEqual(m.efs_read(efs, m.FGI_PATH), (ORIG, 0))
        self.assertEqual(m.efs_read(efs, '/nope'), (None, m.ENOENT))
        self.assertEqual(m.efs_write(efs, m.FGI_PATH, WANT), 0)
        self.assertEqual(efs.files[m.FGI_PATH], WANT)
        self.assertEqual(efs.fds, {})

    def test_long_file(self):
        data = bytes(range(256)) * 5
        efs = FakeEfs({'/f': data})
        self.assertEqual(m.efs_read(efs, '/f'), (data, 0))

    def test_sync(self):
        efs = FakeEfs({'/f': b'x'})
        with mock.patch.object(m.time, 'sleep'):
            self.assertEqual(m.efs_sync(efs), 0)
            self.assertEqual(efs.synced, [{'/f': b'x'}])
            efs.sync_errno = 5
            self.assertEqual(m.efs_sync(efs), 5)
            efs.sync_errno, efs.sync_never = 0, True
            self.assertEqual(m.efs_sync(efs, wait=0.01), -1)


class TestCheckFgi(StateDir):
    def look(self, efs):
        raw, err = m.efs_read(efs, m.FGI_PATH)
        return m.check_fgi(efs, raw, err, [3, 7])

    def test_first_time_restarts(self):
        efs = FakeEfs({m.FGI_PATH: ORIG})
        self.assertEqual(self.look(efs), 'restart')
        self.assertEqual(efs.files[m.FGI_PATH], WANT)
        # synced before the restart that is to read it
        self.assertEqual(efs.synced[-1][m.FGI_PATH], WANT)
        self.assertTrue(m.synced_marker())
        with open(os.path.join(m.STATE, 'fgi.orig'), encoding='utf-8') as f:
            self.assertEqual(f.read(), 'c0fd1f5d\n')

    def test_put_back_after_a_start_that_read_it(self):
        efs = FakeEfs({m.FGI_PATH: ORIG})
        self.look(efs)
        efs.files[m.FGI_PATH] = ORIG          # the modem's own, after a start
        self.assertEqual(self.look(efs), 'written')
        self.assertEqual(efs.files[m.FGI_PATH], WANT)
        self.assertEqual(len(efs.synced), 2)

    def test_ok_does_nothing(self):
        efs = FakeEfs({m.FGI_PATH: WANT})
        self.assertEqual(self.look(efs), 'ok')
        self.assertEqual(efs.synced, [])
        self.assertFalse(os.path.exists(os.path.join(m.STATE, 'fgi.orig')))

    def test_original_kept_once(self):
        efs = FakeEfs({m.FGI_PATH: ORIG})
        self.look(efs)
        efs.files[m.FGI_PATH] = bytes.fromhex('c0fd1f1d')
        self.look(efs)
        with open(os.path.join(m.STATE, 'fgi.orig'), encoding='utf-8') as f:
            self.assertEqual(f.read(), 'c0fd1f5d\n')

    def test_no_file_left_alone(self):
        efs = FakeEfs({})
        self.assertEqual(self.look(efs), 'skip')
        self.assertEqual(efs.files, {})

    def test_wrong_size_left_alone(self):
        efs = FakeEfs({m.FGI_PATH: b'\1\2\3\4\5'})
        self.assertEqual(self.look(efs), 'skip')
        self.assertEqual(efs.files[m.FGI_PATH], b'\1\2\3\4\5')

    def test_write_failure_clears_marker(self):
        efs = FakeEfs({m.FGI_PATH: ORIG})
        self.look(efs)
        efs.files[m.FGI_PATH] = ORIG
        efs.write_errno = 28
        self.assertEqual(self.look(efs), 'failed')
        self.assertFalse(m.synced_marker())
        # so the next good look restarts the modem
        efs.write_errno = 0
        self.assertEqual(self.look(efs), 'restart')

    def test_sync_failure_no_marker(self):
        efs = FakeEfs({m.FGI_PATH: ORIG})
        efs.sync_errno = 5
        self.assertEqual(self.look(efs), 'failed')
        self.assertFalse(m.synced_marker())
        self.assertIn('sync failed', self.logged())


class TestImsProfile(StateDir):
    ATTACH = {'index': 1, 'name': 'AttachAPN', 'apn': 'internet', 'pcscf_pco': 0}

    def test_created(self):
        q = FakeWds([self.ATTACH])
        self.assertTrue(m.check_ims_profile(q, 'ims'))
        p = q.profiles[-1]
        self.assertEqual((p['apn'], p['pcscf_pco']), ('ims', 1))
        create = [t for msg, t in q.sent if msg == m.WDS_CREATE_PROFILE][0]
        self.assertEqual(create[m.TLV_PDP_TYPE], bytes([m.PDP_IPV4V6]))
        self.assertEqual(create[0x01], bytes([m.PROFILE_3GPP]))
        # the attach profile untouched
        self.assertEqual(q.profiles[0], self.ATTACH)

    def test_existing_one_changed_not_a_second_added(self):
        q = FakeWds([self.ATTACH, {'index': 4, 'name': 'x', 'apn': 'IMS', 'pcscf_pco': 0}])
        self.assertTrue(m.check_ims_profile(q, 'ims'))
        self.assertEqual(len(q.profiles), 2)
        self.assertEqual(q.profiles[1]['pcscf_pco'], 1)
        modify = [t for msg, t in q.sent if msg == m.WDS_MODIFY_PROFILE][0]
        self.assertEqual(set(modify), {0x01, m.TLV_PCSCF_PCO})

    def test_already_right(self):
        q = FakeWds([self.ATTACH, {'index': 2, 'name': 'ims', 'apn': 'ims', 'pcscf_pco': 1}])
        self.assertFalse(m.check_ims_profile(q, 'ims'))
        self.assertEqual([msg for msg, _ in q.sent if msg in (m.WDS_CREATE_PROFILE, m.WDS_MODIFY_PROFILE)], [])

    def test_first_match_is_what_qcril_uses(self):
        found = [{'index': 2, 'apn': 'ims', 'pcscf_pco': False},
                 {'index': 3, 'apn': 'ims', 'pcscf_pco': True}]
        self.assertEqual(m.profile_action(found, 'ims'), ('modify', 2))

    def test_profile_list(self):
        v = bytes([2, 0, 1, 3]) + b'abc' + bytes([0, 9, 0])
        self.assertEqual(m.parse_profile_list(v), [(1, 'abc'), (9, '')])
        self.assertEqual(m.parse_profile_list(b''), [])
        self.assertEqual(m.parse_profile_list(bytes([3, 0, 1, 1]) + b'a'), [(1, 'a')])

    def test_change_is_synced(self):
        efs = FakeEfs({})
        q = FakeWds([self.ATTACH])
        q.close = lambda: None
        with mock.patch.object(m, 'Qmi', return_value=q), \
                mock.patch.object(m, 'Diag', return_value=efs):
            self.assertTrue(m.ims_profile('ims', 1))
        self.assertEqual(len(efs.synced), 1)
        self.assertEqual(efs.closed, 1)

    def test_no_change_no_sync(self):
        q = FakeWds([{'index': 2, 'name': 'ims', 'apn': 'ims', 'pcscf_pco': 1}])
        q.close = lambda: None
        with mock.patch.object(m, 'Qmi', return_value=q), \
                mock.patch.object(m, 'Diag') as diag:
            self.assertTrue(m.ims_profile('ims', 1))
        diag.assert_not_called()

    def test_no_channel_is_final(self):
        with mock.patch.object(m, 'Qmi', side_effect=FileNotFoundError(2, 'x')):
            self.assertTrue(m.ims_profile('ims', 100))

    def test_no_answer_is_tried_again(self):
        q = mock.Mock()
        q.wds.side_effect = TimeoutError('no answer')
        with mock.patch.object(m, 'Qmi', return_value=q), \
                mock.patch.object(m.time, 'monotonic', side_effect=[0, 0, 5, 5, 200, 200]):
            self.assertFalse(m.ims_profile('ims', 10))
        self.assertGreaterEqual(q.close.call_count, 1)


def busctl_result(stdout, rc=0):
    r = mock.Mock()
    r.returncode, r.stdout = rc, stdout
    return r


class TestOfono(unittest.TestCase):
    def test_online(self):
        out = '{"type":"a{sv}","data":[{"Online":{"type":"b","data":true}}]}'
        with mock.patch.object(m.subprocess, 'run', return_value=busctl_result(out)):
            self.assertTrue(m.ofono_online())
        out = '{"type":"a{sv}","data":[{"Powered":{"type":"b","data":true}}]}'
        with mock.patch.object(m.subprocess, 'run', return_value=busctl_result(out)):
            self.assertFalse(m.ofono_online())

    def test_calls(self):
        out = '{"type":"a(oa{sv})","data":[[["/ril_0/voicecall01",{}]]]}'
        with mock.patch.object(m.subprocess, 'run', return_value=busctl_result(out)):
            self.assertTrue(m.ofono_in_call())
        with mock.patch.object(m.subprocess, 'run',
                               return_value=busctl_result('{"type":"a(oa{sv})","data":[[]]}')):
            self.assertFalse(m.ofono_in_call())

    def test_set_online_void_reply(self):
        with mock.patch.object(m.subprocess, 'run', return_value=busctl_result('')) as run:
            self.assertTrue(m.ofono_set_online(True))
        self.assertEqual(run.call_args.args[0][-5:], ['SetProperty', 'sv', 'Online', 'b', 'true'])
        with mock.patch.object(m.subprocess, 'run', return_value=busctl_result('', 1)):
            self.assertFalse(m.ofono_set_online(False))
        with mock.patch.object(m.subprocess, 'run', side_effect=OSError()):
            self.assertFalse(m.ofono_set_online(False))


class TestRestart(StateDir):
    def test_waits_for_the_call_then_turns_the_radio_back_on(self):
        ssr = os.path.join(self.tmp.name, 'modem')
        efs = FakeEfs({m.FGI_PATH: ORIG})
        calls = [True, False]

        def in_call():
            # no restart while the call is up
            self.assertFalse(os.path.exists(ssr))
            return calls.pop(0)
        with mock.patch.object(m, 'SSR', ssr), \
                mock.patch.object(m, 'ofono_in_call', side_effect=in_call), \
                mock.patch.object(m, 'ofono_online', return_value=True), \
                mock.patch.object(m, 'ofono_set_online', return_value=True) as online:
            self.assertTrue(m.restart_modem(lambda: efs))
        with open(ssr, encoding='utf-8') as f:
            self.assertEqual(f.read(), 'restart')
        self.assertEqual(calls, [], 'the call was not waited for')
        self.assertEqual([c.args for c in online.call_args_list], [(False,), (True,)])

    def test_radio_left_alone_when_it_was_off(self):
        ssr = os.path.join(self.tmp.name, 'modem')
        efs = FakeEfs({m.FGI_PATH: ORIG})
        with mock.patch.object(m, 'SSR', ssr), \
                mock.patch.object(m, 'ofono_in_call', return_value=False), \
                mock.patch.object(m, 'ofono_online', return_value=False), \
                mock.patch.object(m, 'ofono_set_online') as online:
            self.assertTrue(m.restart_modem(lambda: efs))
        online.assert_not_called()

    def test_no_restart_node(self):
        with mock.patch.object(m, 'SSR', os.path.join(self.tmp.name, 'no', 'modem')), \
                mock.patch.object(m, 'ofono_in_call', return_value=False), \
                mock.patch.object(m, 'ofono_online', return_value=True):
            self.assertFalse(m.restart_modem(lambda: FakeEfs()))
        self.assertIn('next start', self.logged())


class TestMain(StateDir):
    def conf(self, **files):
        run = os.path.join(self.tmp.name, 'run')
        os.makedirs(run, exist_ok=True)
        for k, v in files.items():
            with open(os.path.join(run, k.replace('_', '-')), 'w', encoding='utf-8') as f:
                f.write(v)
        p = mock.patch.object(m, 'RUN', run)
        p.start()
        self.addCleanup(p.stop)

    def test_nothing_configured(self):
        self.conf()
        self.assertEqual(m.main(), 0)

    def test_restart_once_then_keep_writing(self):
        self.conf(volte_qti_fgi='3 7\n')
        efs = FakeEfs({m.FGI_PATH: ORIG})
        restarts = []

        def restart(open_diag):
            restarts.append(1)
            efs.files[m.FGI_PATH] = ORIG       # the modem puts its word back
            return True

        class Stop(Exception):
            pass
        looks = []
        real = m.fgi_look

        def look(bits):
            looks.append(1)
            if len(looks) > 3:
                raise Stop()
            return real(bits)
        with mock.patch.object(m, 'Diag', return_value=efs), \
                mock.patch.object(m, 'restart_modem', side_effect=restart), \
                mock.patch.object(m, 'fgi_look', side_effect=look):
            with self.assertRaises(Stop):
                m.main()
        self.assertEqual(restarts, [1])
        self.assertEqual(efs.files[m.FGI_PATH], WANT)
        self.assertIn('the word has FGI 3 7', self.logged())

    def test_profile_before_the_restart(self):
        self.conf(volte_qti_fgi='3 7', volte_qti_ims_apn='ims')
        order = []

        class Stop(Exception):
            pass
        with mock.patch.object(m, 'ims_profile', side_effect=lambda *a: order.append('profile') or True), \
                mock.patch.object(m, 'fgi_look', side_effect=lambda b: order.append('fgi') or 'restart'), \
                mock.patch.object(m, 'restart_modem', side_effect=Stop()):
            with self.assertRaises(Stop):
                m.main()
        self.assertEqual(order, ['profile', 'fgi'])

    def test_profile_only_ends(self):
        self.conf(volte_qti_ims_apn='ims')
        with mock.patch.object(m, 'ims_profile', return_value=True) as prof, \
                mock.patch.object(m, 'Diag') as diag:
            self.assertEqual(m.main(), 0)
        prof.assert_called_once()
        diag.assert_not_called()

    def test_no_diag_ends(self):
        self.conf(volte_qti_fgi='3 7')
        with mock.patch.object(m, 'Diag', side_effect=FileNotFoundError(2, 'x')):
            self.assertEqual(m.main(), 0)
        self.assertIn('no diag', self.logged())

    def test_bad_fgi_ignored(self):
        self.conf(volte_qti_fgi='3 99')
        self.assertEqual(m.main(), 0)
        self.assertIn('ignoring', self.logged())


if __name__ == '__main__':
    unittest.main()
