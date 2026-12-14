# Where every number comes from

Every weight, threshold and reward in the engines, with its source. Source types, in order of
preference: **paper** (paper or official guideline), **learned** (fit on real data, results
file named), **rule** (picked on validation data by a rule written down before running),
**design** (no source exists; flagged, with a sensitivity test).

| Number | Where in code | Value | Source type | Source |
|---|---|---|---|---|
| Short sleep line | `ReadinessRule.MIN_SLEEP_MINUTES` (`model/health/Readiness.kt`) | under 7 h (420 min) | paper | Watson et al. 2015, AASM/SRS consensus, *Sleep* 38(6):843–844, doi 10.5665/sleep.4716: "7 or more hours per night on a regular basis" |
| Resting HR raised: size of rise | `ReadinessRule.SWC_CV_MULTIPLIER` | more than 1 × the user's own CV (= 1 × SD) above the 7-day mean | paper (pick between two published options) + sensitivity test | Buchheit 2014, *Front Physiol* 5:73, doi 10.3389/fphys.2014.00073, p.13: SWC = 0.5 or 1 × the individual's CV; individual CV "intuitively a better choice". 1 × used (stricter). `RestingHrSwcSensitivityTest`: demo scenarios decide the same at 0.5 and 1; on 365 generated days resting HR is flagged on 67 days at 1 × CV vs 122 at 0.5 × CV. Limit (Buchheit): no evidence yet that any fraction of the CV matters in practice |
| Resting HR baseline | `ReadinessRule.BASELINE_DAYS`, `FULL_BASELINE_DAYS` | mean of the 7 days before today | paper | Plews et al. 2013, *IJSPP* 8(6):688–691, doi 10.1123/ijspp.8.6.688: 7-day rolling baseline |
| CV when under 7 baseline days | `ReadinessRule.TYPICAL_RESTING_HR_CV` | 10% of the mean | paper | Buchheit 2014 table: typical day-to-day CV of resting HR ≈ 10% |
| Resting HR raised: floor | `ReadinessRule.SWC_MIN_FRACTION` | more than 2% of the baseline mean | paper | Buchheit 2014, same table: smallest worthwhile change in resting HR ≈ 2% |
| Fewest baseline days | `ReadinessRule.DEFAULT_MIN_BASELINE_DAYS` | 3 | paper (range) + sensitivity test | Buchheit 2014 citing Plews et al. 2014b: "at least 3–4 days per week". Lower bound used. `RestingHrBaselineSensitivityTest`: same decision at 3, 4 and 5 days on 365 generated weeks with full history |
| Both signals → rest or mobility | `Readiness.RestOrMobility` | 2 of 2 signals | design | Plan rule ("both bad → mobility or rest"). Prescription is the same as Lighter, plus the rest line |
| Lighter day: effort | `Acsm2026.EASY_RIR` | 3 reps in reserve (was 2) | paper | ACSM 2026 (Currier et al., *MSSE* 58(4):851–872, doi 10.1249/MSS.0000000000003897): stop 2–3 reps short; easy end used |
| Lighter day: strength sets | `Acsm2026.STRENGTH_MIN_SETS` | 2 (was 3) | paper | ACSM 2026: strength 2–3 sets; low end used |
| Lighter day: hypertrophy reps | `Acsm2026.HYPERTROPHY_MIN_REPS` | 8 (was 10) | paper | ACSM 2026 as summarised in `ml/ANDROID_INTEGRATION.md`: 8–12 reps; low end used. Page in the stand still to confirm |
| Lighter day: power load | `Acsm2026.POWER_MIN_FRACTION` | 30% 1RM (was 50%) | paper | ACSM 2026: power 30–70% 1RM; low end used |
| Demo values | `HealthScenario` (`model/health/DevPanel.kt`) | 5.6 h sleep, resting HR 76 vs usual 60 | design (demo data only) | Chosen to sit clearly on one side of the cited lines; not used by the rule |
