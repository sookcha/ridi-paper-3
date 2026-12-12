#!/system/bin/sh
# One suspend-to-RAM cycle woken by the RC5T619 RTC alarm. Run as root,
# detached (USB drops while suspended):
#   adb shell 'nohup sh /data/local/tmp/suspend-once.sh 20 > /dev/null 2>&1 &'
# Result: /data/local/tmp/suspend-once.txt
secs=${1:-20}
out=/data/local/tmp/suspend-once.txt
exec > $out 2>&1
mount -t debugfs none /sys/kernel/debug 2>/dev/null
echo "== before $(date) uptime=$(cat /proc/uptime)"
echo "wifi module: $(lsmod | grep -c 8821)"
cat /sys/kernel/debug/suspend_stats | head -4
sleep 3
dmesg -c > /dev/null
echo 0 > /sys/class/rtc/rtc0/wakealarm
echo +$secs > /sys/class/rtc/rtc0/wakealarm
echo "alarm=$(cat /sys/class/rtc/rtc0/wakealarm) now=$(cat /sys/class/rtc/rtc0/since_epoch)"
sync
t0=$(cat /sys/class/rtc/rtc0/since_epoch)
echo mem > /sys/power/state
rc=$?
t1=$(cat /sys/class/rtc/rtc0/since_epoch)
echo "== after rc=$rc wall=$((t1 - t0))s uptime=$(cat /proc/uptime)"
cat /sys/kernel/debug/suspend_stats
echo "== wakeup irq: $(cat /sys/power/pm_wakeup_irq 2>/dev/null)"
echo "== dmesg"
dmesg | grep -v -E "healthd|binder" | tail -80
echo DONE
