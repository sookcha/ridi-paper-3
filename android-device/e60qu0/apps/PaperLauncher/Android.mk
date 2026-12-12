LOCAL_PATH := $(call my-dir)
include $(CLEAR_VARS)
LOCAL_MODULE_TAGS := optional
LOCAL_PACKAGE_NAME := PaperLauncher
LOCAL_SRC_FILES := $(call all-java-files-under, src)
# Platform APIs (View.refreshScreen E-Ink hook); signed with the platform key.
LOCAL_CERTIFICATE := platform
LOCAL_PROGUARD_ENABLED := disabled
LOCAL_JAVA_LANGUAGE_VERSION := 1.8
LOCAL_OVERRIDES_PACKAGES := Home Launcher2 Launcher3
include $(BUILD_PACKAGE)
