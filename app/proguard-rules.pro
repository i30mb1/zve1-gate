# Python (src/main/python) reaches the app through Chaquopy by name: usb/core.py calls n7.zvegate.UsbBridge and reads its
# DeviceInfo, gate_runner.py calls LineSink.line. R8 must not rename or drop any of it.
-keep class n7.zvegate.** { *; }
