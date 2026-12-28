"""Tests for scripts/coletar_do_celular.sh: the collection script only READS from the phone.

A fake `adb` (an executable on the PATH that writes its arguments to a file) stands for the phone; the script is run against it and
every command it sent is checked. Run from the repo root:  python3 -I -m unittest discover -s scripts -p "test_coletar.py" -v
"""
import os
import stat
import subprocess
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parent / "coletar_do_celular.sh"

# What the script may ask of the phone, as the words that start a command after `-s SERIAL` (or `adb` alone).
READ_ONLY = ("devices", "shell getprop", "shell dumpsys", "shell cmd appops get", "shell am get-standby-bucket", "shell settings get",
             "shell cmd package list packages -U", "logcat", "exec-out run-as", "shell ps -A -o PID,STAT,ETIME,NAME")
FORBIDDEN = ("battery set", "battery reset", "whitelist +", "whitelist -", "logcat -c", "logcat --clear", " -G ", "install", "uninstall", " rm ", "push", "pull", "kill-server", "settings put", " pm ", "shell pm", "reboot", "am force-stop",
             "am start", "--reset", "--enable", "--disable", "settings delete", "appops set", "cmd appops set", "disable", "clear", "tcpip", "root", "remount")


def fake_adb(directory: Path, devices: list[str], installed: tuple[str, ...] = ()) -> Path:
    """[installed]: the packages `dumpsys package` knows on the fake phone (it answers a `versionName=` line for them)."""
    log = directory / "adb.log"
    listing = "".join(f"{d}\tdevice\n" for d in devices)
    adb = directory / "adb"
    known = "".join(f'case "$*" in *"shell dumpsys package {pkg}") echo "    versionName=0.4.1"; exit 0;; esac\n' for pkg in installed)
    adb.write_text(
        "#!/usr/bin/env bash\n"
        f'echo "$*" >> "{log}"\n'
        f'if [ "$1" = devices ]; then printf "List of devices attached\\n{listing}"; exit 0; fi\n'
        + known +
        "echo fake\n",
        encoding="utf-8",
    )
    adb.chmod(adb.stat().st_mode | stat.S_IXUSR)
    return log


def run(devices, *args, installed=(), extra_env=None):
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        log = fake_adb(tmp, devices, installed)
        out = tmp / "saida"
        env = {**os.environ, "ADB": str(tmp / "adb"), "REAU_SAIDA": str(out), **(extra_env or {})}
        done = subprocess.run(["bash", str(SCRIPT), *args], env=env, capture_output=True, text=True)
        commands = log.read_text(encoding="utf-8").splitlines() if log.exists() else []
        files = sorted(p.name for p in out.glob("*")) if out.exists() else []
        return done, commands, files


class MaskedCopyTest(unittest.TestCase):
    def test_a_copy_of_the_system_log_without_the_dash_name_is_made_next_to_the_original(self):
        done, commands, files = run(["ABC123"])
        self.assertEqual(0, done.returncode, done.stderr)
        self.assertIn("logcat-sistema.txt", files)
        self.assertIn("logcat-sistema.mascarado.txt", files)


class SystemWifiTest(unittest.TestCase):
    """Plan 25: what the system says of the dash's Wi-Fi at a drop (an ordinary app cannot read it) is collected by adb, apart, in sistema/."""

    def test_the_wifi_and_connectivity_dumps_the_buffer_sizes_and_the_wifi_lines_come_in_a_folder_of_their_own(self):
        with tempfile.TemporaryDirectory() as tmp:
            tmp = Path(tmp)
            log = fake_adb(tmp, ["ABC123"])
            out = tmp / "saida"
            env = {**os.environ, "ADB": str(tmp / "adb"), "REAU_SAIDA": str(out)}
            done = subprocess.run(["bash", str(SCRIPT), "ABC123"], env=env, capture_output=True, text=True)
            self.assertEqual(0, done.returncode, done.stderr)
            names = sorted(p.name for p in (out / "sistema").glob("*"))
            self.assertEqual([
                "appops-com.reau.app.mascarado.txt", "appops-com.reau.app.txt", "batterystats.txt", "brilho.txt", "dumpsys-connectivity.mascarado.txt", "dumpsys-connectivity.txt",
                "dumpsys-meminfo.txt", "dumpsys-wifi.mascarado.txt", "dumpsys-wifi.txt", "exit-info-com.reau.app.txt", "exit-info-gearhead.txt",
                "location-com.reau.app.mascarado.txt", "location-com.reau.app.txt", "logcat-events.mascarado.txt", "logcat-events.txt",
                "logcat-kernel.mascarado.txt", "logcat-kernel.txt", "logcat-tamanho-dos-buffers.txt", "uids-dos-apps.txt", "wifi-linhas.mascarado.txt", "wifi-linhas.txt",
            ], names)
            commands = log.read_text(encoding="utf-8").splitlines()
            self.assertIn("-s ABC123 shell dumpsys wifi", commands)
            self.assertIn("-s ABC123 shell dumpsys connectivity", commands)
            self.assertIn("-s ABC123 logcat -g", commands)
        self.assertIn("sistema/", done.stdout)

    def test_the_wifi_lines_are_taken_from_the_logcat_of_every_buffer_and_the_dash_name_is_masked_in_the_copies(self):
        script = SCRIPT.read_text(encoding="utf-8")
        self.assertIn("wpa_supplicant", script)
        self.assertIn("ConnectivityService", script)
        self.assertIn('arquivos=(dumpsys-wifi dumpsys-connectivity wifi-linhas logcat-events logcat-kernel)', script)
        self.assertIn('arquivos+=("appops-$pkg" "location-$pkg")', script)
        self.assertIn("logcat -b all -d -v threadtime", script)  # every buffer, as before


class LocationAccessTest(unittest.TestCase):
    """Item 15a (iv), 08/11/2026: the app's location permissions and the system's lines about it come in sistema/, read only, filtered to the REau."""

    def test_the_appops_of_the_app_and_the_location_dump_are_asked_and_kept_apart(self):
        with tempfile.TemporaryDirectory() as tmp:
            tmp = Path(tmp)
            log = fake_adb(tmp, ["ABC123"])
            out = tmp / "saida"
            env = {**os.environ, "ADB": str(tmp / "adb"), "REAU_SAIDA": str(out)}
            done = subprocess.run(["bash", str(SCRIPT), "ABC123"], env=env, capture_output=True, text=True)
            self.assertEqual(0, done.returncode, done.stderr)
            commands = log.read_text(encoding="utf-8").splitlines()
            self.assertIn("-s ABC123 shell cmd appops get com.reau.app", commands)
            self.assertIn("-s ABC123 shell dumpsys location", commands)
            self.assertEqual("fake", (out / "sistema" / "appops-com.reau.app.txt").read_text(encoding="utf-8").strip())
            # the fake phone's answer ("fake") has no line about the REau: the filtered file is empty, and the script went on
            self.assertEqual("", (out / "sistema" / "location-com.reau.app.txt").read_text(encoding="utf-8"))

    def test_the_location_dump_is_filtered_to_the_lines_of_the_app_before_it_is_written(self):
        script = SCRIPT.read_text(encoding="utf-8")
        # an anchored pattern per package: com.reau.app does not take the lines of com.reau.app.dev, nor the other way round (PackageAnchorTest runs it)
        self.assertIn('grep -iE "$(padrao_pacote "$pkg")" > "$OUT/sistema/location-$pkg.txt" || true', script)
        self.assertNotIn('grep -i "$PACOTE_GREP"', script)
        self.assertNotIn("dumpsys-location", script)  # the unfiltered dump (every app's use of the location) is not kept

    def test_the_settings_that_make_android_refuse_a_socket_on_a_network_are_read_into_the_info(self):
        with tempfile.TemporaryDirectory() as tmp:
            tmp = Path(tmp)
            log = fake_adb(tmp, ["ABC123"])
            out = tmp / "saida"
            env = {**os.environ, "ADB": str(tmp / "adb"), "REAU_SAIDA": str(out)}
            done = subprocess.run(["bash", str(SCRIPT)], env=env, capture_output=True, text=True)
            self.assertEqual(0, done.returncode, done.stderr)
            commands = log.read_text(encoding="utf-8").splitlines()
            self.assertIn("-s ABC123 shell settings get global restricted_networking_mode", commands)
            self.assertIn("-s ABC123 shell settings get secure always_on_vpn_app", commands)
            self.assertIn("-s ABC123 shell settings get secure always_on_vpn_lockdown", commands)
            info = (out / "INFO.txt").read_text(encoding="utf-8")
            for name in ("restricted_networking_mode", "always_on_vpn_app", "always_on_vpn_lockdown"):
                self.assertIn(f"{name}=fake", info)

    def test_it_only_reads(self):
        script = SCRIPT.read_text(encoding="utf-8")
        for line in script.splitlines():
            if "appops" in line and not line.lstrip().startswith("#"):
                self.assertNotIn("appops set", line)
                self.assertNotIn("appops reset", line)


class MemoryAndDeathsTest(unittest.TestCase):
    """Plan 35, step A (25/11/2026): what the system says of the memory and of the deaths of the REau's process (the events and kernel buffers of the logcat,
    `dumpsys meminfo`, `dumpsys activity exit-info` of the REau and of Android Auto) is collected by adb, read only, in sistema/."""

    def test_the_events_and_kernel_buffers_the_memory_and_the_exit_info_of_both_apps_are_asked_and_kept_in_sistema(self):
        with tempfile.TemporaryDirectory() as tmp:
            tmp = Path(tmp)
            log = fake_adb(tmp, ["ABC123"])
            out = tmp / "saida"
            env = {**os.environ, "ADB": str(tmp / "adb"), "REAU_SAIDA": str(out)}
            done = subprocess.run(["bash", str(SCRIPT), "ABC123"], env=env, capture_output=True, text=True)
            self.assertEqual(0, done.returncode, done.stderr)
            commands = log.read_text(encoding="utf-8").splitlines()
            for asked in ("logcat -b events -d -v threadtime", "logcat -b kernel -d -v threadtime", "shell dumpsys meminfo",
                          "shell dumpsys activity exit-info com.reau.app", "shell dumpsys activity exit-info com.google.android.projection.gearhead"):
                self.assertIn(f"-s ABC123 {asked}", commands)
            for name in ("logcat-events", "logcat-kernel", "dumpsys-meminfo", "exit-info-com.reau.app", "exit-info-gearhead"):
                self.assertEqual("fake", (out / "sistema" / f"{name}.txt").read_text(encoding="utf-8").strip(), name)
            # the kernel and the events may carry the Wi-Fi name and the MAC: masked copies; the memory and the exit history speak only of processes
            self.assertTrue((out / "sistema" / "logcat-kernel.mascarado.txt").exists())
            self.assertTrue((out / "sistema" / "logcat-events.mascarado.txt").exists())
            self.assertFalse((out / "sistema" / "dumpsys-meminfo.mascarado.txt").exists())
            self.assertFalse((out / "sistema" / "exit-info-com.reau.app.mascarado.txt").exists())

    def test_the_dash_name_and_the_mac_of_the_kernel_log_are_masked_in_the_copy_only(self):
        with tempfile.TemporaryDirectory() as tmp:
            tmp = Path(tmp)
            fake_adb(tmp, ["ABC123"])
            adb = tmp / "adb"
            # a fake that answers the kernel buffer with a line carrying a synthetic dash name and a synthetic MAC (put together here: a whole one
            # written in a versioned file trips PrivacyGuardTest)
            mac = ":".join(["aa", "bb", "cc", "dd", "ee", "ff"])
            body = adb.read_text(encoding="utf-8").replace(
                "echo fake", f'case "$*" in *"-b kernel"*) echo "wlan0: connected to RE_AB12_345678 {mac}"; exit 0;; esac\necho fake', 1)
            adb.write_text(body, encoding="utf-8")
            out = tmp / "saida"
            env = {**os.environ, "ADB": str(adb), "REAU_SAIDA": str(out)}
            done = subprocess.run(["bash", str(SCRIPT), "ABC123"], env=env, capture_output=True, text=True)
            self.assertEqual(0, done.returncode, done.stderr)
            original = (out / "sistema" / "logcat-kernel.txt").read_text(encoding="utf-8")
            masked = (out / "sistema" / "logcat-kernel.mascarado.txt").read_text(encoding="utf-8")
            self.assertIn("RE_AB12_345678", original)
            self.assertNotIn("RE_AB12_345678", masked)
            self.assertNotIn(mac, masked)

    def test_the_script_never_changes_the_size_of_the_logcat_buffers(self):
        code = [l for l in SCRIPT.read_text(encoding="utf-8").splitlines() if not l.lstrip().startswith("#")]
        self.assertFalse([l for l in code if " -G " in f" {l} " or "logcat -c" in l], code)


class SurfaceLayersTest(unittest.TestCase):
    """27/12/2026: the number of SurfaceFlinger's layers goes to INFO.txt, the count only, and a phone that does not answer does not stop the collection."""

    def collected(self, cases="", env=None):
        with tempfile.TemporaryDirectory() as tmp:
            tmp = Path(tmp)
            log = fake_adb(tmp, ["ABC123"])
            adb = tmp / "adb"
            adb.write_text(adb.read_text(encoding="utf-8").replace("echo fake", cases + "echo fake", 1), encoding="utf-8")
            out = tmp / "saida"
            full_env = {**os.environ, "ADB": str(adb), "REAU_SAIDA": str(out), **(env or {})}
            done = subprocess.run(["bash", str(SCRIPT), "ABC123"], env=full_env, capture_output=True, text=True, timeout=60)
            self.assertEqual(0, done.returncode, done.stderr)
            info = (out / "INFO.txt").read_text(encoding="utf-8")
            kept = "".join(p.read_text(encoding="utf-8", errors="replace") for p in out.rglob("*") if p.is_file())
            lines = [l for l in info.splitlines() if l.startswith("camadas: ")]
            return lines, kept, log.read_text(encoding="utf-8").splitlines()

    def test_the_layers_are_counted_and_their_names_are_not_kept(self):
        lines, kept, commands = self.collected(
            'case "$*" in *"SurfaceFlinger --list") printf "camada-um#1\\r\\ncamada-dois#2\\n\\r\\ncamada-tres#3\\n"; exit 0;; esac\n')
        self.assertEqual(["camadas: 3"], lines)
        self.assertIn("-s ABC123 shell dumpsys SurfaceFlinger --list", commands)
        self.assertNotIn("camada-um", kept)

    def test_a_phone_that_refuses_or_fails_the_command_is_told_as_not_read(self):
        for answer in ('echo "oops"; exit 1', 'echo "Can\'t find service: SurfaceFlinger"; exit 0',
                       'echo "Permission Denial: can\'t dump SurfaceFlinger"; exit 0', "exit 0"):
            with self.subTest(answer):
                lines, _, _ = self.collected(f'case "$*" in *"SurfaceFlinger --list") {answer};; esac\n')
                self.assertEqual(["camadas: não lido"], lines)

    def test_a_command_that_hangs_is_cut_at_the_time_limit(self):
        lines, _, _ = self.collected('case "$*" in *"SurfaceFlinger --list") echo camada; exec sleep 30;; esac\n', env={"REAU_LIMITE_S": "1"})
        self.assertEqual(["camadas: não lido"], lines)


class BatteryAndBrightnessTest(unittest.TestCase):
    """Item 126: the battery use per app since the last charge and the screen brightness are collected, read only, in sistema/."""

    def collected(self, cases="", env=None):
        """[cases]: lines of bash that answer some commands of the fake phone before the default answer."""
        with tempfile.TemporaryDirectory() as tmp:
            tmp = Path(tmp)
            log = fake_adb(tmp, ["ABC123"])
            adb = tmp / "adb"
            adb.write_text(adb.read_text(encoding="utf-8").replace("echo fake", cases + "echo fake", 1), encoding="utf-8")
            out = tmp / "saida"
            full_env = {**os.environ, "ADB": str(adb), "REAU_SAIDA": str(out), **(env or {})}
            done = subprocess.run(["bash", str(SCRIPT), "ABC123"], env=full_env, capture_output=True, text=True, timeout=60)
            self.assertEqual(0, done.returncode, done.stderr)
            files = {p.name: p.read_text(encoding="utf-8") for p in (out / "sistema").glob("*.txt")}
            return done, files, log.read_text(encoding="utf-8").splitlines()

    def test_the_use_per_app_the_uids_and_the_brightness_are_asked_and_kept_in_sistema(self):
        done, files, commands = self.collected(
            'case "$*" in\n'
            '*"batterystats --charged") echo "Estimated power use (mAh):"; exit 0;;\n'
            '*"list packages -U") echo "package:com.reau.app uid:10123"; exit 0;;\n'
            '*"screen_brightness_mode") echo 1; exit 0;;\n'
            '*"screen_brightness") echo 87; exit 0;;\n'
            '*"dumpsys display") printf "  mScreenBrightness=0.34\\n  mOther=1\\n"; exit 0;;\n'
            '*"dumpsys power") printf "  mScreenBrightnessOverride=nan\\n  mWakefulness=Awake\\n"; exit 0;;\n'
            'esac\n')
        for asked in ("shell dumpsys -t 60 batterystats --charged", "shell cmd package list packages -U", "shell settings get system screen_brightness",
                      "shell settings get system screen_brightness_mode", "shell dumpsys display", "shell dumpsys power"):
            self.assertIn(f"-s ABC123 {asked}", commands)
        self.assertEqual("Estimated power use (mAh):\n", files["batterystats.txt"])
        self.assertEqual("package:com.reau.app uid:10123\n", files["uids-dos-apps.txt"])
        self.assertEqual(["screen_brightness=87", "screen_brightness_mode=1", "--- dumpsys display (linhas de brilho)", "  mScreenBrightness=0.34",
                          "--- dumpsys power (linhas de brilho)", "  mScreenBrightnessOverride=nan"], files["brilho.txt"].splitlines())
        self.assertIn("uids-dos-apps.txt têm e-mails de contas e a lista de apps", done.stdout)

    def test_a_command_that_fails_is_told_in_its_file_and_the_collection_goes_on(self):
        _, files, commands = self.collected('case "$*" in *batterystats*|*"list packages"*|*screen_brightness*|*"dumpsys display") exit 1;; esac\n')
        self.assertIn("(falhou ou passou de 60 s: dumpsys -t 60 batterystats --charged)", files["batterystats.txt"])
        self.assertIn("(falhou ou passou de 60 s: cmd package list packages -U)", files["uids-dos-apps.txt"])
        self.assertIn("screen_brightness=(falhou", files["brilho.txt"])
        self.assertIn("(falhou ou passou de 60 s: dumpsys display)", files["brilho.txt"])
        self.assertIn("wifi-linhas.txt", files)  # what comes after was still done
        self.assertIn("-s ABC123 exec-out run-as com.reau.app tar c -C files diag", commands)

    def test_a_command_that_hangs_is_cut_at_the_time_limit(self):
        _, files, _ = self.collected('case "$*" in *batterystats*) exec sleep 30;; esac\n', env={"REAU_LIMITE_S": "1"})
        self.assertIn("(falhou ou passou de 1 s: dumpsys -t 1 batterystats --charged)", files["batterystats.txt"])
        self.assertIn("brilho.txt", files)

    def test_no_command_that_changes_the_battery_count_or_a_setting_is_sent(self):
        _, _, commands = self.collected()
        self.assertTrue([c for c in commands if "batterystats" in c])
        for command in commands:
            for bad in ("--reset", "--enable", "--disable", "--write", "settings put", "settings delete"):
                self.assertNotIn(bad, command)
            if "batterystats" in command:
                self.assertTrue(command.endswith("shell dumpsys -t 60 batterystats --charged"), command)


class ReadOnlyTest(unittest.TestCase):
    def test_every_command_sent_to_the_phone_is_a_read(self):
        done, commands, files = run(["ABC123"])
        self.assertEqual(0, done.returncode, done.stderr)
        self.assertTrue(commands)
        for command in commands:
            rest = command.removeprefix("-s ABC123 ")
            self.assertTrue(rest.startswith(READ_ONLY), command)
            padded = f" {command} "
            for bad in FORBIDDEN:
                self.assertNotIn(bad, padded, command)

    def test_dumpsys_and_logcat_are_only_the_reads_the_script_needs(self):
        done, commands, _ = run(["ABC123"])
        self.assertEqual(0, done.returncode, done.stderr)
        for command in commands:
            rest = command.removeprefix("-s ABC123 ")
            if rest.startswith("shell dumpsys"):
                self.assertRegex(rest, r"^shell dumpsys (package \S+|deviceidle whitelist|power|battery|wifi|connectivity|location|meminfo|activity processes"
                                       r"|activity exit-info \S+|-t 60 batterystats --charged|display|SurfaceFlinger --list)$", command)
            if rest.startswith("logcat"):
                self.assertRegex(rest, r"^logcat (-b (all|crash|events|kernel) -d -v threadtime|-b (main|system|crash) -d -v threadtime -m 3|-g)$", command)

    def test_a_folder_that_is_missing_does_not_stop_the_others_and_the_warning_names_the_recordings(self):
        done, _, _ = run(["ABC123"])
        self.assertIn("sessions/", done.stdout)
        self.assertIn("video/", done.stdout)
        script = SCRIPT.read_text(encoding="utf-8")
        self.assertIn("for pasta in diag sessions video", script)  # one folder per tar: the missing one costs only itself
        self.assertIn("dumpsys battery | head -14 || true", script)

    def test_it_writes_the_info_and_the_logcats_and_warns_about_personal_data(self):
        done, _, files = run(["ABC123"], "ABC123")
        self.assertEqual(0, done.returncode, done.stderr)
        self.assertEqual(["INFO.txt", "logcat-crash.txt", "logcat-sistema.mascarado.txt", "logcat-sistema.txt", "sistema"], files)
        self.assertIn("dado pessoal", done.stdout)

    def test_it_refuses_with_no_device_or_with_two_and_none_of_them_is_asked_anything_else(self):
        done, commands, _ = run([])
        self.assertEqual(2, done.returncode)
        self.assertEqual(["devices"], commands)
        done, commands, _ = run(["AAA", "BBB"])
        self.assertEqual(2, done.returncode)
        self.assertIn("mais de um aparelho", done.stderr)
        self.assertEqual(["devices"], commands)

    def test_a_serial_that_is_not_connected_is_refused(self):
        done, commands, _ = run(["AAA"], "ZZZ")
        self.assertEqual(2, done.returncode)
        self.assertEqual(["devices"], commands)

    def test_with_two_devices_the_one_named_is_the_only_one_asked(self):
        done, commands, _ = run(["AAA", "BBB"], "BBB")
        self.assertEqual(0, done.returncode, done.stderr)
        self.assertTrue(all(c == "devices" or c.startswith("-s BBB ") for c in commands), commands)


    def test_the_whole_sessions_folder_is_copied_so_the_copies_a_mark_keeps_come_along(self):
        # Plan 22: the rider's mark keeps reau_<date>_<time>_marca[.1].aasession beside the ring's files in sessions/; no filter by name may leave them out.
        script = SCRIPT.read_text(encoding="utf-8")
        self.assertIn('tar c -C files "$pasta"', script)
        code = [l for l in script.split("# As pastas de registro do app")[1].splitlines() if not l.lstrip().startswith("#")]
        self.assertFalse([l for l in code if "aasession" in l or "grep" in l or "--include" in l], code)  # the copy is of the folder, by no name
        self.assertIn("_marca", script)  # the header says what the folder holds

    def test_it_reads_the_app_and_the_old_lite_one_if_it_is_still_installed_apart(self):
        # 0.3.0 made one app (com.reau.app); the old Lite (com.reau.app.lite) may still be on the phone, its logs go to antigo-lite/.
        script = SCRIPT.read_text(encoding="utf-8")
        self.assertIn('for pkg in "$PACOTE" com.reau.app.lite; do', script)
        self.assertIn("antigo-lite", script)


class PackageAnchorTest(unittest.TestCase):
    """The lines of `dumpsys location` of one package are not the lines of the other (com.reau.app is the start of com.reau.app.dev), and a package that is not
    installed is told; with both installed, the exit history and the permissions of both are kept, apart, by the package name."""

    LOCATION = ("    Package[com.reau.app] interval=1000\n"
                "    Package[com.reau.app.dev] interval=2000\n"
                "    com.reau.app.dev: last location\n"
                "    com.reau.app: last location\n"
                "    ends the sentence with com.reau.app.\n"
                "    com.reau.app/Service stopped\n"
                "    another.com.reau.app.x here\n"
                "    com.reau.app.lite old\n"
                "    com.other.app unrelated\n")

    def collected(self, *args, installed=()):
        with tempfile.TemporaryDirectory() as tmp:
            tmp = Path(tmp)
            fake_adb(tmp, ["ABC123"], installed)
            adb = tmp / "adb"
            body = adb.read_text(encoding="utf-8").replace(
                "echo fake", f'case "$*" in *"shell dumpsys location") printf "%s" "{self.LOCATION}"; exit 0;; esac\necho fake', 1)
            adb.write_text(body, encoding="utf-8")
            out = tmp / "saida"
            env = {**os.environ, "ADB": str(adb), "REAU_SAIDA": str(out)}
            done = subprocess.run(["bash", str(SCRIPT), "ABC123", str(out), *args], env=env, capture_output=True, text=True)
            self.assertEqual(0, done.returncode, done.stderr)
            files = {p.name: p.read_text(encoding="utf-8") for p in (out / "sistema").glob("*.txt")}
            return done, files, (out / "INFO.txt").read_text(encoding="utf-8")

    def lines(self, files, name):
        return [l.strip() for l in files[name].splitlines()]

    def test_the_published_package_does_not_take_the_lines_of_the_test_build(self):
        _, files, _ = self.collected("com.reau.app", installed=("com.reau.app",))
        self.assertEqual([
            "Package[com.reau.app] interval=1000", "com.reau.app: last location", "ends the sentence with com.reau.app.", "com.reau.app/Service stopped",
        ], self.lines(files, "location-com.reau.app.txt"))

    def test_the_test_build_does_not_take_the_lines_of_the_published_package(self):
        _, files, _ = self.collected("com.reau.app.dev", installed=("com.reau.app.dev",))
        self.assertEqual(["Package[com.reau.app.dev] interval=2000", "com.reau.app.dev: last location"], self.lines(files, "location-com.reau.app.dev.txt"))
        self.assertNotIn("location-com.reau.app.txt", files)

    def test_with_both_installed_the_exit_info_the_appops_and_the_location_of_both_are_kept_apart_by_the_package_name(self):
        _, files, info = self.collected(installed=("com.reau.app", "com.reau.app.dev"))
        for kind in ("exit-info", "appops", "location"):
            for pkg in ("com.reau.app", "com.reau.app.dev"):
                self.assertIn(f"{kind}-{pkg}.txt", files, kind)
        self.assertEqual(["Package[com.reau.app.dev] interval=2000", "com.reau.app.dev: last location"], self.lines(files, "location-com.reau.app.dev.txt"))
        self.assertEqual(4, len(self.lines(files, "location-com.reau.app.txt")))
        self.assertIn("pacotes lidos em sistema/ (exit-info, appops, location): com.reau.app.dev com.reau.app", info)

    def test_with_only_the_chosen_package_installed_the_other_one_is_not_asked(self):
        done, files, _ = self.collected(installed=("com.reau.app",))
        self.assertNotIn("exit-info-com.reau.app.dev.txt", files)
        self.assertNotIn("appops-com.reau.app.dev.txt", files)

    def test_a_chosen_package_that_is_not_installed_is_warned_on_the_screen_and_in_the_info_and_the_collection_goes_on(self):
        done, files, info = self.collected("com.reau.app.dev", installed=("com.reau.app",))
        self.assertIn("AVISO: o pacote com.reau.app.dev não está instalado neste aparelho", done.stderr)
        self.assertIn("--- avisos da coleta", info)
        self.assertIn("o pacote com.reau.app.dev não está instalado neste aparelho", info)
        self.assertIn("exit-info-com.reau.app.dev.txt", files)
        self.assertIn("exit-info-com.reau.app.txt", files)  # the other build is installed: read too

    def test_an_installed_package_is_not_warned(self):
        for chosen, installed in (("com.reau.app", ("com.reau.app",)), ("com.reau.app.dev", ("com.reau.app.dev",)), (None, ("com.reau.app.dev",))):
            done, _, info = self.collected(*([chosen] if chosen else []), installed=installed)
            self.assertNotIn("não está instalado neste aparelho", done.stderr + info, (chosen, installed))

    def test_the_published_package_chosen_by_itself_that_is_not_installed_is_warned_too(self):
        done, _, info = self.collected()
        self.assertIn("o pacote com.reau.app não está instalado neste aparelho", done.stderr)
        self.assertIn("o pacote com.reau.app não está instalado neste aparelho", info)


class PackageChoiceTest(unittest.TestCase):
    """0.4.1: the test build is its own app (com.reau.app.dev) beside the published one; the collection reads the one asked for, or by itself the test build if it is there."""

    def collected(self, *args, installed=(), env=None):
        done, commands, _ = run(["ABC123"], "ABC123", *args, installed=installed, extra_env=env)
        self.assertEqual(0, done.returncode, done.stderr)
        return commands

    def test_without_a_parameter_the_test_build_is_taken_when_it_is_installed(self):
        commands = self.collected(installed=("com.reau.app", "com.reau.app.dev"))
        self.assertIn("-s ABC123 shell dumpsys activity exit-info com.reau.app.dev", commands)
        self.assertIn("-s ABC123 shell cmd appops get com.reau.app.dev", commands)
        self.assertIn("-s ABC123 exec-out run-as com.reau.app.dev tar c -C files diag", commands)
        self.assertNotIn("-s ABC123 exec-out run-as com.reau.app tar c -C files diag", commands)

    def test_without_a_parameter_and_without_the_test_build_the_published_app_is_taken(self):
        commands = self.collected(installed=("com.reau.app",))
        self.assertIn("-s ABC123 shell dumpsys activity exit-info com.reau.app", commands)
        self.assertIn("-s ABC123 exec-out run-as com.reau.app tar c -C files diag", commands)
        self.assertFalse([c for c in commands if "run-as com.reau.app.dev" in c], commands)

    def test_the_third_argument_and_the_variable_choose_the_package_even_with_the_other_installed(self):
        both = ("com.reau.app", "com.reau.app.dev")
        with tempfile.TemporaryDirectory() as tmp:
            done, commands, _ = run(["ABC123"], "ABC123", str(Path(tmp) / "pasta"), "com.reau.app", installed=both)
        self.assertEqual(0, done.returncode, done.stderr)
        self.assertIn("-s ABC123 shell dumpsys activity exit-info com.reau.app", commands)
        self.assertIn("-s ABC123 exec-out run-as com.reau.app tar c -C files diag", commands)
        self.assertFalse([c for c in commands if "run-as com.reau.app.dev" in c], commands)
        commands = self.collected(installed=("com.reau.app",), env={"REAU_PACOTE": "com.reau.app.dev"})
        self.assertIn("-s ABC123 exec-out run-as com.reau.app.dev tar c -C files diag", commands)

    def test_the_choice_is_written_in_the_info_and_every_reau_package_still_shows_its_version(self):
        with tempfile.TemporaryDirectory() as tmp:
            tmp = Path(tmp)
            fake_adb(tmp, ["ABC123"], ("com.reau.app", "com.reau.app.dev"))
            out = tmp / "saida"
            env = {**os.environ, "ADB": str(tmp / "adb"), "REAU_SAIDA": str(out)}
            done = subprocess.run(["bash", str(SCRIPT), "ABC123"], env=env, capture_output=True, text=True)
            self.assertEqual(0, done.returncode, done.stderr)
            info = (out / "INFO.txt").read_text(encoding="utf-8")
        self.assertIn("pacote coletado (histórico de saídas, permissões, pastas de registro): com.reau.app.dev (automática: a build de teste está instalada)", info)
        for pkg in ("com.reau.app", "com.reau.app.dev"):
            self.assertIn(f"--- {pkg}\n    versionName=0.4.1", info)

    def test_a_name_that_is_not_a_package_stops_the_script_before_any_command_of_the_phone_goes_with_it(self):
        for bad in ("com.reau.app; rm -rf /", "$(id)", "semponto", "com..app", "com.reau.app "):
            with tempfile.TemporaryDirectory() as tmp:
                pasta = Path(tmp) / "pasta"
                done, commands, _ = run(["ABC123"], "ABC123", str(pasta), bad, installed=("com.reau.app",))
                self.assertEqual(2, done.returncode, (bad, done.stderr))
                self.assertIn("nome de pacote inválido", done.stderr)
                self.assertFalse([c for c in commands if "run-as" in c or "exit-info" in c or "dumpsys package" in c], (bad, commands))
                self.assertFalse(pasta.exists(), "nothing was made before the name was checked")


if __name__ == "__main__":
    unittest.main()
