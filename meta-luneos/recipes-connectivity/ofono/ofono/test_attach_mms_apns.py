#!/usr/bin/env python3
#
# Tests for attach-mms-apns.py against a small APN list made up for it.
#
#   python3 -m unittest test_attach_mms_apns.py   (in this directory)

import importlib.util
import io
import json
import os
import tempfile
import unittest
from contextlib import redirect_stdout

HERE = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location(
    'attach_mms_apns', os.path.join(HERE, 'attach-mms-apns.py'))
ama = importlib.util.module_from_spec(spec)
spec.loader.exec_module(ama)

APNS = '''<?xml version="1.0" encoding="utf-8"?>
<apns version="8">
  <!-- Verizon-like: attaches with its IMS access point -->
  <apn mcc="311" mnc="480" carrier="Verizon" apn="IMS" type="ia,ims"
       protocol="IPV4V6"/>
  <apn mcc="311" mnc="480" carrier="Verizon" apn="VZWINTERNET"
       type="default,supl,dun" protocol="IPV4V6"/>
  <apn mcc="311" mnc="480" carrier="Verizon" apn="VZWAPP" type="cbs,mms"
       mmsc="http://mms.vtext.com/servlets/mms" protocol="IPV4V6"/>
  <!-- An MVNO on it: never taken -->
  <apn mcc="311" mnc="480" carrier="xfinity" apn="XFIA" type="ia,ims"
       mvno_type="gid" mvno_match_data="BA01450000000000"/>
  <apn mcc="311" mnc="480" carrier="xfinity" apn="XFMMS" type="mms"
       mmsc="http://xf.example/mms" mvno_type="gid"
       mvno_match_data="BA01450000000000"/>

  <!-- Vodafone DE-like: attaches with no APN at all -->
  <apn mcc="262" mnc="02" carrier="Vodafone DE" apn="" type="ia"/>
  <apn mcc="262" mnc="02" carrier="Vodafone web" apn="web.vodafone.de"
       type="default,supl"/>
  <apn mcc="262" mnc="02" carrier="Vodafone MMS" apn="event.vodafone.de"
       type="mms" mmsc="http://139.7.24.1/servlets/mms" mmsproxy="139.7.29.17"
       mmsport="80" user="u" password="p" authtype="1"/>

  <!-- Attaches with its internet access point: nothing to add, even with a
       separate IA entry listed too -->
  <apn mcc="204" mnc="16" carrier="Odido IA" apn="ia.odido" type="ia"/>
  <apn mcc="204" mnc="16" carrier="Odido" apn="internet" type="default,ia"/>

  <!-- MMS with no MMSC, and MMS with no APN: both useless -->
  <apn mcc="204" mnc="08" carrier="KPN MMS" apn="portalmmm.nl" type="mms"/>
  <apn mcc="204" mnc="04" carrier="Empty" apn="" type="mms"
       mmsc="http://mms.example/"/>

  <!-- Two IA entries: the first listed wins -->
  <apn mcc="450" mnc="05" carrier="SKT IA" apn="" type="ia"/>
  <apn mcc="450" mnc="05" carrier="SKT IA 2" apn="second" type="ia"/>
</apns>
'''


class AttachMmsApns(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        fd, cls.path = tempfile.mkstemp(suffix='.xml')
        with os.fdopen(fd, 'w') as f:
            f.write(APNS)
        cls.picked = ama.pick(cls.path)
        out = io.StringIO()
        with redirect_stdout(out):
            ama.main(cls.path)
        cls.json = json.loads(out.getvalue())

    @classmethod
    def tearDownClass(cls):
        os.unlink(cls.path)

    def test_ims_attach_is_an_ia_only_access_point(self):
        ia = self.picked[('311', '480')]['ia']
        self.assertEqual(ia['type'], ['ia'])
        self.assertEqual(ia['apn'], 'IMS')
        self.assertEqual(ia['protocol'], 'ipv4v6')
        self.assertEqual(ia['authentication'], 'none')

    def test_verizon_mms(self):
        mms = self.picked[('311', '480')]['mms']
        self.assertEqual(mms['type'], ['mms'])
        self.assertEqual(mms['apn'], 'VZWAPP')
        self.assertEqual(mms['mmsc'], 'http://mms.vtext.com/servlets/mms')
        self.assertNotIn('mmsproxy', mms)

    def test_mvno_entries_are_skipped(self):
        apns = [a['apn'] for a in self.picked[('311', '480')].values()]
        self.assertNotIn('XFIA', apns)
        self.assertNotIn('XFMMS', apns)

    def test_empty_apn_ia_is_kept_empty(self):
        ia = self.picked[('262', '02')]['ia']
        self.assertEqual(ia['apn'], '')
        self.assertEqual(ia['name'], 'Vodafone DE')

    def test_mms_proxy_port_and_credentials(self):
        mms = self.picked[('262', '02')]['mms']
        self.assertEqual(mms['mmsproxy'], '139.7.29.17:80')
        self.assertEqual(mms['username'], 'u')
        self.assertEqual(mms['password'], 'p')
        self.assertEqual(mms['authentication'], 'pap')

    def test_network_attaching_with_internet_gets_no_ia(self):
        self.assertNotIn('ia', self.picked.get(('204', '16'), {}))

    def test_useless_mms_entries_are_skipped(self):
        self.assertNotIn('mms', self.picked.get(('204', '08'), {}))
        self.assertNotIn('mms', self.picked.get(('204', '04'), {}))

    def test_first_ia_listed_wins(self):
        self.assertEqual(self.picked[('450', '05')]['ia']['name'], 'SKT IA')

    def test_json_providers(self):
        ids = [p['ids'] for p in self.json]
        self.assertEqual(ids, [['26202'], ['311480'], ['45005']])
        for p in self.json:
            self.assertTrue(p['apns'])
            for apn in p['apns']:
                self.assertIn(apn['type'], (['ia'], ['mms']))
                # provision.json's keys only, or provisiontool refuses it
                self.assertLessEqual(set(apn), {
                    'name', 'apn', 'type', 'protocol', 'mmsc', 'mmsproxy',
                    'authentication', 'username', 'password'})
        verizon = next(p for p in self.json if p['ids'] == ['311480'])
        self.assertEqual([a['type'] for a in verizon['apns']],
                         [['ia'], ['mms']])


if __name__ == '__main__':
    unittest.main()
