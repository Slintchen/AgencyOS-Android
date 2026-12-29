"""Run from an open CoC7 room in the isolated USB WebView, with keyboard down."""
import subprocess
from device import ADB, APP, DEV, ORIGIN, foreground, key, sync_playwright, expect


def keyboard(page):
    height = page.evaluate('innerHeight')
    field = page.locator('.abyss-composer textarea')
    field.click()
    page.wait_for_function('h=>innerHeight<h-80',arg=height,timeout=3500)
    print('IME visible:',page.evaluate('innerHeight'),flush=True)
    key('BACK')
    page.wait_for_function('h=>innerHeight>=h-10',arg=height,timeout=4000)
    field.blur()


def cycle(p):
    keyboard(p)
    p.locator('.m2-bar').get_by_text('工具').click()
    p.locator('.m35-drawers').get_by_text('调查沙盘').click()
    canvas = p.get_by_label('调查沙盘地图画布')
    expect(canvas).to_be_visible()
    p.wait_for_function('!!document.fullscreenElement',timeout=3500)
    key('BACK')
    p.wait_for_function('!document.fullscreenElement',timeout=3500)
    key('BACK')
    expect(canvas).not_to_be_visible()
    key('BACK')
    expect(p.locator('.m35-pane')).not_to_be_visible()
    print('closed full screen, map and tools',flush=True)
    keyboard(p)


if __name__=='__main__':
    foreground()
    with sync_playwright() as pw:
        p=pw.chromium.connect_over_cdp(DEV,no_defaults=True).contexts[0].pages[0]
        assert p.url.startswith(ORIGIN+'/coc/rooms/')
        p.set_default_timeout(5000)
        cycle(p)
