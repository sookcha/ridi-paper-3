# Display switch: plain NXP gralloc_v1 + hwcomposer_v10 on E60QU0

These are draft patches only. Nothing under android-oreo/, sources/, android-device/ or kernel/ was modified.

## Files

| File | Applies to | Purpose |
|---|---|---|
| `0001-gralloc_v1-epdc-e60qu0.patch` | `android-oreo/vendor/nxp-opensource/imx` after `git checkout 10c46f4 -- display/gralloc_v1` | Vanilla NXP gralloc_v1 plus the minimal EPDC/E60QU0 fixes |
| `0002-hwcomposer_v10-epdc-fake-vsync.patch` | same repo, after `git checkout 10c46f4 -- display/hwcomposer_v10` | Vanilla HWC 1.0 plus timer vsync for the EPDC |
| `0003-device-e60qu0-props.patch` | project root (`android-device/e60qu0/e60qu0_bringup.mk`), then rsync | Property cleanup |
| `0004-epdc-e60qu0-plain-path.patch` | `sources/ridi-paper-pro-linux-kernel` with 0001+0003 applied (`git apply -p1`) | Kernel: E60QU0 plain path plus hang fixes. `mxc_epdc_fb.o` builds with no warnings under the android .config |
| `0004-dt-busfreq-off-test.dtsi` | append to `kernel/e60qu0-android.dtsi` (diagnostic) | Keeps the bus high by disabling busfreq |

`sources/nxp-oreo-hardware-imx/display` is byte-identical to `10c46f4` (vanilla). 0001 and 0002 were `git apply --check`ed against it.

Apply the HAL patches:

```
cd android-oreo/vendor/nxp-opensource/imx
git checkout 10c46f4 -- display/gralloc_v1 display/hwcomposer_v10
git apply ../../../../display-switch/0001-gralloc_v1-epdc-e60qu0.patch \
          ../../../../display-switch/0002-hwcomposer_v10-epdc-fake-vsync.patch
```

This also drops the uncommitted `RIDI_EPD_E60QU0` edits in `gralloc_priv.h` and both `Android.mk` files. The vanilla HAL reads its geometry at runtime, so it needs no compile-time panel flag.

## Which NXP HAL

NXP's own Oreo i.MX6SL configuration (`device/fsl/imx6/soc/imx6sl.mk`) uses gralloc_v3 and HWC2 (`hwcomposer_v20` with `libfsldisplay`). That path needs the Vivante GPU2D stack, and `display/FbDisplay.cpp` only issues `MXCFB_UPDATE_SCREEN` (IPU/LCDIF); it never sends `MXCFB_SEND_UPDATE`. In NXP's Oreo tree, the only code that drives an EPDC without a GPU is the legacy **gralloc_v1 + hwcomposer_v10** pair:

- `fb_post()` pans with FBIOPAN, then calls `MXCFB_SEND_UPDATE` (full screen, `WAVEFORM_MODE_AUTO`), then `MXCFB_WAIT_FOR_UPDATE_COMPLETE`.
- `hwc_set()` calls `eglSwapBuffers()` (HWC 1.0 dpy/sur).

Oreo's SurfaceFlinger still supports HWC 1.0 together with the FB HAL (`HWComposer_hwc1.cpp`):

- The FB HAL stays open.
- `fbPost()` calls `mFbDev->post()`.
- The refresh rate is `1e9 / mFbDev->fps`.
- HWC vsync callbacks drive DispSync.

So with libagl, the frame flow is: SurfaceFlinger (GLES1, libagl) renders into a `GRALLOC_USAGE_HW_FB` page, then `eglSwapBuffers` runs inside `hwc_set`, then `FramebufferSurface::onFrameAvailable` calls `fbPost`, then `fb_post` does FBIOPAN and SEND_UPDATE+WAIT.

## What vanilla gets wrong on E60QU0, and the fix in each patch

The kernel reports: xres 1072, yres 1448, xres_virtual 1088, yres_virtual 4608 (3 x ALIGN(1448,128) = 3 x 1536), line_length 2176, smem 10174464, rotate 3, RGB565, fix.id `mxc_epdc_fb` (contains "epdc", so EPDC detection works).

| Problem in vanilla | Effect | Fix |
|---|---|---|
| `gralloc_alloc` returns stride = w (1072) for HW_FB buffers | libagl draws with a 2144-byte pitch into a 2176-byte fb, so every row is skewed | 0001: HW_FB stride and size come from `finfo.line_length` (stride 1088) |
| Pages are `line_length * yres` apart (rows 0/1448/2896) | Works, but pages 1 and 2 are not 4 KiB aligned and not where the kernel lays its screens | 0001: `pageRows = yres_virtual / 3` = 1536 (yoffset 0/1536/3072). Falls back to yres. New field `private_module_t::pageRows` |
| The FB is cleared to 0 (black) | A missed or early post leaves black on E-Ink | 0001: fills 0xff on EPDC |
| SEND_UPDATE retries 10 x 300 ms on any error | `-EPERM` (hw not ready or blanked) stalls each frame for 3 s | 0001: retries only ENOMEM/EBUSY, 10 x 20 ms |
| Always PARTIAL + AUTO | Ghosting never cleared, and no first full refresh | 0001: FULL + GC16 (`ro.ridi.epd.mode_gc16`, default 2) on the first post, when `sys.ridi.epd.full_refresh_seq` changes, and every `persist.ridi.epd.full_every` posts (0 = off). Otherwise PARTIAL + AUTO |
| Fb fps hardcoded to 30 for EPDC | Does not match the HWC vsync | 0001: fps = `ro.ridi.epd.vsync_hz` |
| HWC vsync uses `MXCFB_WAIT_FOR_VSYNC`, which the EPDC driver does not implement | The ioctl fails and the vsync thread spins (ALOGE loop, no vsync, SurfaceFlinger stalls) | 0002: EPDC uses fake vsync at `ro.ridi.epd.vsync_hz`. A failing ioctl also switches to fake vsync. NULL-callback guard |
| HWC vsync period is computed from EPDC pixel timings (about 85 Hz) | Wrong period | 0002: period = 1e9 / vsync_hz |

The rest is kept as-is:

- `TARGET_USE_PAN_DISPLAY := true`. Init then does FBIOPAN, not FBIOPUT_VSCREENINFO. That matters because `set_par()` with `!hw_ready` calls `mxc_epdc_fb_init_hw()`, which returns `-EPERM` on E60QU0, and `set_par` also flushes updates.
- `NUM_FRAMEBUFFER_SURFACE_BUFFERS := 3` is required: RIDI's FramebufferSurface aborts with `LOG_ALWAYS_FATAL` unless it is 3.
- The HWC stays at version 1.0, so all RIDI HWC 1.5 paths are skipped (framebuffer-target damage, `getVisualID`, `queryDisplayProperties`). The display format comes from `mFbDev->format` (RGB565).

### Waveforms (mode version 0x43, header mc=7, so 8 modes)

The 4.9 kernel passes `waveform_mode` straight to the EPDC with no NTX index translation. Userspace must use the raw numbers: INIT 0, DU 1, GC16 2, GL16 3, REAGL 4, REAGL-D 5, A2 6, GC4 7.

For AUTO (EPDC rev 2.0, PxP histogram), the kernel maps to du=1, gc4=7, gc8/gc16/gc32=2. This matches stock 3.0.35, which also uses gc4=7 for 0x43. The waveform is P5N (luts 0x04), so the kernel enables `PXP_LUT_AA`.

### Partial updates (phase 2, not in these drafts)

Every frame is a full-screen-rectangle PARTIAL update. That is visually correct, because PARTIAL only drives the pixels that changed. The cost is a full 1072x1448 PxP rotate per frame, plus WAIT holding `fb_post`.

With HWC 1.0, SurfaceFlinger gives the FB HAL no dirty rect. Options:
- (a) HWC 1.0 `prepare` keeps the layer list, and `set()` derives a bounding box from `surfaceDamage`/`visibleRegionScreen` and stores it for `fb_post`.
- (b) `fb_post` diffs the new page against the previous one (cheap on RGB565 with NEON; RIDI's `epdc_pixel_ops.h` does this).

## RIDI frameworks/native patches and the vanilla HAL

Checked in `frameworks/native` from bc888e0 to 4ae6504.

| Feature / property | Needs from HAL | With vanilla HAL |
|---|---|---|
| `ro.sf.force_gles1=1`, `ro.opengles.version=65537` | libagl (Loader.cpp loads /system libGLES_android outside sphal) | Keep |
| `ro.ridi.eink_mode=true` | RGB565 format (only on HWC>=1.1 paths), white clears in Layer/SF | Keep. Harmless with 1.0 |
| FramebufferSurface: exactly 3 buffers | `NUM_FRAMEBUFFER_SURFACE_BUFFERS=3` | Keep (fatal otherwise) |
| Framebuffer-target damage (`setFramebufferTargetDamage`) | HWC >= 1.5 | No-op with 1.0 |
| Buffer-age partial (`eglSetSwapRectangleWithBufferAgeRIDI`, `persist.ridi.buffer_age_partial`) | `ro.product.device == "e70q10"` and 1404x1872 | Already inactive on e60qu0. 0003 drops the property |
| Sleep overlay / cancel / `getEinkSleepSubmitSequence` | HWC `reserved_proc[0]` extension (`hardware/ridi_eink.h`) | Returns `INVALID_OPERATION` / 0. The sleep screen overlay is lost and errors are logged |
| `requestEinkWakeRefresh` (bumps `sys.ridi.epd.full_refresh_seq`) | Same extension: it returns early if cancel < 0 | The sequence is **not** bumped, so the wake full refresh is lost. 0001 honours the property if something else bumps it. Follow-up: make SF bump it even when the extension is absent |
| `setEinkUpdateMode` per layer (`hwc_layer_1_t.reserved`) | Read by RIDI HWC only | Ignored |
| `ro.ridi.epd.vsync_hz` | Was RIDI HWC | Now read by 0001 (fb fps) and 0002 (fake vsync). Keep 15 |
| `ro.ridi.epd.cached_scan`, `persist.ridi.epd.sleep_neon`, `sys.ridi.shutdown.freeze` | RIDI gralloc only | Unused; can drop |
| `ro.ridi.software_bitmaps`, `ro.ridi.disable_nav_animations`, `ro.config.low_ram` | frameworks/base | Unaffected |

SELinux: surfaceflinger now reads `persist.ridi.epd.full_every`, `ro.ridi.epd.mode_gc16`, `ro.ridi.epd.vsync_hz` and `sys.ridi.epd.full_refresh_seq`. If the policy is enforcing, check that their contexts are readable by the surfaceflinger and hal_graphics_composer domains.

## Kernel (0004)

### E70Q10-only machinery: what E60QU0 hits today

The DT compatible is `"ridi,e60qu0", "fsl,imx6sl"`, so everything gated on `of_machine_is_compatible("ridi,e70q10")` is already off. That covers:
- source snapshots and the deferred-latest reserve (so `source_snapshot_enabled`, the coalescing plan and the snapshot-coverage check are all inert)
- `page_lifetime_diag`
- portrait row-padding clearing in pan
- stock QoS
- the temperature sysfs node
- the TPS65185 flush
- collision-order bookkeeping in intr_work
- the fbcon cursor stub
- `pwrdown_delay` 20 (E60QU0 runtime uses 100)

On E60QU0:
- **FBIOPAN_DISPLAY** to a nonzero yoffset only sets `fb_offset` and bumps the generation counter. The PxP reads `smem_start + fb_offset` directly, which is the plain NXP behaviour.
- **Partial updates** go through the plain QUEUE_AND_MERGE path.
- **Explicit waveform modes** are passed through unmodified.

Still live, and taken out of the E60QU0 path by 0004:

1. **Full-panel GC16 "cleanup fence"** (`epdc_is_full_panel_gc16_cleanup`). A FULL GC16 over the whole screen flushes, then returns `-EBUSY` if anything is in flight, and blocks later updates until its LUT completes. Under 0004 it is treated as an ordinary update. That matters because 0001 sends exactly this kind of update.
2. **Runtime powerdown calls `epdc_sleep_barrier_pxp_snapshot()`.** After every update (100 ms powerdown delay) it requests a PxP DMA channel and reads PxP registers through `pxp_pm_snapshot` (the RIDI PxP PM API). 0004 skips it for E60QU0.
3. **`MXCFB_E70Q10_WAIT_SLEEP_BARRIER`** now returns `-ENOTTY`. **`EPDC_FLAG_E70Q10_SLEEP_SCREEN` / sleep-tag flags** now return `-EINVAL`. (`MXCFB_E70Q10_SET_SOURCE_BOUNDS` already refused non-E70Q10.)

### Hard-hang hazards found, and the 0004 fix for each

- **busfreq (top suspect for the observed hang).**
  - About 10 s after probe, `busfreq-imx` drops to LOW/ULTRA_LOW bus if nobody holds `BUS_FREQ_HIGH`: AXI/AHB at 24 MHz from the OSC, DDR at 24 MHz through `update_lpddr2_freq`, PLL2 bypassed.
  - RIDI removed `request_bus_freq` from the PxP runtime PM (`drivers/dma/pxp/pxp_dma_v2.c`: only the dev_dbg calls remain).
  - The EPDC only asks for high bus inside `epdc_powerup()`, which `epdc_process_update()` calls **after** the PxP DMA has been started. So the first update after the 10 s mark runs the PxP at low bus, and then switches the DDR frequency underneath the active PxP transfer.
  - That fits the evidence: ramprobe v12 (tested at about 4 s) worked, while Android (tested at about 25 s) did not. The kernel configs differ only in USB options.
  - 6SL busfreq is LPDDR2-only. Check MMDC MDMISC (0x021b0018) bits 4:3 to confirm the Paper 3 is LPDDR2 (1), not DDR3 (0).
  - Fix: pin `BUS_FREQ_HIGH` once the Android display is ready, and power the EPDC up before PxP submission.
- **`epdc_powerup()` failure path.** If a PMIC power-good or regulator error occurs, it gates the clocks and returns void. The submit worker then calls `epdc_any_luts_available()` and the `epdc_set_*` / `epdc_submit_update` register writes with the EPDC clocks off, which is a bus stall and hard freeze. Fix: drop the update with `-EIO` unless the clocks are on and power is ON. `epdc_process_update` also returns `-EIO` if the early powerup fails.
- **IRQ handler / intr_work** read EPDC registers unconditionally. Fix: if the clocks are gated, return `IRQ_NONE`, and the work item bails out.
- **Mode0 leaves `in_init` set** if the LUT0 IRQ has not run before `epdc_powerdown()` gates the clocks. Every later IRQ would then take the Mode0 branch, and markers would never complete. Fix: clear the LUT0/WB IRQ enables and status, and clear `in_init`, before powerdown.
- Not changed, noted only:
  - `epdc_init_settings()` busy-polls CLKGATE with no timeout. It runs only from the firmware path at boot, with the clocks on.
  - `pxp_complete_update()` waits forever after its 100 ms warning. That is intentional, so the PxP never reads freed memory, but a dead PxP wedges the submit worker and `queue_mutex` users.
  - The "pu regulator not ready" message is irrelevant: neither epdc nor pxp has `power-domains` in the DT, so the GPC DISP domain is never gated.

### Tests, in order

1. `echo 0 > $(find /sys -path '*busfreq*' -name enable)` right after boot, then rerun epdctest. Alternatively, rebuild with `0004-dt-busfreq-off-test.dtsi`.
2. If it still blocks: during the wait, run `echo w > /proc/sysrq-trigger` and read `/proc/<pid>/stack` for epdctest, the "EPDC Submit" kworker and `pxp_dispatch`.
3. Kernel with 0004, and busfreq left enabled.
4. Android with 0001–0003 (gralloc/HWC swap) on top of the 0004 kernel.

## Remaining risks

- **Performance.**
  - Each frame waits for the full EPDC update; at least the PxP plus LUT time, and the WAIT timeout is 5 s.
  - SurfaceFlinger's `fbPost` blocks for that whole time, and vsync at 15 Hz just gets skipped.
  - This is safe because the HAL does not reuse a page before the EPDC is done with it. It is slow for UI.
  - The phase 2 dirty-rect work above is the fix.
- **Pinning `BUS_FREQ_HIGH`** costs idle power. A later version should take it around each update: `request_bus_freq` in `send_update`, `release_bus_freq` in powerdown.
- The sleep overlay and wake refresh features from the RIDI HWC are gone (see the table).
- RIDI's `lights` change in the same repo is unrelated and not touched.
