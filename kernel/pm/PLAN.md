# E60QU0 power management plan (Linux 4.9.17 / Android 8)

> **Status (2026-12-12):** steps 1-5 are applied (kernel/e60qu0-android.dtsi,
> kernel/sy7636-e60qu0-probe.c, tools/build-kernel.sh, android-device/e60qu0/init.E60QU0.rc)
> and the drafts were removed. v14: RTC-alarm suspend/resume verified (29 s, woke on
> PMIC IRQ). Still to do: key/cover/USB wake, long loop, remove the bring-up wake lock,
> Wi-Fi associated suspend, step 6 (battery SOC).

Host-only research. Nothing here is applied. Paths are relative to
`/home/sookcha/ridipaper-port/` unless absolute. Abbreviations:
`K49` = `sources/ridi-paper-pro-linux-kernel`, `K30` = `sources/linux-ridipaper`,
`PP` = `android-oreo/device/ridi/e70q10`.

## Files in this directory

| File | What |
| --- | --- |
| `dts/e60qu0-pm-1-pmic-readonly.dtsi` | RC5T619 on I2C3 @0x32, regulators always-on, no IRQ, no voltage ranges |
| `dts/e60qu0-pm-2-cpu-power.dtsi` | anatop `vin-supply` -> DC3/DC1, restore `vbus-wakeup-supply`; 2b DC3 range commented |
| `dts/e60qu0-pm-3-pmic-irq.dtsi` | PMIC INT# GPIO5_11, IRQ domain, wake, PMIC poweroff |
| `dts/e60qu0-pm-4-frontlight.dtsi` | FL_EN hog GPIO2_10, LM3630A @0x36 (5/5, then 10/5), LED relabel `ridi:green` |
| `dts/e60qu0-pm-5-suspend.dtsi` | key wake sources, optional hall SW_LID, GPU disabled |
| `config/pm-android.config` | kernel symbols per step |
| `patches/0001-sy7636-e60qu0-system-suspend.patch` | system-sleep PM ops for `kernel/sy7636-e60qu0-probe.c` |
| `android/` | lights HAL packages/props, manifest entry, init.rc lines, overlay |
| `test/compile-test.sh`, `test/dtb-test.sh` | host compile tests (private O=/OUT dirs) |
| `test/pm-check.sh` | device-side read-only status dump (push and run as root) |

Compile results (2026-12-12): `test/dtb-test.sh 1..5` builds each cumulative DTB
(base + mode0 + android + steps 1..N) with no new warnings; the decompiled DTB
shows the expected nodes. `test/compile-test.sh` built a full zImage with
`CPU_IDLE=y SUSPEND=y PM_SLEEP=y PM_AUTOSLEEP=y PM_WAKELOCKS=y` from the current
Android `.config`, in `/tmp/claude-1000/s/549825529418/pm-build`, with no
warnings in cpuidle-imx6sl, pm-imx6, busfreq, rn5t618*, rtc-ricoh619 or
mxc_epdc_fb. The patched SY7636 driver compiles with `-Werror` as an external
module against that tree. Only "exported twice" was reported, because the same
driver is also built in. Nothing has run on hardware.

## Key findings

### Q1: Battery, charger and fuel gauge

* **The 4.9 tree already has the RC5T619 stack.** The Paper Pro also uses the
  RC5T619 (`K49/arch/arm/boot/dts/imx6sl-e70q10.dts:272-357`, same I2C3 @0x32, same INT#
  GPIO5_11). Backported drivers: `K49/drivers/mfd/rn5t618.c` (RC5T619 cells
  :39-44, bank-aware regmap :86-114, opt-in IRQ domain :327-361),
  `drivers/regulator/rn5t618-regulator.c` (RC5T619 table :85-106),
  `drivers/power/supply/rn5t618_power.c` (battery/adp/usb supplies),
  `drivers/rtc/rtc-ricoh619.c`. All four are already `=y` in
  `artifacts/kernel-android/.config` (MFD_RN5T618, REGULATOR_RN5T618,
  RN5T618_POWER, RTC_DRV_RICOH619; RTC_DRV_SNVS off). **No port from 3.0.35 is
  needed. Only a DT node is missing.** For comparison, as far as I know mainline
  4.9 `rn5t618` supports only RN5T567/RN5T618 regulators. RC5T619 MFD, power and
  RTC support arrived around v5.7–5.8; this tree's copies say "Copyright 2020
  Andreas Kemnade ... Backport adaptation 2026" (`rn5t618_power.c:1-14`).
  Don't port the 3.0 drivers (`K30/drivers/power/ricoh619-battery.c` alone is
  7109 lines and NTX-HWCFG-coupled).
* **Never set `ricoh,ridi-stock-battery` on E60QU0.** That mode writes a
  hard-coded Paper Pro profile into FG bank-1 0xbc..0xd9
  (`rn5t618_power.c:419-466`): "LP-TFT 1200 mAh" table, `RIDI_STOCK_CAP_MAH 1123`,
  `R 238 mOhm`, cutoff 3.6 V (`rn5t618_stock_soc.h:15-28`). That is stock table
  `[4]` (`K30/include/linux/power/ricoh61x_battery_init.h:51-67`). E60QU0 HWCFG
  has `bBattery=1`, which selects table `[0]`, "1500mAh"
  (`ricoh619-battery.c:530-568` default -> 0, `ricoh61x_battery_init.h:28-30`).
  This matches the stock log: 0% OCV 3579.9 mV = 0x0B74
  (`stock/twrp-dmesg.txt:342`) and "Rbat = 211 mOhm n_cap = 1510 mAH" (:397).
* **Without that property the power driver is effectively read-only.**
  Low-battery comparator setup returns immediately when not in stock mode
  (`rn5t618_power.c:1359-1360`). Charger IRQ setup needs `ricoh,charger-wakeup`
  (:1127-1129). Capacity is the PMIC's own `SOC` register (0xe1, :710-722).
  The only write is setting FG_EN if the gauge is found off (:1453-1461). No
  charger voltage or current register is ever written in this mode.
* **E60QU0 stock charge parameters** (all hardware-sensitive, leave them to the
  PMIC). VFCHG 4.20 V (BATSET2 0xbb = 0x31, "vfchg 4200", twrp-dmesg:375-376).
  CHGISET 0xb8 = 0x04 (:372). Termination 50 mA (:382). USB-SDP limit 500 mA
  with REGISET1/2 = 0x06/0xE6 (`ricoh619-battery.c:409-418`, log :379).
  DCP/CDP for PCB 80 takes the default branch: ILIM 1400 mA and ICHG 1000 mA
  (`ricoh619-battery.c:367-398`). JEITA off (`jt_en=0`, `board-mx6sl_ntx.c:1425`).
  Alarm 3400 mV and FG 0% 3520 mV, because bBattery=1 hits none of the overrides
  at `board-mx6sl_ntx.c:3863-3897`. The 4.9 driver has no DCP current boost, so
  charging uses whatever the PMIC registers hold, which is the safe direction.
* **healthd (Oreo `system/core/healthd/BatteryMonitor.cpp:503-621`)** reads
  `type`, plus `online` for Mains/USB, and `status/health/present/capacity/
  voltage_now/temp/technology` (with `current_now/charge_full/charge_counter`
  optional) for Battery. The driver registers `rn5t618-battery` (BATTERY),
  `rn5t618-adp` (MAINS) and `rn5t618-usb` (USB) (`rn5t618_power.c:926-950`),
  with STATUS/HEALTH/PRESENT/VOLTAGE_NOW/CURRENT_NOW/CAPACITY/TEMP/TECHNOLOGY/
  CHARGE_FULL/CHARGE_NOW (:137-148). Today healthd says "No battery devices
  found" and fakes 100% on AC (`artifacts/android-v3/dmesg-early.txt:383-384`).

### Q2: Power key

* Stock Android behaves the same as our DT. HWCFG `bKeyPad=27` selects
  `gpio_key_PGUP_PGDN_TP` (`board-mx6sl_ntx.c:5179-5181`), which has
  `GPIO_BUTTON(IMX_GPIO_NR(5,8), KEY_POWER, active-low, "power", wake=1, 1 ms)`
  (:2594-2601). The NTX `power_key_int` path only exists for `bUIStyle==0`
  (Ebrmain) (`mx6sl_ntx_io.c:2434-2452`). This unit has `bUIStyle=2` (Android).
* The stock Ricoh619 driver has no power-key input device. It only clears the
  PWR_KEY wake flag on resume (`K30/drivers/mfd/ricoh619.c:1069-1107`). The 4.9
  IRQ domain enables only groups bits 6/3/2 (`rn5t618.c:129`), not the system
  group, so there is no conflict with gpio-keys.
* **Hard-off hazard:** stock programs `PWRONTIMSET (0x10) = 0x5B`, meaning "on
  1 s, off 8 s", with N_OE disabled and repower deliberately off "to enable
  force power off by long press" (`ricoh619.c:976-987`). The 4.9 drivers never
  write 0x10, so the stock value survives while the PMIC stays powered. Holding
  Power for 8 s or more cuts power without a sync. Keep presses short, including
  in the Quick+PageUp+Power fastboot combo. Verify 0x10 with `test/pm-check.sh`.

### Q3: CPU idle and cpufreq

* `cpuidle-imx6sl.c` is built only with CPU_IDLE (`K49/arch/arm/mach-imx/
  Makefile:25-30`) and is registered from `imx6sl_init_late` (`mach-imx6sl.c:44-55`).
  Its WAIT state runs the IRAM idle (`imx6sl_low_power_idle.S`) in
  BUS_FREQ_AUDIO/ULTRA_LOW. That file is also where the `fsl,imx6-dummy-ldo2p5`
  regulator driver lives (`cpuidle-imx6sl.c:150-212`). Without it,
  `usbmisc vbus-wakeup-supply` defers, which is why the base DT deletes it.
  Busfreq is already built (CPU_FREQ=y) and activates on probe
  (`busfreq-imx.c:1244`).
* What is missing is not a "CPU regulator" node but **the anatop LDO inputs**.
  U-Boot leaves VDDARM/SOC/PU in LDO bypass. The anatop driver sees sel 0x1f and
  marks them bypassed (`anatop-regulator.c:356-361`), and then cannot report a
  voltage without a supply: "vddarm: bypassed regulator has no supply!",
  "imx-gpc: pu regulator not ready, retry" and "cpu cpu0: regulators not ready,
  retry" (`artifacts/android-v3/dmesg-early.txt:64-73,277`). So cpufreq never
  probes and GPC genpd never registers. Fix: `vin-supply` from RC5T619 DC3
  (ARM) and DC1 (SOC/PU), as in Paper Pro (`imx6sl-e70q10.dts:361-371`) and the
  stock rail names "Core2_1V3_ARM" and "Core2_1V3_SOC"
  (`board-mx6sl_ntx.c:1484-1491,1566-1568`).
* In bypass the regulator core forwards anatop voltage requests to the supply,
  because anatop has no `get_voltage` and `min_dropout` is 0 (`core.c:2926-2955`).
  With no voltage range on DC1/DC3 (step 2a) nothing is written to the PMIC: a
  request range that contains the present rail voltage succeeds as-is. Step 2b
  (DC3 950–1425 mV, stock and Paper Pro range) lets cpufreq lower VDD_ARM per
  OPP (`imx6sl.dtsi:50-54`).
* Stock ran differently. It used **LDO-enabled** mode ("cpu regulator (cpu_vddgp)
  mode:ldo_enable", VDDSOC 1.20 V, VDDGP 1.25 V, `twrp-dmesg.txt:185-187`) on
  fixed DC3 1425 mV and DC1 1400 mV (:108-113). Under 4.9 the LDOs stay
  bypassed, so **the ARM and SOC domains may currently run directly at
  ~1.4 V**. Measure DC1/DC3 in step 1 (`microvolts`).
* The IRAM idle code supports LDO bypass. It checks `0x140 & 0x1f == 0x1f`
  before powering down the bandgap (`imx6sl_low_power_idle.S:298-306`) and never
  writes the LDO targets.
* Paper Pro runs CPU_IDLE=y with this DT (`K49/arch/arm/configs/
  e70q10_defconfig`). Their note: the menu governor is forced by NO_HZ_IDLE
  (`PP/PERF_TUNING_ROLLBACK.md:377-384`).

### Q4: Suspend to RAM

* SoC side: `pm-imx6.c` has `imx6sl_pm_data` (`:485-492`) and suspends to OCRAM
  via `fsl,lpm-sram` (`imx6sl.dtsi:152-162`). GPC is the wake irqchip. The
  kernel built clean with SUSPEND=y (see above). Current build-kernel.sh
  disables SUSPEND, which also drops PM_SLEEP, PM_WAKELOCKS and PM_AUTOSLEEP,
  so `/sys/power/wake_lock` does not exist today.
* Wake sources (DT step 5 plus step 3):
  * gpio-keys power/page/quick with `wakeup-source` (stock wake=1 for all).
    Today's DT has none, so no key could wake the device.
  * Optional hall sensor GPIO5_12 (HWCFG `bHallSensor=1`,
    `board-mx6sl_ntx.c:3845`, pad `board-mx6sl_ntx.h:219`).
  * RC5T619 INT# (charger, RTC alarm, VBAT-low in stock mode only). This needs
    the IRQ domain, so `ricoh,charger-wakeup` plus `interrupts`
    (`rtc-ricoh619.c:265-300`).
  * USB VBUS via usbmisc (needs CPU_IDLE for ldo2p5-dummy).
* Suspend time accounting needs rtc0 = ricoh619-rtc, because i.MX6 has no
  persistent clock (`rn5t618_power.c:1601-1609`). This arrives with step 1 and
  also fixes "hctosys: unable to open rtc device" (`dmesg-early.txt:297`).
* **E-Ink:** `mxc_epdc_fb_suspend` drains updates, waits for hardware idle and
  blanks POWERDOWN (`mxc_epdc_fb.c:8704-8767`). `epdc_flush_panel_powerdown` is
  a no-op on non-E70Q10 (`:2287-2292`), and powerdown releases VCOM, DISPLAY and
  V3P3 (`:2202-2240`). The image is retained with the rails off. The SY7636
  driver has no PM ops. In runtime mode V3P3 "off" leaves VIN up to avoid the
  8 s VEE wait (`kernel/sy7636-e60qu0-probe.c:272-289`).
  `patches/0001-...` adds suspend: refuse (-EBUSY) if rails or VCOM are still
  on, force VCOM/EN low, and cut VIN only if the 8 s discharge interval has
  already passed (never sleeps in suspend). Resume is empty; the next V3P3
  enable re-powers it. This assumes EPDC suspends first. It does, because EPDC
  probes after its regulator provider, so it is later in dpm_list. It also
  assumes V3P3 has no users after EPDC blank (`epdc_powerdown_clocks_locked`
  disables it).
* The waveform is in the ramdisk `/lib/firmware/imx/epdc/` (`tools/pack-android.sh:22-24`),
  a default direct-load path. So the pre-suspend firmware cache will not raise
  the uevent that aborted freeze on the Paper Pro (`PP/docs/BRINGUP_HISTORY.md:126-133`).
* **GPU:** Paper Pro disables `&gpu`. galcore toggles GPU power on every resume
  and hangs around the 512th suspend (`imx6sl-e70q10.dts:602-609`). Our DT
  still enables it, and CONFIG_MXC_GPU_VIV=y. Step 5 disables it.
* **Wi-Fi (RTL8821CS, USDHC3):** `cap-power-off-card` plus the pwrseq cuts power
  when no driver is bound. With 8821cs loaded and `keep-power-in-suspend`, the
  driver is built with `CONFIG_WOWLAN=y`, `CONFIG_GPIO_WAKEUP=y` and
  `CONFIG_RTW_SDIO_PM_KEEP_POWER=y` (`kernel/rtl8821cs/Makefile:81-90`), but the
  E60QU0 platform block supplies no OOB wake GPIO (:1322-1331). Test suspend
  with Wi-Fi off (module unloaded) first. Then either rebuild with
  WOWLAN/GPIO_WAKEUP off so the driver powers the chip down, or find the
  host-wake pin. Do not add `enable-sdio-wakeup` yet.
* Touch (cyttsp5) has its own suspend (same driver as Paper Pro). The PMIC sleep
  DAC voltages that stock programmed (DC1/DC3 950 mV "suspend",
  `twrp-dmesg.txt:108-112`) are not used by 4.9. No PMIC standby sequencing is
  needed for DSM.

### Q5: What the Paper Pro Android side does

* Kernel: `CPU_IDLE=y PM_AUTOSLEEP=y PM_WAKELOCKS=y PM_WAKELOCKS_LIMIT=0
  PM_WAKELOCKS_GC=n PM_DEBUG=y` (`e70q10_defconfig`). It does **not** use
  `ricoh,ridi-stock-battery` semantics that we could copy (battery-specific,
  see Q1).
* healthd: stock Oreo healthd only; no charger-mode configuration anywhere in
  `PP` (NXP `imx6.mk:316-318` ships `charger`, unused). There is no power HAL
  HIDL; `power.default` is in `e70q10_reader_base.mk:70`, which we already ship.
* Lights: `lights.imx6` plus `android.hardware.light@2.0-impl/-service`
  (`e70q10_reference.mk:45-47`), the manifest `android.hardware.light`
  (`manifest-minimal.xml:47-55`), and props `hw.backlight.dev=lm3630a_led`,
  `ro.ridi.eink_mode=true` (`e70q10_reference.mk:94-100`). The RIDI-patched HAL
  (`android-oreo/vendor/nxp-opensource/imx/lights/fsl_lights.c:65-176,225-238`)
  allows brightness 0 only with eink_mode and drives `ridi:{red,green,blue}`
  for the battery light. `init.E70Q10.rc:48-57` chowns those sysfs nodes.
* cpufreq: interactive governor tuning in `init.E70Q10.rc:60-93`.
* Overlay: `config_unplugTurnsOnScreen=false` (`PP/overlay/.../config.xml:41-42`).
* Our device has no lights HAL, no light manifest entry and no backlight
  props (`android-device/e60qu0/e60qu0_bringup.mk`, `manifest.xml`).

## Recommended order

Each step is one kernel/DT change plus one device test, booted with
`fastboot boot` only. To add a DT step, append its `.dtsi` after
`e60qu0-android.dtsi`. That means teaching `tools/rail-test-dts.py --android` to
take extra overlays, or concatenating them into the Android overlay; both are
owner edits. Config lines come from `config/pm-android.config`, applied through
`tools/build-kernel.sh`.

### Step 1: RC5T619 read-only (battery visible to healthd)
* DT: `dts/e60qu0-pm-1-pmic-readonly.dtsi`. Config: none (already `=y`).
* Hardware writes: BANKSEL=0, the RTC 24H bit (already set), FG_EN only if off.
  Behaviour change: `reboot` becomes a PMIC power cycle through the restart
  notifier (`rn5t618.c:439-449,543-546`), as stock does. Any reboot reason in
  SoC registers is lost, so expect reboot-to-fastboot to stay unreliable.
* Test (`test/pm-check.sh`):
  * dmesg shows rn5t618 probe, "registered battery/adapter/USB power supplies
    (charger IRQ unavailable; polling)", and rtc0 = ricoh619-rtc.
  * `rn5t618-battery` voltage is 3.5–4.25 V, capacity is plausible, `temp` is
    sane, and `rn5t618-usb/online` follows the cable within ~5 s.
  * Registers: 0x10 = 0x5b, 0xbb = 0x31, 0xb8 low bits as stock, FG head
    `1bc: 0b`, `1bd: 74`.
  * Record DC1/DC3 µV (input for step 2b). healthd stops logging
    "No battery devices found".
* Stop if: FG head is not 0b74, so the PMIC lost the stock profile (SOC then
  uncalibrated; see step 6), or any regulator reports `disabled`.

### Step 2: cpufreq + CPU idle
* DT: `dts/e60qu0-pm-2-cpu-power.dtsi` (2a: no DC ranges). Config:
  `CONFIG_CPU_IDLE=y` (remove `--disable CPU_IDLE` in build-kernel.sh). Ship DT
  and config together, because the restored `vbus-wakeup-supply` needs the
  ldo2p5-dummy driver.
* Hardware writes in 2a: none to the PMIC. Anatop PU is power-gated through
  GPC genpd once the GPU is idle or disabled.
* Test: `cpu0/cpufreq` exists. `time_in_state` moves across 396/792/996 MHz,
  and any OPP whose voltage exceeds the fixed rail logs a failed transition.
  `cpuidle/state1` (WAIT) usage grows. adb over USB still enumerates. Run EPDC
  refresh stress plus Wi-Fi for 30 min with no hangs. Then apply the Android
  interactive tuning from `android/init.E60QU0.pm.rc`.
* 2b, only after step 1 shows DC3 ≥ 1.275 V and 2a is stable: uncomment the DC3
  range. This writes DC3DAC (0x38). Verify `RC5T619_DC3` µV follows the OPP and
  stays ≥ 975 mV. Roll back if there is any instability.

### Step 3: PMIC IRQ, RTC alarm, PMIC power-off
* DT: `dts/e60qu0-pm-3-pmic-irq.dtsi`.
* Hardware writes: INTEN, charger IRQ mask/detect registers, RTC periodic bits,
  and the power-off sequence. Charge current and voltage are not touched.
* Test: `/proc/interrupts` shows `rc5t619-pmic`, `rc5t619-rtc-alarm` and the
  charger IRQ incrementing on plug/unplug. `echo +30 > /sys/class/rtc/rtc0/wakealarm`
  fires while awake. `reboot -p` cuts power, and Power turns the device back on.

### Step 4: frontlight + LED
* DT: `dts/e60qu0-pm-4-frontlight.dtsi` (FL_EN hog, LM3630A 5/5 mA codes,
  LED as `ridi:green`). Android: `android/e60qu0-pm.mk`, `manifest-light.xml`,
  the `on boot` chown lines of `android/init.E60QU0.pm.rc`.
* Hardware writes: LM3630A init (same values as stock `lm3630a_chip_init`:
  filter 0x03, BOOST 0x63) and bank currents. Codes are capped at 0x1f by the
  driver.
* Test: `echo 50 > /sys/class/backlight/lm3630a_led/brightness`, sweep `color`
  0..10 and confirm which bank is warm and which is white. Then raise
  current-a to 10 (stock C1) if bank A = ch1. Brightness 0 sets LM3630A sleep.
  Settings brightness slider works through the HAL.

### Step 5: suspend
* Config: SUSPEND/PM_SLEEP/PM_AUTOSLEEP/PM_WAKELOCKS lines of
  `config/pm-android.config` (remove `--disable SUSPEND`). DT:
  `dts/e60qu0-pm-5-suspend.dtsi`. Driver: `patches/0001-...` applied to
  `kernel/sy7636-e60qu0-probe.c`. Android: keep the `e60qu0_bringup` wake lock
  from `android/init.E60QU0.pm.rc` until manual tests pass, then add the overlay.
* Test, in order:
  1. Wi-Fi off. Run
     `echo +20 > /sys/class/rtc/rtc0/wakealarm; echo mem > /sys/power/state`.
     After resume, check `suspend_stats` success=1, EPDC still refreshes, and
     SY7636 logs no "suspend with panel rails on".
  2. Same, waking with the Power key, then a page key, then by plugging USB.
  3. Loop rtcwake for more than 600 cycles. This covers the Paper Pro GPU-512
     failure mode, and the screen must keep its image throughout.
  4. Remove the bring-up wake lock and let Android autosleep with the screen off.
     Confirm that `/sys/kernel/debug/wakeup_sources` shows no runaway source.
  5. Only then test suspend with Wi-Fi associated (see Q4).

### Step 6 (later, optional)
* Accurate SOC: parametrise `rn5t618_stock_soc.h` per board (profile bytes,
  capacity, R, cutoff, suspend current) from DT instead of the E70Q10 constants.
  E60QU0 values: table `[0]` (`ricoh61x_battery_init.h:28-30`), n_cap 1510 mAh,
  Rbat 211 mOhm, poff 3520 mV, alarm 3400 mV. The sleep current is unmeasured
  (Paper Pro used 4.97 mA). Until then the PMIC's own SOC is used.
* DCP charge current boost (stock 1000 mA ICHG / 1400 mA ILIM). This needs
  charger-type detection plus writes to 0xb6–0xb8, the most hardware-sensitive
  item. Leave it out unless charging is too slow.
* Off-mode charger (`androidboot.mode=charger`): not reachable from the RAM-boot
  flow.

## Hardware-risk register

| Item | Risk | Mitigation |
| --- | --- | --- |
| `ricoh,ridi-stock-battery` | writes the wrong (Paper Pro 1123 mAh) FG profile, CC/PSWR | never set on E60QU0 |
| BATSET1/2, CHGISET, REGISET1/2 (0xb6–0xbb) | charge voltage/current | no 4.9 code path writes them without the stock property; keep it that way |
| DC1/DC3 voltage | SoC core voltage | step 2a has no ranges, so no writes; 2b only within stock range 950–1425 mV after measuring |
| LDO4/7/8/9/10, LDORTC2 | late_cleanup could switch them off | not listed in DT, so no constraints and never touched |
| `regulator-always-on` on an off LDO | would switch it on | listed only rails stock keeps always-on; step-1 test checks all report enabled |
| Power key ≥ 8 s | PMIC hard off (0x5B), no sync | short presses; never script long presses |
| PMIC restart/poweroff | reboot = PMIC power cycle | expected stock behaviour; device must be powered by key after `reboot -p` |
| SY7636 VIN cut too early | VEE not discharged | patch cuts VIN only after the existing 8 s `vin_off_after` |
| Frontlight current | LED overcurrent | start at 5/5 codes (≤ stock 10/5), driver caps 0x1f |

## Open unknowns

* The actual DC1/DC3 voltages U-Boot leaves in bypass. If they are ~1.4 V, the
  ARM and SOC already run above the LDO-mode nominal under 4.9. Measure in
  step 1. Switching to stock-style LDO-enabled mode is not supported by this
  anatop driver without code changes.
* Whether DC3 really feeds VDD_ARM_IN on PCB 80. The rail names come from the
  shared NTX board file. Step 2a avoids depending on it.
* LM3630A bank to ntxfw C1/C2 mapping (check by eye in step 4).
* Hall sensor polarity on E60QU0.
* RTL8821CS suspend behaviour with WOWLAN/GPIO_WAKEUP built in and no OOB IRQ.
* `stock/config.gz` is 0 bytes, so the stock kernel config is unavailable. The
  evidence above uses `K30/arch/arm/configs/imx6_ntx_android_defconfig`
  (MX6_INTER_LDO_BYPASS=y, CPU_IDLE off, WAKELOCK/EARLYSUSPEND).
* `stock/twrp-dmesg.txt` comes from the temporary TWRP kernel, not necessarily
  the shipped boot kernel. Both are NTX 3.0.35 with the same Ricoh code.
* What `ro.ridi.eink_mode=true` changes in the RIDI framework patches beyond
  the lights HAL.
