"""Check the preview APK's companion screens in Chromium against the running mobile fixture."""
import argparse
import json
import mimetypes
from pathlib import Path
import runpy
import time
from urllib.parse import unquote, urlsplit
from zipfile import ZipFile

from playwright.sync_api import expect, sync_playwright


MOBILE = Path(__file__).resolve().parents[2] / 'AgencyOS-Mobile'
suite = runpy.run_path(str(MOBILE / 'tests/apk_ui.py'))
ORIGIN = suite['ORIGIN']
OUT = suite['OUT'] / 'companion'
SHELL = 'section.companion-shell'
PICKER = 'dialog.companion-picker[open]'
PUBLIC = ('map', 'sheet', 'dice', 'clues', 'combat')


def serve_apk(archive):
    root = suite['web_root'](archive)

    def serve(route):
        url = urlsplit(route.request.url)
        if f'{url.scheme}://{url.netloc}' != ORIGIN:
            return route.abort()
        path = unquote(url.path)
        if path.startswith(('/api/', '/socket.io/')):
            return route.continue_()
        if route.request.is_navigation_request() and not path.endswith('.html'):
            path = '/index.html'
        try:
            body = archive.read(root + path)
        except KeyError:
            return route.fulfill(status=404)
        mime = 'text/javascript' if path.endswith('.js') else mimetypes.guess_type(path)[0]
        return route.fulfill(body=body, content_type=mime or 'application/octet-stream')

    return serve


def paste_pair(page, room, mode):
    page.locator('.companion-receive-open').click()
    dialog = page.locator('dialog.companion-receive[open]')
    content = f'agencyos://companion/v1#{int(time.time())}!{mode}!{ORIGIN}!{room}'
    field = dialog.locator('textarea')
    expect(field).to_be_visible()
    assert not page.evaluate('window.detectorProbed'), 'WebView must not touch the GMS barcode service'
    page.context.grant_permissions(['clipboard-read', 'clipboard-write'], origin=ORIGIN)
    page.evaluate('text => navigator.clipboard.writeText(text)', content)
    field.press('Control+v')
    expect(field).to_have_value(content)
    expect(dialog.locator('[role=status] bdi')).to_have_text(room)
    expect(page).to_have_url(ORIGIN + '/mobile')
    dialog.locator('button[type=submit]').click()
    expect(page).to_have_url(ORIGIN + room)


def picker(page, *, kp=False):
    dialog = page.locator(PICKER)
    expect(dialog).to_be_visible()
    for mode in PUBLIC:
        expect(dialog.locator(f'[data-mode="{mode}"]')).to_be_enabled()
    keeper = dialog.locator('[data-mode="keeper"]')
    if kp:
        expect(keeper).to_be_enabled()
    else:
        expect(keeper).to_have_count(0)
    return dialog


def screen(page, mode, *, kp=False):
    expect(page.locator(PICKER)).not_to_be_visible()
    shell = page.locator(SHELL)
    expect(shell).to_be_visible()
    expect(shell).to_have_attribute('data-mode', mode)
    expect(shell).to_have_attribute('data-locked', 'true')
    if mode in ('map', 'dice', 'clues'):
        expect(shell.locator('.companion-lock')).to_have_attribute('aria-pressed', 'true')
    else:
        expect(shell.locator('.companion-readonly')).to_have_text('只读')
        expect(shell.locator('.companion-lock')).to_have_count(0)
    if mode == 'map':
        expect(shell.locator('.companion-map[data-scene] canvas[aria-label="战棋地图画布"]')).to_be_visible()
        expect(shell.locator('.companion-map-scene').get_by_text('回合')).to_be_visible()
    elif mode == 'clues':
        expect(shell.locator('.companion-clues .cb-board[data-loaded="true"] .cb-canvas')).to_be_visible()
    elif mode == 'sheet':
        expect(shell.locator('.companion-sheet h2')).to_be_visible()
    elif mode == 'combat':
        expect(shell.locator('.companion-combat[data-state="idle"]')).to_be_visible()
    elif mode == 'dice':
        expect(shell.locator('fieldset.companion-dice-controls:disabled')).to_be_visible()
    if not kp:
        expect(page.locator('.keeper-screen')).to_have_count(0)
        expect(page.locator('body')).not_to_contain_text('KP-')
    return shell


def capture(page, label):
    page.evaluate('document.fonts.ready')
    page.screenshot(path=OUT / f'{label}.png')
    size = page.viewport_size
    assert page.evaluate('[innerWidth,innerHeight]') == [size['width'], size['height']], label
    shell = page.locator(SHELL)
    assert shell.evaluate('''el => {
        const r = el.getBoundingClientRect();
        return Math.abs(r.left) <= 1 && Math.abs(r.top) <= 1 &&
            Math.abs(r.right - innerWidth) <= 1 && Math.abs(r.bottom - innerHeight) <= 1 &&
            el.scrollWidth <= el.clientWidth + 1 && document.documentElement.scrollWidth <= innerWidth + 1;
    }'''), (label, size, shell.bounding_box())
    for control in ('.companion-lock, .companion-readonly', '.companion-switch', '.companion-exit'):
        expect(shell.locator(control)).to_be_in_viewport(ratio=0.99)
    print(label, size, 'ok', flush=True)


def switch(page, mode, *, kp=False):
    page.locator(SHELL + ' .companion-switch').click()
    picker(page, kp=kp).locator(f'[data-mode="{mode}"]').click()
    return screen(page, mode, kp=kp)


def exit_to_room(page, room):
    page.locator(SHELL + ' .companion-exit').click()
    expect(page.locator(SHELL)).to_have_count(0)
    expect(page).to_have_url(ORIGIN + room)
    expect(page.locator('.companion-launch')).to_be_visible()
    expect(page.locator('[data-m2-feed]')).to_contain_text('远处传来一声短哨')


def player(page, room):
    paste_pair(page, room, 'map')
    board = screen(page, 'map')
    capture(page, 'player-320-map')
    board.locator('.companion-lock').click()
    expect(board).to_have_attribute('data-locked', 'false')
    sheet = switch(page, 'sheet')
    expect(sheet.locator('.companion-sheet h2')).to_contain_text('阿岚')
    expect(sheet.locator('.companion-sheet select[aria-label="切换调查员"]')).to_have_count(0)
    capture(page, 'player-320-sheet')
    page.set_viewport_size({'width': 740, 'height': 360})
    switch(page, 'clues')
    capture(page, 'player-landscape-clues')
    switch(page, 'combat')
    capture(page, 'player-landscape-combat')
    dice = switch(page, 'dice')
    controls = dice.get_by_role('button', name='自定义骰', exact=True)
    expect(controls).to_be_disabled()
    dice.locator('.companion-lock').click()
    expect(dice).to_have_attribute('data-locked', 'false')
    expect(controls).to_be_enabled()
    capture(page, 'player-landscape-dice')

    # Leave without explicitly exiting: mode survives re-entry, write access does not.
    page.goto(ORIGIN + '/mobile')
    expect(page.locator('.companion-receive-open')).to_be_visible()
    page.goto(ORIGIN + room)
    screen(page, 'dice')
    expect(controls).to_be_disabled()
    exit_to_room(page, room)
    page.reload()
    expect(page.locator('.companion-launch')).to_be_visible()
    expect(page.locator(SHELL)).to_have_count(0)

    # A valid KP link is not a grant of KP privileges to the receiving player.
    page.goto(ORIGIN + '/mobile')
    paste_pair(page, room, 'keeper')
    dialog = picker(page)
    expect(dialog.locator('.companion-note[role=status]')).to_contain_text('当前席位无法使用')
    expect(page.locator(SHELL)).to_have_count(0)
    expect(page.locator('body')).not_to_contain_text('KP-')
    dialog.locator('[data-mode="map"]').click()
    screen(page, 'map')
    exit_to_room(page, room)


def keeper(page, room):
    page.goto(ORIGIN + room)
    page.locator('.companion-launch').click()
    picker(page, kp=True).locator('[data-mode="sheet"]').click()
    sheet = screen(page, 'sheet', kp=True)
    selector = sheet.get_by_label('切换调查员')
    expect(selector.locator('option')).to_have_count(2)
    for name in ('阿岚', '伊莎贝拉'):
        selector.select_option(label=f'{name} · {name}')
        expect(sheet.locator('.companion-sheet h2')).to_have_text(name)
    capture(page, 'kp-tablet-sheet')
    shell = switch(page, 'keeper', kp=True)
    notes = shell.locator('.keeper-screen').get_by_role('button', name='主持笔记', exact=True)
    notes.click()
    expect(shell.locator('.ks-notes')).to_contain_text('KP-NOTE')
    capture(page, 'kp-tablet-keeper')
    page.reload()
    expect(page.locator('.companion-launch')).to_be_visible()
    expect(page.locator(SHELL)).to_have_count(0)
    expect(page.locator('.keeper-screen')).to_have_count(0)
    expect(page.locator('body')).not_to_contain_text('KP-NOTE', use_inner_text=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--archive', type=Path, default=suite['DEFAULT_ARCHIVE'])
    args = parser.parse_args()
    info = json.loads((MOBILE / '.runtime/fixture/ready.json').read_text(encoding='utf-8'))
    OUT.mkdir(parents=True, exist_ok=True)
    errors = []
    with ZipFile(args.archive) as archive, sync_playwright() as pw:
        serve = serve_apk(archive)
        browser = pw.chromium.launch()
        try:
            for account, test, width, height in [('peer', player, 320, 568), ('kp', keeper, 1024, 768)]:
                page = browser.new_page(viewport={'width': width, 'height': height},
                                        is_mobile=True, has_touch=True, service_workers='block')
                page.set_default_timeout(10000)
                page.add_init_script('''Object.defineProperty(window, 'BarcodeDetector', {get() {
                    window.detectorProbed = true; return undefined;
                }});''')
                page.on('pageerror', lambda error: errors.append(str(error)))
                page.route('**/*', serve)
                suite['login'](page, info[account], False)
                test(page, info['roomPath'])
                page.context.close()
        finally:
            browser.close()
    assert not errors, errors
    print('Companion APK UI passed: pairing, six screens, roles, locking, restore and exit')


if __name__ == '__main__':
    main()
