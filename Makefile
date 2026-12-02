.DEFAULT_GOAL := help
SHELL := /bin/bash
.SHELLFLAGS := -o pipefail -c

TMP_DIR          ?= /tmp/MiCalendarWidget
GRADLE_USER_HOME ?= $(CURDIR)/.gradle-home
GRADLE           ?= ./gradlew
ADB              ?= $(if $(ANDROID_HOME),$(ANDROID_HOME)/platform-tools/adb,adb)

GRADLE_ENV   := GRADLE_USER_HOME="$(GRADLE_USER_HOME)"
GRADLE_FLAGS := --no-daemon --console=plain

APK_DEBUG_SRC   := app/build/outputs/apk/debug/app-debug.apk
APK_DEBUG_OUT   := outputs/MiCalendarWidget-debug.apk
APK_RELEASE_SRC := app/build/outputs/apk/release/app-release.apk
APK_RELEASE_OUT := outputs/MiCalendarWidget-release.apk
PKG_NAME        := com.example.micalendarwidget

.PHONY: help check-env check-adb build debug release install install-release refresh log status clean clean-tmp

help: ## 显示可用命令
	@awk 'BEGIN {FS = ":.*## "; printf "\n用法: make <target>\n\n可用目标:\n"} /^[a-zA-Z0-9_-]+:.*?## / {printf "  %-12s %s\n", $$1, $$2}' $(MAKEFILE_LIST)
	@echo ""

check-env: ## 检查构建所需的环境变量、工具及版本
	@test -n "$(JAVA_HOME)" || { echo "错误: 未设置 JAVA_HOME，请先配置环境变量。"; exit 1; }
	@test -x "$(JAVA_HOME)/bin/java" || { echo "错误: $(JAVA_HOME)/bin/java 不存在或不可执行。"; exit 1; }
	@java_ver=$$("$(JAVA_HOME)/bin/java" -version 2>&1 | awk -F'"' '/version/ {print $$2; exit}'); \
	java_major=$$(echo "$$java_ver" | awk -F. '{if ($$1 == "1") print $$2; else print $$1}'); \
	test -n "$$java_major" && [ "$$java_major" -ge 17 ] || { echo "错误: JDK 版本为 $${java_ver:-未知}，本项目需要 JDK >= 17。"; exit 1; }
	@test -n "$(ANDROID_HOME)" || { echo "错误: 未设置 ANDROID_HOME，请先配置环境变量。"; exit 1; }
	@test -d "$(ANDROID_HOME)/platforms/android-35" || { echo "错误: 缺少 Android SDK Platform 35 ($(ANDROID_HOME)/platforms/android-35)。"; exit 1; }
	@command -v "$(GRADLE)" >/dev/null 2>&1 || [ -x "$(GRADLE)" ] || { echo "错误: 未找到可执行的 $(GRADLE)，请确认文件存在且有执行权限，或通过 GRADLE= 指定。"; exit 1; }
	@gradle_ver=$$($(GRADLE_ENV) "$(GRADLE)" --version --no-daemon 2>/dev/null | awk '/^Gradle / {print $$2; exit}'); \
	gradle_major=$$(echo "$$gradle_ver" | awk -F. '{print $$1}'); \
	[ -n "$$gradle_major" ] && [ "$$gradle_major" -ge 8 ] || { echo "错误: Gradle 版本为 $${gradle_ver:-未知}，本项目需要 Gradle >= 8（推荐使用内置 ./gradlew 9.3.1）。"; exit 1; }

check-adb: ## 检查 adb 是否可用
	@command -v "$(ADB)" >/dev/null 2>&1 || { echo "错误: 未找到 $(ADB)，请确认 ANDROID_HOME 或 PATH 中包含 adb。"; exit 1; }

build: check-env ## 构建 Debug APK 并复制到 outputs/
	@mkdir -p "$(TMP_DIR)" outputs
	$(GRADLE_ENV) "$(GRADLE)" :app:assembleDebug $(GRADLE_FLAGS) 2>&1 | tee "$(TMP_DIR)/build.log"
	cp "$(APK_DEBUG_SRC)" "$(APK_DEBUG_OUT)"
	@ls -lh "$(APK_DEBUG_OUT)"

debug: build ## build 的别名

release: check-env ## 构建 Release APK (开启混淆与资源压缩) 并复制到 outputs/
	@mkdir -p "$(TMP_DIR)" outputs
	$(GRADLE_ENV) "$(GRADLE)" :app:assembleRelease $(GRADLE_FLAGS) 2>&1 | tee "$(TMP_DIR)/build-release.log"
	cp "$(APK_RELEASE_SRC)" "$(APK_RELEASE_OUT)"
	@ls -lh "$(APK_RELEASE_OUT)"

install: build check-adb ## 构建 Debug 并通过 adb install -r 覆盖安装到设备
	"$(ADB)" install -r "$(APK_DEBUG_OUT)"

install-release: release check-adb ## 构建 Release 并通过 adb install -r 覆盖安装到设备
	"$(ADB)" install -r "$(APK_RELEASE_OUT)"

refresh: check-adb ## 发送自定义 ACTION_REFRESH 广播触发桌面小部件刷新
	"$(ADB)" shell am broadcast \
		-a $(PKG_NAME).ACTION_REFRESH \
		-n $(PKG_NAME)/.CalendarWidgetProvider

log: check-adb ## 查看 CalendarWidget 日志
	"$(ADB)" logcat -s CalendarWidget

status: check-adb ## 查看小部件、JobScheduler 及包可见性状态
	@echo "=== AppWidget ==="
	@"$(ADB)" shell dumpsys appwidget | grep -B2 -A6 "micalendarwidget" || true
	@echo "=== JobScheduler ==="
	@"$(ADB)" shell dumpsys jobscheduler | grep -A22 "JOB #.*CalendarJobService" || true
	@echo "=== Package Queries ==="
	@"$(ADB)" shell dumpsys package $(PKG_NAME) | grep -A6 "^Queries:" || true

clean: check-env ## 清理 Gradle 构建产物
	$(GRADLE_ENV) "$(GRADLE)" :app:clean $(GRADLE_FLAGS)

clean-tmp: ## 清理项目临时目录 (/tmp/MiCalendarWidget)
	rm -rf "$(TMP_DIR)"
