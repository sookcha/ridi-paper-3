// SPDX-License-Identifier: GPL-2.0-only
/*
 * Freestanding E60QU0 EPDC step tester. One action per run so a host-side
 * live log shows exactly which ioctl a hang follows.
 *   epdctest info
 *   epdctest fill PAGE BYTE          write BYTE over one 1448-row page
 *   epdctest pan PAGE                FBIOPAN_DISPLAY yoffset=PAGE*1448
 *   epdctest bounds PAGE             MXCFB_E70Q10_SET_SOURCE_BOUNDS (no region)
 *   epdctest upd MODE WAVE L T W H FLAGS WAIT
 *   epdctest blank N                 FBIOBLANK N
 */
#include <asm/unistd.h>
#include <linux/ioctl.h>
#include <linux/fb.h>
#include <linux/mxcfb.h>

#define PAGE_ROWS 1448

static long sc(long nr, long a, long b, long c, long d, long e, long f)
{
    register long r0 asm("r0") = a, r1 asm("r1") = b, r2 asm("r2") = c;
    register long r3 asm("r3") = d, r4 asm("r4") = e, r5 asm("r5") = f, r7 asm("r7") = nr;
    asm volatile("svc 0" : "+r"(r0) : "r"(r1), "r"(r2), "r"(r3), "r"(r4), "r"(r5), "r"(r7) : "memory", "cc");
    return r0;
}
#define CALL(n, a, b, c) sc(__NR_##n, (long)(a), (long)(b), (long)(c), 0, 0, 0)

void *memset(void *dst, int fill, unsigned count)
{
    volatile unsigned char *p = dst;
    while (count--) *p++ = fill;
    return dst;
}

static long len(const char *s) { long n = 0; while (s[n]) ++n; return n; }
static void out(const char *s) { CALL(write, 1, s, len(s)); }
static void num(long v)
{
    /* No hardware divide on this target and no libgcc: subtract powers of 10. */
    static const unsigned long p10[] = {1000000000UL, 100000000UL, 10000000UL,
        1000000UL, 100000UL, 10000UL, 1000UL, 100UL, 10UL, 1UL};
    char b[16]; int i = 0, k, started = 0; unsigned long u = v < 0 ? -v : v;
    if (v < 0) b[i++] = '-';
    for (k = 0; k < 10; ++k) {
        char d = '0';
        while (u >= p10[k]) { u -= p10[k]; ++d; }
        if (d != '0' || started || k == 9) { b[i++] = d; started = 1; }
    }
    b[i] = 0;
    i = 0;
    out(b + i);
}
static long parse(const char *s)
{
    long v = 0, base = 10;
    if (s[0] == '0' && s[1] == 'x') { base = 16; s += 2; }
    for (; *s; ++s) {
        int d = *s >= 'a' ? *s - 'a' + 10 : *s >= 'A' ? *s - 'A' + 10 : *s - '0';
        v = v * base + d;
    }
    return v;
}
static int eq(const char *a, const char *b)
{
    while (*a && *a == *b) { ++a; ++b; }
    return *a == *b;
}
static void result(const char *what, long rc)
{
    out(what); out(" rc="); num(rc); out("\n");
}

static __attribute__((noreturn)) void finish(long rc)
{
    CALL(exit_group, rc < 0 ? 1 : 0, 0, 0);
    for (;;) ;
}

static __attribute__((used, noreturn)) void cmain(long *sp)
{
    int argc = (int)sp[0];
    char **argv = (char **)(sp + 1);
    struct fb_var_screeninfo var;
    struct fb_fix_screeninfo fix;
    long fd, rc;

    if (argc < 2) { out("usage: epdctest info|fill|pan|bounds|upd|blank ...\n"); finish(-1); }
    fd = CALL(open, "/dev/graphics/fb0", 2, 0);
    if (fd < 0) fd = CALL(open, "/dev/fb0", 2, 0);
    if (fd < 0) { result("open", fd); finish(fd); }
    rc = CALL(ioctl, fd, FBIOGET_VSCREENINFO, &var);
    if (rc >= 0) rc = CALL(ioctl, fd, FBIOGET_FSCREENINFO, &fix);
    if (rc < 0) { result("getinfo", rc); finish(rc); }

    if (eq(argv[1], "info")) {
        out("xres="); num(var.xres); out(" yres="); num(var.yres);
        out(" xv="); num(var.xres_virtual); out(" yv="); num(var.yres_virtual);
        out(" yoff="); num(var.yoffset); out(" bpp="); num(var.bits_per_pixel);
        out(" rot="); num(var.rotate); out(" line="); num(fix.line_length);
        out(" smem="); num(fix.smem_len); out("\n");
        finish(0);
    } else if (eq(argv[1], "fill") && argc >= 4) {
        long page = parse(argv[2]), byte = parse(argv[3]);
        unsigned long size = fix.smem_len;
        unsigned char *p = (unsigned char *)sc(__NR_mmap2, 0, size, 3, 1, fd, 0);
        if ((unsigned long)p >= 0xfffff000UL) { result("mmap", (long)p); finish(-1); }
        unsigned long off = page * PAGE_ROWS * fix.line_length;
        unsigned long n = PAGE_ROWS * fix.line_length, i;
        if (off + n > size) { out("page out of range\n"); finish(-1); }
        for (i = 0; i < n; ++i) p[off + i] = byte;
        CALL(munmap, p, size, 0);
        result("fill", 0);
        finish(0);
    } else if (eq(argv[1], "pan") && argc >= 3) {
        var.xoffset = 0;
        var.yoffset = parse(argv[2]) * PAGE_ROWS;
        var.activate = FB_ACTIVATE_VBL;
        rc = CALL(ioctl, fd, FBIOPAN_DISPLAY, &var);
        result("pan", rc);
        finish(rc);
    } else if (eq(argv[1], "bounds") && argc >= 3) {
        struct mxcfb_e70q10_source_bounds b;
        memset(&b, 0, sizeof(b));
        b.fb_offset = parse(argv[2]) * PAGE_ROWS * fix.line_length;
        rc = CALL(ioctl, fd, MXCFB_E70Q10_SET_SOURCE_BOUNDS, &b);
        result("bounds", rc);
        finish(rc);
    } else if (eq(argv[1], "upd") && argc >= 10) {
        struct mxcfb_update_data u;
        struct mxcfb_update_marker_data w;
        memset(&u, 0, sizeof(u));
        memset(&w, 0, sizeof(w));
        u.update_mode = parse(argv[2]);
        u.waveform_mode = parse(argv[3]);
        u.update_region.left = parse(argv[4]);
        u.update_region.top = parse(argv[5]);
        u.update_region.width = parse(argv[6]);
        u.update_region.height = parse(argv[7]);
        u.flags = parse(argv[8]);
        u.temp = TEMP_USE_AMBIENT;
        u.update_marker = parse(argv[9]) ? 0x5e600000 + parse(argv[9]) : 0;
        rc = CALL(ioctl, fd, MXCFB_SEND_UPDATE, &u);
        result("send_update", rc);
        if (rc >= 0 && u.update_marker) {
            w.update_marker = u.update_marker;
            rc = CALL(ioctl, fd, MXCFB_WAIT_FOR_UPDATE_COMPLETE, &w);
            result("wait_complete", rc);
        }
        finish(rc);
    } else if (eq(argv[1], "blank") && argc >= 3) {
        rc = CALL(ioctl, fd, FBIOBLANK, parse(argv[2]));
        result("blank", rc);
        finish(rc);
    }
    out("bad args\n");
    finish(-1);
}

__attribute__((naked, noreturn)) void _start(void)
{
    asm volatile("mov r0, sp\n bl cmain\n");
}
