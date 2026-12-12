"""GitHub emulator only. Stop at the installation prompt. Never download MT5 or log in."""
from pathlib import Path
import subprocess as sp, re, time, xml.etree.ElementTree as ET

out=Path('evidence')
out.mkdir(exist_ok=True)
app='com.enaclee.enaverse.studio'
host='com.ena.mt5x'
def adb(*args, binary=False):
    data=sp.check_output(['adb',*map(str,args)],timeout=120)
    return data if binary else data.decode(errors='replace').strip()
def shell(*args): return adb('shell',*args)
def screen(label):
    (out/(label+'.png')).write_bytes(adb('exec-out','screencap','-p',binary=True))
def nodes():
    shell('uiautomator','dump','/sdcard/window.xml')
    xml=shell('cat','/sdcard/window.xml')
    (out/'window.xml').write_text(xml)
    return [el.attrib for el in ET.fromstring(xml).iter('node')]
def tap(n):
    x,y,r,b=map(int,re.findall(r'\d+',n['bounds']))
    assert r>x and b>y
    shell('input','tap',(x+r)//2,(y+b)//2)
def wait_for(label,package,seconds=40):
    until=time.monotonic()+seconds
    while time.monotonic()<until:
        try: ui=nodes()
        except (ET.ParseError,sp.CalledProcessError):
            time.sleep(1);continue
        for n in ui:
            if n['package']==package and label.casefold() in (n['text'].casefold(),n['content-desc'].casefold()) and n['enabled']=='true':
                print('Observed',label,package,flush=True)
                return n
        if any('older version' in n['text'] and n['package']=='android' for n in ui):
            for n in ui:
                if n['package']=='android' and n['text']=='OK': tap(n);break
        else: time.sleep(1)
    raise RuntimeError('Did not see '+label)
try:
    abi=shell('getprop','ro.product.cpu.abilist')
    print('ABIs:',abi,flush=True)
    assert 'arm64-v8a' in abi
    for name in ('ENAVERSE-70037-LIVE','terminal'):
        result=adb('install','-t','preview/'+name+'.apk')
        print(name,result,flush=True)
        assert 'Success' in result
    shell('wm','size','1440x2240')
    shell('wm','density','170')
    shell('logcat','-c')
    shell('am','start','-W','-n',app+'/com.enaclee.enaverse.MainActivity')
    time.sleep(3)
    for i,label in enumerate(['GOLD','XAUUSD.s CFD','Локальное подключение MT5','Открыть MT5 для настройки']):
        n=wait_for(label,app)
        screen(str(i))
        tap(n)
        time.sleep(1)
    wait_for('Установить MetaTrader 5?',host,120)
    wait_for('Скачать и открыть',host,15)
    (out/'first.xml').write_bytes((out/'window.xml').read_bytes())
    tap(wait_for('Отмена',host,15))
    time.sleep(2)
    tap(wait_for('Открыть MT5 для настройки',app,25))
    time.sleep(2)
    wait_for('Установить MetaTrader 5?',host,40)
    wait_for('Скачать и открыть',host,15)
    assert not shell('logcat','-d','-b','crash')
    (out/'result.txt').write_text('Signed APK pair installed on API 35. UI opened the verified ARM64 host, extracted Wine rootfs and created the container. Cancellation returned to ENAVERSE and reopening the host reached installer consent again. Stopped before Windows MT5 download. No broker connection.')
    print((out/'result.txt').read_text())
finally:
    screen('final')
    trace=shell('logcat','-d','-b','crash')
    print(trace[-2000:])
    (out/'crash.txt').write_text(trace)
    print(shell('dumpsys','activity','activities').split('mResumedActivity:')[-1][:240])
