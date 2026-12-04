# L06 real-data development diagnostic — 2026-12-04

Local user-supplied public-market .ena schema6 verified: 302953 records; SHA-256 footer 470247c14c24447753b3faee0cb0a2fe91701a5e06140f1330abe383ed7c9ce8. No raw file or per-market records uploaded. Coverage-only rule selected 20 instruments with >=300 eligible bars, longest common contiguous run 522 M1 (2026-12-03 18:24 through 2026-12-04 03:06 UTC, exclusive). Decision delay 30s, 60/20/20 chronological split, 2 M1 input, embargo=h, 6h outer folds, 70/30 inner selection with 60/30 minimum, fixed weights -1/0/1, paired persistence, no TEST labels. Independent Python reference; not Android execution; no blind OOS, cross-asset observations dependent, not statistical significance or proof of Forecast/CScalp.

| h (min) | scheduled | scored | persistence MAE log bps | selected MAE | skill | markets better |
|---|---:|---:|---:|---:|---:|---:|
|1|2020|2020|6.6091|6.5824|0.00404|7/20|
|2|980|980|9.7606|9.7507|0.00102|6/20|
|3|660|660|12.2262|12.2847|-0.00478|6/20|
|4|480|0|—|—|—|—|
|5|380|0|—|—|—|—|

Conclusion: no robust advantage; 4–5m insufficient training/tune. Do not promote. Raw archive is required for reproduction and is not shipped. No user account data or credentials.
