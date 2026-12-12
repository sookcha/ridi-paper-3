# Minimal Android 8.0 userspace; no Paper Pro device firmware or apps.
include device/fsl/common/imx_path/ImxPathConfig.mk

$(call inherit-product, $(SRC_TARGET_DIR)/product/core_minimal.mk)
# core_minimal ships no fonts; zygote asserts gDefaultTypeface without them.
$(call inherit-product-if-exists, frameworks/base/data/fonts/fonts.mk)
$(call inherit-product-if-exists, external/noto-fonts/fonts.mk)
$(call inherit-product-if-exists, external/roboto-fonts/fonts.mk)
$(call inherit-product-if-exists, frameworks/base/data/keyboards/keyboards.mk)
$(call inherit-product, frameworks/native/build/phone-xhdpi-1024-dalvik-heap.mk)

PRODUCT_NAME := e60qu0_bringup
PRODUCT_DEVICE := e60qu0
# RIDI's stock identity (Build.BRAND/MODEL/PRODUCT = ridi/ridipaper/rp1, the
# last via TARGET_BUILD_PROP_PRODUCT_NAME in BoardConfig.mk): apps such as
# KOReader recognise the RIDI Paper 3 by it. The visible device name stays
# "RIDI Paper 3" (SettingsProvider default, Bluetooth build config).
PRODUCT_BRAND := ridi
PRODUCT_MODEL := ridipaper
PRODUCT_MANUFACTURER := RIDI
PRODUCT_CHARACTERISTICS := tablet
PRODUCT_AAPT_CONFIG := normal xhdpi
PRODUCT_AAPT_PREF_CONFIG := xhdpi

PRODUCT_PACKAGES += \
    libGLES_android \
    gralloc.imx6 \
    hwcomposer.imx6 \
    libion \
    vndk-sp \
    android.hardware.graphics.mapper@2.0-impl \
    android.hardware.graphics.allocator@2.0-impl \
    android.hardware.keymaster@3.0-impl \
    android.hardware.keymaster@3.0-service \
    libRS \
    android.hardware.wifi@1.0-service \
    wificond \
    wpa_supplicant \
    wpa_supplicant_overlay.conf

# UI for the first display bring-up (Paper Pro reader set without WebView).
PRODUCT_PACKAGES += \
    SystemUI \
    Settings \
    PaperLauncher \
    ReaderSettings \
    Provision \
    LatinIME \
    InputDevices \
    DefaultContainerService \
    PackageInstaller \
    ExternalStorageProvider \
    DocumentsUI \
    CertInstaller \
    KeyChain \
    audio.primary.default \
    android.hardware.audio@2.0-impl \
    android.hardware.audio@2.0-service \
    android.hardware.audio.effect@2.0-impl \
    lights.imx6 \
    android.hardware.light@2.0-impl \
    android.hardware.light@2.0-service \
    power.default \
    librs_jni

PRODUCT_COPY_FILES += \
    device/ridi/e60qu0/init.E60QU0.rc:root/init.E60QU0.rc \
    device/fsl/imx6/etc/init.usb.rc:root/init.freescale.usb.rc \
    device/ridi/e60qu0/manifest.xml:vendor/manifest.xml \
    device/ridi/e60qu0/gpio-keys.kl:system/usr/keylayout/gpio-keys.kl \
    device/ridi/e60qu0/cyttsp5_mt.idc:system/usr/idc/cyttsp5_mt.idc \
    device/ridi/e60qu0/prebuilt/8821cs.ko:vendor/lib/modules/8821cs.ko \
    device/ridi/e60qu0/wpa_supplicant.conf:system/etc/wifi/wpa_supplicant.conf \
    frameworks/native/data/etc/android.hardware.wifi.xml:system/etc/permissions/android.hardware.wifi.xml \
    frameworks/native/data/etc/android.hardware.touchscreen.xml:system/etc/permissions/android.hardware.touchscreen.xml \
    frameworks/native/data/etc/android.hardware.touchscreen.multitouch.xml:system/etc/permissions/android.hardware.touchscreen.multitouch.xml \
    frameworks/native/data/etc/android.hardware.screen.portrait.xml:system/etc/permissions/android.hardware.screen.portrait.xml

# USB device mode: starts Android's USB service (USB modes, MTP file transfer,
# the "Allow USB debugging?" prompt). Settings crashes without it.
PRODUCT_COPY_FILES += \
    frameworks/native/data/etc/android.hardware.usb.accessory.xml:system/etc/permissions/android.hardware.usb.accessory.xml
# Development builds start with adb; the locked user build starts with file
# transfer only, and USB debugging stays off until enabled in Developer options.
ifeq ($(TARGET_BUILD_VARIANT),user)
PRODUCT_DEFAULT_PROPERTY_OVERRIDES += persist.sys.usb.config=mtp
else
PRODUCT_DEFAULT_PROPERTY_OVERRIDES += persist.sys.usb.config=adb
endif
PRODUCT_PROPERTY_OVERRIDES += ro.sf.lcd_density=320
# E-Ink/no-GPU policy shared with the Paper Pro (RIDI framework patches).
PRODUCT_PROPERTY_OVERRIDES += \
    ro.config.low_ram=true \
    ro.ridi.software_bitmaps=true \
    ro.ridi.disable_nav_animations=true \
    wifi.interface=wlan0 \
    hw.backlight.dev=lm3630a_led \
    ro.sf.force_gles1=1 \
    ro.opengles.version=65537 \
    ro.ridi.eink_mode=true \
    ro.ridi.epd.vsync_hz=15 \
    ro.radio.noril=yes
PRODUCT_DEFAULT_PROPERTY_OVERRIDES += persist.ridi.buffer_age_partial=1 \
    persist.enable_task_snapshots=false \
    ro.adb.secure=0

# RIDI E-Ink framework defaults (no lock screen, no animations, reader nav bar),
# copied from the Paper Pro product overlay.
DEVICE_PACKAGE_OVERLAYS += device/ridi/e60qu0/overlay

# Boot animation: "Loading" and three moving dots (tools/make-bootanimation.py).
PRODUCT_COPY_FILES += device/ridi/e60qu0/bootanimation.zip:system/media/bootanimation.zip

# user: the internal eMMC install. eng/userdebug: the development microSD.
ifeq ($(TARGET_BUILD_VARIANT),user)
PRODUCT_COPY_FILES += device/ridi/e60qu0/fstab.emmc:root/fstab.E60QU0
else
PRODUCT_COPY_FILES += device/ridi/e60qu0/fstab.E60QU0:root/fstab.E60QU0
endif

# Bluetooth: RTL8821CS on UART2 (/dev/ttymxc1), power through rfkill (BT_DIS).
PRODUCT_PACKAGES += \
    Bluetooth \
    libbt-vendor \
    android.hardware.bluetooth@1.0-impl \
    android.hardware.bluetooth@1.0-service
PRODUCT_COPY_FILES += \
    frameworks/native/data/etc/android.hardware.bluetooth.xml:system/etc/permissions/android.hardware.bluetooth.xml \
    frameworks/native/data/etc/android.hardware.bluetooth_le.xml:system/etc/permissions/android.hardware.bluetooth_le.xml \
    device/ridi/e60qu0/bluetooth/rtkbt.conf:vendor/etc/bluetooth/rtkbt.conf \
    device/ridi/e60qu0/bluetooth/rtl8821cs_fw:vendor/firmware/rtl8821cs_fw \
    device/ridi/e60qu0/bluetooth/rtl8821cs_config:vendor/firmware/rtl8821cs_config

# Bluetooth audio (A2DP) through the null primary output's policy.
PRODUCT_PACKAGES += \
    audio.a2dp.default \
    audio.r_submix.default
PRODUCT_COPY_FILES += \
    device/ridi/e60qu0/audio/audio_policy_configuration.xml:vendor/etc/audio_policy_configuration.xml \
    frameworks/av/services/audiopolicy/config/primary_audio_policy_configuration.xml:vendor/etc/primary_audio_policy_configuration.xml \
    frameworks/av/services/audiopolicy/config/a2dp_audio_policy_configuration.xml:vendor/etc/a2dp_audio_policy_configuration.xml \
    frameworks/av/services/audiopolicy/config/r_submix_audio_policy_configuration.xml:vendor/etc/r_submix_audio_policy_configuration.xml \
    frameworks/av/services/audiopolicy/config/audio_policy_volumes.xml:vendor/etc/audio_policy_volumes.xml \
    frameworks/av/services/audiopolicy/config/default_volume_tables.xml:vendor/etc/default_volume_tables.xml

# User builds are signed with private keys kept outside the source tree
# (tools/build-oreo.sh sets RIDI_E60QU0_KEY_DIR); eng/userdebug use test keys.
ifeq ($(TARGET_BUILD_VARIANT),user)
ifeq ($(RIDI_E60QU0_KEY_DIR),)
$(error user builds need RIDI_E60QU0_KEY_DIR (private release keys))
endif
PRODUCT_DEFAULT_DEV_CERTIFICATE := $(RIDI_E60QU0_KEY_DIR)/releasekey
endif

# Screen rotation: KX122 accelerometer (kernel/0009) through the legacy
# sensors HAL. ro.vendor.kx122.axes maps chip axes to Android's X,Y,Z.
PRODUCT_PACKAGES += \
    sensors.E60QU0 \
    android.hardware.sensors@1.0-impl \
    android.hardware.sensors@1.0-service
PRODUCT_COPY_FILES += \
    frameworks/native/data/etc/android.hardware.sensor.accelerometer.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.sensor.accelerometer.xml
PRODUCT_PROPERTY_OVERRIDES += \
    ro.vendor.kx122.axes=-x,y,-z \
    ro.vendor.kx122.tilt_up=down
PRODUCT_COPY_FILES += \
    device/ridi/e60qu0/ueventd.E60QU0.rc:root/ueventd.E60QU0.rc
