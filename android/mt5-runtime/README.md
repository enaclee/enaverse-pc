# ENAVERSE · MT5

Experimental Android ARM64 terminal host, modified 2026-12-12 from
[Winlator 11.3](https://github.com/brunodev85/winlator-app/tree/d8a1a25084afa1530e76cf2739b8aa730624b7f3)
by BrunoSX, LGPL-2.1. The original LICENSE and third-party credits are included in the host assets.
Retain upstream notices and the licenses for Wine, Box64, Mesa and other components.
The host-specific files in this directory are distributed under LGPL-2.1.
[Source and build recipe](https://github.com/enaclee/enaverse-pc/pull/34).

The build relocates the fixed-length Android sandbox paths, supplies a restricted launcher,
a single WineD3D/Gladio profile without Vortek or VirGL renderers, no shared drives, no clipboard integration, no game wrappers or optional
Windows component packs and loopback-only WinHandler. The launcher accepts configuration
only from the matching ENAVERSE preview. The Windows installer is downloaded separately
on user request and checked against the digest from the compiler job. MT5 is not redistributed.
The APK uses a separate Android UID and targets API 28. Only the main application targets 35.
An older Android target, a native emulator and third-party executable code carry risks.
Use an isolated demo environment. Do not enter real credentials in an unverified runtime.

Rebuild using the pinned checkout and android/tools/prepare_mt5_runtime.py as in the
Android workflow, then Gradle 8.9 with JDK 17. To test a modified build sign both Android
packages with your own identical local debug key. Never replace an existing user key or storage.
