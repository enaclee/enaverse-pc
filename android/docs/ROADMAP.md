# Master plan — layer tracker
Canonical development branch: android-v7-native-agents, baseline 45151aac99a76c56fc44e2788592510cdec88d21. Product scope is native Android only. No PC/desktop client, worker, web UI or PC runtime is maintained; retired legacy PC files are excluded from the active Android branch.
| Layer | Scope | State |
|---|---|---|
| L00 | Baseline / provenance | DEVICE_VERIFIED — run 59, no physical ARM claim |
| L01 | Feed reliability | IN_PROGRESS — L01.1–4 offline verified (run 63); physical live trace pending |
| L02 | Data lineage / storage | DEVICE_VERIFIED — run 69; cross-install memory restore limitation remains |
| L03 | Capture / replay | DEVICE_VERIFIED — run 75; real live/physical parity pending |
| L04 | Shared features | DEVICE_VERIFIED — run 78; physical/live parity pending |
| L05 | Regime detection | DEVICE_VERIFIED — run 78; real-data predictive evidence pending |
| L06 | Independent validation | ENGINEERING_CHECKPOINT — runs 79–105 verified; report consistency and capacity candidate; scientific acceptance OPEN; L07 research-only allowed, promotion blocked |
| L07 | Model library | IN_PROGRESS — L07.1 verified CI 110; L07.2 verified CI 113; L07.3 verified CI 116; L07.4–8 integrated research and typed artifact candidate; evidence/source gates open; no live promotion |
| L08 | Calibration | ENGINEERING_CI_126_PASSED — independent evidence/live integration gates remain open |
| L09 | Hypotheses | ENGINEERING_CI_132_PASSED — independent empirical evidence pending |
| L10 | Adaptive lifecycle | IN_PROGRESS — frozen candidate, later-window OOS, actual shadow, drift, research reference candidate |
| L11 | Agents / performance | ENGINEERING_CI_141_PASSED — full physical profiling and writer split deferred |
| L12 | Product workspaces | IN_PROGRESS — workspaces, audited history and research index candidate |
| L13 | Cancelled by owner — no built-in assistant | CANCELLED |
| L14 | Local Android research / sources | IN_PROGRESS — desktop canceled |
| L15 | Release / evidence | IN_PROGRESS — security and metadata candidate |
Gates: preserve old data; no dependent live model on unresolved P0; no trade execution; no fabricated data. CI is not evidence of market skill. Each phase requires negative tests, actual callers, reproducible artifact and state update.
