#!/usr/bin/env python3
"""Install signing inputs from GitHub secrets in a disposable macOS keychain."""
import argparse
import base64
import json
import os
from pathlib import Path
import plistlib
import re
import secrets
import shlex
import shutil
import subprocess


def command(args, binary=False):
    process = subprocess.run(list(map(str, args)), capture_output=True)
    if process.returncode:
        # Never include commands or certificate passwords in an exception.
        raise RuntimeError('Operazione di firma non riuscita. Controllare certificato, password, profilo e Team ID.')
    return process.stdout if binary else process.stdout.decode('utf-8', errors='replace')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('action', choices=['install', 'cleanup'])
    parser.add_argument('--bundle-id')
    parser.add_argument('--team-id')
    parser.add_argument('--method', choices=['app-store-connect', 'release-testing', 'debugging'])
    args = parser.parse_args()
    base = Path(os.environ.get('RUNNER_TEMP', '/tmp')) / 'maop3-signing'
    state_path = base / 'state.json'
    if args.action == 'cleanup':
        if state_path.exists():
            state = json.loads(state_path.read_text())
            for profile in state.get('profiles', []):
                Path(profile).unlink(missing_ok=True)
            if state.get('keychain'):
                subprocess.run(['security', 'delete-keychain', state['keychain']], capture_output=True)
            if state.get('previous'):
                subprocess.run(['security', 'list-keychains', '-d', 'user', '-s', *state['previous']], capture_output=True)
        shutil.rmtree(base, ignore_errors=True)
        return
    required = ['MAOP3_APPLE_CERTIFICATE_B64', 'MAOP3_APPLE_CERTIFICATE_PASSWORD', 'MAOP3_APPLE_PROFILE_B64']
    if any(not os.environ.get(name) for name in required):
        raise SystemExit('Mancano i tre secret Apple. Per compilare senza firma scegliere simulator o unsigned-device.')
    if not args.bundle_id or not args.team_id or not args.method:
        raise SystemExit('Specificare bundle ID, Team ID e metodo di esportazione.')
    base.mkdir(parents=True, exist_ok=True)
    base.chmod(0o700)
    certificate, profile = base / 'certificate.p12', base / 'profile.mobileprovision'
    for variable, destination in [('MAOP3_APPLE_CERTIFICATE_B64', certificate), ('MAOP3_APPLE_PROFILE_B64', profile)]:
        destination.write_bytes(base64.b64decode(''.join(os.environ[variable].split()), validate=True))
        destination.chmod(0o600)
    decoded = plistlib.loads(command(['security', 'cms', '-D', '-i', profile], binary=True))
    uuid = decoded['UUID']
    if not re.fullmatch(r'[A-Fa-f0-9-]{36}', uuid):
        raise SystemExit('UUID del profilo non valido.')
    teams = decoded.get('TeamIdentifier', [])
    app_identifier = decoded.get('Entitlements', {}).get('application-identifier', '')
    prefixes = decoded.get('ApplicationIdentifierPrefix', teams)
    app_matches = any(app_identifier == prefix + '.' + args.bundle_id for prefix in prefixes)
    if args.team_id not in teams or not app_matches:
        raise SystemExit('Il profilo non corrisponde al Team ID e al Bundle ID indicati. Usare un App ID esplicito.')
    development = bool(decoded.get('Entitlements', {}).get('get-task-allow', False))
    expected = 'debugging' if development else 'release-testing' if decoded.get('ProvisionedDevices') else 'app-store-connect'
    if args.method != expected:
        raise SystemExit('Tipo di profilo non coerente: per questo profilo scegliere ' + expected)
    keychain = base / 'signing.keychain-db'
    previous = shlex.split(command(['security', 'list-keychains', '-d', 'user']))
    state = {'profiles': [], 'keychain': str(keychain), 'previous': previous}
    state_path.write_text(json.dumps(state)); state_path.chmod(0o600)
    password = secrets.token_urlsafe(32)
    command(['security', 'create-keychain', '-p', password, keychain])
    command(['security', 'set-keychain-settings', '-lut', '21600', keychain])
    command(['security', 'unlock-keychain', '-p', password, keychain])
    command(['security', 'import', certificate, '-k', keychain,
             '-P', os.environ['MAOP3_APPLE_CERTIFICATE_PASSWORD'], '-T', '/usr/bin/codesign', '-T', '/usr/bin/security'])
    command(['security', 'set-key-partition-list', '-S', 'apple-tool:,apple:', '-s', '-k', password, keychain])
    command(['security', 'list-keychains', '-d', 'user', '-s', keychain, *previous])
    identity_output = command(['security', 'find-identity', '-v', '-p', 'codesigning', keychain])
    identities = re.findall(r'\b([A-F0-9]{40})\s+"([^"]+)"', identity_output)
    expected_prefix = 'Apple Development' if development else 'Apple Distribution'
    identities = [pair for pair in identities if pair[1].startswith(expected_prefix)]
    if len(identities) != 1:
        raise SystemExit('Il file P12 deve contenere una sola identità di firma valida del tipo corretto.')
    identity = identities[0][0]
    for directory in [Path.home() / 'Library/MobileDevice/Provisioning Profiles',
                      Path.home() / 'Library/Developer/Xcode/UserData/Provisioning Profiles']:
        directory.mkdir(parents=True, exist_ok=True)
        destination = directory / (uuid + '.mobileprovision')
        shutil.copyfile(profile, destination)
        state['profiles'].append(str(destination))
    state_path.write_text(json.dumps(state))
    with open(os.environ['GITHUB_ENV'], 'a', encoding='utf-8') as env:
        env.write('MAOP3_PROFILE_UUID=' + uuid + '\nMAOP3_SIGNING_IDENTITY=' + identity + '\n')
    print('Firma Apple configurata nel runner temporaneo.')


if __name__ == '__main__':
    main()
