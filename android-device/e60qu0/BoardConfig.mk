# Paper 3 external-storage bring-up, not a flash layout for its factory eMMC.
include device/fsl/imx6/soc/imx6sl.mk
include device/fsl/imx6/BoardConfigCommon.mk

BUILD_TARGET_FS := ext4
include device/fsl/imx6/imx6_target_fs.mk
TARGET_BOOTLOADER_BOARD_NAME := E60QU0
TARGET_NO_KERNEL := true
TARGET_NO_RECOVERY := true
TARGET_SKIP_OTA_PACKAGE := true
BOARD_HAVE_WIFI := true
# RTL8821CS (SDIO 024c:c821) on USDHC3, Realtek v5.2.8.2 driver ported to 4.9
# (kernel/rtl8821cs). Reuses the Paper Pro's generic cfg80211-only legacy HAL.
BOARD_WLAN_DEVICE := rtl8189fs
BOARD_WPA_SUPPLICANT_DRIVER := NL80211
WPA_SUPPLICANT_VERSION := VER_0_8_X
BOARD_HOSTAPD_DRIVER := NL80211
WIFI_DRIVER_MODULE_PATH := "/vendor/lib/modules/8821cs.ko"
WIFI_DRIVER_MODULE_NAME := "8821cs"
# Power saving off for bring-up; quieter than the driver's default log level.
WIFI_DRIVER_MODULE_ARG := "rtw_power_mgnt=0 rtw_ips_mode=0 rtw_drv_log_level=2"
# gralloc/HWC framebuffer geometry: 1072x1448 portrait, stride 1088.
RIDI_EPD_PANEL := e60qu0
# RTL8821CS Bluetooth on UART2 (Realtek libbt-vendor, H5).
BOARD_HAVE_BLUETOOTH := true
BOARD_HAVE_BLUETOOTH_RTK := true
BOARD_NOT_HAVE_MODEM := true
BOARD_HAVE_IMX_CAMERA := false
USE_CAMERA_STUB := true
PREBUILT_FSL_IMX_GPU := false
PREBUILT_FSL_IMX_CODEC := false
PREBUILT_FSL_IMX_OMX := false

TARGET_GRALLOC_VERSION := v1
TARGET_USES_HWC2 := false
TARGET_HWCOMPOSER_VERSION := v1.0
TARGET_HAVE_VIV_HWCOMPOSER := false
NUM_FRAMEBUFFER_SURFACE_BUFFERS := 3
TARGET_USE_PAN_DISPLAY := true
SF_START_GRAPHICS_ALLOCATOR_SERVICE := true

ifeq ($(TARGET_BUILD_VARIANT),user)
# Internal eMMC: system in stock p6 (633340416 bytes), vendor in stock p5.
BOARD_SYSTEMIMAGE_PARTITION_SIZE := 633339904
BOARD_VENDORIMAGE_PARTITION_SIZE := 402644992
else
# Development microSD: p2 system, p3 vendor.
BOARD_SYSTEMIMAGE_PARTITION_SIZE := 805306368
BOARD_VENDORIMAGE_PARTITION_SIZE := 268435456
endif
BOARD_VENDORIMAGE_FILE_SYSTEM_TYPE := ext4
BOARD_USERDATAIMAGE_PARTITION_SIZE := 2147483648
TARGET_COPY_OUT_VENDOR := vendor
TARGET_BOARD_KERNEL_HEADERS := device/fsl/common/kernel-headers
BOARD_SEPOLICY_DIRS := device/fsl/imx6/sepolicy
BOARD_SEPOLICY_DIRS += device/ridi/e60qu0/sepolicy
WITH_DEXPREOPT_BOOT_IMG_ONLY := true
# RAM images are packed separately, using the Paper 3 legacy boot header.

# Audio policy from XML (vendor/etc), with the Bluetooth A2DP module.
USE_XML_AUDIO_POLICY_CONF := 1

# ro.product.name as on RIDI's stock firmware (see e60qu0_bringup.mk).
TARGET_BUILD_PROP_PRODUCT_NAME := rp1
# Bluetooth default adapter name (bluetooth/bdroid_buildcfg.h).
BOARD_BLUETOOTH_BDROID_BUILDCFG_INCLUDE_DIR := device/ridi/e60qu0/bluetooth
