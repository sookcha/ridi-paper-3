#!/usr/bin/env python3
"""Read the E60QU0 RAM probe over its CDC ACM interface (requires PyUSB)."""
import argparse
import sys
import time

import usb.core
import usb.util


def probe():
    for dev in usb.core.find(find_all=True, idVendor=0x1f85, idProduct=0x6ae4):
        try:
            if dev.product in ('E60QU0-Linux-RAM-probe', 'E60QU0 Linux RAM probe'):
                return dev
        except usb.core.USBError:
            pass
    return None


def read(dev):
    cfg = dev.get_active_configuration()
    control, = [intf for intf in cfg if intf.bInterfaceClass == 2]
    data, = [intf for intf in cfg if intf.bInterfaceClass == 10]
    endp, = [ep for ep in data if usb.util.endpoint_direction(ep.bEndpointAddress) == usb.util.ENDPOINT_IN]
    claimed, detached = [], []
    try:
        for intf in (control.bInterfaceNumber, data.bInterfaceNumber):
            if dev.is_kernel_driver_active(intf):
                dev.detach_kernel_driver(intf)
                detached.append(intf)
            usb.util.claim_interface(dev, intf)
            claimed.append(intf)
        dev.ctrl_transfer(0x21, 0x22, 3, control.bInterfaceNumber, None, timeout=2000)
        packet = b''
        start, end = b'=== E60QU0 RAM probe ===', b'=== end E60QU0 report ==='
        deadline = time.monotonic() + 8
        while time.monotonic() < deadline and len(packet) < 65536:
            try:
                packet += bytes(endp.read(512, timeout=1000))
            except usb.core.USBTimeoutError:
                continue
            i = packet.find(start)
            j = packet.find(end, i + len(start)) if i >= 0 else -1
            if j >= 0:
                return packet[i:j + len(end)].decode('utf-8', errors='replace')
        raise SystemExit('Probe enumerated but no complete report was received.')
    finally:
        for intf in reversed(claimed):
            usb.util.release_interface(dev, intf)
        for intf in reversed(detached):
            dev.attach_kernel_driver(intf)
        usb.util.dispose_resources(dev)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--wait', default=30, type=int, metavar='SECONDS')
    args = parser.parse_args()
    deadline = time.monotonic() + args.wait
    while True:
        dev = probe()
        if dev is not None:
            print(read(dev))
            return
        if time.monotonic() >= deadline:
            sys.exit('E60QU0 RAM probe did not enumerate or is not accessible.')
        time.sleep(0.5)


if __name__ == '__main__':
    main()
