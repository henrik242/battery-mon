#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-2.0-or-later
"""Read one status frame from a Meritsun battery over Bluetooth LE and print it.

Uses BlueZ over D-Bus (dbus-python and PyGObject), which Venus OS has. The battery
accepts one connection at a time, so this connects, reads and disconnects.
"""
import argparse
import json
import sys
import time

SERVICE = "6e400001-b5a3-f393-e0a9-e50e24dcca9e"
WRITE = "6e400002-b5a3-f393-e0a9-e50e24dcca9e"
NOTIFY = "6e400003-b5a3-f393-e0a9-e50e24dcca9e"
REQUEST = b":000250000E03~"
FRAME_LENGTH = 140
NAME_PREFIX = "M-12V"

ALARMS = {
    0x5800: "low temperature, discharge",
    0x5400: "high temperature, discharge",
    0xA200: "low temperature, charge",
    0xA100: "high temperature, charge",
    0x5080: "over-discharge",
    0x5020: "short circuit",
    0xA010: "over-charge",
    0x5008: "over-current",
    0xA004: "over-voltage",
}


def checksum(body):
    return ~sum(ord(c) for c in body) & 0xFF


def valid_checksum(frame):
    if len(frame) < 4 or frame[0] != ":" or frame[-1] != "~":
        return False
    try:
        sent = int(frame[-3:-1], 16)
    except ValueError:
        return False
    return checksum(frame[1:-3]) == sent


def parse(frame):
    """Returns the status as a dict, or None if the frame is not a valid status frame."""
    if len(frame) != FRAME_LENGTH or not valid_checksum(frame):
        return None
    try:
        def hx(start, length):
            return int(frame[start:start + length], 16)

        cells = [mv for mv in (hx(25 + i * 4, 4) for i in range(16)) if mv > 0]
        charge_ma = hx(89, 4) * 10
        discharge_ma = hx(93, 4) * 10
        state = hx(105, 4)
        s = {
            "soc_percent": hx(123, 2),
            "cell_mv": cells,
            "pack_mv": sum(cells),
            "current_ma": charge_ma - discharge_ma,
            "temperature_c": hx(97, 2) - 40,
            "state_code": "%04X" % state,
            "alarm": ALARMS.get(state),
            "heater_on": hx(109, 2) != 0,
            "cycles": hx(115, 4),
            "remaining_ah": hx(125, 4) / 10,
            "full_ah": hx(129, 4) / 10,
            "rated_ah": hx(133, 4) / 10,
            "raw": frame,
        }
    except ValueError:
        return None
    s["power_w"] = round(s["pack_mv"] * s["current_ma"] / 1e6, 1)
    s["cell_spread_mv"] = max(cells) - min(cells) if cells else 0
    s["hours_left"] = hours_left(s)
    return s


def hours_left(s):
    amps = abs(s["current_ma"]) / 1000
    if amps < 0.05:
        return None
    if s["current_ma"] < 0:
        ah = s["remaining_ah"]
    else:
        ah = max(s["full_ah"] - s["remaining_ah"], 0)
    return round(ah / amps, 1) if ah > 0 else None


class Assembler:
    """Joins notification chunks into whole frames."""

    def __init__(self):
        self.buf = ""

    def feed(self, data):
        frames = []
        for c in data.decode("ascii", "replace"):
            if c == ":":
                self.buf = c
            elif self.buf:
                self.buf += c
                if c == "~":
                    frames.append(self.buf)
                    self.buf = ""
                elif len(self.buf) > 512:
                    self.buf = ""
        return frames


class PollError(Exception):
    pass


def poll(address, adapter, timeout, verbose):
    import dbus
    import dbus.mainloop.glib
    from gi.repository import GLib

    def log(msg):
        if verbose:
            print(msg, file=sys.stderr)

    dbus.mainloop.glib.DBusGMainLoop(set_as_default=True)
    bus = dbus.SystemBus()
    om = dbus.Interface(bus.get_object("org.bluez", "/"), "org.freedesktop.DBus.ObjectManager")
    adapter_path = "/org/bluez/" + adapter
    if adapter_path not in om.GetManagedObjects():
        raise PollError("no Bluetooth adapter %s in BlueZ" % adapter)
    deadline = time.monotonic() + timeout

    def find_device():
        for path, ifs in om.GetManagedObjects().items():
            d = ifs.get("org.bluez.Device1")
            if not d or not path.startswith(adapter_path + "/"):
                continue
            if address and str(d.get("Address", "")).upper() == address.upper():
                return path, d
            if not address and str(d.get("Name", "")).startswith(NAME_PREFIX):
                return path, d
        return None, None

    path, dev_props = find_device()
    if path is None:
        log("scanning")
        ad = dbus.Interface(bus.get_object("org.bluez", adapter_path), "org.bluez.Adapter1")
        ad.SetDiscoveryFilter({"Transport": "le"})
        ad.StartDiscovery()
        try:
            ctx = GLib.MainContext.default()
            while path is None and time.monotonic() < deadline:
                ctx.iteration(False)
                time.sleep(0.2)
                path, dev_props = find_device()
        finally:
            try:
                ad.StopDiscovery()
            except dbus.DBusException:
                pass
        if path is None:
            raise PollError("battery not found")

    name = str(dev_props.get("Name", "?"))
    addr = str(dev_props.get("Address", "?"))
    dev_obj = bus.get_object("org.bluez", path)
    dev = dbus.Interface(dev_obj, "org.bluez.Device1")
    dev_p = dbus.Interface(dev_obj, "org.freedesktop.DBus.Properties")
    was_connected = bool(dev_p.Get("org.bluez.Device1", "Connected"))

    try:
        if not was_connected:
            log("connecting to %s %s" % (name, addr))
            try:
                dev.Connect(timeout=max(deadline - time.monotonic(), 5))
            except dbus.DBusException as e:
                raise PollError("connect failed: %s (is another app connected?)" % e.get_dbus_message())
        while not dev_p.Get("org.bluez.Device1", "ServicesResolved"):
            if time.monotonic() > deadline:
                raise PollError("services not resolved")
            time.sleep(0.2)

        write_path = notify_path = None
        for p, ifs in om.GetManagedObjects().items():
            ch = ifs.get("org.bluez.GattCharacteristic1")
            if ch and p.startswith(path + "/"):
                uuid = str(ch["UUID"]).lower()
                if uuid == WRITE:
                    write_path = p
                elif uuid == NOTIFY:
                    notify_path = p
        if not write_path or not notify_path:
            raise PollError("not a Meritsun battery (UART characteristics missing)")

        write_ch = dbus.Interface(bus.get_object("org.bluez", write_path), "org.bluez.GattCharacteristic1")
        notify_ch = dbus.Interface(bus.get_object("org.bluez", notify_path), "org.bluez.GattCharacteristic1")
        loop = GLib.MainLoop()
        assembler = Assembler()
        result = {}

        def on_changed(iface, changed, invalidated):
            if "Value" not in changed:
                return
            for frame in assembler.feed(bytes(changed["Value"])):
                status = parse(frame)
                if status:
                    result["status"] = status
                    loop.quit()
                else:
                    log("dropped frame: %s" % frame)

        bus.add_signal_receiver(on_changed, "PropertiesChanged", "org.freedesktop.DBus.Properties",
                                "org.bluez", notify_path)
        notify_ch.StartNotify()

        def send():
            log("request")
            write_ch.WriteValue(dbus.Array(REQUEST, signature="y"), {})
            return True

        def give_up():
            loop.quit()
            return False

        send()
        GLib.timeout_add_seconds(2, send)
        GLib.timeout_add(int(max(deadline - time.monotonic(), 1) * 1000), give_up)
        loop.run()
        try:
            notify_ch.StopNotify()
        except dbus.DBusException:
            pass
        if "status" not in result:
            raise PollError("no valid frame within %d s" % timeout)
        status = result["status"]
        status["name"] = name
        status["address"] = addr
        return status
    finally:
        if not was_connected:
            try:
                dev.Disconnect()
            except dbus.DBusException:
                pass


def show(s, raw):
    current = s["current_ma"] / 1000
    mode = "charging" if current > 0 else "discharging" if current < 0 else "idle"
    lines = []
    if "name" in s:
        lines.append(("Battery", "%s  %s" % (s["name"], s["address"])))
    lines += [
        ("State of charge", "%d %%  (%.1f of %.1f Ah, rated %.1f Ah)"
         % (s["soc_percent"], s["remaining_ah"], s["full_ah"], s["rated_ah"])),
        ("Voltage", "%.2f V" % (s["pack_mv"] / 1000)),
        ("Current", "%.2f A  %s" % (current, mode)),
        ("Power", "%.0f W" % s["power_w"]),
    ]
    if s["hours_left"] is not None:
        lines.append(("Time left", "%.1f h to %s" % (s["hours_left"], "full" if current > 0 else "empty")))
    lines += [
        ("Temperature", "%d °C, heater %s" % (s["temperature_c"], "on" if s["heater_on"] else "off")),
        ("Cells", "  ".join("%.3f" % (mv / 1000) for mv in s["cell_mv"])
         + " V  (spread %d mV)" % s["cell_spread_mv"]),
        ("Cycles", str(s["cycles"])),
        ("Alarm", s["alarm"] or "none (state %s)" % s["state_code"]),
    ]
    if raw:
        lines.append(("Frame", s["raw"]))
    for k, v in lines:
        print("%-16s %s" % (k, v))


def main():
    ap = argparse.ArgumentParser(description="Read one status frame from a Meritsun battery.")
    ap.add_argument("address", nargs="?", help="Bluetooth address (default: first device named %s*)" % NAME_PREFIX)
    ap.add_argument("-a", "--adapter", default="hci0")
    ap.add_argument("-t", "--timeout", type=int, default=30, help="seconds (default 30)")
    ap.add_argument("-j", "--json", action="store_true", help="print JSON")
    ap.add_argument("-r", "--raw", action="store_true", help="also print the raw frame")
    ap.add_argument("-v", "--verbose", action="store_true", help="log progress to stderr")
    ap.add_argument("--parse", metavar="FRAME", help="parse a frame instead of reading the battery")
    args = ap.parse_args()

    if args.parse:
        status = parse(args.parse.strip())
        if status is None:
            print("not a valid status frame", file=sys.stderr)
            return 1
    else:
        try:
            status = poll(args.address, args.adapter, args.timeout, args.verbose)
        except PollError as e:
            print("meritsun-poll: %s" % e, file=sys.stderr)
            return 1
    if args.json:
        if not args.raw:
            status.pop("raw", None)
        print(json.dumps(status, ensure_ascii=False))
    else:
        show(status, args.raw)
    return 0


if __name__ == "__main__":
    sys.exit(main())
