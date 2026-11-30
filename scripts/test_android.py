#!/usr/bin/env python3
from pathlib import Path
import shutil
import subprocess
import os

root = Path(__file__).resolve().parents[1]
build = root / 'android/build/core-tests'
build.mkdir(parents=True, exist_ok=True)
java_home = os.environ.get('JAVA_HOME')
suffix = '.exe' if os.name == 'nt' else ''
java = str(Path(java_home) / 'bin' / ('java' + suffix)) if java_home else shutil.which('java')
if not java:
    raise SystemExit('Installare un JDK 21.')
files = [root / 'android/app/src/main/java/it/paolo/mp3semplice/QueueOrder.java', root / 'android/tests/QueueOrderTest.java']
subprocess.run([java, '--module', 'jdk.compiler/com.sun.tools.javac.Main', '-d', str(build), *map(str, files)], check=True)
subprocess.run([java, '-cp', str(build), 'it.paolo.mp3semplice.QueueOrderTest'], check=True)
