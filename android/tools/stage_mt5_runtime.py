"""Package the independently built runtime with the preview. No compiler or Windows installer is included."""
import hashlib, json, shutil, subprocess, sys, os
from pathlib import Path

sdk=Path(os.environ['ANDROID_HOME'])/'build-tools/35.0.0'
apk=Path('runtime-artifact/app-debug.apk')
report=Path('mt5-compiler-report')
assets=Path('android/app/src/main/assets/mt5')
info=json.loads((report/'installer.json').read_text(encoding='utf-8-sig'))
assert info['source_sha']==os.environ['GITHUB_SHA'] and 'MetaQuotes' in info['publisher']
assert len(bytes.fromhex(info['sha256']))==32
assert json.loads((report/'result.json').read_text(encoding='utf-8-sig'))['configurations']==3
sender=report/'EnaverseQuotes-portable.ex5'
assert 0<sender.stat().st_size<=262144
shutil.copy(sender,assets/'EnaverseQuotes.ex5')
(assets/'setup.digest').write_bytes(bytes.fromhex(info['sha256']))
target=assets/'terminal.apk'
subprocess.run([sdk/'apksigner','sign','--ks',Path.home()/'.android/debug.keystore','--ks-key-alias','androiddebugkey',
                '--ks-pass','pass:android','--key-pass','pass:android','--v4-signing-enabled','false','--out',target,apk],check=True)
cert=subprocess.check_output([sdk/'apksigner','verify','--print-certs',target]).decode()
assert 'a3fdf35281cc5b99a90f2188b178c5888754e263f3f1f9d96afaf9f0f94e5e2e' in cert
badging=subprocess.check_output([sdk/'aapt','dump','badging',target]).decode()
assert "package: name='com.ena.mt5x' versionCode='70037'" in badging
assert "targetSdkVersion:'28'" in badging and "native-code: 'arm64-v8a'" in badging
assert 'EXTERNAL_STORAGE' not in badging and 'application-debuggable' not in badging
print('Verified optional terminal host',hashlib.sha256(target.read_bytes()).hexdigest())
