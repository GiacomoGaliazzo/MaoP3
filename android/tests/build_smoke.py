#!/usr/bin/env python3
"""Compile the separate test-only APK, signed with this project's local key."""
import sys
from pathlib import Path
import json
import os
import shutil
import zipfile
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from build_apk import ROOT, find_sdk, run, jdk_tool
SDK = find_sdk(None)
TOOLS = SDK / 'build-tools/36.0.0'
PLATFORM = SDK / 'platforms/android-36/android.jar'
JAVA = jdk_tool('java')
AAPT = TOOLS / ('aapt2.exe' if os.name == 'nt' else 'aapt2')
ZIPALIGN = TOOLS / ('zipalign.exe' if os.name == 'nt' else 'zipalign')

base = ROOT / 'build/smoke'
base.mkdir(exist_ok=True)
for sub in ('classes', 'dex'): (base / sub).mkdir(exist_ok=True)
(base / 'AndroidManifest.xml').write_text('''<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="it.paolo.mp3semplice.test" android:versionCode="1" android:versionName="1">
<uses-sdk android:minSdkVersion="29" android:targetSdkVersion="36"/>
<application android:label="MP3 Smoke Test"/>
<instrumentation android:name="it.paolo.mp3semplice.tests.SmokeInstrumentation" android:targetPackage="it.paolo.mp3semplice" android:functionalTest="true"/>
</manifest>''', encoding='utf-8')
run([AAPT, 'link', '-o', base / 'test.apk', '-I', PLATFORM, '--manifest', base / 'AndroidManifest.xml'])
run([JAVA, '--module', 'jdk.compiler/com.sun.tools.javac.Main', '-encoding', 'UTF-8', '-source', '8', '-target', '8', '-Xlint:-options',
     '-classpath', str(PLATFORM) + os.pathsep + str(ROOT / 'build/classes.jar'), '-d', base / 'classes', ROOT / 'tests/SmokeInstrumentation.java'])
with zipfile.ZipFile(base / 'classes.jar', 'w') as archive:
    for item in (base / 'classes').rglob('*.class'): archive.write(item, item.relative_to(base / 'classes'))
run([JAVA, '-cp', TOOLS / 'lib/d8.jar', 'com.android.tools.r8.D8', '--min-api', '29', '--lib', PLATFORM,
     '--classpath', ROOT / 'build/classes.jar', '--output', base / 'dex', base / 'classes.jar'])
with zipfile.ZipFile(base / 'test.apk', 'a', compression=zipfile.ZIP_DEFLATED) as archive:
    archive.write(base / 'dex/classes.dex', 'classes.dex')
run([ZIPALIGN, '-f', '4', base / 'test.apk', base / 'aligned.apk'])
credentials = json.loads((ROOT / '.private-signing/credentials.json').read_text())
run([JAVA, '-jar', TOOLS / 'lib/apksigner.jar', 'sign', '--ks', ROOT / '.private-signing/maop3.p12',
     '--ks-pass', 'env:MP3_SIGN_PASS', '--out', base / 'smoke.apk', base / 'aligned.apk'], env=dict(os.environ, MP3_SIGN_PASS=credentials['password']))
print(base / 'smoke.apk')
