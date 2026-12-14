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

**Deviation from the pre-set plan.** The plan said the rules ship either way. Given these
results we shipped R2 (and the existing 48 h rule) and built R1 and R4 but left them **off**
(`SessionShape.ENFORCED = false`, with tests for both settings). This is a decision for Florian;
switching them on is one line.

## Healthier swap (`meal_swap_eval.json`, shipped 25,000-recipe catalogue)

Rule result: k = 5 (X = 25%). On the 2,000 most popular meals: a swap exists for 72.8%, median
like drop .149, mean FSA 8.69 → 5.56, median per 100 g: sat fat −78%, sugar −44%, salt −65%.
Sensitivity: X = 10% → k = 3 (60.8% have a swap, FSA 8.83 → 5.99); X = 50% → k = 30.
Not run: held-out HR@10 for main vs swap (HUMMUS reviews are not on this Mac).

## Meal health weight (`meal_health_weight_check.json`)

All tested λ pass the one-standard-error rule on validation; 0.5 is kept (largest λ with a test
result). Applied post hoc, so this is a check, not a pre-set choice.
