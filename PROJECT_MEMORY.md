# ENAVERSE project decisions

**2026-12-04 — owner-confirmed product scope:** Android only. There will be no PC/desktop application, desktop worker, CLI product, remote compute or PC-to-phone model transport. The active repository product is the native Android APK under `android/`; legacy root PC application sources and web interface are retired from the active Android branch. Historical Git objects remain only as source history, not as a supported product.

- Application package: `com.enaclee.enaverse`; native Java 17 with the existing C++ acceleration component.
- ENAVERSE is an analytical instrument for manual decisions, not an execution bot. No trading keys, account access, automated orders or simulated positions.
- No built-in AI assistant/chat. External ChatGPT is used separately for development and review.
- Preserve ENACORE agents, research memory, hypotheses, model experiments, calibration, market history, evidence archives and validation tools.
- Main screen should communicate observed market state in plain language and prioritize chart/illustration over raw diagnostic cards. Detailed research and technical evidence stay available in secondary workspaces and user-initiated exports.
- CScalp is a research/analysis mode centered on M1. It does not place orders. A scenario that is stale or contradicted by fresh observations must be visibly invalidated; this is a display safeguard, not proof of predictive accuracy.
- Export is a user-initiated local Android ZIP with separate evidence/data folders. It is for sharing data with ChatGPT for review; it is not a routine backup/restore or a remote upload.
- No fabricated data or unsupported accuracy claims. A successful build/test does not prove real-market predictive value, physical-device performance or continuous background operation.
- Any capability inherited from the retired PC app must be reimplemented natively for Android if it is useful and feasible; otherwise it is removed. Android must have no runtime dependency on root-level PC code.
