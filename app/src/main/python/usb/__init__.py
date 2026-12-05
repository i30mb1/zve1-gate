"""A stand-in for pyusb on Android: the few calls the open-gate kit and Sony-PMCA-RE make, carried out by
n7.zvegate.UsbBridge through Android's UsbManager. There is no libusb on a phone without root."""
from . import core, util  # noqa: F401
