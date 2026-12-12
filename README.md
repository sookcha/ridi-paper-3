# RIDI Paper 3 (E60QU0) Android bring-up

**Status:** Linux 4.9.17 RAM boot verified on the Paper 3. v5 reached userspace and wrote `artifacts/ramprobe-v5-sd.txt` to the external card; v6 fixed USB and returned `artifacts/ramprobe-v6-usb.txt` over CDC ACM. Both internal eMMC and external microSD enumerated. v7 registered Cypress touch and GPIO keys (`artifacts/ramprobe-v7-usb.txt`); live touches, button presses, and orientation have not been verified. No internal filesystems were mounted by the probe. Temporary TWRP booted successfully and stock boot, recovery, the pre-system eMMC area, HWCFG and E-Ink firmware were backed up and checksummed under `stock/boot-backup/`. No Android build has booted. This is not a ROM or a flashable image.

## What is known

| Item | Paper 3 observation |
| --- | --- |
| SoC / RAM | i.MX6SoloLite, Cortex-A9 ARMv7, about 1 GiB |
| Stock | Android 4.4.2, Linux 3.0.35, board `E60QU0` |
| Display | EPDC reports 1448×1072 at an 80 MHz pixel clock; Android exposes 1072×1448 portrait, density 320. The stock waveform identifies panel `ED060KH7C1`. |
| Touch | Cypress `cyttsp5_i2c_adapter`, SoC I2C1 at 0x24; raw coordinate maxima 1447×1071 |
| PMIC / frontlight | Ricoh619 on I2C3 at 0x32; LM3630A frontlight on I2C2 at 0x36 |
| EPD power | SY7636 on I2C2 at 0x62; stock logs report VCOM from HWCFG at −2.76 V for this unit. Do not treat it as a default for other units. |
| Wi-Fi | RTL8821CS firmware and SDIO ID `024c:c821` observed in temporary TWRP. |
| Storage | USDHC4 internal eMMC, USDHC2 external microSD; stock `/data` currently p4, `/system` p5, `/cache` p6, `/device` p8 |
| Boot | Legacy Android image with 2048-byte pages. Customizer loads kernel at `0x80808000`, ramdisk at `0x81800000`, tags at `0x80800100`. |

The Paper Pro Android 8.0 port targets the same SoC but a different board (`E70Q10`), panel, EPD power controller, touch I2C bus, Wi-Fi and partition layout. Do not use its images, waveform, panel voltages or storage tools on the Paper 3. The old Paper 3 command line names `E060SCM`, but the running stock driver selects its real mode from Netronix HWCFG, not that default name.

## Safe test order

1. From powered off, wait 30 seconds, hold **Quick + Page Up**, and press **Power**. Verify only the intended reader is in `fastboot devices -l`. Software reboot to bootloader has not reliably entered fastboot.
2. For backups, use **only** `fastboot -s SERIAL boot ~/ridi3_customizer_R07/boot_ridi3_r_R02`, the temporary TWRP image named in the customizer’s `_install.cmd`. Do not run the full customizer; it includes flash, format and wipe operations. When `adb devices` lists TWRP, run `./tools/backup-boot.sh RECOVERY_ADB_SERIAL stock/boot-backup` to copy and hash the actual boot and recovery partitions. These two files are not a full user-data or device recovery backup.
3. Return to fastboot (`adb reboot fastboot` worked from temporary TWRP). Verify the Paper 3 again, then use `fastboot -s SERIAL boot artifacts/e60qu0-ramprobe-v6.img`. **Do not flash it.** It exceeds the ~6 MiB boot partition. This test keeps the E‑Ink display disabled, so the screen may retain its previous image. The v2 and later images load their ramdisk at `0x84000000`, avoiding the 4.9 decompressor's overlap with the stock address.
4. v6 enumerates as `E60QU0-Linux-RAM-probe` (VID:PID `1f85:6ae4`). Run `artifacts/usb-env/bin/python tools/read-ramprobe.py` to read its kernel version, partition detection, and mount information. It also blinks the status LED, creates `RIDI-E60QU0-V6.TXT` on a supported external SD card (without overwriting an existing file), unmounts the card, and attempts to reboot to stock after about a minute. It does not mount internal storage or install Android.

## Rebuild on this host

Source checkouts are under `sources/`:

- [RIDI stock kernel](https://github.com/ridi/linux-ridipaper) `eff65440383d94c361c3ce6cc6240f9dc51cbb85`, plus RIDI stock U‑Boot.
- [Paper Pro Linux kernel](https://github.com/INO-33/ridi-paper-pro-linux-kernel) `09b6ac31491ce63778a91ce29f459ea8788eaa92`.
- [Android ARM GCC 4.9](https://android.googlesource.com/platform/prebuilts/gcc/linux-x86/arm/arm-linux-androideabi-4.9/) `d912247d868e39b5e3d8686009ffa0306388d6ef`.
- Paper Pro reference Android manifest/device/patch repos, and the pinned NXP Oreo device and hardware trees.

```sh
./tools/build-kernel.sh
./tools/pack-ramprobe.sh ~/ridi3_customizer_R07/boot_ridi3_p4 artifacts/e60qu0-ramprobe-rebuilt.img
python3 -m unittest discover -s tests -v
```

## E-Ink work in progress

`kernel/0001-epdc-e60qu0-timings.patch` adds the stock PENG060D timings, 8-bit bus, and portrait framebuffer setup to the 4.9 EPDC driver. The patched object compiles. The Paper 3 cannot fall back to the default or Paper Pro waveform. `tools/stage-waveform.py stock/boot-backup STAGING_DIR` verifies the private backup checksum, NTX descriptor, exact eMMC payload, and ED060KH7C1 identity before staging firmware under `lib/firmware/imx/epdc/`.

EPDC is deliberately still disabled in the RAM test. v8 verified I2C communication with the SY7636 at `1-0062` and no panel rail activity. v9 then ran one opt-in rail cycle using the checksum-verified HWCFG from this unit: the status register and power-good pin agreed on assertion and deassertion, the temperature register returned `0x1f` with the rails on, and logic power shut down with result 0. See `artifacts/ramprobe-v9-usb.txt`. The VCOM GPIO was held low, so this did not verify VCOM output or any refresh. A normal `build-kernel.sh` does **not** enable the test cycle; `RAIL_PROBE_BACKUP` opts in and supplies per-unit calibration. v10 connected those operations and verified the first Mode0 update on the connected Paper 3 from the kernel side: `/proc/fb` exposed `mxc_epdc_fb` at 1072×1448 portrait, the driver parsed the backed-up 0x43 waveform, asserted both power-good signals, raised VCOM, submitted Mode0, observed LUT idle, then dropped VCOM and confirmed rail shutdown. See `artifacts/ramprobe-v10-settled.txt`. The owner also confirmed that the panel cleared. `DISPLAY_PROBE_BACKUP` explicitly opts into this one-shot image; the cutoff is five seconds if the update path stalls. `DISPLAY_RUNTIME_PROBE=1` enables a separate diagnostic variant limited to two framebuffer update requests and three rail cycles. In v11 the full-frame border update completed; the partial-update wait expired before the previous power cycle finished settling (`artifacts/ramprobe-v11-usb.txt`). v12 waits for confirmed logic power-off before submitting the partial update; both update ioctls passed and all three rail cycles shut down cleanly (`artifacts/ramprobe-v12-usb.txt`). Never flash either diagnostic. The stock mode sets the controller CE count to 3, but the stock board does not mux SDCE2 as an EPDC pin; do not copy a three-CE pin group (the stock tree uses that pad for the frontlight). The Paper Pro's TPS65185 rail code is not a substitute.

## Android target

The pinned Paper Pro/NXP Oreo manifest synced under `android-oreo/` and 28 patched reference project trees were verified. Java 8 and local, checksum-verified Python 2/legacy libraries run on this host (`tools/oreo-host-snapshot.patch` redirects stale package URLs without changing the package digests). `android-device/e60qu0/` defines the minimal `e60qu0_bringup-eng` product. `tools/build-oreo.sh check` passed; The host-only build of `ramdisk`, `systemimage` and `vendorimage` completed in 27:39 at -j10 (`artifacts/oreo-build.log`): `ramdisk.img` 1.7 MB, sparse `system.img` 326 MB (298 MB of files) and sparse `vendor.img` 7.6 MB, with `gralloc.imx6`, `hwcomposer.imx6`, `lights.imx6` and `libGLES_android`, under `artifacts/oreo-out/target/product/e60qu0/`, fingerprint `RIDI/e60qu0_bringup/e60qu0:8.0.0/OPD1.170816.018/sookch12120503:eng/test-keys`. These images have not run on the device. The first attempt stopped at step 152 because the host's curl 8 rejects Jack's not-yet-created `server.pem`, so `jack-admin` never launched the Jack server (`artifacts/oreo-build-jack-curl8-failure.log`). `build-oreo.sh` now applies `tools/jack-admin-curl8.patch` to `prebuilts/sdk` once after each sync. The prebuilt bison 2.7 is the only i386 host tool the build uses, and this host has no 32-bit loader, so `tools/install-bison-wrapper.sh` runs it through Ubuntu's i386 libc, libstdc++ and libgcc packages extracted into `host-compat/i386/`. Their hashes, checked against the signed archive index, are in `host-compat/i386/SOURCE.txt`. The build also calls `zip` and `unzip`, which this host lacks; `build-oreo.sh` appends Ubuntu's packages extracted into `host-compat/amd64/` to the end of `PATH`. No system packages were installed. Its fstab names only the external USDHC2 controller. The card currently inserted has a single exFAT partition; it is not configured as a boot medium for this Android build and has not been repartitioned. Android has not booted yet.

NXP published an i.MX Android 7.1.2 BSP (`n7.1.2_2.0.0-ga`). The initial Linux/boot work is independent of which Android version is built. **Android 8.0 is the strongest higher-version candidate** because the Paper Pro port already pairs NXP's Oreo i.MX6SoloLite BSP with a working E‑Ink Android graphics path. Android 9+ is not established for this board. It would need separate kernel, graphics, and power-management work; stock Android lacks Treble and cannot simply boot a GSI. Neither 7.1 nor 8.0 has current Android security support.

Next milestones: pack the Paper 3 4.9 kernel with this ramdisk into a legacy RAM-boot image, prepare a dedicated external boot medium without touching internal `/data`, and verify live touch and key events and the Android graphics path; then test Wi-Fi, frontlight, charging and suspend. No internal partition changes are part of this stage.
