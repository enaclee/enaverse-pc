"""CI only. Run an x86-64 loopback client through the APK's ARM64 Box64 under QEMU."""
import os, socket, subprocess, sys, tempfile, zipfile
from pathlib import Path
with tempfile.TemporaryDirectory() as work, zipfile.ZipFile(sys.argv[1]) as apk:
    d=Path(work)
    for name in ('rootfs.tzst','box64/box64-0.4.4.tzst'):
        archive=d/Path(name).name
        archive.write_bytes(apk.read('assets/'+name))
        subprocess.run(['tar','--no-same-owner','-xf',archive,'-C',work],check=True)
    lib=d/'usr/lib'
    box=d/'usr/local/bin/box64'
    assert b'/data/data/com.ena.mt5x/files/rootfs/lib/ld-linux-aarch64.so.1' in box.read_bytes()
    assert (d/'opt/wine/bin/wine').exists()
    assert 'assets/dxwrapper/dxvk-2.4.1.tzst' not in apk.namelist()
    for name in ['libwinlator.so','libgladiorenderer.so']:
        assert 'lib/arm64-v8a/'+name in apk.namelist()
    assert not any('vortek' in name or 'virgl' in name for name in apk.namelist() if name.startswith(('lib/','assets/graphics_driver/')))
    src=d/'connect.c'
    src.write_text(r'''
#include <arpa/inet.h>
#include <stdlib.h>
#include <unistd.h>
#include <string.h>
int main(int argc, char **argv){
    if (argc!=2) return 1;
    struct sockaddr_in a={.sin_family=AF_INET,.sin_port=htons(atoi(argv[1])),.sin_addr.s_addr=htonl(INADDR_LOOPBACK)};
    int s=socket(AF_INET,SOCK_STREAM,0);
    if(s<0 || connect(s,(struct sockaddr *)&a,sizeof(a))) return 2;
    char data[4];
    if(read(s,data,4)!=4 || memcmp(data,"PING",4)) return 3;
    return write(s,"PONG",4)==4 ? 0 : 4;
}''')
    subprocess.run(['gcc','-static','-O2',src,'-o',d/'client'],check=True)
    with socket.socket() as listener:
        listener.bind(('127.0.0.1',0))
        listener.listen()
        listener.settimeout(1)
        p=subprocess.Popen(['qemu-aarch64',lib/'ld-linux-aarch64.so.1','--library-path',lib,box,
                            d/'client',str(listener.getsockname()[1])],
                           env={**os.environ,'BOX64_DYNAREC':'0','BOX64_LOG':'1','HOME':work},cwd=work)
        try:
            for i in range(45):
                if p.poll() is not None: raise RuntimeError(f'Box64 stopped with {p.returncode}')
                try: conn,_=listener.accept()
                except TimeoutError: continue
                with conn:
                    conn.settimeout(5)
                    conn.sendall(b'PING')
                    assert conn.recv(4,socket.MSG_WAITALL)==b'PONG'
                assert p.wait(10)==0
                print('APK Box64 ARM64 via QEMU -> x86_64 client -> loopback PING/PONG passed. No broker or Wine login.')
                break
            else: raise TimeoutError('Client did not connect')
        finally:
            if p.poll() is None: p.kill()
            p.wait()
    # Probe the Wine loader separately. Nested emulation lacks Android's X server/JIT.
    # A missing version cannot count as Wine/MT5 success or suppress the TCP gate above.
    try:
        version=subprocess.run(['qemu-aarch64',lib/'ld-linux-aarch64.so.1','--library-path',lib,box,
                                d/'opt/wine/bin/wine','--version'],cwd=work,timeout=40,
                                env={**os.environ,'BOX64_DYNAREC':'0','BOX64_LOG':'0','HOME':work,
                                     'BOX64_LD_LIBRARY_PATH':str(d/'lib/x86_64-linux-gnu')},
                                stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,errors='replace')
        print('Wine version probe exit:',version.returncode,version.stdout[-800:])
    except subprocess.TimeoutExpired:
        print('Wine version probe timed out under QEMU. Android launch unverified.')
