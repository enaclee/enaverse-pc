"""Static source boundary; supplements (does not replace) Android/socket/MQL5 tests."""
from pathlib import Path
import os, re, subprocess
root=Path(__file__).resolve().parents[2]
base=os.environ.get('MT5_BASE') or 'HEAD'
for folder in ('android/app/src/main/java/com/enaclee/enaverse/core',
               'android/app/src/main/java/com/enaclee/enaverse/data',
               'android/app/src/main/cpp'):
    changed=subprocess.check_output(['git','diff',base,'--',folder],cwd=root).decode()
    assert not changed, 'Existing calculation/storage/native sources changed: '+folder
src=root/'android/app/src/main/java/com/enaclee/enaverse/cfd'
for f in src.glob('*.java'):
    text=f.read_text()
    assert not re.search(r'import com\.enaclee\.enaverse\.(core|data)\.',text), f
    assert not re.search(r'\b(Engine|Store|BybitFeed|AutoScalp|ProcessBuilder)\s*\(',text), f
sender=(root/'android/app/src/main/assets/mt5/EnaverseQuotes.mq5').read_text()
assert not re.search(r'\b(OrderSend|OrderSendAsync|WebRequest|SendFTP|SendMail)\s*\(|#import|#include|ACCOUNT_LOGIN|ACCOUNT_BALANCE',sender)
assert 'SocketConnect(connection,"127.0.0.1",PhonePort,500)' in sender
assert set(re.findall(r'@[A-Z]+@',sender))=={'@TOKEN@','@PORT@','@SERVER@','@DEMO@'}
manifest=(root/'android/app/src/main/AndroidManifest.xml').read_text()
assert 'android:usesCleartextTraffic="false"' in manifest
assert "targetSdk 35" in (root/'android/app/build.gradle').read_text()
assert '"127.0.0.1"' in (src/'Mt5Bridge.java').read_text()
runtime=root/'android/mt5-runtime'
entry=(runtime/'EnaverseTerminalActivity.java').read_text()
assert 'AllowLiveTrading=0' in entry and 'AllowDllImport=0' in entry
assert 'getCallingPackage()' in entry and 'checkSignatures' in entry
assert 'MessageDigest.isEqual(installerHash,hash.digest())' in entry
assert 'EXTERNAL_STORAGE' not in (runtime/'AndroidManifest.xml').read_text()
assert 'System.currentTimeMillis()' not in (src/'CfdStudy.java').read_text()
print(f'MT5 isolation from {base} checked. Quote-only sender, API 35 host application.')
print('Static checks do not verify terminal startup, broker connectivity or predictive skill.')
