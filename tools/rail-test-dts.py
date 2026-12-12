#!/usr/bin/env python3
"""Create a one-device E60QU0 rail-cycle DT from the target's private HWCFG."""
import argparse
import hashlib
from pathlib import Path


def code_from_backup(blob, manifest):
    hashes = [words[0] for line in manifest.splitlines()
              if len(words := line.split()) == 2 and words[1] == 'hwcfg.bin']
    if hashes != [hashlib.sha256(blob).hexdigest()]:
        raise ValueError('HWCFG checksum does not match the backup')
    if len(blob) != 110 or blob[:16] != b'HW CONFIG v3.1\0F' or blob[16] != 80:
        raise ValueError('unexpected HWCFG format or PCB (expected E60QU0)')
    if blob[16 + 35] != 0:
        raise ValueError('HWCFG does not describe the verified 8-bit panel bus')
    mv10 = int.from_bytes(blob[0x37:0x39], 'big', signed=True)
    if not -500 <= mv10 < 0:
        raise ValueError('invalid VCOM calibration')
    return -mv10


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('backup', type=Path)
    p.add_argument('base_dts', type=Path)
    p.add_argument('test_dts', type=Path)
    p.add_argument('--mode0-overlay', type=Path, help='opt into one EPDC init refresh')
    p.add_argument('--runtime-probe', action='store_true', help='also allow two diagnostic updates')
    p.add_argument('--android', type=Path, metavar='DTSI',
                   help='Android runtime: unlimited checked refreshes plus Wi-Fi (requires --mode0-overlay)')
    a = p.parse_args()
    if a.runtime_probe and not a.mode0_overlay:
        p.error('--runtime-probe requires --mode0-overlay')
    if a.android and (not a.mode0_overlay or a.runtime_probe):
        p.error('--android requires --mode0-overlay and replaces --runtime-probe')
    cfg = (a.backup / 'hwcfg.bin').read_bytes()
    checksum = (a.backup / 'SHA256SUMS').read_text(encoding='ascii')
    code = code_from_backup(cfg, checksum)
    base = a.base_dts.read_text(encoding='utf-8')
    dts = base + f'\n&e60qu0_screen_pmic {{\n\tridi,test-vcom-code = <{code}>;\n}};\n'
    if a.mode0_overlay:
        dts += a.mode0_overlay.read_text(encoding='utf-8')
    if a.runtime_probe:
        dts += ('\n&e60qu0_screen_pmic { ridi,cycle-budget = <3>; };\n'
                '&epdc { ridi,runtime-probe; };\n'
                '&pxp { status = "okay"; };\n')
    if a.android:
        dts += a.android.read_text(encoding='utf-8')
    a.test_dts.write_text(dts, encoding='utf-8')
    test = 'one Mode0 refresh' if a.mode0_overlay else 'one rail cycle with VCOM gate off'
    if a.runtime_probe:
        test += ' and at most two diagnostic runtime updates'
    if a.android:
        test = 'Android runtime display (unlimited checked refreshes) and USDHC3 Wi-Fi'
    print(f'Opt-in hardware test: {test}; stock VCOM {-10 * code} mV')


if __name__ == '__main__':
    main()
