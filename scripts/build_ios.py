#!/usr/bin/env python3
"""Compile on a Mac (including a GitHub macOS runner); Windows starts this remotely."""
import argparse
import json
import os
from pathlib import Path
import platform
import plistlib
import re
import subprocess

ROOT = Path(__file__).resolve().parents[1]


def xcode_environment():
    env = dict(os.environ)
    if env.get('DEVELOPER_DIR'):
        return env
    installed = []
    for app in Path('/Applications').glob('Xcode*.app'):
        try:
            info = plistlib.loads((app / 'Contents/Info.plist').read_bytes())
            version = info.get('CFBundleShortVersionString', '')
            parts = tuple(map(int, re.findall(r'\d+', version)))
            if parts and parts[0] >= 26 and 'beta' not in app.name.lower():
                installed.append((parts, app))
        except (OSError, ValueError):
            continue
    if installed:
        env['DEVELOPER_DIR'] = str(max(installed, key=lambda x: x[0])[1] / 'Contents/Developer')
    return env


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--mode', choices=['simulator', 'unsigned-device', 'ipa'], default='simulator')
    parser.add_argument('--bundle-id')
    parser.add_argument('--build-number', type=int)
    parser.add_argument('--team-id', default=os.environ.get('MAOP3_TEAM_ID', ''))
    parser.add_argument('--profile', default=os.environ.get('MAOP3_PROFILE_UUID', ''))
    parser.add_argument('--identity', default=os.environ.get('MAOP3_SIGNING_IDENTITY', 'Apple Distribution'))
    parser.add_argument('--export-method', choices=['app-store-connect', 'release-testing', 'debugging'], default='app-store-connect')
    args = parser.parse_args()
    if platform.system() != 'Darwin':
        raise SystemExit('La compilazione iOS richiede macOS con Xcode 26+. Da Windows usare scripts/build_ios_from_windows.ps1 oppure GitHub Actions.')
    config = json.loads((ROOT / 'version.json').read_text())
    bundle = args.bundle_id or config['ios_bundle_id']
    if not re.fullmatch(r'[A-Za-z][A-Za-z0-9-]*(?:\.[A-Za-z][A-Za-z0-9-]*){2,}', bundle):
        raise SystemExit('Bundle ID non valido.')
    if args.mode == 'ipa' and (not re.fullmatch(r'[A-Z0-9]{10}', args.team_id) or not args.profile):
        raise SystemExit('Per una IPA firmata servono Team ID Apple e provisioning profile già installato.')
    out = ROOT / 'dist/ios'; out.mkdir(parents=True, exist_ok=True)
    env = xcode_environment()
    def run(command):
        subprocess.run(list(map(str, command)), env=env, check=True)
    run(['python3', ROOT / 'scripts/generate_xcode_project.py'])
    run(['xcodebuild', '-version'])
    common = ['xcodebuild', '-project', ROOT / 'ios/MaoP3.xcodeproj', '-scheme', 'MaoP3', '-configuration', 'Release',
              'PRODUCT_BUNDLE_IDENTIFIER=' + bundle, 'CURRENT_PROJECT_VERSION=' + str(args.build_number or config['ios_build_number']),
              'MARKETING_VERSION=' + config['version']]
    if args.mode != 'ipa':
        simulator = args.mode == 'simulator'
        run([*common, '-sdk', 'iphonesimulator' if simulator else 'iphoneos',
             '-destination', 'generic/platform=iOS Simulator' if simulator else 'generic/platform=iOS',
             '-derivedDataPath', out / 'DerivedData', 'CODE_SIGNING_ALLOWED=NO', 'build'])
        product = out / ('DerivedData/Build/Products/Release-iphonesimulator/MaoP3.app' if simulator else 'DerivedData/Build/Products/Release-iphoneos/MaoP3.app')
        archive = out / ('MaoP3_Simulator.zip' if simulator else 'MaoP3_Device_Unsigned.zip')
        run(['ditto', '-c', '-k', '--sequesterRsrc', '--keepParent', product, archive])
        print('Build non installabile su iPhone: ' + str(archive))
        return
    archive = out / 'MaoP3.xcarchive'
    run([*common, '-sdk', 'iphoneos', '-destination', 'generic/platform=iOS', '-archivePath', archive,
         'DEVELOPMENT_TEAM=' + args.team_id, 'CODE_SIGN_STYLE=Manual', 'CODE_SIGN_IDENTITY=' + args.identity,
         'PROVISIONING_PROFILE_SPECIFIER=' + args.profile, 'archive'])
    options = {'method': args.export_method, 'teamID': args.team_id, 'signingStyle': 'manual',
               'signingCertificate': args.identity, 'provisioningProfiles': {bundle: args.profile},
               'destination': 'export', 'manageAppVersionAndBuildNumber': False}
    export = out / 'ExportOptions.plist'; export.write_bytes(plistlib.dumps(options))
    run(['xcodebuild', '-exportArchive', '-archivePath', archive, '-exportPath', out / 'Export', '-exportOptionsPlist', export])
    print('IPA firmata: ' + str(out / 'Export/MaoP3.ipa'))


if __name__ == '__main__':
    main()
