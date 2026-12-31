"""Same temporary KP in desktop Chromium and the MuMu USB WebView.

Build AGENCYOS_ROOT/apps/web/dist and the matching USB APK first. Start the
shared mobile fixture, reverse tcp:5378 to tcp:5378 on MuMu and leave the USB
app on its signed-out loopback preset. Run python -B tests/companion.py.
No Web server, pairing URL, copied login state or saved device account needed.
"""
from contextlib import contextmanager
import json
import mimetypes
import os
from pathlib import Path
import re
from urllib.parse import unquote, urlsplit
from uuid import uuid4

from device import ORIGIN, OUT, ROOT, expect, foreground, key, shot
from mumu import ADB, SERIAL, query
from mumu_recovery import web


@contextmanager
def desktop(phone, dist):
    # Keep both clients on one Playwright event loop so route fulfilment and
    # device request observations continue while waiting on the other client.
    def serve(route):
        request = route.request
        url = urlsplit(request.url)
        if (url.scheme, url.netloc) != ('http', '127.0.0.1:5378'):
            return route.abort()
        path = unquote(url.path)
        if path.startswith(('/api/', '/socket.io/')):
            return route.continue_()
        if request.is_navigation_request() and not path.endswith('.html'):
            path = '/index.html'
        asset = (dist / path.lstrip('/')).resolve()
        if not asset.is_relative_to(dist) or not asset.is_file():
            return route.fulfill(status=404)
        mime = 'text/javascript' if path.endswith('.js') else mimetypes.guess_type(path)[0]
        route.fulfill(path=asset, content_type=mime or 'application/octet-stream')

    browser = phone.context.browser.browser_type.launch()
    try:
        page = browser.new_page(viewport={'width': 1536, 'height': 960}, service_workers='block')
        page.set_default_timeout(12000)
        page.route('**/*', serve)
        yield page
    finally:
        browser.close()


def post(page, path, click):
    with page.expect_response(lambda r: r.request.method == 'POST' and
                              r.url == ORIGIN + '/api/v1' + path) as result:
        click()
    assert result.value.ok, (path, result.value.status)


def login(page, kp):
    # Require both login forms, even if a previous run left a session open.
    form = page.locator('button.os-enter')
    expect(form).to_be_visible(timeout=12000)
    assert page.evaluate('location.origin') == ORIGIN
    if page.locator('.auth-cookie-consent').is_visible():
        page.get_by_text('不允许', exact=True).click()
    for option in ('记住我', '保持登录'):
        page.get_by_label(option, exact=True).uncheck()
    for field in ('email', 'password'):
        page.locator(f'[name={field}]').fill(kp[field])
    post(page, '/auth/login', form.click)


def rp(pc, table):
    text = '雾灯亮起，船已靠岸 ' + uuid4().hex[:8]
    form = pc.locator('.abyss-composer')
    form.locator('textarea').fill(text)
    post(pc, f'/coc7/scenarios/{table}/messages', form.get_by_label('发送消息').click)
    expect(pc.locator('[data-m2-feed]').get_by_text(text, exact=True)).to_have_count(1)
    return text


def choose(phone, mode):
    picker = phone.locator('dialog.companion-picker')
    picker.locator(f'[data-mode="{mode}"]').click()
    expect(picker).not_to_be_visible()
    shell = phone.locator(f'section.companion-shell[data-mode="{mode}"]')
    expect(shell).to_be_visible()
    return shell


def verify_desktop_code(pc, path):
    import cv2
    import numpy as np
    pc.locator('.companion-launch').click()
    panel = pc.locator('dialog.companion-picker[open]')
    panel.locator('select').select_option('map')
    svg = panel.get_by_role('img', name='副屏配对二维码')
    image = cv2.imdecode(np.frombuffer(svg.screenshot(), np.uint8), cv2.IMREAD_GRAYSCALE)
    value, _, _ = cv2.QRCodeDetector().detectAndDecode(image)
    assert value == panel.locator('textarea').input_value()
    assert re.fullmatch(r'agencyos://companion/v1#\d{10}!map!' + re.escape(ORIGIN + '!' + path), value)
    panel.get_by_label('关闭副屏选择').click()
    print('Desktop rendered QR matched temporary room and copy text', flush=True)


def locked_map(pc, phone, table):
    pc.locator('.cb-map-tab[title="拉出调查沙盘"]').click()
    expect(pc.get_by_label('调查沙盘场景')).to_have_value('pier')
    panel = pc.locator('.tw-investigation .tw-panel')
    heading = panel.locator('h3').filter(has_text=re.compile(r'第\s*\d+\s*回合'))
    current = int(re.search(r'\d+', heading.inner_text()).group())
    tactical = f'/tables/{table}/tactical'
    writes = []

    def observe(request):
        path = urlsplit(request.url).path
        if request.method in ('GET', 'HEAD', 'OPTIONS') or not path.startswith('/api/'):
            return
        # CoC7 polls a read-only set of known message IDs via POST.
        if request.method == 'POST' and path == f'/api/v1/coc7/scenarios/{table}/messages/updates':
            return
        writes.append((request.method, path))

    phone.locator('.m2-bar .companion-launch').click()
    phone.on('request', observe)
    try:
        shell = choose(phone, 'map')
        expect(shell).to_have_attribute('data-locked', 'true')
        expect(shell.locator('.companion-lock')).to_have_attribute('aria-pressed', 'true')
        board = shell.locator('.companion-map[data-locked="true"][data-scene="pier"]')
        expect(board).to_have_attribute('data-round', str(current), timeout=12000)
        expect(board).to_contain_text(re.compile(rf'第\s*{current}\s*回合'))
        canvas = board.locator('canvas[aria-label="战棋地图画布"]')
        expect(canvas).to_be_visible()
        document = phone.evaluate_handle('document')
        shot(ADB, 'companion-before')
        # The 8x6 fixture has an investigator just above and left of centre.
        # Try to pick and move it, not just to scroll outside the map.
        box = canvas.bounding_box()
        width, height = box['width'], box['height']
        cell = min(72, (width - 36) // 8, (height - 36) // 6)
        assert cell > 0
        point = {'x': width / 2 - cell / 2, 'y': height / 2 - cell / 2}
        canvas.click(position=point)
        canvas.drag_to(canvas, source_position=point, target_position={**point, 'y': point['y'] + cell})
        expect(shell).to_have_attribute('data-locked', 'true')
        post(pc, tactical, panel.get_by_role('button', name='下一回合', exact=True).click)
        updated = re.compile(rf'第\s*{current + 1}\s*回合')
        expect(heading).to_contain_text(updated)
        expect(board).to_have_attribute('data-round', str(current + 1), timeout=12000)
        expect(board).to_contain_text(updated)
        expect(board.locator('.companion-map-scene').get_by_text(updated)).to_be_visible()
        assert document.evaluate('d => d === document'), 'Phone reloaded during live update'
        document.dispose()
        expect(shell).to_have_attribute('data-locked', 'true')
        shot(ADB, 'companion-synced')
        pc.screenshot(path=OUT / 'desktop-companion-synced.png')
        shell.locator('.companion-switch').click()
        other = choose(phone, 'keeper')
        expect(phone.locator('.companion-map')).not_to_be_visible()
        expect(other.locator('.keeper-screen')).to_contain_text('铁窗外', timeout=12000)
        shot(ADB, 'companion-keeper')
        key(ADB, 'BACK')
        expect(other).not_to_be_visible()
        expect(phone.locator('section.companion-shell, dialog.companion-picker[open]')).to_have_count(0)
        foreground(ADB)
    finally:
        phone.remove_listener('request', observe)
    assert not writes, ('Unexpected mobile writes', writes)
    pc.get_by_title('收起调查沙盘', exact=True).click()
    expect(panel).not_to_be_visible()
    print(f'Locked MuMu map: round {current} -> {current + 1}, no reload or writes; keeper and BACK passed', flush=True)


def run(pc, phone, info):
    errors = []
    for page in (pc, phone):
        page.on('pageerror', lambda err: errors.append(type(err).__name__))
    path = info['roomPath']
    assert re.fullmatch(r'/coc/rooms/[a-zA-Z0-9_-]+', path)
    table = path.rsplit('/', 1)[1]
    expect(phone.locator('html.agency-android')).to_have_count(1)
    pc.goto(ORIGIN + '/login')
    login(pc, info['kp'])
    pc.wait_for_url(ORIGIN + '/workspace')
    pc.goto(ORIGIN + path)
    expect(pc.locator('.abyss-field-header')).to_contain_text('守密人')
    expect(pc.locator('.abyss-chat.m2-room')).to_have_count(0)
    verify_desktop_code(pc, path)
    login(phone, info['kp'])
    expect(phone.locator('.mob-directory')).to_contain_text('雾港守密人')
    phone.locator('.mob-row[href="/coc"]').click()
    phone.locator('.coc-lobby-links a').first.click()
    phone.locator('a.abyss-scenario').filter(has_text='雾港 · 逆潮值夜簿').first.click()
    phone.locator('.abyss-scenario-header').wait_for()
    phone.locator(f'a[href="{path}"]').first.click()
    feed = phone.locator('[data-m2-feed]')
    for page in (pc, phone):
        expect(page).to_have_url(ORIGIN + path)
        expect(page.locator('[data-m2-feed]')).to_contain_text('短哨')
    text = rp(pc, table)
    expect(feed.get_by_text(text, exact=True)).to_have_count(1, timeout=12000)
    print('Two UI logins, same KP and room, desktop RP received once on MuMu', flush=True)
    locked_map(pc, phone, table)
    expect(phone).to_have_url(ORIGIN + path)
    expect(feed.get_by_text(text, exact=True)).to_be_visible()
    phone.get_by_label('返回手机首页').click()
    phone.locator('.mob-nav a[href="/mobile/me"]').click()
    post(phone, '/auth/logout', phone.get_by_text('退出登录', exact=True).click)
    expect(phone.locator('button.os-enter')).to_be_visible()
    # Revoking the phone session must not revoke the desktop session.
    rp(pc, table)
    pc.goto(ORIGIN + '/workspace')
    post(pc, '/auth/logout', pc.get_by_text('退出登录', exact=True).click)
    expect(pc.locator('button.os-enter')).to_be_visible()
    assert not errors, errors
    print('MuMu logout, independent desktop RP and desktop logout passed', flush=True)


def main():
    if not __debug__:
        raise RuntimeError('Run without -O; USB checks require assertions')
    root = Path(os.environ['AGENCYOS_ROOT'])
    dist = (root / 'apps/web/dist').resolve()
    if not root.is_absolute() or not (dist / 'index.html').is_file():
        raise RuntimeError('Expected an absolute AGENCYOS_ROOT with a built apps/web/dist')
    info = json.loads((ROOT / '.runtime/fixture/ready.json').read_text(encoding='utf-8'))
    if query('get-serialno') != SERIAL or query('shell', 'getprop', 'ro.build.version.sdk') != '35':
        raise RuntimeError('Expected MuMu Android 15 on ' + SERIAL)
    if not any(line.split()[-2:] == ['tcp:5378', 'tcp:5378']
               for line in query('reverse', '--list').splitlines()):
        raise RuntimeError('Expected fixture reverse tcp:5378 tcp:5378')
    OUT.mkdir(parents=True, exist_ok=True)
    with web() as phone, desktop(phone, dist) as pc:
        run(pc, phone, info)


if __name__ == '__main__':
    main()
