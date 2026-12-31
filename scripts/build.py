"""Build a locally signed Android preview with the Android SDK and JDK 17."""
import argparse
import os
from pathlib import Path
import secrets
import shutil
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
BASE = ROOT / 'app/src/main'
RUN = ROOT / '.runtime'
SDK = os.environ.get('ANDROID_SDK_ROOT') or os.environ.get('ANDROID_HOME')
TOOLS = Path(SDK) / 'build-tools/35.0.1' if SDK else ROOT / '.tools/build-tools/android-15'
API = (Path(SDK) / 'platforms' if SDK else ROOT / '.tools/platform') / 'android-35/android.jar'
BIN = '.exe' if os.name == 'nt' else ''
PACKAGE = 'ink.agencyos.android'


def run(*args, **kwargs):
    subprocess.run([str(arg) for arg in args], check=True, cwd=ROOT, **kwargs)


def sign(apk, output):
    # A per-checkout preview key, NOT a production release key.
    key, password = RUN / 'preview.p12', RUN / 'preview.password'
    if not key.exists() and not password.exists():
        with password.open('x', encoding='ascii') as f:
            password.chmod(0o600)
            f.write(secrets.token_hex(32))
        run('keytool', '-genkeypair', '-keystore', key, '-storetype', 'PKCS12', '-alias', 'preview',
            '-storepass:file', password, '-keyalg', 'RSA', '-keysize', 3072, '-validity', 3650,
            '-dname', 'CN=AgencyOS Local Preview', '-noprompt')
    signer = ['java', '-jar', TOOLS / 'lib/apksigner.jar']
    run(*signer, 'sign', '--ks', key, '--ks-pass', 'file:' + str(password), '--out', output, apk)
    run(*signer, 'verify', '--verbose', '--print-certs', output)


def assemble(tmp, usb):
    aapt = TOOLS / ('aapt2' + BIN)
    res = tmp / 'res'
    shutil.copytree(BASE / 'res', res)
    manifest = (BASE / 'AndroidManifest.xml').read_text(encoding='utf8')
    if usb:
        shutil.copytree(ROOT / 'app/src/usb/res', res, dirs_exist_ok=True)
        manifest = manifest.replace('package="' + PACKAGE + '"', 'package="' + PACKAGE + '.usb"')
        manifest = manifest.replace('android:label="AgencyOS"', 'android:label="AgencyOS USB"')
        # USB accepts explicit test intents only; never compete with the preview's scanner link.
        start, end = '<!-- companion-start -->', '<!-- companion-end -->'
        manifest = manifest[:manifest.index(start)] + manifest[manifest.index(end) + len(end):]
    (tmp / 'AndroidManifest.xml').write_text(manifest, encoding='utf8')
    gen, classes, dex = (tmp / d for d in ['gen', 'classes', 'dex'])
    for folder in [gen, classes, dex]:
        folder.mkdir()
    archive = tmp / 'app.apk'
    run(aapt, 'compile', '--dir', res, '-o', tmp / 'res.zip')
    run(aapt, 'link', '-o', archive, '-I', API, '--manifest', tmp / 'AndroidManifest.xml',
        '--java', gen, '--custom-package', PACKAGE, tmp / 'res.zip')
    run('javac', '-J-Duser.language=en', '-source', '8', '-target', '8', '-bootclasspath',
        os.pathsep.join(map(str, [API, TOOLS / 'core-lambda-stubs.jar'])), '-encoding', 'UTF-8',
        '-d', classes, *sorted((BASE / 'java').rglob('*.java')), *gen.rglob('*.java'))
    run('jar', 'cf', tmp / 'classes.jar', '-C', classes, '.')
    run('java', '-cp', TOOLS / 'lib/d8.jar', 'com.android.tools.r8.D8', '--release', '--lib', API,
        '--min-api', '26', '--output', dex, tmp / 'classes.jar')
    web = RUN / 'assets/web'
    if not (web / 'index.html').is_file():
        raise SystemExit('Build the Web resources first.')
    with zipfile.ZipFile(archive, 'a', compression=zipfile.ZIP_DEFLATED) as z:
        z.write(dex / 'classes.dex', 'classes.dex')
        for f in sorted(web.rglob('*')):
            if f.is_symlink() or f.suffix in {'.pem', '.map', '.key', '.jks'} or f.name.startswith('.env'):
                raise ValueError('Unexpected asset: ' + str(f))
            if f.is_file():
                z.write(f, 'assets/web/' + f.relative_to(web).as_posix())
    aligned = tmp / 'aligned.apk'
    run(TOOLS / ('zipalign' + BIN), '-f', '4', archive, aligned)
    out = ROOT / 'build' / ('AgencyOS-usb.apk' if usb else 'AgencyOS-preview.apk')
    out.parent.mkdir(exist_ok=True)
    sign(aligned, tmp / 'signed.apk')
    run(TOOLS / ('zipalign' + BIN), '-c', '4', tmp / 'signed.apk')
    (tmp / 'signed.apk').replace(out)
    print(out)


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--skip-web', action='store_true')
    parser.add_argument('--usb', action='store_true', help='also build the isolated USB variant')
    args = parser.parse_args()
    RUN.mkdir(exist_ok=True)
    if not args.skip_web:
        run('node', 'scripts/bundle.mjs', env={k:v for k,v in os.environ.items() if k != 'AGENCYOS_BUNDLE_OUT'})
    for usb in ([False, True] if args.usb else [False]):
        with tempfile.TemporaryDirectory(dir=RUN) as tmp:
            assemble(Path(tmp), usb)
