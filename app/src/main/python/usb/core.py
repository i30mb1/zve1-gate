"""usb.core for the kit, on Android. Device lists come from UsbManager (only devices the app may open; asking for
permission happens in the bridge), transfers go through one UsbDeviceConnection per device."""
import array

from java import jclass

_Bridge = jclass("n7.zvegate.UsbBridge")


class USBError(IOError):
    def __init__(self, strerror, error_code=None, errno=None):
        IOError.__init__(self, errno, strerror)
        self.backend_error_code = error_code


class USBTimeoutError(USBError):
    pass


class NoBackendError(ValueError):
    pass


class _Backend:
    """Only so that type(handle.backend).__module__ names something in the kit's log."""


class Endpoint:
    def __init__(self, address, attributes, max_packet):
        self.bEndpointAddress = address
        self.bmAttributes = attributes
        self.wMaxPacketSize = max_packet


class Interface:
    def __init__(self, number, alt, cls, sub, proto, endpoints):
        self.bInterfaceNumber = number
        self.bAlternateSetting = alt
        self.bInterfaceClass = cls
        self.bInterfaceSubClass = sub
        self.bInterfaceProtocol = proto
        self._eps = endpoints
        self.bNumEndpoints = len(endpoints)

    def __iter__(self):
        return iter(self._eps)

    def endpoints(self):
        return tuple(self._eps)


class Configuration:
    bConfigurationValue = 1

    def __init__(self, interfaces):
        self._ifs = interfaces

    def __iter__(self):
        return iter(self._ifs)

    def __getitem__(self, key):
        number, alt = key
        for i in self._ifs:
            if i.bInterfaceNumber == number and i.bAlternateSetting == alt:
                return i
        raise IndexError(key)

    def interfaces(self):
        return tuple(self._ifs)


class Device:
    def __init__(self, info):
        # info: name|vid|pid then one "num,alt,class,sub,proto;ep_addr:attr:maxp,..." per interface
        self._name = info.name
        self.idVendor = info.vid
        self.idProduct = info.pid
        self.bus = 1
        self.address = info.address
        self.default_timeout = 1000
        self.backend = _Backend()
        ifs = []
        for i in info.interfaces:
            eps = [Endpoint(e.address, e.attributes, e.maxPacket) for e in i.endpoints]
            ifs.append(Interface(i.number, i.alt, i.cls, i.sub, i.proto, eps))
        self._cfg = Configuration(ifs)
        self._handle = None

    def __iter__(self):
        return iter((self._cfg,))

    def __repr__(self):
        return "<Device %04x:%04x %s>" % (self.idVendor, self.idProduct, self._name)

    # -- connection
    def _open(self):
        if self._handle is None:
            h = _Bridge.open(self._name)
            if h < 0:
                raise USBError("could not open %s (no permission, or it went away)" % self._name, errno=13)
            self._handle = h
        return self._handle

    def _claim(self, number):
        if not _Bridge.claim(self._open(), number):
            raise USBError("could not claim interface %d" % number, errno=16)

    def _close(self):
        if self._handle is not None:
            _Bridge.close(self._handle)
            self._handle = None

    def __del__(self):
        try:
            self._close()
        except Exception:
            pass

    # -- pyusb API used by the kit
    def get_active_configuration(self):
        return self._cfg

    def set_configuration(self, configuration=None):
        pass

    def is_kernel_driver_active(self, interface):
        return False

    def detach_kernel_driver(self, interface):
        pass

    def attach_kernel_driver(self, interface):
        pass

    def reset(self):
        pass

    def _timeout(self, timeout):
        return int(self.default_timeout if timeout is None else timeout)

    def _ensure(self):
        h = self._open()
        _Bridge.claim(h, 0)  # every device the kit opens is driven through interface 0
        return h

    def write(self, endpoint, data, timeout=None):
        h = self._ensure()
        data = bytes(data)
        n = _Bridge.bulkOut(h, int(endpoint), data, self._timeout(timeout))
        if n == -2:
            raise USBTimeoutError("bulk write timed out", errno=110)
        if n < 0:
            raise USBError("bulk write failed", errno=5)
        return n

    def read(self, endpoint, size_or_buffer, timeout=None):
        h = self._ensure()
        size = size_or_buffer if isinstance(size_or_buffer, int) else len(size_or_buffer)
        got = _Bridge.bulkIn(h, int(endpoint), int(size), self._timeout(timeout))
        if got is None:
            raise USBError("bulk read failed or timed out", errno=110)
        return array.array("B", bytes(got))

    def ctrl_transfer(self, bmRequestType, bRequest, wValue=0, wIndex=0, data_or_wLength=None, timeout=None):
        h = self._open()
        if bmRequestType & 0x80:
            length = data_or_wLength if isinstance(data_or_wLength, int) else (len(data_or_wLength) if data_or_wLength else 0)
            got = _Bridge.controlIn(h, bmRequestType, bRequest, wValue, wIndex, int(length), self._timeout(timeout))
            if got is None:
                raise USBError("control read failed", errno=5)
            return array.array("B", bytes(got))
        data = bytes(data_or_wLength or b"")
        n = _Bridge.controlOut(h, bmRequestType, bRequest, wValue, wIndex, data, self._timeout(timeout))
        if n < 0:
            raise USBError("control write failed", errno=5)
        return n

    def clear_halt(self, ep):
        h = self._open()
        address = ep if isinstance(ep, int) else ep.bEndpointAddress
        # CLEAR_FEATURE(ENDPOINT_HALT) to the endpoint
        _Bridge.controlOut(h, 0x02, 0x01, 0, address, b"", 1000)


def find(find_all=False, backend=None, custom_match=None, **args):
    devices = [Device(i) for i in _Bridge.listDevices()]
    out = []
    for d in devices:
        if any(getattr(d, k, None) != v for k, v in args.items()):
            continue
        if custom_match is not None and not custom_match(d):
            continue
        out.append(d)
    if find_all:
        return iter(out)
    return out[0] if out else None
