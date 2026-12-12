LOCAL_PATH := $(call my-dir)
include $(CLEAR_VARS)
LOCAL_MODULE_TAGS := optional
LOCAL_PACKAGE_NAME := ReaderSettings
LOCAL_SRC_FILES := $(call all-java-files-under, src)
# Runs as the system user (sysfs frontlight, persist.sys.*, Wi-Fi, locale, time).
LOCAL_CERTIFICATE := platform
LOCAL_PRIVILEGED_MODULE := true
LOCAL_PROGUARD_ENABLED := disabled
LOCAL_JAVA_LANGUAGE_VERSION := 1.8
include $(BUILD_PACKAGE)
