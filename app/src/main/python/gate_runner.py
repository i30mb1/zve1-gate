"""Runs the open-gate kit's own scripts inside the app, unchanged:

  check  -> zv_run.py check --go --firmware-shown 2.02      (read-only)
  apply  -> zv_apply.py apply [--si] ...                     (writes the camera's RAM; answers 2.02 / YES only when the
                                                              person confirmed in the app)

What differs from a PC: no subprocess (zv_apply's usb_state() asks a second Python for the USB list; here it is asked in
this process), print() goes to the app's log, and input() reads the two answers the app passes.
"""
import io
import os
import sys
import traceback


class _Sink(io.TextIOBase):
    def __init__(self, cb):
        self._cb = cb
        self._buf = ""

    def writable(self):
        return True

    def write(self, s):
        self._buf += s
        while "\n" in self._buf:
            line, self._buf = self._buf.split("\n", 1)
            self._cb.line(line)
        return len(s)

    def flush(self):
        if self._buf:
            self._cb.line(self._buf)
            self._buf = ""


def _setup(tools):
    ct6 = os.path.join(tools, "camera_tests", "CT6_memory_read_check")
    ct1 = os.path.join(tools, "camera_tests", "CT1_usb_first_contact")
    for p in (ct6, ct1):
        if p not in sys.path:
            sys.path.insert(0, p)
    sys.dont_write_bytecode = True
    os.chdir(ct6)
    return ct6


def _usb_state():
    """zv_apply.usb_state() without a subprocess: 'drive', 'service' or 'other'."""
    import ct1_common as c
    c.use_pmca()
    import ct1_stage2_service as s2
    try:
        msc, service = s2.libusb_devices()
    except Exception:
        return "other"
    if len(msc) == 1 and not service:
        return "drive"
    return "service" if service else "other"


def run(tools, what, args, answers, cb):
    """what: 'check' or 'apply'. args: list of extra arguments. answers: the text input() reads (empty: none).
    Returns the exit code (0 = finished)."""
    out, err, inp, argv = sys.stdout, sys.stderr, sys.stdin, sys.argv
    sink = _Sink(cb)
    sys.stdout = sys.stderr = sink
    sys.stdin = io.StringIO(answers or "")
    code = 0
    try:
        _setup(tools)
        if what in ("check", "dump"):
            import zv_run
            sys.argv = ["zv_run.py", what, "--go", "--firmware-shown", zv_run.FIRMWARE] + list(args)
            r = zv_run.main()
            code = r if isinstance(r, int) else 0
        elif what == "apply":
            import zv_apply
            zv_apply.usb_state = _usb_state
            sys.argv = ["zv_apply.py"] + list(args)
            r = zv_apply.main()
            code = r if isinstance(r, int) else 0
        else:
            raise ValueError(what)
    except SystemExit as e:
        if e.code is None:
            code = 0
        elif isinstance(e.code, int):
            code = e.code
        else:
            print(e.code)
            code = 1
    except BaseException:
        traceback.print_exc()
        code = 2
    finally:
        sink.flush()
        sys.stdout, sys.stderr, sys.stdin, sys.argv = out, err, inp, argv
    return code
