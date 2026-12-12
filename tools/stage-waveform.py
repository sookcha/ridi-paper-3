#!/usr/bin/env python3
"""Stage this unit's verified waveform from a private backup into an initramfs tree."""
import argparse
import hashlib
import struct
from pathlib import Path

NAME = 'epdc-waveform.bin'
PANEL = b'ED060KH7C1'
NTX_MAGIC = bytes.fromhex('fff5afff')
WAVEFORM_SECTOR = 14336


def validated_waveform(blob, prefix, manifest):
    digests = [line.split()[0] for line in manifest.splitlines()
               if len(line.split()) == 2 and line.split()[1] == NAME]
    if digests != [hashlib.sha256(blob).hexdigest()]:
        raise ValueError('waveform does not match SHA256SUMS')
    start = WAVEFORM_SECTOR * 512
    hdr = prefix[start - 16:start]
    if len(hdr) != 16 or hdr[:4] != NTX_MAGIC:
        raise ValueError('missing NTX waveform descriptor in the same backup')
    size, = struct.unpack_from('<I', hdr, 8)
    if not 1024 <= size <= (10 << 20) or size != len(blob) or prefix[start:start + size] != blob:
        raise ValueError('waveform is not the exact payload from the eMMC backup')
    if blob[0x10] != 0x43 or PANEL not in blob[-512:]:
        raise ValueError('unexpected ED060KH7C1 waveform header or panel identity')
    return blob


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('backup', type=Path, help='private backup directory for the target reader')
    parser.add_argument('staging_dir', type=Path, help='host initramfs staging directory')
    args = parser.parse_args()
    blob = validated_waveform((args.backup / NAME).read_bytes(),
                             (args.backup / 'emmc-prefix-before-system.img').read_bytes(),
                             (args.backup / 'SHA256SUMS').read_text(encoding='ascii'))
    out = args.staging_dir / 'lib/firmware/imx/epdc/epdc_ED060KH7C1.fw'
    out.parent.mkdir(parents=True, exist_ok=True)
    with out.open('xb') as f:
        f.write(blob)
    print(f'{out}: {len(blob)} bytes, SHA256 {hashlib.sha256(blob).hexdigest()}')


if __name__ == '__main__':
    main()
