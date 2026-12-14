# Outcome of the pre-set rules (13 Dec 2026, after the runs)

Pre-set rules: `rules_preregistration.md` (commit fde128b, written before the runs).

## Workout rules (`workout_rules_eval.json`, 66 tuning / 67 test lifters, 717 test weeks)

| On top of the current engine | Top-10 | Groups trained 2×/week | Push/pull imbalance | Weekly volume coverage |
|---|---|---|---|---|
| Current engine | .632 | .385 | .845 | .524 |
| + twice a week (R2) | .633 | .394 | .823 | .523 |
| + 2 groups per session (R1) | .554 | .273 | .976 | .552 |
| + push/pull gate (R4, slack 3) | .493 | .380 | .711 | .507 |
| All rules | .407 | .307 | .752 | .527 |
| Lifters' own sessions | n/a | .413 | 1.376 | .483 |

Learned numbers: 2 muscle groups per session (median of the tuning lifters, inside Ratamess
2009's 1–3); push:pull 1.977 in the coach programs, 2.029 in the lifters' own sets.

- **P1 (top-10 drop ≤ .05): fail** for all rules together (−.225, CI −.337 to −.134).
- **P2 (more balanced): fail.** Push/pull improves (−.093, CI −.208 to −.019), but the share of
  groups trained twice a week falls (−.079, CI −.113 to −.043), because a 2-group cap leaves
  fewer groups per week.
- Per rule: R2 alone costs nothing (+.001, CI −.003 to .004) and raises twice-a-week coverage
  (+.009, CI .002 to .019). R1 costs .079 and R4 .140 of top-10.

**What shipped (updated 14 Dec).** First R1 and R4 were left off. Florian then decided to
ship them **on by default**, even though they failed P1 and P2, with a "Strict split rules"
switch on the Profile screen so a user can turn them off. The switch is stored on the phone.

## Healthier swap (`meal_swap_eval.json`, shipped 25,000-recipe catalogue)

Rule result: k = 5 (X = 25%). On the 2,000 most popular meals: a swap exists for 72.8%, median
like drop .149, mean FSA 8.69 → 5.56, median per 100 g: sat fat −78%, sugar −44%, salt −65%.
Sensitivity: X = 10% → k = 3 (60.8% have a swap, FSA 8.83 → 5.99); X = 50% → k = 30.
Not run: held-out HR@10 for main vs swap (HUMMUS reviews are not on this Mac).

## Meal health weight (`meal_health_weight_check.json`)

All tested λ pass the one-standard-error rule on validation; 0.5 is kept (largest λ with a test
result). Applied post hoc, so this is a check, not a pre-set choice.

---

# Outcome of the addendum rules (14 Dec 2026, after the runs)

Pre-set rules: `rules_preregistration.md` §4–§6 (commit 3ed1a04, written before these runs).
Raw data in `ml/data/` (gitignored): HUMMUS `pp_recipes` / `pp_reviews`, Liftosaur
`programs/builtin`.

## §6 Coach programs (`coach_session_shape.json`)

68 program files parsed, 667 program days, 535 with 2+ exercises.
- Muscle groups per day: **median 3** (p25–p75 2–3, mean 2.62). The tuning lifters' median is
  2 (p25–p75 2–3). By the rule, `GROUP_CAP` changes from 2 to **3**.
- Push:pull: **3.293** pooled over sets (2,944 vs 894), 2.394 over exercise slots, median program
  1.615 (63 programs with both). By the rule, `PUSH_PULL_RATIO` changes from 1.977 to **3.293**.
  The pooled number leans on one powerlifting program (Sheiko: 762 push vs 8 pull sets).
  Florian kept 3.293 (14 Dec) because it is what the pre-set rule gives; the median-program
  ratio 1.615 is reported as a comparison (top-10 .459 vs .488 for 3.293).
- Deviation: body parts come from the same exercise-name rules as the lifter evaluation (plus
  Liftosaur spelling fixes such as "Pull Up" → "pull-up"), not from the ExerciseDB mapping in
  `train_workouts.py`, because the ExerciseDB file is not on this Mac. This keeps coach and
  lifter counts comparable.

Re-run of the rules with the coach values (`workout_rules_eval_coach.json`, same 67 test
lifters, 717 weeks):

| On top of the current engine | Top-10 | Groups trained 2×/week | Push/pull imbalance |
|---|---|---|---|
| Current engine | .632 | .385 | .845 |
| All rules, coach values (shipped) | .488 | .343 | 1.312 |
| All rules, earlier values (cap 2, ratio 1.977) | .407 | .307 | .752 |
| All rules, median program ratio 1.615 | .459 | .343 | .765 |

- P1: **fail** (−.144, CI −.209 to −.096). P2: **fail** (twice-a-week −.042, CI −.073 to −.018;
  push/pull imbalance +.467, CI .321 to .616).
- The imbalance measure counts distance from 1:1, so a rule that aims for the coaches' 3.3:1
  scores worse on it by design. Said plainly: with the coach values the rules cost less
  accuracy than before, but they do not make the week more balanced on our measures.

## §4 Main vs swap on held-out users (`meal_swap_heldout.json`)

19,773 test users, 60,179-recipe catalogue. The main list reproduces the shipped result
(HR@10 .0221, FSA 8.20).
- Swap list (each pick replaced by its swap where one exists; 65% of slots change):
  HR@10 **.0069**, FSA **5.89**. Difference −.0152 (CI −.0171 to −.0133), a 69% drop.
- The user's real next pick was one of the swaps for 0.45% of users.
- Claim rule (drop ≤ 25%): **fail.** We may not say "the swap costs little like". What we can
  say: the swap is much healthier (FSA 8.20 → 5.89) and much less likely to be the recipe the
  user picks, which is why it is offered as an option next to the main pick and never replaces it.

## §5 Meal learner prior and exploration (`meal_learner_tuning.json`)

Validation (4,000 users, NDCG@10, exploration 0): c = 1 .0075, 5 .0081, 25 .0088, 125 .0102,
625 .0115, **10,000 .0146** (SE .0016). The trained model alone: .0148. The firmest prior is the
best outright, so the rule picks **c = 10,000**. Exploration 0.1 / 0.3 at c = 10,000: .01444 /
.01438, not better than 0, so exploration stays **0**.

Test, once (19,773 users): c = 10,000 HR@10 .0216 vs trained model alone .0221 (−.0005, CI
−.0012 to .0003, a tie). The earlier shipped c = 25 gave .0103, half as good. `MealEngineV2`
now uses 10,000. Plainly: on Food.com data, nudging the weights per user from their own ratings
did not help; the learner is kept so in-app likes and skips can move it slowly.
