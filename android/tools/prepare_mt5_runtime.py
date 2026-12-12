"""Build the isolated ARM64 terminal from a clean, pinned Winlator checkout (CI only)."""
import io, shutil, subprocess, sys, tarfile
from pathlib import Path

pin = 'd8a1a25084afa1530e76cf2739b8aa730624b7f3'
upstream, dest = map(Path, sys.argv[1:])
def git(*args):
    return subprocess.check_output(['git', *args], cwd=upstream).decode().strip()
assert git('rev-parse','HEAD') == pin and not git('status','--porcelain')
assert not dest.exists()
shutil.copytree(upstream, dest, ignore=shutil.ignore_patterns('.git'))
main = dest/'app/src/main'
assets = main/'assets'
java = main/'java/com/winlator'
overlay = Path(__file__).resolve().parents[1]/'mt5-runtime'
def change(path, before, after):
    s=path.read_text()
    assert s.count(before)==1, (path, before, s.count(before))
    path.write_text(s.replace(before,after))

# Keep the Java/JNI namespace. ELF PT_INTERP and linker search paths have fixed sizes.
old, new = b'/data/data/com.winlator', b'/data/data/com.ena.mt5x'
assert len(old)==len(new)
def relocate(path):
    original=subprocess.check_output(['zstd','-dc',path])
    if old not in original: return 0
    count=original.count(old)
    with tarfile.open(fileobj=io.BytesIO(original), mode='r:') as tar:
        entries=tar.getmembers()
        assert not original[tar.offset:].strip(b'\0')
    updated=bytearray(original.replace(old,new))
    del original
    for item in entries:
        if old.decode() in item.linkname:
            assert item.issym() and item.offset_data-item.offset==512
            start=item.offset
            updated[start+148:start+156]=b' '*8
            updated[start+148:start+156]=b'%06o\0 ' % sum(updated[start:start+512])
    with tarfile.open(fileobj=io.BytesIO(updated),mode='r:') as tar:
        assert [(m.name,m.size,m.linkname) for m in tar]==[
            (m.name,m.size,m.linkname.replace(old.decode(),new.decode())) for m in entries]
    assert old not in updated
    subprocess.run(['zstd','-T2','-8','-q','-f','-o',path],input=updated,check=True)
    print(path.name,count,'paths,',len(entries),'verified members')
    return count

# One WineD3D profile with Wine's own DLLs. No gaming wrapper or optional Windows DLL packs.
shutil.rmtree(assets/'dxwrapper')
for f in (assets/'wincomponents').glob('*.tzst'): f.unlink()
# MT5 uses WineD3D and Gladio (OpenGL ES). Avoid starting a second Vulkan renderer.
for f in (assets/'graphics_driver').glob('*.tzst'):
    if not f.name.startswith('gladio-'): f.unlink()
assert sum(relocate(f) for f in sorted(assets.rglob('*.tzst'))) == 453
cpp=main/'cpp'
for target in ('virglrenderer','vortekrenderer'):
    change(cpp/'CMakeLists.txt','add_subdirectory('+target+')','')
native_edits={
    'winlator/include/time_utils.h': '#include <time.h>',
    'winlator/include/string_utils.h': '#include <string.h>\n#include <stdlib.h>',
    'gladiorenderer/include/stb_dxt.h': '#include <string.h>',
}
for rel,headers in native_edits.items():
    f=cpp/rel
    f.write_text(headers+'\n'+f.read_text())
# ArrayMap accepts both borrowed read-only keys and owned strings. Only the
# explicit freeKeys paths deallocate them, no caller mutates a stored key.
change(cpp/'winlator/include/string_utils.h','strwrd_replace(char* search,','strwrd_replace(const char* search,')
change(cpp/'winlator/include/string_utils.h','strwrd(char* haystack, char* needle,','strwrd(char* haystack, const char* needle,')
change(cpp/'winlator/include/arrays.h','    char* key;','    const char* key;')
change(cpp/'winlator/src/arrays.c','free(arrayMap->entries[i].key);','free((void*)arrayMap->entries[i].key);')
change(cpp/'gladiorenderer/src/shader_converter.c','MEMFREE(shaderCode->definedMacros.entries[index].key);',
       'free((void*)shaderCode->definedMacros.entries[index].key); shaderCode->definedMacros.entries[index].key = NULL;')
for rel in [*native_edits,'CMakeLists.txt','winlator/include/arrays.h','winlator/src/arrays.c','gladiorenderer/src/shader_converter.c']:
    f=cpp/rel
    prefix='# ' if rel.endswith('.txt') else '// '
    f.write_text(prefix+'Modified 2026-12-12 for ENAVERSE MT5. See ENAVERSE-NOTICE.txt\n'+f.read_text())
    assert f.read_text().splitlines()[0].endswith('ENAVERSE-NOTICE.txt')
change(cpp/'CMakeLists.txt','cmake_minimum_required(VERSION 3.22.1)', 'cmake_minimum_required(VERSION 3.22.1)\nproject(EnaverseMT5)')
assert (cpp/'CMakeLists.txt').read_text().splitlines()[1].startswith('cmake_minimum_required(')
assert '#include <time.h>' in (cpp/'winlator/include/time_utils.h').read_text().splitlines()
for f in [java/'core/AppUtils.java', *main.glob('cpp/*/include/*.h')]:
    if old in f.read_bytes(): f.write_bytes(f.read_bytes().replace(old,new))
for f in main.rglob('*'):
    if f.is_file() and f.suffix in {'.java','.c','.cpp','.h','.so'}: assert old not in f.read_bytes(),f
build=dest/'build.gradle'
build.write_text(build.read_text().replace('mavenCentral()', "maven { url 'https://maven-central.storage-download.googleapis.com/maven2/' }\n        mavenCentral()"))
change(dest/'app/build.gradle',"applicationId 'com.winlator'","applicationId 'com.ena.mt5x'")
change(dest/'app/build.gradle','versionCode 34','versionCode 70037')
change(dest/'app/build.gradle','versionName "11.3"','versionName "11.3-ena.2"')
change(dest/'app/build.gradle','compileSdk 35',"""compileSdk 35
    androidResources { noCompress += ['tzst'] }""")
change(dest/'app/build.gradle','minifyEnabled true','minifyEnabled false')
change(dest/'app/build.gradle','debug {','debug {\n            debuggable false')
shutil.copy(overlay/'AndroidManifest.xml',main)
shutil.copy(overlay/'EnaverseTerminalActivity.java',java)
shutil.copy(dest/'LICENSE',assets/'Winlator-LICENSE.txt')
shutil.copy(dest/'README.md',assets/'Winlator-CREDITS.txt')
shutil.copy(overlay/'README.md',assets/'ENAVERSE-NOTICE.txt')
screen=java/'XServerDisplayActivity.java'
s=screen.read_text()
s=s[:s.index('    private void exit()')] + '''    private void exit() {
        runOnUiThread(this::finish);
    }

''' + s[s.index('    private void setupWineSystemFiles()'):]
# PiP/Android task switching must not deliberately suspend the quotes process.
s='\n'.join(line for line in s.split('\n') if not line.strip().startswith((
    'ForegroundService.', 'environment.onPause();', 'GeneralComponents.extractFile(GeneralComponents.Type.VKD3D,')))
s=s[:s.index('        if (graphicsDriver[0].equals(GraphicsDrivers.VORTEK)) {')]+s[s.index('        guestProgramLauncherComponent.setEnvVars(envVars);'):]
screen.write_text(s)
# Force the same profile when upgrading a previously created container.
change(screen,'this.graphicsDriver = GraphicsDrivers.parseIdentifiers(graphicsDriver);',
       'this.graphicsDriver = new String[]{"none", GraphicsDrivers.GLADIO};')
change(screen,'preferences.getBoolean("open_android_browser_from_wine", true)','false')
change(screen,'preferences.getBoolean("use_android_clipboard_on_wine", false)','false')
change(screen,'menu.findItem(R.id.menu_item_logs).setVisible(enableLogs);','''for (int id : new int[]{R.id.menu_item_logs, R.id.menu_item_input_controls,
                R.id.menu_item_task_manager, R.id.menu_item_screen_effect}) menu.findItem(id).setVisible(false);''')
change(screen,'if (execPath.endsWith(".lnk")) {',r'''if (execPath.endsWith("\\terminal64.exe")) execArgs = intent.getBooleanExtra("setup",false) ? " /portable" : " /portable /config:C:\\Enaverse.ini";
                if (execPath.endsWith(".lnk")) {''')
change(screen,'guestProgramLauncherComponent.setTerminationCallback((status) -> exit());','''guestProgramLauncherComponent.setTerminationCallback(status -> runOnUiThread(() -> {
            if (status != 0 && !isFinishing()) android.widget.Toast.makeText(this,
                    "Wine завершён с кодом " + status, android.widget.Toast.LENGTH_LONG).show();
            exit();
        }));''')
handler=java/'winhandler/WinHandler.java'
change(handler,'localhost = InetAddress.getLocalHost();','localhost = InetAddress.getByName("127.0.0.1");')
change(handler,'new InetSocketAddress((InetAddress)null, SERVER_PORT)','new InetSocketAddress(localhost, SERVER_PORT)')
change(java/'core/ProcessHelper.java','catch (Exception e) {}\n        return pid;',
       'catch (Exception e) { if (terminationCallback != null) terminationCallback.call(-1); }\n        return pid;')
for f in [screen,handler,java/'core/AppUtils.java',java/'core/ProcessHelper.java',*main.glob('cpp/*/include/*.h')]:
    if new in f.read_bytes() or f in (screen,handler,java/'core/ProcessHelper.java'):
        f.write_text('// Modified 2026-12-12 for ENAVERSE isolated MT5 runtime. See ENAVERSE-NOTICE.txt\n'+f.read_text())
print('Prepared ARM64 runtime',pin)
