#!/usr/bin/env python3
"""Checks what R8 left of Quartz in samples/r8-lean's release APK.

The sample installs only the kinds it reads (KindRegistry.install) and tells R8 that
KindAutoInstall.installsAllKinds() is false, so every other kind's code must be gone. This reads
the APK's dex files directly (no build-tools needed), groups Quartz's classes by protocol package
(`nip68Picture`, `experimental/kanban`, `nip01Core/relay`, ...) and fails when a package outside
`allowed-packages.txt` survives or the dex outgrows the budget there.

usage: check.py <apk> [--report <file>]   exit 1 on a failure, with the reasons on stderr;
                                           --report appends the table to a markdown file.
       check.py <apk> --measure           prints the measurement only, checks nothing.
"""
import argparse
import collections
import os
import re
import struct
import sys
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
QUARTZ = "com/vitorpamplona/quartz/"
# Packages whose sub-packages are each a unit of their own (a KindModule each, or core's parts).
TWO_LEVEL = {"experimental", "buzz", "marmot", "openagents", "contextvm", "concord", "nip01Core"}


def uleb(buf, pos):
    result = shift = 0
    while True:
        b = buf[pos]
        pos += 1
        result |= (b & 0x7F) << shift
        if b < 0x80:
            return result, pos
        shift += 7


def dex_classes(buf):
    """{class descriptor: 16-bit code units of its methods} for one dex file."""
    if buf[:4] != b"dex\n":
        raise ValueError("not a dex file")
    string_ids_off = struct.unpack_from("<I", buf, 60)[0]
    type_ids_off = struct.unpack_from("<I", buf, 68)[0]
    class_defs_size, class_defs_off = struct.unpack_from("<II", buf, 96)

    def string(idx):
        off = struct.unpack_from("<I", buf, string_ids_off + 4 * idx)[0]
        _, pos = uleb(buf, off)
        end = buf.index(b"\0", pos)
        return buf[pos:end].decode("utf-8", errors="replace")

    def type_name(idx):
        return string(struct.unpack_from("<I", buf, type_ids_off + 4 * idx)[0])

    classes = {}
    for i in range(class_defs_size):
        base = class_defs_off + 32 * i
        class_idx = struct.unpack_from("<I", buf, base)[0]
        class_data_off = struct.unpack_from("<I", buf, base + 24)[0]
        units = 0
        if class_data_off:
            pos = class_data_off
            sizes = []
            for _ in range(4):
                n, pos = uleb(buf, pos)
                sizes.append(n)
            for _ in range(sizes[0] + sizes[1]):
                _, pos = uleb(buf, pos)
                _, pos = uleb(buf, pos)
            for _ in range(sizes[2] + sizes[3]):
                _, pos = uleb(buf, pos)
                _, pos = uleb(buf, pos)
                code_off, pos = uleb(buf, pos)
                if code_off:
                    units += struct.unpack_from("<I", buf, code_off + 12)[0]
        classes[type_name(class_idx)[1:-1]] = units
    return classes


def quartz_group(path):
    parts = path[len(QUARTZ):].split("/")
    if len(parts) == 1:
        return "(root)"
    if parts[0] in TWO_LEVEL and len(parts) > 2:
        return parts[0] + "/" + parts[1]
    return parts[0]


def measure(apk):
    z = zipfile.ZipFile(apk)
    dex_bytes = 0
    classes = {}
    for info in z.infolist():
        if re.fullmatch(r"classes\d*\.dex", info.filename):
            dex_bytes += info.file_size
            classes.update(dex_classes(z.read(info)))
    groups = collections.defaultdict(lambda: [0, 0])
    for name, units in classes.items():
        if name.startswith(QUARTZ):
            g = groups[quartz_group(name)]
            g[0] += 1
            g[1] += units
    return dict(
        apk_bytes=os.path.getsize(apk),
        dex_bytes=dex_bytes,
        classes=len(classes),
        code_units=sum(classes.values()),
        quartz_classes=sum(g[0] for g in groups.values()),
        quartz_code_units=sum(g[1] for g in groups.values()),
        groups=dict(groups),
    )


def read_list(path):
    with open(path) as f:
        return [line.split("#")[0].strip() for line in f if line.split("#")[0].strip()]


def report(m):
    lines = [
        f"apk {m['apk_bytes']} bytes, dex {m['dex_bytes']} bytes",
        f"classes {m['classes']} ({m['code_units']} code units), Quartz {m['quartz_classes']} ({m['quartz_code_units']} code units)",
        "",
        f"{'Quartz package':40s} {'classes':>8s} {'units':>8s}",
    ]
    for k, (c, u) in sorted(m["groups"].items(), key=lambda kv: -kv[1][1]):
        lines.append(f"{k:40s} {c:8d} {u:8d}")
    return "\n".join(lines) + "\n"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("apk")
    ap.add_argument("--report")
    ap.add_argument("--measure", action="store_true")
    args = ap.parse_args()
    m = measure(args.apk)
    text = report(m)
    if args.report:
        with open(args.report, "a") as f:
            f.write("```\n" + text + "```\n")
    print(text)
    if args.measure:
        return 0
    allowed = set(read_list(os.path.join(HERE, "allowed-packages.txt")))
    budget = dict(line.split() for line in read_list(os.path.join(HERE, "budget.txt")))
    failures = []
    for group in sorted(m["groups"]):
        if group not in allowed:
            failures.append(f"Quartz package {group} survived R8 ({m['groups'][group][0]} classes): something in Quartz reaches it without the app installing its kinds, or the app now uses it (then add it to allowed-packages.txt)")
    for key in ("dex_bytes", "quartz_code_units"):
        if m[key] > int(budget[key]):
            failures.append(f"{key} {m[key]} is over the budget of {budget[key]} (tools/r8-lean/budget.txt)")
    for f in failures:
        print("FAIL: " + f, file=sys.stderr)
    if not failures:
        print("OK: only allowed Quartz packages survived, within budget")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
