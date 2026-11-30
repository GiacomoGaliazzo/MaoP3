#!/usr/bin/env python3
"""MaoP3: portable Android build using only Python, a JDK and official SDK tools."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import secrets
import shutil
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parent
PROJECT = ROOT.parent
BASE_PACKAGE = 'it.paolo.mp3semplice'  # Kept for updates of MP3 Semplice 1.0.
ANDROID = '{http://schemas.android.com/apk/res/android}'


def run(args, **kwargs):
    subprocess.run([str(item) for item in args], check=True, **kwargs)


def jdk_tool(name):
    suffix = '.exe' if os.name == 'nt' else ''
    if os.environ.get('JAVA_HOME'):
        path = Path(os.environ['JAVA_HOME']) / 'bin' / (name + suffix)
        if path.exists():
            return str(path)
    path = shutil.which(name)
    if not path:
        raise SystemExit(f'Manca {name}. Installare un JDK 21 e impostare JAVA_HOME.')
    return path


def find_sdk(explicit):
    candidates = [explicit, os.environ.get('ANDROID_SDK_ROOT'), os.environ.get('ANDROID_HOME')]
    if os.name == 'nt' and os.environ.get('LOCALAPPDATA'):
        candidates.append(str(Path(os.environ['LOCALAPPDATA']) / 'Android' / 'Sdk'))
    candidates += [str(Path.home() / 'Library/Android/sdk'), str(Path.home() / 'Android/Sdk')]
    for value in candidates:
        if value and (Path(value) / 'platforms/android-36/android.jar').is_file():
            return Path(value).resolve()
    raise SystemExit('SDK Android non trovato. Installare Platform 36 e Build-Tools 36.0.0; impostare ANDROID_SDK_ROOT.')


def signing_config(args, keytool):
    if args.keystore:
        key = Path(args.keystore).expanduser().resolve()
        alias = args.key_alias or os.environ.get('MAOP3_KEY_ALIAS')
        password = os.environ.get(args.password_env)
        if not key.is_file() or not alias or not password:
            raise SystemExit('Per una chiave esistente servono --keystore, --key-alias e la password nella variabile indicata da --password-env.')
        return key, alias, password
    private = ROOT / '.private-signing'
    private.mkdir(exist_ok=True)
    credentials = private / 'credentials.json'
    key = private / 'maop3.p12'
    if credentials.exists() != key.exists():
        raise SystemExit('Backup firma incompleto: ripristinare sia maop3.p12 sia credentials.json. La chiave non viene sostituita automaticamente.')
    if not credentials.exists():
        config = {'alias': 'maop3', 'password': secrets.token_urlsafe(32)}
        env = dict(os.environ, MAOP3_BUILD_PASSWORD=config['password'])
        run([keytool, '-genkeypair', '-storetype', 'PKCS12', '-keystore', key,
             '-alias', config['alias'], '-storepass:env', 'MAOP3_BUILD_PASSWORD',
             '-keypass:env', 'MAOP3_BUILD_PASSWORD', '-keyalg', 'RSA', '-keysize', '3072',
             '-validity', '36500', '-dname', 'CN=MaoP3 personal build, O=MaoP3, C=IT'], env=env)
        credentials.write_text(json.dumps(config), encoding='utf-8')
        if os.name != 'nt':
            credentials.chmod(0o600); key.chmod(0o600)
    config = json.loads(credentials.read_text(encoding='utf-8'))
    return key, config['alias'], config['password']


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--sdk', help='Android SDK path')
    parser.add_argument('--application-id', help='A different ID creates an independent personal app')
    parser.add_argument('--outdir', type=Path, default=PROJECT / 'dist/android')
    parser.add_argument('--unsigned', action='store_true', help='Compile only; the result cannot be installed')
    parser.add_argument('--keystore')
    parser.add_argument('--key-alias')
    parser.add_argument('--password-env', default='MAOP3_KEYSTORE_PASSWORD')
    args = parser.parse_args()
    version = json.loads((PROJECT / 'version.json').read_text(encoding='utf-8'))
    application_id = args.application_id or version['android_application_id']
    if not re.fullmatch(r'[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z][A-Za-z0-9_]*){2,}', application_id):
        raise SystemExit('Application ID non valido; esempio: it.mionome.maop3')
    sdk = find_sdk(args.sdk)
    tools = sdk / 'build-tools/36.0.0'
    platform = sdk / 'platforms/android-36/android.jar'
    suffix = '.exe' if os.name == 'nt' else ''
    def native(name):
        path = tools / (name + suffix)
        if not path.is_file():
            raise SystemExit('Mancano i Build-Tools 36.0.0: ' + str(path))
        return path
    java = jdk_tool('java')
    build = ROOT / 'build'
    if build.exists():
        shutil.rmtree(build)
    for sub in ('generated', 'classes', 'dex'):
        (build / sub).mkdir(parents=True, exist_ok=True)
    args.outdir.mkdir(parents=True, exist_ok=True)

    ET.register_namespace('android', 'http://schemas.android.com/apk/res/android')
    tree = ET.parse(ROOT / 'app/src/main/AndroidManifest.xml')
    manifest = tree.getroot()
    manifest.set('package', application_id)
    manifest.set(ANDROID + 'versionCode', str(version['android_version_code']))
    manifest.set(ANDROID + 'versionName', version['version'])
    # Fully qualified component names let personal builds change applicationId safely.
    for tag in ('activity', 'service', 'receiver', 'provider', 'application'):
        for node in manifest.iter(tag):
            name = node.get(ANDROID + 'name')
            if name and name.startswith('.'):
                node.set(ANDROID + 'name', BASE_PACKAGE + name)
    tree.write(build / 'AndroidManifest.xml', encoding='utf-8', xml_declaration=True)
    run([native('aapt2'), 'compile', '--dir', ROOT / 'app/src/main/res', '-o', build / 'resources.zip'])
    run([native('aapt2'), 'link', '-o', build / 'resources.apk', '-I', platform,
         '--manifest', build / 'AndroidManifest.xml', '--java', build / 'generated',
         '--custom-package', BASE_PACKAGE, build / 'resources.zip'])
    sources = sorted((ROOT / 'app/src/main/java').rglob('*.java')) + sorted((build / 'generated').rglob('*.java'))
    # An argument file also supports long Windows paths and large source sets.
    arguments = ['-encoding', 'UTF-8', '-source', '8', '-target', '8', '-Xlint:-options',
                 '-classpath', str(platform), '-d', str(build / 'classes'), *map(str, sources)]
    escaped = ['"' + arg.replace('\\', '/').replace('"', '\\"') + '"' for arg in arguments]
    (build / 'javac.args').write_text('\n'.join(escaped), encoding='utf-8')
    run([java, '--module', 'jdk.compiler/com.sun.tools.javac.Main', '@' + str(build / 'javac.args')])
    with zipfile.ZipFile(build / 'classes.jar', 'w') as archive:
        for path in sorted((build / 'classes').rglob('*.class')):
            archive.write(path, path.relative_to(build / 'classes').as_posix())
    run([java, '-cp', tools / 'lib/d8.jar', 'com.android.tools.r8.D8', '--release', '--min-api', '29',
         '--lib', platform, '--output', build / 'dex', build / 'classes.jar'])
    shutil.copyfile(build / 'resources.apk', build / 'unsigned.apk')
    with zipfile.ZipFile(build / 'unsigned.apk', 'a', compression=zipfile.ZIP_DEFLATED) as archive:
        for path in sorted((build / 'dex').glob('*.dex')):
            archive.write(path, path.name)
    run([native('zipalign'), '-p', '-f', '4', build / 'unsigned.apk', build / 'aligned.apk'])
    marker = '_unsigned' if args.unsigned else ''
    apk = args.outdir / ('MaoP3_v' + version['version'] + marker + '.apk')
    if args.unsigned:
        shutil.copyfile(build / 'aligned.apk', apk)
    else:
        key, alias, password = signing_config(args, jdk_tool('keytool'))
        env = dict(os.environ, MAOP3_BUILD_PASSWORD=password)
        signer = [java, '-jar', tools / 'lib/apksigner.jar']
        run([*signer, 'sign', '--ks', key, '--ks-key-alias', alias,
             '--ks-pass', 'env:MAOP3_BUILD_PASSWORD', '--key-pass', 'env:MAOP3_BUILD_PASSWORD',
             '--v1-signing-enabled', 'false', '--v3-signing-enabled', 'true',
             '--out', apk, build / 'aligned.apk'], env=env)
        run([*signer, 'verify', '--verbose', apk])
    run([native('zipalign'), '-c', '4', apk])
    info = {'name': 'MaoP3', 'version': version['version'], 'applicationId': application_id,
            'signed': not args.unsigned, 'sizeBytes': apk.stat().st_size,
            'sha256': hashlib.sha256(apk.read_bytes()).hexdigest()}
    (args.outdir / (apk.stem + '.json')).write_text(json.dumps(info, indent=2) + '\n', encoding='utf-8')
    print('APK: ' + str(apk.resolve()))
    print('SHA-256: ' + info['sha256'])
    if args.unsigned:
        print('Build non firmata: NON installabile. Usare una build firmata per il telefono.')


if __name__ == '__main__':
    main()
