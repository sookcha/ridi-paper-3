import hashlib
import sys
import unittest
from importlib import import_module
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'tools'))
rail = import_module('rail-test-dts')


def manifest(blob):
    return hashlib.sha256(blob).hexdigest() + '  hwcfg.bin\n'


class RailCalibrationTest(unittest.TestCase):
    def setUp(self):
        self.blob = bytearray(110)
        self.blob[:16] = b'HW CONFIG v3.1\0F'
        self.blob[16] = 80
        self.blob[0x37:0x39] = (-276).to_bytes(2, 'big', signed=True)

    def test_stock_calibration(self):
        self.assertEqual(rail.code_from_backup(self.blob, manifest(self.blob)), 276)

    def test_reject_other_board(self):
        self.blob[16] = 76
        with self.assertRaisesRegex(ValueError, 'PCB'):
            rail.code_from_backup(self.blob, manifest(self.blob))

    def test_fail_closed(self):
        with self.assertRaisesRegex(ValueError, 'checksum'):
            rail.code_from_backup(self.blob, '')
        self.blob[0x37:0x39] = bytes(2)
        with self.assertRaisesRegex(ValueError, 'calibration'):
            rail.code_from_backup(self.blob, manifest(self.blob))


if __name__ == '__main__':
    unittest.main()
