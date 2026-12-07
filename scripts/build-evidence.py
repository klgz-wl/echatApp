#!/usr/bin/env python3
"""Read identity from the APK's own metadata; never label an old APK with current HEAD."""
from pathlib import Path
import hashlib, json, os, subprocess, xml.etree.ElementTree as ET

root = Path(__file__).resolve().parent.parent
apk = root / 'app/build/outputs/apk/dev/debug/app-dev-debug.apk'
listing = json.loads((apk.parent / 'output-metadata.json').read_text())
sdk = Path(os.environ.get('ANDROID_HOME') or os.environ.get('ANDROID_SDK_ROOT') or
           next(line.split('=', 1)[1] for line in (root / 'local.properties').read_text().splitlines() if line.startswith('sdk.dir=')))
tool = sorted((sdk / 'build-tools').glob('*/aapt2'), key=lambda p: tuple(int(x) for x in p.parent.name.split('.') if x.isdigit()))[-1]
# aapt2 resolves resource-backed manifest values only through the resource table.
resources = subprocess.check_output([str(tool), 'dump', 'resources', str(apk)], text=True)
import re
identity = {}
for name in ('build_source_revision', 'build_source_dirty', 'build_timestamp_utc'):
    match = re.search(r'\bstring/' + name + r'\b[^\n]*\n\s*\([^\n]*\) "([^"\n]*)"', resources)
    assert match, f'APK missing build identity: {name}'
    identity[name] = match.group(1)
item = listing['elements'][0]
assert item['outputFile'] == apk.name, 'Listing points to another APK'
badging = subprocess.check_output([str(tool), 'dump', 'badging', str(apk)], text=True)
package = re.search(r"package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'", badging)
assert package, 'Cannot read APK package identity'
assert package.groups() == (listing['applicationId'], str(item['versionCode']), item['versionName']), 'APK/listing identity mismatch' 
evidence = dict(identity, variant=listing['variantName'], package=listing['applicationId'],
                version_name=item['versionName'], version_code=item['versionCode'],
                apk_sha256=hashlib.sha256(apk.read_bytes()).hexdigest())
out = apk.parent / 'build-evidence.json'
out.write_text(json.dumps(evidence, indent=2) + '\n')
print(json.dumps(evidence, indent=2))
