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
PRODUCT_BRAND := RIDI
PRODUCT_MODEL := RIDI Paper 3 (bring-up)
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
    device/ridi/e60qu0/fstab.E60QU0:root/fstab.E60QU0 \
    device/ridi/e60qu0/manifest.xml:vendor/manifest.xml \
    device/ridi/e60qu0/gpio-keys.kl:system/usr/keylayout/gpio-keys.kl \
    device/ridi/e60qu0/cyttsp5_mt.idc:system/usr/idc/cyttsp5_mt.idc \
    device/ridi/e60qu0/prebuilt/8821cs.ko:vendor/lib/modules/8821cs.ko \
    device/ridi/e60qu0/wpa_supplicant.conf:system/etc/wifi/wpa_supplicant.conf \
    frameworks/native/data/etc/android.hardware.wifi.xml:system/etc/permissions/android.hardware.wifi.xml \
    frameworks/native/data/etc/android.hardware.touchscreen.xml:system/etc/permissions/android.hardware.touchscreen.xml \
    frameworks/native/data/etc/android.hardware.touchscreen.multitouch.xml:system/etc/permissions/android.hardware.touchscreen.multitouch.xml \
    frameworks/native/data/etc/android.hardware.screen.portrait.xml:system/etc/permissions/android.hardware.screen.portrait.xml

PRODUCT_DEFAULT_PROPERTY_OVERRIDES += persist.sys.usb.config=adb
PRODUCT_PROPERTY_OVERRIDES += ro.sf.lcd_density=320 debug.sf.nobootanimation=1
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
