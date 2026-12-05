import hashlib

digest_size = 32
block_size = 64


def new(data=None):
    h = hashlib.sha256()
    if data is not None:
        h.update(bytes(data))
    return h
