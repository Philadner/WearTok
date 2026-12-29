"""Use one paired Wear OS device, never an arbitrary attached phone."""
import subprocess


APPS = {"tiktok": "me.uk.phi.weartok"}


def adb(*args, timeout=30):
    try:
        result = subprocess.run(["adb", *args], capture_output=True, text=True,
                                encoding="utf-8", errors="replace", timeout=timeout)
    except FileNotFoundError:
        raise RuntimeError("Install Android platform-tools and add adb to PATH.") from None
    except subprocess.TimeoutExpired:
        raise RuntimeError("ADB timed out. Check the watch's Wi-Fi connection.") from None
    if result.returncode:
        raise RuntimeError((result.stderr or result.stdout).strip() or "ADB failed")
    return result.stdout.strip()


class Watch:
    def __init__(self, app, serial=None):
        self.package = APPS[app]
        self.mode = app
        devices = [line.split()[0] for line in adb("devices").splitlines()
                   if line.split()[1:2] == ["device"]]
        if not devices:
            raise RuntimeError("No connected device. Pair and connect the watch using adb.")
        if not serial and len(devices) > 1:
            raise RuntimeError("Multiple devices. Set the watch serial shown by adb devices.")
        self.serial = serial or devices[0]
        if self.serial not in devices:
            raise RuntimeError("The selected device is offline. Check adb devices.")
        if "feature:android.hardware.type.watch" not in self.run("shell", "pm", "list", "features").splitlines():
            raise RuntimeError("Selected device is not a watch.")
        if not self.run("shell", "pm", "path", self.package).startswith("package:"):
            raise RuntimeError(f"Install {self.package} on the watch first.")

    def run(self, *args, **kwargs):
        return adb("-s", self.serial, *args, **kwargs)

    def launch(self, *extras):
        result = self.run("shell", "am", "start", "-W", "-f", "0x24000000", "-n",
                          self.package + "/me.uk.phi.weartok.ui.MainActivity", "--es", "mode", self.mode, *extras)
        if "Error:" in result or "Status: timeout" in result:
            raise RuntimeError("Couldn't open the watch app. Open it manually.")
