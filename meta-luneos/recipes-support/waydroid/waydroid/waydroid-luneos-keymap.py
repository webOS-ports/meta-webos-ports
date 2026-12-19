#!/usr/bin/env python3
"""Give Android the phone's physical keyboard layout.

    waydroid-luneos-keymap --generic-kl Generic.kl --generic-kcm Generic.kcm \\
        --out overlay/system/usr/keychars/NAME.kcm

On LuneOS the characters printed on a phone keyboard's keys - Alt+Q giving a
digit on a Titan Pocket - are not produced by the kernel or the compositor but
by the input method: webos-keyboard reads a profile per keyboard from
/usr/share/maliit/plugins/org/luneos/hwkeyboard and resolves the Alt and Sym
levels itself, with BlackBerry-style tap-to-latch keys. Waydroid bypasses the
input method. Android receives the raw keys and types through its own Generic
key character map, so Alt does nothing and the printed symbols cannot be typed.

This writes Android a key character map from the same profile: Android's own
Generic.kcm, taken out of the system image so it matches the Android in use,
with the profile's levels written into it and the keyboard type set to ALPHA.
ALPHA is what Android calls a phone QWERTY, and it gives the modifier keys the
"chorded or toggled" behaviour: a tap latches Shift or Alt for the next key and
a second tap locks it, in every text field built on Android's own widgets.

Exit status: 0 a map was written, 3 no profile matches this phone's keyboards
(the caller removes a map an earlier run left behind), 1 an error.
"""
import argparse
import json
import os
import re
import struct
import sys

PROFILES = "/usr/share/maliit/plugins/org/luneos/hwkeyboard"
DEVICES = "/proc/bus/input/devices"

# The two evdev Alt keys and the kcm modifier each one sets.
ALT_MODIFIER = {56: "lalt", 100: "ralt"}


def read_devices(path):
    """[(name, set of advertised keycodes)] from /proc/bus/input/devices."""
    devices = []
    with open(path, encoding="utf-8", errors="replace") as f:
        text = f.read()
    for line in text.splitlines():
        line = line.strip()
        m = re.match(r'^N: Name="(.*)"$', line)
        if m:
            devices.append([m.group(1), set()])
            continue
        m = re.match(r"^B: KEY=(.*)$", line)
        if not m or not devices:
            continue
        words = m.group(1).split()
        if not words:
            continue
        # As webos-keyboard does: the widest word says how wide a long is,
        # and when none is wide enough to tell, this process's own long.
        widest = max(len(w) for w in words)
        bits = 64 if widest > 8 else struct.calcsize("l") * 8
        keys = set()
        for i, word in enumerate(reversed(words)):
            value = int(word, 16)
            for b in range(bits):
                if value >> b & 1:
                    keys.add(i * bits + b)
        devices[-1][1] = keys
    return devices


def pick_profile(profiles_dir, devices):
    """The profile webos-keyboard would use: the matching one that requires
    the most keys, the first by file name on a tie."""
    best = None
    for name in sorted(os.listdir(profiles_dir)):
        if not name.endswith(".json"):
            continue
        try:
            with open(os.path.join(profiles_dir, name), encoding="utf-8") as f:
                profile = json.load(f)
        except (OSError, ValueError):
            continue
        match = profile.get("match", {})
        names = match.get("inputDeviceNames", [])
        required = [int(k) for k in match.get("requireKeys", [])]
        if best is not None and len(required) <= best[1]:
            continue
        for dev_name, keys in devices:
            if dev_name in names and all(k in keys for k in required):
                best = (profile, len(required))
                break
    return best[0] if best else None


def read_kl(path):
    """evdev scancode -> Android key name, from a .kl file."""
    keys = {}
    with open(path, encoding="utf-8") as f:
        for line in f:
            parts = line.split("#", 1)[0].split()
            if len(parts) >= 3 and parts[0] == "key" and parts[1].isdigit():
                keys.setdefault(int(parts[1]), parts[2])
    return keys


def kcm_char(ch):
    if ch in ("'", "\\"):
        return "'\\" + ch + "'"
    if " " <= ch <= "~":
        return "'" + ch + "'"
    return "'\\u{:04x}'".format(ord(ch))


def spec_items(spec):
    """'shift, capslock' -> [{'shift'}, {'capslock'}]; 'shift+alt' -> [{'shift','alt'}]."""
    return [set(p.strip().split("+")) for p in spec.split(",")]


def edit_block(lines, overrides):
    """Write the overrides - {modifier: char} - into one key block.

    A behaviour line whose modifiers would also catch one of the overridden
    combinations is dropped, so the profile's character is the one Android
    finds whichever order it looks in. 'alt' is either Alt key, so it goes
    whenever lalt or ralt is overridden.
    """
    def clashes(item):
        for mod in overrides:
            if item == {mod}:
                return True
            if mod in ("lalt", "ralt") and item == {"alt"}:
                return True
        return False

    out = []
    for line in lines:
        m = re.match(r"^\s*([a-z+, ]+?)\s*:\s*(.*)$", line)
        if not m or m.group(1).strip() == "label":
            out.append(line)
            continue
        items = spec_items(m.group(1))
        kept = [i for i in items if not clashes(i)]
        if len(kept) == len(items):
            out.append(line)
        elif kept:
            out.append("    {:<36}{}".format(
                ", ".join("+".join(sorted(i)) for i in kept) + ":", m.group(2)))
    for mod, ch in overrides.items():
        out.append("    {:<36}{}".format(mod + ":", kcm_char(ch)))
    return out


def build_kcm(generic_kcm, kl, profile):
    levels = profile.get("levels", {})
    # The Alt level goes under "alt", either Alt key, not the side the key is
    # on: a tapped Alt is latched by Android's text fields as plain
    # META_ALT_ON, with no side, and a "ralt" entry never matches it. A Sym
    # level on the other Alt key keeps its side, and is written after the Alt
    # entries, because Android tries a key's last behaviour first.
    alt_mods = ["alt"] if any(k in ALT_MODIFIER for k in profile.get("altKeys", [])) else []
    sym_mods = [ALT_MODIFIER[k] for k in profile.get("symKeys", []) if k in ALT_MODIFIER]

    # Android key name -> {modifier: char}
    wanted = {}

    def add(level, mods):
        for code, ch in levels.get(level, {}).items():
            name = kl.get(int(code))
            if name is None:
                continue
            for mod in mods:
                wanted.setdefault(name, {})[mod] = ch

    add("base", ["base"])
    add("shift", ["shift"])
    add("alt", alt_mods)
    add("sym", sym_mods)

    out = ["# Generated by waydroid-luneos-keymap from the {} keyboard profile".format(
               profile.get("name", "?")),
           "# and this Android's Generic.kcm. Do not edit: it is rewritten at",
           "# every start of the container.", ""]
    block = None
    seen = set()
    for line in generic_kcm.splitlines():
        if block is not None:
            if line.strip() == "}":
                out.extend(edit_block(block[1], wanted.get(block[0], {})))
                out.append(line)
                block = None
            else:
                block[1].append(line)
            continue
        if re.match(r"^type\s+", line):
            out.append("type ALPHA")
            continue
        m = re.match(r"^key\s+(\S+)\s*\{\s*$", line)
        if m:
            block = (m.group(1), [])
            seen.add(m.group(1))
            out.append(line)
            continue
        out.append(line)

    # A key the profile gives characters to that Generic.kcm has no block for.
    for name in sorted(set(wanted) - seen):
        out.append("")
        out.append("key {} {{".format(name))
        out.extend(edit_block([], wanted[name]))
        out.append("}")
    return "\n".join(out) + "\n"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--profiles", default=PROFILES)
    ap.add_argument("--devices", default=DEVICES)
    ap.add_argument("--generic-kl", required=True)
    ap.add_argument("--generic-kcm", required=True)
    ap.add_argument("--out", required=True)
    args = ap.parse_args()

    if not os.path.isdir(args.profiles):
        return 3
    profile = pick_profile(args.profiles, read_devices(args.devices))
    # A legend-only profile claims no level keys: its keyboard's driver already
    # sends the keycode for the character, which Generic.kcm types as it is.
    if profile is None or not (profile.get("altKeys") or profile.get("symKeys")
                               or profile.get("levels", {}).get("base")
                               or profile.get("levels", {}).get("shift")):
        return 3

    with open(args.generic_kcm, encoding="utf-8") as f:
        generic = f.read()
    kcm = build_kcm(generic, read_kl(args.generic_kl), profile)

    tmp = args.out + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        f.write(kcm)
    os.replace(tmp, args.out)
    print(profile.get("name", "?"))
    return 0


if __name__ == "__main__":
    sys.exit(main())
