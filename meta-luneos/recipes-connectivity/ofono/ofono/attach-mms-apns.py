#!/usr/bin/env python3
#
# Builds attach-mms-apns.json from Android's APN list: for each network,
# the access point the modem is to attach with (the initial attach, "ia",
# one) where it is not the internet one, and the MMS access point.
#
# Initial attach: a modem on LTE or 5G registers with a default bearer, and
# is told which APN to open it on. oFono's provision.json names one for
# three networks only. Android names one for some 200; where that is the
# internet access point, as on most networks, nothing changes, since the
# internet access point is what LuneOS attaches with anyway. The others
# attach with their IMS access point (Verizon and the networks on its core)
# or with no APN at all, the network picking its default (several European
# ones, Vodafone and Orange among them). Those are listed here, as access
# points of type "ia" alone, so the one for IMS or internet stays as it is.
#
# MMS: provision.json lacks an MMS access point for many networks, Verizon
# among them (its vzwapp is there as "wap", with no MMSC), so no MMS can be
# sent or fetched there without setting one up by hand.
#
# Source: Google's apns-conf.xml (Apache-2.0) as LineageOS carries it, in
# android_vendor_apn's upstream/apns-conf.xml (commit 16739df).
#
# Only access points for a whole network are taken: an entry with an
# mvno_type is for one MVNO, which provision.json cannot express.
#
#   attach-mms-apns.py apns-conf.xml > attach-mms-apns.json

import json
import sys
import xml.etree.ElementTree as ET

PROTOCOLS = {'IP': 'ipv4', 'IPV6': 'ipv6', 'IPV4V6': 'ipv4v6'}
AUTH = {'1': 'pap', '2': 'chap', '3': 'chap'}
INTERNET = {'default', '*'}


def common(apn, name, types):
    """The fields every access point gets, in provision.json's terms."""
    entry = {'name': name, 'apn': apn.get('apn') or '', 'type': types}

    protocol = PROTOCOLS.get((apn.get('protocol') or '').upper())
    if protocol:
        entry['protocol'] = protocol

    user, password = apn.get('user'), apn.get('password')
    if user or password:
        entry['username'] = user or ''
        entry['password'] = password or ''
        auth = AUTH.get(apn.get('authtype', ''))
        if auth:
            entry['authentication'] = auth
    else:
        entry['authentication'] = 'none'

    return entry


def mms_proxy(apn):
    proxy, port = apn.get('mmsproxy'), apn.get('mmsport')
    if not proxy:
        return None
    return proxy + ':' + port if port else proxy


def networks(path):
    """Yields ((mcc, mnc), carrier, types, apn) for each whole-network APN."""
    for apn in ET.parse(path).getroot().iter('apn'):
        if apn.get('mvno_type'):
            continue

        mcc, mnc = apn.get('mcc'), apn.get('mnc')
        if not (mcc and mnc):
            continue

        types = {t.strip().lower() for t in (apn.get('type') or '').split(',')}
        yield (mcc, mnc), apn.get('carrier') or '', types, apn


def pick(path):
    """{(mcc, mnc): {'ia': entry, 'mms': entry}}, first one listed wins."""
    picked = {}
    attaches_with_internet = set()

    for key, carrier, types, apn in networks(path):
        found = picked.setdefault(key, {})

        if 'ia' in types:
            if types & INTERNET:
                attaches_with_internet.add(key)
            elif 'ia' not in found:
                found['ia'] = common(apn, carrier or 'Initial attach', ['ia'])

        if 'mms' in types and apn.get('mmsc') and apn.get('apn') \
                and 'mms' not in found:
            entry = common(apn, carrier or 'MMS', ['mms'])
            entry['mmsc'] = apn.get('mmsc')
            proxy = mms_proxy(apn)
            if proxy:
                entry['mmsproxy'] = proxy
            found['mms'] = entry

    # A network that also lists its internet access point as the one to
    # attach with does so already
    for key in attaches_with_internet:
        picked[key].pop('ia', None)

    return picked


def main(path):
    providers = []
    picked = pick(path)

    for (mcc, mnc) in sorted(picked):
        apns = [picked[(mcc, mnc)][t] for t in ('ia', 'mms')
                if t in picked[(mcc, mnc)]]
        if apns:
            providers.append({
                'name': apns[0]['name'],
                'ids': [mcc + mnc],
                'apns': apns,
            })

    json.dump(providers, sys.stdout, indent=2, ensure_ascii=False)
    sys.stdout.write('\n')


if __name__ == '__main__':
    if len(sys.argv) != 2:
        sys.exit('usage: attach-mms-apns.py <apns-conf.xml>')
    main(sys.argv[1])
