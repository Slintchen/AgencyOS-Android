"""MuMu API 35 USB only: exercise explicit cold and warm companion VIEW intents.

Use the existing mobile fixture and reverse tcp:5378 tcp:5378, as for mumu.py.
Start with the USB app in front, signed out on its loopback /mobile page.
Only the fixture KP signs in; no browser, scanner or other device app is launched.
"""
import json
import re
import shlex
import time

from device import APP, ORIGIN, ROOT, expect, foreground
from mumu import ADB, SERIAL, query
from mumu_recovery import login, web


HOME = ORIGIN + '/mobile'
DIALOG = 'dialog.companion-receive[open]'
SHELL = 'section.companion-shell'


def local_page(p):
    foreground(ADB)
    assert p.evaluate('''origin => window === window.top && location.origin === origin &&
        document.documentElement.classList.contains('agency-android')''', ORIGIN)


def signed_out(p):
    local_page(p)
    expect(p).to_have_url(HOME)
    expect(p.locator('.os-enter')).to_be_visible()
    expect(p.locator(SHELL)).to_have_count(0)


def view(room, mode):
    code = f'agencyos://companion/v1#{int(time.time())}!{mode}!{ORIGIN}!{room}'
    assert len(code) <= 150
    # adb shell joins the arguments for the Android shell; keep the fragment intact.
    result = query('shell', 'am', 'start', '-W', '-n', APP + '/ink.agencyos.android.MainActivity',
                   '-a', 'android.intent.action.VIEW', '-d', shlex.quote(code))
    assert 'Status: ok' in result, 'USB VIEW intent did not start'
    foreground(ADB)
    return code


def confirm(p, room, mode, code, premature):
    dialog = p.locator(DIALOG)
    expect(dialog.locator('textarea')).to_have_value(code)
    status = dialog.locator('[role=status]')
    expect(status).to_contain_text('雾港守密人')
    expect(status.locator('bdi')).to_have_text(room)
    submit = dialog.get_by_role('button', name='确认连接', exact=True)
    expect(submit).to_be_enabled()
    local_page(p)
    expect(p).to_have_url(HOME)
    expect(p.locator(SHELL)).to_have_count(0)
    assert not premature, 'Top-level navigation before confirmation'
    submit.click()
    expect(dialog).to_have_count(0)
    expect(p).to_have_url(ORIGIN + room)
    local_page(p)
    shell = p.locator(SHELL)
    expect(shell).to_be_visible()
    expect(shell).to_have_attribute('data-mode', mode)
    expect(shell).to_have_attribute('data-locked', 'true')
    if mode == 'map':
        zoom = shell.locator('.tm-tools .tm-value')
        original = zoom.inner_text()
        shell.get_by_label('放大地图', exact=True).click()
        expect(zoom).not_to_have_text(original)
        enlarged = zoom.inner_text()
        shell.locator('.companion-lock').click()
        expect(shell).to_have_attribute('data-locked', 'false')
        stamp = p.evaluate('performance.timeOrigin')
        query('shell', 'input', 'keyevent', 'KEYCODE_HOME')
        try:
            p.wait_for_function('document.hidden', polling=120, timeout=4500)
        finally:
            query('shell', 'am', 'start', '-W', '-n', APP + '/ink.agencyos.android.MainActivity')
        local_page(p)
        expect(shell).to_have_attribute('data-locked', 'true')
        expect(zoom).to_have_text(enlarged)
        assert p.evaluate('performance.timeOrigin') == stamp
        print('Background restored the same locked map at', enlarged, flush=True)
    shell.locator('.companion-exit').click()
    expect(shell).to_have_count(0)
    expect(p.locator('[data-m2-feed]')).to_contain_text('短哨')
    p.get_by_label('返回手机首页').click()
    expect(p).to_have_url(HOME)
    expect(p.locator('.mob-directory')).to_contain_text('雾港守密人')


def logout(p):
    local_page(p)
    # A failed assertion may have left the confirmation dialog or room open.
    if p.locator(DIALOG).is_visible():
        p.locator(DIALOG).get_by_role('button', name='取消', exact=True).click()
    if p.locator(SHELL).is_visible():
        p.locator(SHELL + ' .companion-exit').click()
    if p.url != HOME:
        p.get_by_label('返回手机首页').click()
    expect(p.locator('.mob-directory')).to_contain_text('雾港守密人')
    p.locator('.mob-nav a[href="/mobile/me"]').click()
    expect(p.locator('.mob-directory h1')).to_have_text('雾港守密人')
    with p.expect_response(lambda r: r.url == ORIGIN + '/api/v1/auth/logout') as result:
        p.get_by_text('退出登录', exact=True).click()
    assert result.value.ok
    signed_out(p)


def main():
    if not __debug__ or SERIAL != '127.0.0.1:16384' or APP != 'ink.agencyos.android.usb':
        raise RuntimeError('Expected MuMu USB with assertions enabled')
    assert ORIGIN == 'http://127.0.0.1:5378'
    assert query('get-serialno') == SERIAL and query('shell', 'getprop', 'ro.build.version.sdk') == '35'
    assert any(line.split()[-2:] == ['tcp:5378', 'tcp:5378']
               for line in query('reverse', '--list').splitlines()), 'Missing USB fixture reverse'
    info = json.loads((ROOT / '.runtime/fixture/ready.json').read_text(encoding='utf-8'))
    room = info['roomPath']
    assert re.fullmatch(r'/coc/rooms/[A-Za-z0-9_-]{1,64}', room)
    assert re.fullmatch(r'[a-f0-9]{16}@studio\.test', info['kp']['email'])
    with web() as p:
        signed_out(p)
        expect(p.locator(DIALOG)).to_have_count(0)
        old_pid = query('shell', 'pidof', APP)
    query('shell', 'am', 'force-stop', APP)
    code = view(room, 'map')
    with web() as p:
        pid = query('shell', 'pidof', APP)
        assert pid != old_pid, 'Expected a cold process start'
        premature = []

        def navigation(frame):
            if frame == p.main_frame and frame.url != HOME:
                premature.append(True)

        p.on('framenavigated', navigation)
        signed_out(p)
        dialog = p.locator(DIALOG)
        expect(dialog).to_contain_text('请先登录')
        expect(dialog.locator('button[type=submit]')).to_have_count(0)
        dialog.get_by_role('button', name='先去登录', exact=True).click()
        expect(dialog).to_have_count(0)
        signed_out(p)
        try:
            login(p, info)
            confirm(p, room, 'map', code, premature)
            print('Cold VIEW: login, explicit confirmation and locked map passed', flush=True)

            local_page(p)
            document = p.evaluate('performance.timeOrigin')
            premature.clear()
            code = view(room, 'dice')
            expect(dialog).to_be_visible()
            assert query('shell', 'pidof', APP) == pid, 'Warm VIEW restarted process'
            assert p.evaluate('performance.timeOrigin') == document, 'Warm VIEW replaced WebView document'
            confirm(p, room, 'dice', code, premature)
            print('Warm VIEW: same process and page, confirmation and locked dice passed', flush=True)
        finally:
            p.remove_listener('framenavigated', navigation)
            if not p.is_closed() and not p.locator('.os-enter').is_visible():
                logout(p)
        signed_out(p)
        print('Temporary KP signed out', flush=True)


if __name__ == '__main__':
    main()
