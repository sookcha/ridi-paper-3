// SPDX-License-Identifier: GPL-2.0-only
/* Freestanding ARM EABI PID 1. Optional external-SD witness; no eMMC mounts. */
#include <asm/unistd.h>
#ifdef E60_RUNTIME_PROBE
#include <linux/ioctl.h>
#include <linux/mxcfb.h>
#endif

static long syscall5(long nr, long a, long b, long c, long d, long e)
{
    register long r0 asm("r0") = a, r1 asm("r1") = b, r2 asm("r2") = c;
    register long r3 asm("r3") = d, r4 asm("r4") = e, r5 asm("r5") = 0, r7 asm("r7") = nr;
    asm volatile("svc 0" : "+r"(r0) : "r"(r1), "r"(r2), "r"(r3), "r"(r4), "r"(r5), "r"(r7) : "memory", "cc");
    return r0;
}
#define CALL(n, a, b, c) syscall5(__NR_##n, (long)(a), (long)(b), (long)(c), 0, 0)
#define O_NONBLOCK 04000
#define MS_RDONLY 1
#define MS_NOSUID 2
#define MS_NODEV 4
#define MS_NOEXEC 8
#define O_CREAT 0100
#define O_EXCL 0200
#define SD_PART "/dev/mmcblk1p1"
#define SD_ROOT "/probe-sd"
#ifdef E60_RUNTIME_PROBE
#define SD_LOG SD_ROOT "/RIDI-E60QU0-V12.TXT"
#else
#define SD_LOG SD_ROOT "/RIDI-E60QU0-V10.TXT"
#endif

static long len(const char *s)
{
    long n = 0;
    while (s[n]) ++n;
    return n;
}

static void say(int fd, const char *s)
{
    if (fd >= 0) CALL(write, fd, s, len(s));
}

static long mount_fs(const char *type, const char *dir, long flags)
{
    return syscall5(__NR_mount, (long)type, (long)dir, (long)type, flags, 0);
}

static void dump(int to, const char *path)
{
    char buf[512];
    long fd = CALL(open, path, 0, 0), n;
    if (fd < 0) return;
    while ((n = CALL(read, fd, buf, sizeof(buf))) > 0) {
        long off = 0;
        while (off < n) {
            long w = CALL(write, to, buf + off, n - off);
            if (w <= 0) break;
            off += w;
        }
    }
    CALL(close, fd, 0, 0);
}

static void wait_one_sec(void)
{
    long ts[] = {1, 0};
    CALL(nanosleep, ts, 0, 0);
}

static char klog[65536];

static int match_line(long pos, long end, const char *prefix)
{
    long i, j, width = len(prefix);
    for (i = pos; i + width <= end; ++i) {
        for (j = 0; prefix[j] && prefix[j] == klog[i + j]; ++j) {}
        if (!prefix[j]) return 1;
    }
    return 0;
}

static void panel_log(int fd)
{
    long n = CALL(syslog, 3, klog, sizeof(klog));
    long pos = 0;
    while (pos < n) {
        long end = pos;
        while (end < n && klog[end] != '\n') ++end;
        if (match_line(pos, end, "e60qu0-sy7636") ||
            match_line(pos, end, "epdc") || match_line(pos, end, "Mode0")) {
            CALL(write, fd, klog + pos, end - pos);
            say(fd, "\n");
        }
        pos = end + 1;
    }
}

#ifdef E60_RUNTIME_PROBE
static const char *runtime_result = "not started";
static long runtime_rc;
static int full_done, partial_done;

static void number(int fd, long value)
{
    static const char digits[] = "0123456789abcdef";
    char buf[12];
    unsigned long n = value < 0 ? 0UL - (unsigned long)value : (unsigned long)value;
    unsigned i = sizeof(buf);
    do {
        buf[--i] = digits[n & 15];
        n >>= 4;
    } while (n);
    buf[--i] = 'x';
    buf[--i] = '0';
    if (value < 0) buf[--i] = '-';
    CALL(write, fd, buf + i, sizeof(buf) - i);
}

/* No libc: keep the memset symbol GCC may generate for zeroed structs. */
void *memset(void *dst, int fill, unsigned count)
{
    volatile unsigned char *p = dst;
    while (count--) *p++ = fill;
    return dst;
}

static long submit(int fd, unsigned top, unsigned left, unsigned width,
                   unsigned height, unsigned marker, unsigned mode)
{
    struct mxcfb_update_data update;
    struct mxcfb_update_marker_data wait;
    long rc;
    memset(&update, 0, sizeof(update));
    memset(&wait, 0, sizeof(wait));
    update.update_region.top = top;
    update.update_region.left = left;
    update.update_region.width = width;
    update.update_region.height = height;
    update.waveform_mode = WAVEFORM_MODE_AUTO;
    update.update_mode = mode;
    update.update_marker = marker;
    update.temp = TEMP_USE_AMBIENT;
    wait.update_marker = marker;
    rc = CALL(ioctl, fd, MXCFB_SEND_UPDATE, &update);
    if (rc < 0) return rc;
    rc = CALL(ioctl, fd, MXCFB_WAIT_FOR_UPDATE_COMPLETE, &wait);
    return rc >= 0 && wait.collision_test ? -5 : rc;
}

static int wait_panel_off(unsigned expected)
{
    int i;
    for (i = 0; i < 13; ++i) {
        long n = CALL(syslog, 3, klog, sizeof(klog));
        long pos = 0;
        unsigned count = 0;
        while (pos < n) {
            long end = pos;
            while (end < n && klog[end] != '\n') ++end;
            if (match_line(pos, end, "e60qu0-sy7636") &&
                match_line(pos, end, "panel logic power off")) ++count;
            pos = end + 1;
        }
        if (count >= expected) return 0;
        wait_one_sec();
    }
    return -110;
}

static void runtime_test(void)
{
    struct fb_fix_screeninfo fix;
    struct fb_var_screeninfo var;
    long fd = -1, address, n;
    unsigned size = 0, x, y, stride;
    volatile unsigned short *pixels = 0;
    int i;

    runtime_result = "waiting for successful Mode0";
    for (i = 0; i < 26; ++i) {
        n = CALL(syslog, 3, klog, sizeof(klog));
        if (match_line(0, n, "E60QU0 runtime probe ready")) break;
        wait_one_sec();
    }
    if (i == 26) return;
    runtime_result = "opening framebuffer";
    fd = CALL(open, "/dev/fb0", 2, 0);
    if ((runtime_rc = fd) < 0) return;
    runtime_result = "checking 1072x1448 RGB565 framebuffer";
    if ((runtime_rc = CALL(ioctl, fd, FBIOGET_FSCREENINFO, &fix)) < 0 ||
        (runtime_rc = CALL(ioctl, fd, FBIOGET_VSCREENINFO, &var)) < 0) goto done;
    if (var.xres != 1072 || var.yres != 1448 || var.bits_per_pixel != 16 ||
        var.xoffset || var.yoffset || fix.line_length < 2144 ||
        fix.line_length > 4096 || fix.line_length % 2 ||
        fix.smem_len < fix.line_length * 1448) {
        runtime_rc = -22;
        goto done;
    }
    size = fix.line_length * 1448;
    stride = fix.line_length / 2;
    runtime_result = "mapping framebuffer";
    address = syscall5(__NR_mmap2, 0, size, 3, 1, fd); /* PROT_RW, MAP_SHARED */
    if ((unsigned long)address >= (unsigned long)-4095) {
        runtime_rc = address;
        goto done;
    }
    pixels = (volatile unsigned short *)address;
    /* Full white background with a dark border; no reliance on fonts. */
    for (y = 0; y < 1448; ++y) {
        for (x = 0; x < 1072; ++x) {
            const int outer = x >= 48 && x < 1024 && y >= 64 && y < 1384;
            const int inner = x >= 64 && x < 1008 && y >= 80 && y < 1368;
            pixels[y * stride + x] = outer && !inner ? 0 : 0xffff;
        }
    }
    asm volatile("dmb sy" ::: "memory");
    runtime_result = "full frame update";
    runtime_rc = submit(fd, 0, 0, 1072, 1448, 0x60400001, UPDATE_MODE_FULL);
    if (runtime_rc < 0) goto done;
    full_done = 1;
    /* Mode0 and the full frame have each consumed one power cycle. The
     * driver waits 8 s for the panel after cutting the high-voltage rails.
     */
    runtime_result = "waiting for full-frame panel shutdown";
    runtime_rc = wait_panel_off(2);
    if (runtime_rc < 0) goto done;
    /* Add a centered solid square via one windowed update. */
    for (y = 624; y < 816; ++y)
        for (x = 440; x < 632; ++x) pixels[y * stride + x] = 0;
    asm volatile("dmb sy" ::: "memory");
    runtime_result = "partial square update";
    runtime_rc = submit(fd, 624, 440, 192, 192, 0x60400002, UPDATE_MODE_PARTIAL);
    if (runtime_rc < 0) goto done;
    partial_done = 1;
    runtime_result = "waiting for partial-update panel shutdown";
    runtime_rc = wait_panel_off(3);
    if (runtime_rc < 0) goto done;
    runtime_result = "both update ioctls completed and panel power is off";
 done:
    if (pixels) CALL(munmap, pixels, size, 0);
    CALL(close, fd, 0, 0);
}
#endif

static void report(int fd)
{
    say(fd, "\n=== E60QU0 RAM probe ===\n");
    dump(fd, "/proc/version");
    dump(fd, "/proc/partitions");
    dump(fd, "/proc/mounts");
    say(fd, "\n=== input devices ===\n");
    dump(fd, "/proc/bus/input/devices");
    say(fd, "\n=== panel probe ===\n");
    dump(fd, "/proc/fb");
    panel_log(fd);
#ifdef E60_RUNTIME_PROBE
    say(fd, "Runtime test: "); say(fd, runtime_result);
    say(fd, "; full="); number(fd, full_done);
    say(fd, " partial="); number(fd, partial_done);
    say(fd, " result="); number(fd, runtime_rc); say(fd, "\n");
#endif
    say(fd, "=== end E60QU0 report ===\n");
}

/* Refuse to mount unless the disk is both an SD card and on USDHC2. */
static int external_sd(void)
{
    const char path_part[] = "2194000.usdhc/";
    char path[256], type[8];
    long n = CALL(readlink, "/sys/class/block/mmcblk1", path, sizeof(path));
    long fd, r, i, j;
    int matched = 0;
    for (i = 0; i + (long)sizeof(path_part) - 1 <= n; ++i) {
        for (j = 0; path_part[j] && path[i + j] == path_part[j]; ++j) {}
        if (!path_part[j]) { matched = 1; break; }
    }
    if (!matched) return 0;
    fd = CALL(open, "/sys/class/block/mmcblk1/device/type", 0, 0);
    if (fd < 0) return 0;
    r = CALL(read, fd, type, sizeof(type));
    CALL(close, fd, 0, 0);
    return r == 3 && type[0] == 'S' && type[1] == 'D' && type[2] == '\n';
}

/* Return 0 while waiting for SD, 1 when done, -1 if unmount failed. */
static int write_sd_log(void)
{
    long fd, n, off = 0;
    if (!external_sd()) return 0;
    if (syscall5(__NR_mount, (long)SD_PART, (long)SD_ROOT, (long)"vfat",
                 MS_NODEV | MS_NOSUID | MS_NOEXEC, 0) < 0 &&
        syscall5(__NR_mount, (long)SD_PART, (long)SD_ROOT, (long)"exfat",
                 MS_NODEV | MS_NOSUID | MS_NOEXEC, 0) < 0)
        return 0;
    fd = CALL(open, SD_LOG, 1 | O_CREAT | O_EXCL, 0600);
    if (fd >= 0) {
        report(fd);
        say(fd, "\n=== kernel messages ===\n");
        n = CALL(syslog, 3, klog, sizeof(klog)); /* SYSLOG_ACTION_READ_ALL */
        while (off < n) {
            long w = CALL(write, fd, klog + off, n - off);
            if (w <= 0) break;
            off += w;
        }
        CALL(fsync, fd, 0, 0);
        CALL(close, fd, 0, 0);
    }
    return CALL(umount2, SD_ROOT, 0, 0) == 0 ? 1 : -1;
}

__attribute__((noreturn)) void _start(void)
{
    int sd = 0;
    unsigned secs = 0;
    mount_fs("devtmpfs", "/dev", MS_NOSUID);
    mount_fs("proc", "/proc", MS_RDONLY | MS_NOSUID | MS_NOEXEC);
    mount_fs("sysfs", "/sys", MS_NOSUID | MS_NOEXEC);
#ifdef E60_RUNTIME_PROBE
    runtime_test();
#endif
    report(1);
    /* Built-in g_serial enumerates independently of PID 1. */
    for (;;) {
        if (!sd && secs < 20) sd = write_sd_log();
        long fd = CALL(open, "/dev/ttyGS0", 1 | O_NONBLOCK, 0);
        if (fd >= 0) {
            report(fd);
            CALL(close, fd, 0, 0);
        }
        wait_one_sec();
        /* Return to stock after one minute unless SD unmount failed. */
        if (++secs == 60 && sd >= 0)
            syscall5(__NR_reboot, 0xfee1dead, 0x28121969, 0x01234567, 0, 0);
    }
}
