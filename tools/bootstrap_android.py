"""Install build tools inside .tools; official archives only, with published checksums."""
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import urllib.request
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[1]
TOOLS = ROOT / '.tools'
DOWNLOADS = TOOLS / 'downloads'
DOWNLOADS.mkdir(parents=True, exist_ok=True)


def get(url):
    request = urllib.request.Request(url, headers={'User-Agent': 'SpeedVolume-build/1.0'})
    with urllib.request.urlopen(request, timeout=90) as response:
        return response.read()


def archive(url, name, checksum, algorithm='sha256'):
    path = DOWNLOADS / name
    if not path.exists():
        print('Downloading ' + name, flush=True)
        request = urllib.request.Request(url, headers={'User-Agent': 'SpeedVolume-build/1.0'})
        with urllib.request.urlopen(request, timeout=180) as response, path.open('wb') as output:
            shutil.copyfileobj(response, output)
    digest = hashlib.new(algorithm, path.read_bytes()).hexdigest()
    if digest.lower() != checksum.strip().lower():
        raise RuntimeError(f'Checksum mismatch for {path}; remove this archive and try again')
    return path


if not (TOOLS / 'jdk' / 'bin' / 'java.exe').exists():
    assets = json.loads(get('https://api.adoptium.net/v3/assets/latest/17/hotspot'
                            '?architecture=x64&heap_size=normal&image_type=jdk&jvm_impl=hotspot&os=windows'))
    package = assets[0]['binary']['package']
    downloaded = archive(package['link'], package['name'], package['checksum'])
    destination = TOOLS / 'jdk-extract'
    with zipfile.ZipFile(downloaded) as source:
        source.extractall(destination)
    next(destination.iterdir()).rename(TOOLS / 'jdk')
    destination.rmdir()

if not (TOOLS / 'gradle-8.13' / 'bin' / 'gradle.bat').exists():
    base = 'https://services.gradle.org/distributions/gradle-8.13-bin.zip'
    downloaded = archive(base, 'gradle-8.13-bin.zip', get(base + '.sha256').decode())
    with zipfile.ZipFile(downloaded) as source:
        source.extractall(TOOLS)

sdk = TOOLS / 'android-sdk'
manager = sdk / 'cmdline-tools' / '12.0' / 'bin' / 'sdkmanager.bat'
if not manager.exists():
    repository = ET.fromstring(get('https://dl.google.com/android/repository/repository2-1.xml'))
    package = next(item for item in repository.iter('remotePackage')
                   if item.attrib.get('path') == 'cmdline-tools;12.0')
    item = next(item for item in package.findall('./archives/archive')
                if item.findtext('host-os') == 'windows')
    complete = item.find('complete')
    checksum = complete.find('checksum')
    downloaded = archive('https://dl.google.com/android/repository/' + complete.findtext('url'),
                         'commandline-tools-12.zip', checksum.text, checksum.attrib.get('type', 'sha1'))
    destination = TOOLS / 'sdk-extract'
    with zipfile.ZipFile(downloaded) as source:
        source.extractall(destination)
    manager.parent.parent.parent.mkdir(parents=True, exist_ok=True)
    (destination / 'cmdline-tools').rename(manager.parent.parent)
    destination.rmdir()

environment = os.environ.copy()
environment['JAVA_HOME'] = str(TOOLS / 'jdk')
environment['ANDROID_HOME'] = str(sdk)
environment['ANDROID_USER_HOME'] = str(TOOLS / 'android-home')
environment['GRADLE_USER_HOME'] = str(TOOLS / 'gradle-home')
environment['PATH'] = str(TOOLS / 'jdk' / 'bin') + os.pathsep + environment['PATH']
if not (sdk / 'platforms' / 'android-36' / 'android.jar').exists() or not (sdk / 'build-tools' / '35.0.0' / 'aapt2.exe').exists():
    print('Installing Android SDK 36 and build tools 35.0.0', flush=True)
    subprocess.run([str(manager), '--sdk_root=' + str(sdk), 'platforms;android-36', 'build-tools;35.0.0'],
                   input='y\n' * 100, text=True, env=environment, check=True)

(ROOT / 'local.properties').write_text('sdk.dir=' + sdk.as_posix().replace(':', '\\:') + '\n',
                                     encoding='utf-8', newline='\n')
print('Local Android build tools ready.', flush=True)

