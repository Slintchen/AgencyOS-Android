"""After tests/mumu.py: exercise native preferences and a USB-only process restart."""
from contextlib import contextmanager
import json
import re
import time
import urllib.request
from uuid import uuid4
from device import APP, ROOT, ORIGIN, expect, foreground, key, shot, sync_playwright
from mumu import ADB, SERIAL, query


@contextmanager
def web():
    foreground(ADB)
    pid = query('shell', 'pidof', APP)
    assert pid.isdecimal()
    port = query('forward', '--no-rebind', 'tcp:0', 'localabstract:webview_devtools_remote_' + pid)
    assert port.isdecimal()
    try:
        url = 'http://127.0.0.1:' + port
        direct = urllib.request.build_opener(urllib.request.ProxyHandler({}))
        for i in range(25):
            try:
                version = json.load(direct.open(url + '/json/version', timeout=2))
                break
            except OSError:
                if i == 24: raise
                time.sleep(.2)
        assert version['Android-Package'] == APP
        with sync_playwright() as pw:
            browser = pw.chromium.connect_over_cdp(url, no_defaults=True, timeout=9000)
            p, = browser.contexts[0].pages
            p.set_default_timeout(8000)
            p.wait_for_url(ORIGIN + '/**')
            assert p.evaluate('location.origin') == ORIGIN
            yield p
    finally:
        query('forward', '--remove', 'tcp:' + port)


def settings(p, enable):
    p.locator('.mob-nav a[href="/mobile/me"]').click()
    p.get_by_role('button', name='客户端设置').click()
    options = p.locator('dialog.android-options')
    if enable:
        options.get_by_text('检查版本', exact=True).click()
        expect(options.locator('output')).to_contain_text('契约 1.62.0')
        options.get_by_text('查看缓存', exact=True).click()
        expect(options.locator('output')).to_contain_text('商店封面图片')
        options.get_by_text('生成诊断', exact=True).click()
        report = options.locator('output')
        expect(report).to_contain_text('0.3.0')
        assert not any(t in report.inner_text() for t in ('127.0.0.1','@','http:', '雾港'))
        shot(ADB,'settings')
    for name in ('团桌内常亮', '掷骰触感', '保留公开聊天草稿', '节省流量'):
        options.get_by_label(name).set_checked(enable)
    options.get_by_label('手机团桌方向').select_option('portrait' if enable else 'system')
    key(ADB,'BACK')
    expect(options).not_to_be_visible()
    p.locator('.mob-nav a[href="/mobile"]').click()


def login(p, info):
    p.locator('.os-enter,.mob-directory').first.wait_for()
    if p.locator('.os-enter').is_visible():
        if p.locator('.auth-cookie-consent').is_visible(): p.get_by_text('不允许',exact=True).click()
        for name in ('email','password'):
            p.locator('[name='+name+']').fill(info['kp'][name])
        p.locator('.os-enter').click()
        print('Temporary KP signed in again',flush=True)
    expect(p.locator('.mob-directory')).to_contain_text('雾港守密人')


def orientation(expected):
    foreground(ADB)
    state = query('shell','dumpsys','activity','activities',APP)
    activity = next(part for part in state.split('* Hist  #') if APP+'/' in part.splitlines()[0])
    assert re.search(r'requestedOrientation=SCREEN_ORIENTATION_(\w+)',activity).group(1) == expected


def room(p, info):
    entry = p.locator('.mob-hero a')
    expect(entry).to_have_attribute('href', info['roomPath'])
    entry.click()
    expect(p.locator('[data-m2-feed]')).to_contain_text('短哨')
    p.wait_for_function('innerHeight>innerWidth')
    orientation('SENSOR_PORTRAIT')
    return p.locator('.abyss-composer textarea')


def main():
    if not __debug__ or query('get-serialno') != SERIAL or query('shell','getprop','ro.build.version.sdk') != '35':
        raise RuntimeError('Expected MuMu API 35')
    info = json.loads((ROOT/'.runtime/fixture/ready.json').read_text(encoding='utf-8'))
    text = '码头的雾还在 '+uuid4().hex[:3]+'雾'+uuid4().hex[:3]
    with web() as p:
        login(p,info)
        settings(p,True)
        field = room(p,info)
        shot(ADB,'portrait')
        body = p.locator('[data-m2-feed] [title="长按打开消息操作"]').first
        body.click(delay=620)
        menu = p.locator('.chat30-menu')
        expect(menu).to_be_visible()
        key(ADB,'BACK')
        expect(menu).not_to_be_visible()
        field.fill(text)
        expect(field).to_have_value(text)
        field.blur()
        key(ADB,'HOME')
        p.wait_for_function('document.hidden',polling=100)
    query('shell','am','force-stop',APP)
    query('shell','am','start','-W','-n',APP+'/ink.agencyos.android.MainActivity')
    with web() as p:
        login(p,info)
        field = room(p,info)
        expect(field).to_have_value(text)
        expect(p.locator('[data-m2-feed]')).not_to_contain_text(text)
        shot(ADB,'draft')
        field.fill('')
        field.blur()
        p.get_by_label('返回手机首页').click()
        p.locator('.mob-directory').wait_for()
        orientation('UNSPECIFIED')
        settings(p,False)
        assert p.evaluate('''() => new Promise((resolve,reject) => {
          const req = indexedDB.open('agencyos-mobile-drafts');
          req.onerror = reject;
          req.onsuccess = () => {
            const count = req.result.transaction('public').objectStore('public').count();
            count.onsuccess = () => {req.result.close();resolve(count.result === 0)};
            count.onerror = reject;
          };
        })''')
        p.locator('.mob-nav a[href="/mobile/me"]').click()
        with p.expect_response(lambda r:r.url.endswith('/auth/logout')) as result:
            p.get_by_text('退出登录',exact=True).click()
        assert result.value.ok
        expect(p.locator('.os-enter')).to_be_visible()
        print('MuMu settings, diagnostics, portrait, long press, process restart, draft, logout passed')


if __name__ == '__main__': main()
