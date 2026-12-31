"""Run from an open CoC7 room in the isolated USB WebView, with keyboard down."""
import re, subprocess
from playwright.sync_api import TimeoutError as PlaywrightTimeoutError
from device import ADB, APP, DEV, ORIGIN, foreground, key, sync_playwright, expect


def wait_for_ime(page, adb, height, *, optional=False, timeout=3500):
    try:
        page.wait_for_function('h=>innerHeight<h-80',arg=height,timeout=timeout)
    except PlaywrightTimeoutError:
        if not optional:
            raise
        state = subprocess.check_output(adb+['shell','dumpsys','input_method']).decode(errors='replace')
        if re.search(r'\bmInputShown=true\b', state):
            windows = subprocess.check_output(adb+['shell','dumpsys','window']).decode(errors='replace')
            frames = re.findall(r'type=ime frame=\[\d+,(\d+)\]\[\d+,(\d+)\] visible=true', windows)
            if not frames or any(top != bottom for top, bottom in frames):
                raise AssertionError('IME shown but WebView did not resize')
            assert page.locator('.abyss-composer textarea').evaluate('el=>el.matches(":focus") && el.getBoundingClientRect().bottom<=innerHeight+1')
            print('MuMu: zero-height IME verified; focused composer remains in view',flush=True)
        print('SKIP IME: no soft keyboard resize observed; keyboard behavior unverified',flush=True)
        return False
    print('IME visible:',page.evaluate('innerHeight'),flush=True)
    return True


def keyboard(page, adb, *, optional=False):
    height = page.evaluate('innerHeight')
    field = page.locator('.abyss-composer textarea')
    field.click()
    if wait_for_ime(page,adb,height,optional=optional):
        key(adb,'BACK')
        page.wait_for_function('h=>innerHeight>=h-10',arg=height,timeout=4000)
    field.blur()


def cycle(p):
    keyboard(p,ADB)
    p.locator('.m2-bar').get_by_text('工具').click()
    p.locator('.m35-drawers').get_by_text('调查沙盘').click()
    canvas = p.get_by_label('调查沙盘地图画布')
    expect(canvas).to_be_visible()
    p.wait_for_function('!!document.fullscreenElement',timeout=3500)
    key(ADB,'BACK')
    p.wait_for_function('!document.fullscreenElement',timeout=3500)
    key(ADB,'BACK')
    expect(canvas).not_to_be_visible()
    key(ADB,'BACK')
    expect(p.locator('.m35-pane')).not_to_be_visible()
    print('closed full screen, map and tools',flush=True)
    keyboard(p,ADB)


if __name__=='__main__':
    foreground(ADB)
    with sync_playwright() as pw:
        p=pw.chromium.connect_over_cdp(DEV,no_defaults=True).contexts[0].pages[0]
        assert p.url.startswith(ORIGIN+'/coc/rooms/')
        p.set_default_timeout(5000)
        cycle(p)
