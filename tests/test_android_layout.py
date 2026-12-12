import unittest
from pathlib import Path


class AndroidLayoutTest(unittest.TestCase):
    def test_every_mount_is_qualified_by_external_usdhc2(self):
        root = Path(__file__).resolve().parents[1]
        fstab = root / 'android-device/e60qu0/fstab.E60QU0'
        rows = [line.split() for line in fstab.read_text().splitlines()
                if line and not line.lstrip().startswith('#')]
        self.assertEqual(len(rows), 3)
        for idx, (source, target, fs, flags, manager) in enumerate(rows, 2):
            self.assertEqual(source,
                             '/dev/block/platform/soc0/soc/2100000.aips-bus/2194000.usdhc/by-num/p'
                             + str(idx))
            self.assertEqual(target, {2: '/system', 3: '/vendor', 4: '/data'}[idx])
            self.assertEqual(fs, 'ext4')
            self.assertEqual(manager, 'wait')
            if idx < 4:
                self.assertEqual(flags, 'ro,noload')


if __name__ == '__main__':
    unittest.main()
