import gzip
import struct
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'tools'))
import bootimg


class BootImageTest(unittest.TestCase):
    def setUp(self):
        self.kernel = bytes(36) + bootimg.ZIMAGE_MAGIC + bytes(29)
        self.dtb = bootimg.FDT_MAGIC + bytes(24)
        self.ramdisk = gzip.compress(b'test data')
        header = bootimg.HEADER.pack(bootimg.MAGIC, len(self.kernel), 0x80808000,
                                    len(self.ramdisk), 0x81800000, 0, 0x81700000,
                                    0x80800100, 2048, 0, 0, b'test', b'args', b'')
        self.template = header.ljust(2048, b'\0') + self.kernel.ljust(2048, b'\0') + self.ramdisk

    def test_layout(self):
        data = bootimg.pack(self.template, self.kernel, self.dtb, self.ramdisk)
        ksize, kaddr, rsize, raddr, tags, page, cmdline = bootimg.inspect(data)
        self.assertEqual((kaddr, raddr, tags, page), (0x80808000, 0x84000000, 0x80800100, 2048))
        self.assertEqual(data[page:page + ksize], self.kernel + self.dtb)
        pos = page + bootimg.align(ksize, page)
        self.assertEqual(data[pos:pos + rsize], self.ramdisk)
        self.assertIn(b'rdinit=/init', cmdline)

    def test_reject_truncation(self):
        with self.assertRaises(ValueError):
            bootimg.inspect(self.template[:-1])

    def test_reject_other_addresses(self):
        data = bytearray(self.template)
        struct.pack_into('<I', data, 12, 0x82808000)
        with self.assertRaises(ValueError):
            bootimg.pack(data, self.kernel, self.dtb, self.ramdisk)

    def test_reject_unknown_payloads(self):
        for parts in ((b'invalid', self.dtb, self.ramdisk),
                      (self.kernel, b'invalid', self.ramdisk),
                      (self.kernel, self.dtb, b'invalid')):
            with self.subTest(parts=parts), self.assertRaises(ValueError):
                bootimg.pack(self.template, *parts)


if __name__ == '__main__':
    unittest.main()
