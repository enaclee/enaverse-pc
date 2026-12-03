# Master plan — layer tracker
Canonical development branch: android-v7-native-agents, baseline 45151aac99a76c56fc44e2788592510cdec88d21. Stable android-v7 and PC branches unchanged. Existing Android/PC implementations are distinct; legacy PC paper execution is not imported.
| Layer | Scope | State |
|---|---|---|
| L00 | Baseline / provenance | DEVICE_VERIFIED — run 59, no physical ARM claim |
| L01 | Feed reliability | IN_PROGRESS — L01.1–4 offline verified (run 63); physical live trace pending |
| L02 | Data lineage / storage | DEVICE_VERIFIED — run 69; cross-install memory restore limitation remains |
| L03 | Capture / replay | DEVICE_VERIFIED — run 75; real live/physical parity pending |
| L04 | Shared features | IN_PROGRESS — strict M1, microstructure, cross-market and shared replay candidate; final CI/physical evidence pending |
| L05 | Regime detection | IN_PROGRESS — multiscale observed baseline, causal challengers, immutable journal and bounded dataset study; CI/live validation pending |
| L06 | Independent validation | NOT_STARTED |
| L07 | Model library | NOT_STARTED |
| L08 | Calibration | NOT_STARTED |
| L09 | Hypotheses | NOT_STARTED |
| L10 | Adaptive lifecycle | NOT_STARTED |
| L11 | Agents / performance | NOT_STARTED |
| L12 | Product workspaces | NOT_STARTED |
| L13 | Assistant | NOT_STARTED |
| L14 | PC research / sources | NOT_STARTED |
| L15 | Release / evidence | NOT_STARTED |
Gates: preserve old data; no dependent live model on unresolved P0; no trade execution; no fabricated data. CI is not evidence of market skill. Each phase requires negative tests, actual callers, reproducible artifact and state update.
