/*
 * Sensors HAL (legacy module API 1.3) for the RIDI Paper 3 (E60QU0):
 * one accelerometer, the Kionix KX122, for screen rotation.
 *
 * The kernel driver (kernel/0009) keeps the chip in standby until "enable" is
 * set and returns one sample per read of "data": "x y z" in chip axes, 16384
 * counts per g. This module samples it at the requested rate, maps the chip
 * axes to Android's device frame (X right, Y up, Z out of the screen) with
 * ro.vendor.kx122.axes ("x,y,z" style, each entry an optionally negated chip
 * axis) and reports m/s^2.
 *
 * It also reports Android's device-orientation sensor from the chip's
 * tilt-position engine ("tilt", as RIDI's firmware did): the chip debounces
 * and applies hysteresis itself. Only portrait (0) and upside down (2) are
 * reported; sideways, face up and face down keep the last orientation, so
 * the screen flips only when the reader is clearly turned around.
 * ro.vendor.kx122.tilt_up names the chip position ("up" or "down") that is
 * Android's upright.
 */
#define LOG_TAG "sensors.E60QU0"

#include <errno.h>
#include <fcntl.h>
#include <math.h>
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

#include <cutils/properties.h>
#include <hardware/sensors.h>
#include <log/log.h>

#define KX122_SYSFS "/sys/devices/soc0/soc/2100000.aips-bus/21a4000.i2c/i2c-1/1-001e/"
#define HANDLE_ACCEL 1
#define HANDLE_ORIENT 2
#define NUM_SENSORS 2
#define ORIENT_POLL_NS 100000000LL
#define TSCP_DO (1 << 3)
#define TSCP_UP (1 << 2)
#define COUNTS_PER_G 16384.0f
#define MIN_DELAY_NS 20000000LL
#define MAX_DELAY_NS 1000000000LL

static const struct sensor_t sSensorList[] = {
    {
        .name = "KX122 Accelerometer",
        .vendor = "Kionix",
        .version = 1,
        .handle = HANDLE_ACCEL,
        .type = SENSOR_TYPE_ACCELEROMETER,
        .maxRange = 2.0f * GRAVITY_EARTH,
        .resolution = GRAVITY_EARTH / COUNTS_PER_G,
        .power = 0.15f,
        .minDelay = MIN_DELAY_NS / 1000,
        .fifoReservedEventCount = 0,
        .fifoMaxEventCount = 0,
        .stringType = SENSOR_STRING_TYPE_ACCELEROMETER,
        .requiredPermission = "",
        .maxDelay = MAX_DELAY_NS / 1000,
        .flags = SENSOR_FLAG_CONTINUOUS_MODE,
    },
    {
        .name = "KX122 Tilt Orientation",
        .vendor = "Kionix",
        .version = 1,
        .handle = HANDLE_ORIENT,
        .type = SENSOR_TYPE_DEVICE_ORIENTATION,
        .maxRange = 3.0f,
        .resolution = 1.0f,
        .power = 0.15f,
        .minDelay = 0,
        .fifoReservedEventCount = 0,
        .fifoMaxEventCount = 0,
        .stringType = SENSOR_STRING_TYPE_DEVICE_ORIENTATION,
        .requiredPermission = "",
        .maxDelay = 0,
        .flags = SENSOR_FLAG_ON_CHANGE_MODE,
    },
};

struct kx122_device {
    struct sensors_poll_device_1 device;   /* must be first */
    pthread_mutex_t lock;
    pthread_cond_t cond;                   /* CLOCK_MONOTONIC */
    int data_fd;
    int tilt_fd;
    int chip_on;
    int enabled[NUM_SENSORS + 1];          /* by handle */
    int64_t delay_ns;
    int64_t next_ns[NUM_SENSORS + 1];      /* CLOCK_MONOTONIC, by handle */
    int flush_pending[NUM_SENSORS + 1];
    int orientation;                       /* last reported, -1 none */
    int tilt_up_bit, tilt_down_bit;
    int axis[3];                           /* chip axis for Android X/Y/Z */
    float sign[3];
};

static int64_t now_ns(clockid_t clock) {
    struct timespec ts;
    clock_gettime(clock, &ts);
    return (int64_t)ts.tv_sec * 1000000000LL + ts.tv_nsec;
}

static void parse_axes(struct kx122_device *dev) {
    char value[PROPERTY_VALUE_MAX];
    int i;

    for (i = 0; i < 3; i++) {
        dev->axis[i] = i;
        dev->sign[i] = 1.0f;
    }
    property_get("ro.vendor.kx122.axes", value, "x,y,z");
    char *save = NULL;
    char *tok = strtok_r(value, ",", &save);
    for (i = 0; i < 3 && tok; i++, tok = strtok_r(NULL, ",", &save)) {
        float sign = 1.0f;
        if (*tok == '-') {
            sign = -1.0f;
            tok++;
        }
        if (*tok >= 'x' && *tok <= 'z') {
            dev->axis[i] = *tok - 'x';
            dev->sign[i] = sign;
        } else {
            ALOGE("bad ro.vendor.kx122.axes entry '%s'", tok);
        }
    }
}

static int write_enable(int on) {
    int fd = open(KX122_SYSFS "enable", O_WRONLY | O_CLOEXEC);
    if (fd < 0) {
        ALOGE("open enable: %s", strerror(errno));
        return -errno;
    }
    int ret = write(fd, on ? "1" : "0", 1) == 1 ? 0 : -errno;
    if (ret)
        ALOGE("write enable=%d: %s", on, strerror(-ret));
    close(fd);
    return ret;
}

static int read_sample(struct kx122_device *dev, sensors_event_t *ev) {
    char buf[64];
    int raw[3], i;

    if (dev->data_fd < 0) {
        dev->data_fd = open(KX122_SYSFS "data", O_RDONLY | O_CLOEXEC);
        if (dev->data_fd < 0)
            return -errno;
    }
    ssize_t n = pread(dev->data_fd, buf, sizeof(buf) - 1, 0);
    if (n <= 0)
        return n < 0 ? -errno : -EIO;
    buf[n] = '\0';
    if (sscanf(buf, "%d %d %d", &raw[0], &raw[1], &raw[2]) != 3)
        return -EIO;

    memset(ev, 0, sizeof(*ev));
    ev->version = sizeof(*ev);
    ev->sensor = HANDLE_ACCEL;
    ev->type = SENSOR_TYPE_ACCELEROMETER;
    ev->timestamp = now_ns(CLOCK_BOOTTIME);
    for (i = 0; i < 3; i++)
        ev->acceleration.v[i] =
                dev->sign[i] * raw[dev->axis[i]] * (GRAVITY_EARTH / COUNTS_PER_G);
    ev->acceleration.status = SENSOR_STATUS_ACCURACY_HIGH;
    return 0;
}

/* Returns 1 and fills ev when the orientation changed, 0 if not. */
static int read_orientation(struct kx122_device *dev, sensors_event_t *ev) {
    char buf[16];

    if (dev->tilt_fd < 0) {
        dev->tilt_fd = open(KX122_SYSFS "tilt", O_RDONLY | O_CLOEXEC);
        if (dev->tilt_fd < 0)
            return 0;
    }
    ssize_t n = pread(dev->tilt_fd, buf, sizeof(buf) - 1, 0);
    if (n <= 0)
        return 0;
    buf[n] = '\0';
    int tscp = atoi(buf), rotation;
    if (tscp & dev->tilt_up_bit)
        rotation = 0;
    else if (tscp & dev->tilt_down_bit)
        rotation = 2;
    else
        return 0;
    if (rotation == dev->orientation)
        return 0;
    dev->orientation = rotation;

    memset(ev, 0, sizeof(*ev));
    ev->version = sizeof(*ev);
    ev->sensor = HANDLE_ORIENT;
    ev->type = SENSOR_TYPE_DEVICE_ORIENTATION;
    ev->timestamp = now_ns(CLOCK_BOOTTIME);
    ev->data[0] = rotation;
    return 1;
}

static int valid_handle(int handle) {
    return handle == HANDLE_ACCEL || handle == HANDLE_ORIENT;
}

static int dev_activate(struct sensors_poll_device_t *d, int handle, int enabled) {
    struct kx122_device *dev = (struct kx122_device *)d;
    if (!valid_handle(handle))
        return -EINVAL;
    pthread_mutex_lock(&dev->lock);
    int ret = 0;
    enabled = !!enabled;
    int want = enabled || dev->enabled[handle == HANDLE_ACCEL ? HANDLE_ORIENT : HANDLE_ACCEL];
    if (want != dev->chip_on) {
        ret = write_enable(want);
        if (!ret)
            dev->chip_on = want;
    }
    if (!ret) {
        dev->enabled[handle] = enabled;
        dev->next_ns[handle] = now_ns(CLOCK_MONOTONIC);
        if (handle == HANDLE_ORIENT)
            dev->orientation = -1;     /* report the current one again */
        pthread_cond_broadcast(&dev->cond);
    }
    pthread_mutex_unlock(&dev->lock);
    return ret;
}

static int dev_set_delay(struct sensors_poll_device_t *d, int handle, int64_t ns) {
    struct kx122_device *dev = (struct kx122_device *)d;
    if (!valid_handle(handle))
        return -EINVAL;
    if (handle != HANDLE_ACCEL)
        return 0;                      /* on-change: polled at its own rate */
    if (ns < MIN_DELAY_NS)
        ns = MIN_DELAY_NS;
    if (ns > MAX_DELAY_NS)
        ns = MAX_DELAY_NS;
    pthread_mutex_lock(&dev->lock);
    dev->delay_ns = ns;
    pthread_cond_broadcast(&dev->cond);
    pthread_mutex_unlock(&dev->lock);
    return 0;
}

static int dev_batch(struct sensors_poll_device_1 *d, int handle, int flags,
                     int64_t period_ns, int64_t timeout) {
    (void)flags;
    (void)timeout;
    return dev_set_delay((struct sensors_poll_device_t *)d, handle, period_ns);
}

static int dev_flush(struct sensors_poll_device_1 *d, int handle) {
    struct kx122_device *dev = (struct kx122_device *)d;
    if (!valid_handle(handle))
        return -EINVAL;
    pthread_mutex_lock(&dev->lock);
    int ret = dev->enabled[handle] ? 0 : -EINVAL;
    if (!ret) {
        dev->flush_pending[handle]++;
        pthread_cond_broadcast(&dev->cond);
    }
    pthread_mutex_unlock(&dev->lock);
    return ret;
}

static int dev_poll(struct sensors_poll_device_t *d, sensors_event_t *data, int count) {
    struct kx122_device *dev = (struct kx122_device *)d;
    int n = 0;

    if (count <= 0)
        return 0;
    pthread_mutex_lock(&dev->lock);
    for (;;) {
        int h;
        for (h = 1; h <= NUM_SENSORS; h++) {
            while (dev->flush_pending[h] > 0 && n < count) {
                sensors_event_t *ev = &data[n++];
                memset(ev, 0, sizeof(*ev));
                ev->version = META_DATA_VERSION;
                ev->type = SENSOR_TYPE_META_DATA;
                ev->meta_data.what = META_DATA_FLUSH_COMPLETE;
                ev->meta_data.sensor = h;
                dev->flush_pending[h]--;
            }
        }
        if (n > 0)
            break;
        if (!dev->enabled[HANDLE_ACCEL] && !dev->enabled[HANDLE_ORIENT]) {
            pthread_cond_wait(&dev->cond, &dev->lock);
            continue;
        }
        int64_t now = now_ns(CLOCK_MONOTONIC);
        if (dev->enabled[HANDLE_ORIENT] && now >= dev->next_ns[HANDLE_ORIENT]) {
            dev->next_ns[HANDLE_ORIENT] = now + ORIENT_POLL_NS;
            if (read_orientation(dev, &data[n]))
                n++;
        }
        if (n < count && dev->enabled[HANDLE_ACCEL] && now >= dev->next_ns[HANDLE_ACCEL]) {
            dev->next_ns[HANDLE_ACCEL] = now + dev->delay_ns;
            if (read_sample(dev, &data[n]) == 0)
                n++;
        }
        if (n > 0)
            break;
        int64_t due = INT64_MAX;
        for (h = 1; h <= NUM_SENSORS; h++)
            if (dev->enabled[h] && dev->next_ns[h] < due)
                due = dev->next_ns[h];
        struct timespec until = {
            .tv_sec = due / 1000000000LL,
            .tv_nsec = due % 1000000000LL,
        };
        pthread_cond_timedwait(&dev->cond, &dev->lock, &until);
    }
    pthread_mutex_unlock(&dev->lock);
    return n;
}

static int dev_close(struct hw_device_t *d) {
    struct kx122_device *dev = (struct kx122_device *)d;
    if (dev->chip_on)
        write_enable(0);
    if (dev->data_fd >= 0)
        close(dev->data_fd);
    if (dev->tilt_fd >= 0)
        close(dev->tilt_fd);
    pthread_cond_destroy(&dev->cond);
    pthread_mutex_destroy(&dev->lock);
    free(dev);
    return 0;
}

static int open_sensors(const struct hw_module_t *module, const char *id,
                        struct hw_device_t **device) {
    if (strcmp(id, SENSORS_HARDWARE_POLL) != 0)
        return -EINVAL;
    struct kx122_device *dev = calloc(1, sizeof(*dev));
    if (!dev)
        return -ENOMEM;

    pthread_condattr_t attr;
    pthread_condattr_init(&attr);
    pthread_condattr_setclock(&attr, CLOCK_MONOTONIC);
    pthread_cond_init(&dev->cond, &attr);
    pthread_condattr_destroy(&attr);
    pthread_mutex_init(&dev->lock, NULL);
    dev->data_fd = -1;
    dev->tilt_fd = -1;
    dev->delay_ns = 200000000LL;
    dev->orientation = -1;
    parse_axes(dev);
    char up[PROPERTY_VALUE_MAX];
    property_get("ro.vendor.kx122.tilt_up", up, "up");
    dev->tilt_up_bit = strcmp(up, "down") ? TSCP_UP : TSCP_DO;
    dev->tilt_down_bit = strcmp(up, "down") ? TSCP_DO : TSCP_UP;

    dev->device.common.tag = HARDWARE_DEVICE_TAG;
    dev->device.common.version = SENSORS_DEVICE_API_VERSION_1_3;
    dev->device.common.module = (struct hw_module_t *)module;
    dev->device.common.close = dev_close;
    dev->device.activate = dev_activate;
    dev->device.setDelay = dev_set_delay;
    dev->device.poll = dev_poll;
    dev->device.batch = dev_batch;
    dev->device.flush = dev_flush;

    /* Start from standby whatever a previous instance left behind. */
    write_enable(0);
    *device = &dev->device.common;
    return 0;
}

static int get_sensors_list(struct sensors_module_t *module,
                            struct sensor_t const **list) {
    (void)module;
    *list = sSensorList;
    return sizeof(sSensorList) / sizeof(sSensorList[0]);
}

static struct hw_module_methods_t sensors_module_methods = {
    .open = open_sensors,
};

struct sensors_module_t HAL_MODULE_INFO_SYM = {
    .common = {
        .tag = HARDWARE_MODULE_TAG,
        .module_api_version = SENSORS_MODULE_API_VERSION_0_1,
        .hal_api_version = HARDWARE_HAL_API_VERSION,
        .id = SENSORS_HARDWARE_MODULE_ID,
        .name = "RIDI Paper 3 sensors",
        .author = "ridipaper-port",
        .methods = &sensors_module_methods,
    },
    .get_sensors_list = get_sensors_list,
};
