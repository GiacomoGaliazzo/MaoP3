#!/usr/bin/env python3
"""Reject private material before a public source archive or push."""
from pathlib import Path
import re
import subprocess

ROOT = Path(__file__).resolve().parents[1]
files = subprocess.check_output(['git', '-C', str(ROOT), 'ls-files', '-z']).decode().split('\0')
for name in filter(None, files):
    path = Path(name)
    if any(part in ('.private-signing', 'signing', 'github-auth') for part in path.parts):
        raise SystemExit('File privato tracciato: ' + name)
    if path.suffix.lower() in {'.p12', '.pfx', '.p8', '.jks', '.keystore', '.key', '.pem', '.csr', '.cer', '.mobileprovision', '.provisionprofile'}:
        raise SystemExit('Materiale di firma tracciato: ' + name)
    if path.name in {'credentials.json', '.env', 'hosts.yml'}:
        raise SystemExit('Credenziali tracciate: ' + name)
    if path.suffix.lower() in {'.md', '.py', '.swift', '.json', '.yml', '.yaml', '.xml', '.txt', '.ps1'}:
        content = (ROOT / name).read_text(encoding='utf-8', errors='replace')
        token_patterns = [r'gh[pousr]_[A-Za-z0-9]{30,}', r'github_pat_[A-Za-z0-9_]{40,}']
        if any(re.search(pattern, content) for pattern in token_patterns):
            raise SystemExit('Possibile token tracciato: ' + name)
        if re.search(r'-----BEGIN (?:RSA |EC |ENCRYPTED )?PRIVATE KEY-----\s+[A-Za-z0-9+/=\s]{100,}', content):
            raise SystemExit('Possibile chiave privata tracciata: ' + name)
print('Sorgenti pubblici: nessuna chiave o credenziale rilevata nei file tracciati.')
