#!/system/bin/sh
# Device-side, read-only PM status dump for the E60QU0 4.9 bring-up.
# Push to /data/local/tmp and run as root from adb shell. Writes nothing to
# sysfs/regmap. Note: dumping the RC5T619 regmap reads bank 1 as well, which
# makes regmap write the bank-select register 0xff, exactly as the driver does.
echo "== kernel"; uname -a
echo "== power_supply"
for d in /sys/class/power_supply/*; do
  echo "-- $d ($(cat $d/type 2>/dev/null))"
  for a in online status health present capacity voltage_now current_now temp technology charge_full charge_now; do
    [ -r $d/$a ] && echo "   $a=$(cat $d/$a 2>&1)"
  done
done
echo "== regulators (RC5T619 / anatop)"
for r in /sys/class/regulator/regulator.*; do
  n=$(cat $r/name 2>/dev/null)
  case $n in RC5T619*|vdd*) echo "$n state=$(cat $r/state 2>/dev/null) uV=$(cat $r/microvolts 2>/dev/null) bypass=$(cat $r/bypass 2>/dev/null) users=$(cat $r/num_users 2>/dev/null)";; esac
done
echo "== rtc"; for r in /sys/class/rtc/rtc*; do echo "$r $(cat $r/name) $(cat $r/date) $(cat $r/time) wakealarm=$(cat $r/wakealarm 2>/dev/null)"; done
echo "== cpufreq"
c=/sys/devices/system/cpu/cpu0/cpufreq
[ -d $c ] && echo "gov=$(cat $c/scaling_governor) cur=$(cat $c/scaling_cur_freq) avail=$(cat $c/scaling_available_frequencies)" || echo "cpufreq absent"
[ -r $c/stats/time_in_state ] && cat $c/stats/time_in_state
echo "== cpuidle"
for s in /sys/devices/system/cpu/cpu0/cpuidle/state*; do [ -d $s ] && echo "$(cat $s/name) usage=$(cat $s/usage) time=$(cat $s/time)"; done
cat /sys/devices/system/cpu/cpuidle/current_driver 2>/dev/null
echo "== busfreq"; for f in /sys/devices/platform/soc/soc:busfreq/enable /sys/bus/platform/devices/*busfreq*/enable; do [ -r $f ] && echo "$f=$(cat $f)"; done
echo "== suspend"; cat /sys/power/state 2>/dev/null; cat /sys/power/autosleep 2>/dev/null; cat /sys/power/wake_lock 2>/dev/null
[ -r /sys/kernel/debug/suspend_stats ] && cat /sys/kernel/debug/suspend_stats
echo "== wakeup sources (active/events)"
[ -r /sys/kernel/debug/wakeup_sources ] && head -40 /sys/kernel/debug/wakeup_sources
echo "== interrupts"; grep -E "rc5t619|gpio-keys|Power|Page|Quick|hall|mmc|ricoh" /proc/interrupts
echo "== RC5T619 registers of interest"
R=$(ls -d /sys/kernel/debug/regmap/*0032* 2>/dev/null | head -1)
if [ -n "$R" ]; then
  # 00f REPCNT, 010 PWRONTIMSET (stock 5b), 036/038 DC1/DC3 DAC, 03b/03d sleep DACs,
  # 044/045 LDOEN1/2, 09d INTEN, 0b3 CHGCTL1, 0b6/0b7 REGISET1/2, 0b8 CHGISET,
  # 0ba/0bb BATSET1/2, 0bd CHGSTATE, 0e0 CONTROL, 0e1 SOC, 1bc-1bf FG profile head
  # (E60QU0 table [0] starts 0b 74 0b cc; Paper Pro table [4] starts 0b b4 0b d7).
  cat $R/registers | grep -E "^(00f|010|036|038|03b|03d|044|045|09d|0b3|0b6|0b7|0b8|0ba|0bb|0bd|0e0|0e1|1bc|1bd|1be|1bf):"
else
  echo "no regmap debugfs for 2-0032 (mount debugfs, check DT step 1)"
fi
