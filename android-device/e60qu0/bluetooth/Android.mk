# Realtek RTL8821CS Bluetooth over UART (H5), vendor library from Realtek's
# open-source Android release (github.com/Realtek-OpenSource/android_hardware_realtek,
# branch rtk1395, 20180517_BT_ANDROID_9.0). Loaded by the standard
# android.hardware.bluetooth@1.0 HAL; it speaks H5 itself and hands H4 upward.
LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)
LOCAL_MODULE := libbt-vendor
LOCAL_SRC_FILES := libbt-vendor.so
LOCAL_MODULE_CLASS := SHARED_LIBRARIES
LOCAL_MODULE_SUFFIX := .so
LOCAL_MULTILIB := 32
LOCAL_PROPRIETARY_MODULE := true
LOCAL_MODULE_TAGS := optional
LOCAL_STRIP_MODULE := false
include $(BUILD_PREBUILT)
