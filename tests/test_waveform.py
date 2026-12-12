import hashlib
import struct
import sys
import unittest
from pathlib import Path
from importlib import import_module

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'tools'))
wave = import_module('stage-waveform')


class WaveformTest(unittest.TestCase):
    def test_only_original_panel_payload_is_staged(self):
        blob = bytearray(1024)
        blob[0x10] = 0x43
        blob[-len(wave.PANEL):] = wave.PANEL
        start = wave.WAVEFORM_SECTOR * 512
        hdr = wave.NTX_MAGIC + bytes(4) + struct.pack('<I', len(blob)) + bytes(4)
        prefix = bytes(start - 16) + hdr + blob
        manifest = hashlib.sha256(blob).hexdigest() + '  ' + wave.NAME + '\n'
        self.assertEqual(blob, wave.validated_waveform(blob, prefix, manifest))
        with self.assertRaisesRegex(ValueError, 'SHA256SUMS'):
            wave.validated_waveform(blob, prefix, '')
        with self.assertRaisesRegex(ValueError, 'not the exact payload'):
            wave.validated_waveform(blob, prefix[:-1] + b'X', manifest)
        with self.assertRaisesRegex(ValueError, 'descriptor'):
            wave.validated_waveform(blob, bytes(start) + blob, manifest)


if __name__ == '__main__':
    unittest.main()
