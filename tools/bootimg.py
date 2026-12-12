#!/usr/bin/env python3
"""Inspect old NTX Android boot images or pack an E60QU0 RAM-only test image."""
import argparse
import hashlib
import struct
from pathlib import Path

MAGIC = b'ANDROID!'
HEADER = struct.Struct('<8s10I16s512s32s')
ZIMAGE_MAGIC = b'\x18\x28\x6f\x01'
FDT_MAGIC = b'\xd0\x0d\xfe\xed'
CMDLINE = (b'console=ttymxc0,115200 rdinit=/init androidboot.hardware=E60QU0 loglevel=7 '
           b'g_serial.idVendor=0x1f85 g_serial.idProduct=0x6ae4 g_serial.iProduct=E60QU0-Linux-RAM-probe')
# Headless Android bring-up. Permissive SELinux until the E60QU0 policy exists.
ANDROID_CMDLINE = (b'console=ttymxc0,115200 rdinit=/init androidboot.hardware=E60QU0 '
                   b'androidboot.selinux=permissive androidboot.serialno=E60QU0RAMBOOT loglevel=7')


def inspect(blob):
    magic, ksize, kaddr, rsize, raddr, second, _, tags, page, dt, unused, name, args, digest = HEADER.unpack_from(blob)
    if magic != MAGIC or page != 2048 or second or dt or unused or not ksize or not rsize:
        raise ValueError('unsupported NTX boot header')
    offset = page + align(ksize, page)
    if len(blob) < offset + rsize or blob[page + 36:page + 40] != ZIMAGE_MAGIC:
        raise ValueError('truncated image or invalid ARM zImage magic')
    return ksize, kaddr, rsize, raddr, tags, page, args.split(b'\0', 1)[0]


def align(n, page):
    return (n + page - 1) // page * page


def pack(template, kernel, dtb, ramdisk, cmdline=CMDLINE, name=b'E60QU0-RAMPROBE'):
    _, kaddr, _, raddr, tags, page, _ = inspect(template)
    if kernel[36:40] != ZIMAGE_MAGIC or dtb[:4] != FDT_MAGIC:
        raise ValueError('expected an ARM zImage and a flattened device tree')
    if ramdisk[:2] != b'\x1f\x8b':
        raise ValueError('expected a gzip-compressed initramfs')
    if (kaddr, raddr, tags) != (0x80808000, 0x81800000, 0x80800100):
        raise ValueError('unexpected Paper 3 load addresses')
    # The zImage decompressor relocates itself, so even non-overlapping stock
    # load ranges can lose the ramdisk. The sibling's verified 4.9 probe uses
    # this higher i.MX6SL address with the same zImage kernel start.
    raddr = 0x84000000
    payload = kernel + dtb
    if kaddr + len(payload) >= raddr:
        raise ValueError('kernel and initramfs load regions overlap')
    digest = hashlib.sha1(payload + struct.pack('<I', len(payload)) + ramdisk +
                          struct.pack('<II', len(ramdisk), 0)).digest()
    head = HEADER.pack(MAGIC, len(payload), kaddr, len(ramdisk), raddr, 0, 0x81700000,
                       tags, page, 0, 0, name, cmdline, digest)
    return b''.join(x.ljust(align(len(x), page), b'\0') for x in (head, payload, ramdisk))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('template', type=Path)
    parser.add_argument('--pack', nargs=4, metavar=('ZIMAGE', 'DTB', 'RAMDISK', 'OUTPUT'), type=Path)
    parser.add_argument('--android', action='store_true',
                        help='use the headless Android command line instead of the probe one')
    parser.add_argument('--cmdline', help='Android command line to use instead of the default')
    args = parser.parse_args()
    src = args.template.read_bytes()
    data = src
    if args.pack:
        kernel, dtb, ramdisk, output = args.pack
        extra = {'cmdline': ANDROID_CMDLINE, 'name': b'E60QU0-ANDROID'} if args.android else {}
        if args.cmdline is not None:
            extra['cmdline'] = args.cmdline.encode('ascii')
        data = pack(src, kernel.read_bytes(), dtb.read_bytes(), ramdisk.read_bytes(), **extra)
        # Check the encoded header before publishing a new image. Never overwrite.
        inspect(data)
        with output.open('xb') as f:
            f.write(data)
    ksize, kaddr, rsize, raddr, tags, page, cmdline = inspect(data)
    print(f'kernel={ksize} @ {kaddr:#x}; ramdisk={rsize} @ {raddr:#x}; tags={tags:#x}; page={page}')
    print(cmdline.decode('ascii'))
    print('SHA256:', hashlib.sha256(data).hexdigest())


if __name__ == '__main__':
    main()
