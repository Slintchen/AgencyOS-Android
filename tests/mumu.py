"""MuMu Android 15 only. Start the shared fixture, reverse tcp:5378 to tcp:5378
on 127.0.0.1:16384 and open the USB preset at the sign-in page before running.
This script owns only a temporary, dynamically allocated CDP forward.
"""
import os
import subprocess

from device import APP, foreground, run

SERIAL = '127.0.0.1:16384'
ADB = [os.environ.get('ADB', 'adb'), '-s', SERIAL]


def query(*args):
    return subprocess.check_output(ADB + list(args), timeout=15, text=True).strip()


def main():
    if not __debug__:
        raise RuntimeError('Run without -O; USB checks require assertions')
    if query('get-serialno') != SERIAL or query('shell', 'getprop', 'ro.build.version.sdk') != '35':
        raise RuntimeError('Expected MuMu Android 15 on ' + SERIAL)
    if not any(line.split()[-2:] == ['tcp:5378', 'tcp:5378']
               for line in query('reverse', '--list').splitlines()):
        raise RuntimeError('Missing USB fixture reverse tcp:5378 tcp:5378 on ' + SERIAL)
    foreground(ADB)
    pid = query('shell', 'pidof', APP)
    if not pid.isdecimal():
        raise RuntimeError('Expected exactly one running USB app process')
    port = query('forward', '--no-rebind', 'tcp:0', 'localabstract:webview_devtools_remote_' + pid)
    if not port.isdecimal() or not 0 < int(port) <= 65535:
        raise RuntimeError('Expected an allocated CDP forward port')
    try:
        run(ADB, 'http://127.0.0.1:' + port, mumu=True)
    finally:
        query('forward', '--remove', 'tcp:' + port)


if __name__ == '__main__':
    main()
