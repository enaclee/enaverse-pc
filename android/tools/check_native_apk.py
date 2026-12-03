"""Check required Android native ABIs and 16 KiB ELF load alignment without executing binaries."""
import struct,sys,zipfile
with zipfile.ZipFile(sys.argv[1]) as apk:
    for abi, machine, bits in (("arm64-v8a",183,64),("armeabi-v7a",40,32),("x86_64",62,64),("x86",3,32)):
        name=f"lib/{abi}/libenacore_native.so"
        data=apk.read(name)
        assert data[:4]==b"\x7fELF" and data[5]==1 and data[4]==(2 if bits==64 else 1),name
        assert struct.unpack_from("<H",data,18)[0]==machine,name
        phoff=struct.unpack_from("<Q" if bits==64 else "<I",data,32 if bits==64 else 28)[0]
        phsize,phnum=struct.unpack_from("<HH",data,54 if bits==64 else 42)
        loads=0
        for i in range(phnum):
            off=phoff+i*phsize
            if struct.unpack_from("<I",data,off)[0]!=1:continue
            loads+=1
            align=struct.unpack_from("<Q" if bits==64 else "<I",data,off+(48 if bits==64 else 28))[0]
            if bits==64:assert align>=16384,(name,align)
        assert loads>0,name
        print(f"{abi}: ELF architecture, PT_LOAD alignment OK")
