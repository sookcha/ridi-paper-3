#!/usr/bin/env python3
"""Build the E-Ink boot animation: "Loading" with three dots, one filled dot
moving left to right, centred on white.

Writes android-device/e60qu0/bootanimation.zip (stored, as bootanimation needs).
Frames are small; bootanimation centres them and fills the rest of the panel
with the part's background colour. Each frame is a partial E-Ink update, so
only the dot row changes on the panel.

Needs ImageMagick (convert) and the Roboto font from the Android tree.
"""
import os
import subprocess
import sys
import tempfile
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FONT = os.path.join(ROOT, "android-oreo/external/roboto-fonts/Roboto-Regular.ttf")
OUT = os.path.join(ROOT, "android-device/e60qu0/bootanimation.zip")

WIDTH, HEIGHT = 480, 240
FPS = 3
TEXT = "Loading"
TEXT_SIZE = 56
TEXT_Y = 70          # text centre, from the top
DOT_Y = 170          # dot centre, from the top
DOT_R = 11
DOT_GAP = 44         # centre to centre
DOTS = 3


def frame(path, active):
    cmd = ["convert", "-size", "%dx%d" % (WIDTH, HEIGHT), "xc:white",
           "-font", FONT, "-pointsize", str(TEXT_SIZE), "-fill", "black",
           "-gravity", "north", "-annotate", "+0+%d" % (TEXT_Y - TEXT_SIZE // 2), TEXT,
           "-gravity", "northwest", "-strokewidth", "3", "-stroke", "black"]
    first = WIDTH // 2 - DOT_GAP * (DOTS - 1) // 2
    for i in range(DOTS):
        x = first + i * DOT_GAP
        cmd += ["-fill", "black" if i == active else "white",
                "-draw", "circle %d,%d %d,%d" % (x, DOT_Y, x + DOT_R, DOT_Y)]
    # Pure black and white only: grey anti-aliasing would dither on the panel.
    cmd += ["-colorspace", "Gray", "-threshold", "50%", "-type", "Grayscale",
            "-depth", "8", "PNG8:" + path]
    subprocess.run(cmd, check=True)


def main():
    if not os.path.exists(FONT):
        sys.exit("missing font: " + FONT)
    with tempfile.TemporaryDirectory() as tmp:
        names = []
        for i in range(DOTS):
            name = "part0/%03d.png" % i
            os.makedirs(os.path.join(tmp, "part0"), exist_ok=True)
            frame(os.path.join(tmp, name), i)
            names.append(name)
        # Loop part 0 until boot completes; white background around the frame.
        desc = "%d %d %d\np 0 0 part0 #FFFFFF\n" % (WIDTH, HEIGHT, FPS)
        with zipfile.ZipFile(OUT, "w", zipfile.ZIP_STORED) as z:
            z.writestr("desc.txt", desc)
            for name in names:
                z.write(os.path.join(tmp, name), name)
    print("wrote", OUT)


if __name__ == "__main__":
    main()
