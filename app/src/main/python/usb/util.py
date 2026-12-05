CTRL_OUT = 0x00
CTRL_IN = 0x80
CTRL_TYPE_STANDARD = 0x00
CTRL_TYPE_CLASS = 0x20
CTRL_TYPE_VENDOR = 0x40
CTRL_TYPE_RESERVED = 0x60
CTRL_RECIPIENT_DEVICE = 0
CTRL_RECIPIENT_INTERFACE = 1
CTRL_RECIPIENT_ENDPOINT = 2
CTRL_RECIPIENT_OTHER = 3
ENDPOINT_IN = 0x80
ENDPOINT_OUT = 0x00
ENDPOINT_TYPE_BULK = 2


def claim_interface(device, interface):
    device._claim(interface if isinstance(interface, int) else interface.bInterfaceNumber)


def release_interface(device, interface):
    pass


def dispose_resources(device):
    device._close()


def endpoint_direction(address):
    return address & 0x80


def endpoint_type(bmAttributes):
    return bmAttributes & 0x3
