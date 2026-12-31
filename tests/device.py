"""Real-device check, after manually installing USB and choosing its loopback preset."""
import json, os, re, subprocess, urllib.request
from uuid import uuid4
from playwright.sync_api import sync_playwright, expect
from apk_ui import ROOT, OUT, ORIGIN

APP = 'ink.agencyos.android.usb'
DEV = 'http://127.0.0.1:15378'
ADB = [os.environ.get('ADB', 'adb'), '-d']


def foreground(adb):
    # Android 15 may omit mCurrentFocus from the narrower `window windows` dump.
    state = subprocess.check_output(adb+['shell','dumpsys','window']).decode(errors='replace')
    if not any('mCurrentFocus=' in line and APP+'/' in line for line in state.splitlines()):
        raise RuntimeError('USB app not in foreground')


def key(adb, name):
    foreground(adb)
    subprocess.run(adb+['shell','input','keyevent',name],check=True)


def shot(adb, name):
    foreground(adb)
    data = subprocess.check_output(adb+['exec-out','screencap','-p'])
    assert data.startswith(b'\x89PNG')
    prefix = 'usb-' if adb == ADB else 'mumu-'
    (OUT/(prefix+name+'.png')).write_bytes(data)


def run(adb, dev, *, mumu=False):
    from fullscreen_ime import keyboard, wait_for_ime
    OUT.mkdir(parents=True,exist_ok=True)
    info=json.loads((ROOT/'.runtime/fixture/ready.json').read_text(encoding='utf-8'))
    direct=urllib.request.build_opener(urllib.request.ProxyHandler({}))
    version=json.load(direct.open(dev+'/json/version',timeout=4))
    assert version['Android-Package']==APP
    foreground(adb)
    with sync_playwright() as pw:
        browser=pw.chromium.connect_over_cdp(dev,no_defaults=True,timeout=8000)
        p,=browser.contexts[0].pages
        p.set_default_timeout(9000)
        assert p.evaluate('location.origin') == ORIGIN
        assert p.evaluate('document.documentElement.classList.contains("agency-android")')
        errors=[]
        p.on('pageerror',lambda err:errors.append(str(err)))
        p.locator('.os-enter,.mob-directory').first.wait_for()
        if p.locator('.os-enter').is_visible():
            if p.locator('.auth-cookie-consent').is_visible(): p.get_by_text('不允许',exact=True).click()
            p.locator('[name=email]').fill(info['kp']['email'])
            p.locator('[name=password]').fill(info['kp']['password'])
            p.locator('.os-enter').click()
            print('Fixture KP login submitted',flush=True)
        else:
            print('Already signed in; login not exercised',flush=True)
        p.locator('.mob-directory').wait_for()
        expect(p.locator('.mob-directory')).to_contain_text('雾港守密人')
        shot(adb,'home')
        p.locator('.mob-row[href="/coc"]').click()
        p.locator('.coc-lobby-links a').first.click()
        p.locator('a.abyss-scenario').filter(has_text='雾港 · 逆潮值夜簿').first.click()
        p.locator('.abyss-scenario-header').wait_for()
        p.locator('a[href="'+info['roomPath']+'"]').first.click()
        feed=p.locator('[data-m2-feed]')
        expect(feed).to_contain_text('短哨')
        p.reload(wait_until='domcontentloaded')
        expect(feed).to_contain_text('短哨')
        print('room hard reload passed',flush=True)
        field=p.locator('.abyss-composer textarea')
        height=p.evaluate('innerHeight')
        field.click()
        ime=wait_for_ime(p,adb,height,optional=mumu,timeout=5000)
        text=('雾港 MuMu ' if mumu else '雾港真机 ')+uuid4().hex[:6]
        field.fill(text)
        shot(adb,'keyboard' if ime else 'composer')
        p.locator('.m2-room form button:not([type=button])').last.click()
        expect(feed.get_by_text(text,exact=True)).to_have_count(1)
        if p.evaluate('innerHeight') < height-80: key(adb,'BACK')
        p.wait_for_function('h=>innerHeight>=h-10',arg=height)
        p.get_by_role('button',name='自定义骰',exact=True).click()
        modal=p.get_by_role('dialog',name='自定义掷骰')
        modal.get_by_text('D100',exact=True).click()
        modal.get_by_label('用途').fill('验骰 '+text)
        modal.locator('.abyss-primary').click()
        result=feed.locator('.abyss-roll').filter(has_text=text)
        expect(result).to_contain_text('1D100')
        expect(result.locator('p b')).to_have_text(re.compile(r'^(100|[1-9][0-9]?)$'))
        print('D100',result.locator('p b').inner_text(),flush=True)
        shot(adb,'dice')
        p.locator('.m2-bar').get_by_text('工具').click()
        p.locator('.m35-tabs').get_by_text('手册与线索').click()
        p.locator('.m35-story .abyss-studio-chapter > summary').click()
        expect(p.locator('.m35-story')).to_contain_text('KP-NOTE')
        shot(adb,'handbook')
        p.locator('.m35-drawers').get_by_text('调查沙盘').click()
        canvas=p.get_by_label('调查沙盘地图画布')
        expect(canvas).to_be_visible()
        expect(p.get_by_label('调查沙盘场景')).to_have_value('pier')
        shot(adb,'map')
        toggle = p.get_by_title('切换全屏',exact=True)
        if mumu and toggle.is_visible() and not p.evaluate('!!document.fullscreenElement'):
            toggle.click()
            p.wait_for_function('!!document.fullscreenElement',timeout=3000)
        if p.evaluate('!!document.fullscreenElement'):
            key(adb,'BACK')
            p.wait_for_function('!document.fullscreenElement')
            expect(canvas).to_be_visible()
            print('Map native fullscreen BACK passed',flush=True)
        else:
            print('Map not fullscreen; fullscreen exit not exercised',flush=True)
        key(adb,'BACK')
        expect(canvas).not_to_be_visible()
        expect(p.locator('.m35-pane')).to_be_visible()
        key(adb,'BACK')
        expect(p.locator('.m35-pane')).not_to_be_visible()
        expect(feed).to_contain_text(text)
        keyboard(p,adb,optional=mumu and not ime)
        key(adb,'HOME')
        p.wait_for_function('document.hidden',polling=100)
        subprocess.run(adb+['shell','am','start','-W','-n',APP+'/ink.agencyos.android.MainActivity'],check=True)
        p.wait_for_function('!document.hidden')
        foreground(adb)
        expect(feed.get_by_text(text,exact=True)).to_have_count(1)
        expect(feed.get_by_text('验骰 '+text,exact=True)).to_have_count(1)
        p.get_by_label('返回手机首页').click()
        expect(p.locator('.mob-hero a')).to_have_attribute('href',info['roomPath'])
        if mumu:
            home=p.url
            p.locator('.mob-directory').get_by_role('button',name='好友与邀请').click()
            panel=p.get_by_role('dialog',name='好友与邀请',exact=True)
            expect(panel.get_by_test_id('social-friend-code')).to_be_visible()
            expect(panel.locator('.soc-body')).to_have_attribute('aria-busy','false')
            key(adb,'BACK')
            expect(panel).not_to_be_visible()
            expect(p).to_have_url(home)
            expect(p.locator('.mob-hero a')).to_have_attribute('href',info['roomPath'])
            foreground(adb)
            print('Unedited social panel: native BACK passed',flush=True)
        assert not errors,errors
        print('MuMu USB' if mumu else 'USB real room', 'chat / dice / handbook / map / native back / resume passed')


def main():
    run(ADB,DEV)


if __name__=='__main__': main()
