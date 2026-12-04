# Optional ENAVERSE offline research worker (L14)
No account, network service, trading execution or Android dependency at runtime. Requires JDK 17+ and Gradle 8.9 for build; pinned org.json/JUnit versions match the Android project. No Python scientific stack is required for this first shared-code stage. From repository root:
```
gradle -p research-pc test installDist
```
Linux: `research-pc/build/install/enaverse-research-pc/bin/enaverse-research-pc validate dataset-<sha>.end`
Windows: `research-pc\build\install\enaverse-research-pc\bin\enaverse-research-pc.bat validate dataset-<sha>.end` (quote actual path).
Other commands: `replay FILE ORIGIN_MS` (exact UTC minute, TRAIN/VALIDATION only), `train FILE` (fixed matured TRAIN fit, unsigned research artifact), `evaluate FILE` (fixed Ridge train and validation, never TEST). stdout JSON; error exit 2. Dataset exported from Android Research -> saved dataset -> Export .end. User-controlled local file only. No raw archives shipped or uploaded. Keep data local: redistribution rights unverified.
The worker uses the same allowlisted Java sources as Android, not a second approximation. SHA-256 is integrity, not authenticity. Evaluation is exploratory, uncalibrated, not independent OOS. Build-time source SHA in output (UNKNOWN for unpinned local builds); no model import/activation, no signed package, no capture/extra feed or remote device access. Native ARM/Android cross-runtime numeric parity and real dataset evidence remain unverified. Do not use any output as a validated forecast.
