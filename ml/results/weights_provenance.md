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

## Engine numbers (added by the Monday engine work, 13 Dec 2026)

### Meals

| Number | Where in code | Value | Source type | Source |
|---|---|---|---|---|
| kNN / popularity / flavour-profile blend | `assets/recsys/meal_model.json` `weights` | knn 0.25, log_pop 1.0, profile 0 | rule | Grid search on **validation** NDCG@10 (8,000 users), never test: `meal_results.json` → `results["val/blend grid"]`, `blend_weights` |
| Health weight λ | `meal_model.json` `weights.health` | 0.5 | rule (applied post hoc) + sensitivity | Originally hand-picked (the first grid tried 0, .15, .3 and picked 0). Checked with the one-standard-error rule (Hastie, Tibshirani & Friedman 2009, §7.10) on the existing validation curve: every λ in {0, .15, .3, .5, 1.0} is within 1 SE (.00176) of the best validation HR@10 (.0254). 0.5 kept because it is the largest λ with a held-out test result; 1.0 also passes but was not run on test. Like-vs-health curve: validation HR@10 .0254 / .0251 / .0249 / .0249 / .0240 vs FSA 8.59 / 8.46 / 8.33 / 8.12 / 7.66. `meal_health_weight_check.json` |
| Quiz weight in ranking | `meal_model.json` `quizWeight` | 0 | rule | Validation grid: the quiz did not beat popularity for new users. `meal_results.json` → `best.quiz_weight` |
| FSA traffic-light thresholds | `FsaTrafficLights.of` | fat 3 / 17.5 g, sat fat 1.5 / 5 g, sugars 5 / 22.5 g, salt 0.3 / 1.5 g per 100 g; portion red 21 / 6 / 27 / 1.8 g | paper | DH & FSA (2016) front-of-pack guidance |
| FSA points per light | `Light` | green 1, amber 2, red 3 (4 best, 12 worst) | paper | Trattner & Elsweiler 2017 |
| Salt from sodium | `FsaTrafficLights`, `HealthierSwaps` | salt = sodium × 2.5 | paper | DH & FSA (2016) |
| "High in protein" | `MealEngineV2.HIGH_PROTEIN_SHARE` | ≥ 20% of energy from protein | paper | EU Regulation 1924/2006 (nutrition claims) |
| "FSA lights" reason shown | `MealEngineV2.HEALTHY_FSA_POINTS` | ≤ 6 points | design (label only, not ranking) | Shown as a reason only; does not change the ranking |
| Swap similarity floor | `HealthierSwaps.SIMILARITY_FLOOR_K` | 5 most similar neighbours | rule (X is design) + sensitivity | Pre-set rule (`rules_preregistration.md` §2): largest k with median like drop ≤ X over the 2,000 most popular meals. X = 25% is a **design choice**; X = 10% gives k = 3, X = 50% gives k = 30. `meal_swap_eval.json` |
| Swap like cost on held-out users | (measure) | HR@10 .0221 → .0069 if every pick were swapped; FSA 8.20 → 5.89 | measured | `meal_swap_heldout.json`. Failed the pre-set "little like cost" claim rule (drop 69% > 25%), so the swap is an option, never a replacement |
| Swap must save | `HealthierSwaps.MIN_FSA_GAIN` | ≥ 1 FSA point | design | The smallest step the FSA score can take |
| Learner exploration (meals) | `MealEngineV2.EXPLORE_SCALE` | 0 | rule | Replay on 4,000 HUMMUS validation users, pre-set rule (`rules_preregistration.md` §5): exploration 0.1 / 0.3 did not beat 0 by one standard error (NDCG@10 .01444 / .01438 vs .01459). `meal_learner_tuning.json` → `rule` |
| Learner prior scale | `MealEngineV2.PRIOR_SCALE`, `WorkoutEngineV2.PRIOR_SCALE` | 0.15 | design | Rescales ranking weights to a 0–1 reward; same as `simulate_users.py`. No sensitivity test |
| Meal learner prior precision | `MealEngineV2.PRIOR_PRECISION` | 10,000 (knn, pop, health), 1,600 (profile), 0.01 (bias) | rule | Same replay and rule: largest c in {1, 5, 25, 125, 625, 10,000} within 1 SE of the best; 10,000 was the best outright (validation NDCG@10 .01459 vs .00876 at the earlier 25). Test (19,773 users): HR@10 .0216 vs .0221 for the trained model alone (−.0005, CI −.0012 to .0003); the earlier 25 gave .0103. `meal_learner_tuning.json` |
| Like reward | `LearnerReplay.LIKED_REWARD` | 0.7 | design + sensitivity | Real logs hold completions only, so it cannot be estimated. `LearnerRewardSensitivityTest`: the meal ranking is identical at 0.5, 0.7 and 0.9 |
| Completed / skipped reward | `LearnerReplay.rewardOf` | 1 / 0 | paper | HeartSteps did/didn't reward (Liao et al. 2020) |
| Calorie headroom, candidates, recent window | `MealEngineV2` | 2 × meal kcal, top 60, 2 days | design | Filters only; no sensitivity test |

### Workouts

| Number | Where in code | Value | Source type | Source |
|---|---|---|---|---|
| Blend weights | `workout_model.json` `weights` | pairing .8026, goal popularity .1147, done before .8886 | learned | Logistic regression on 133 real lifters: `workout_engine_eval.json` → `final_refit` |
| Real-lifter pair mixing α | `workout_model.json` `source` | 1.0 | rule | Inner 80/20 validation split of training lifters: `final_refit.alpha` |
| Learner prior precision | `WorkoutEngineV2.GENERAL_PRECISION`, `ATTRIBUTE_PRECISION` | 10,000 / 1,000 | rule | Grid on tuning lifters, checked on the other half: `workout_engine_eval.json` → `learner_with_refit_prior` |
| Learner exploration | `WorkoutEngineV2.EXPLORE_SCALE` | 0 | rule | Same grid: exploration lowered top-10 hits |
| Bias prior / precision, favourite equipment prior | `WorkoutEngineV2` | 0.5 / 0.01, 0.05 | design | No sensitivity test |
| Training-need strength λ | `WorkoutEngineV2.NEED_WEIGHT` | 0.5 | rule | Largest guideline gain with top-10 drop ≤ .05 on tuning lifters: `workout_need_eval.json` |
| Weekly sets per major group | `TrainingNeed.WEEKLY_TARGET_SETS` | 10 | paper | ACSM 2026 (Currier et al.) |
| Days a week per major group | `TrainingNeed.WEEKLY_TARGET_DAYS` | 2 | paper | Schoenfeld et al. 2016 (doi 10.1007/s40279-016-0543-8); Garber et al. 2011: 2–3 days a week per muscle group. Cost on held-out lifters: top-10 +.001 (CI −.003 to .004), groups trained twice a week .385 → .394: `workout_rules_eval.json` |
| Rest before the same group | `WorkoutEngineV2.RECOVERY_MILLIS` | 48 h | paper | Garber et al. 2011, MSSE 43(7):1334–1359, doi 10.1249/MSS.0b013e318213fefb: "a rest of ≥48 h between sessions for any single muscle group" |
| Strict split rules on by default | `SessionShape.ENFORCED`, `TrainingSettings.STRICT_SPLIT_DEFAULT` | on | design (Florian's decision) | The rules failed both pass rules (`rules_outcome.md`); Florian chose to ship them on. Users can switch them off on the Profile screen (stored on the phone). Cost with the coach values: top-10 .632 → .488 (−.144, CI −.209 to −.096): `workout_rules_eval_coach.json` → `paired["all rules minus current"]` |
| Muscle groups per session | `SessionShape.GROUP_CAP` | 3 | learned | Median distinct body parts per program day in the 68 Liftosaur coach programs (535 days with 2+ exercises, p25–p75 2–3), by the pre-set rule (`rules_preregistration.md` §6): `coach_session_shape.json` → `groups_per_session`. Inside Ratamess et al. 2009's "one to three" (p. 695). The 66 tuning lifters' median is 2 (p25–p75 2–3), so lifters train slightly fewer groups a day than the coaches prescribe. Earlier value 2 (top-10 .407 with all rules) is kept in the file as a comparison |
| Push/pull ratio | `SessionShape.PUSH_PULL_RATIO` | 3.293 | learned | Coach programs' pooled push:pull **sets**, 2,944 vs 894 (`coach_session_shape.json` → `push_pull.set_ratio_pooled`), by the §6 rule. Caveat: Sheiko alone has 762 push vs 8 pull sets; the median program ratio is 1.615 and the 133 lifters' own ratio is 2.029. Push = chest + shoulders, pull = back, by exercise name (the same rules as the lifter evaluation). Sensitivity: the per-program median 1.615 gives top-10 .459 |
| Push/pull slack | `SessionShape.SLACK_SETS` | 3 sets | design + sensitivity | Tested at 0, 3 and 6 sets: top-10 .446 / .488 / .516 vs .632 without the rules (`workout_rules_eval_coach.json`) |
| Exercises per session | `workout_model.json` `split_templates` | median 4–6 by days a week | learned | Coach programs (`train_workouts.py`) |
| Compound lift first | `WorkoutEngineV2` | always | learned | 91% of coach program days open with a compound lift (`split_templates.compound_first_share`) |
| Max per body part, minutes per exercise, 3–6 exercises | `WorkoutEngineV2` | 2, 8 min, 3–6 | design | No sensitivity test |
| Sets counted per planned exercise | `TrainingNeed.PLANNED_SETS` | 3 | paper | ACSM 2026 sets range (2–3 for strength, 3 used for planning) |
