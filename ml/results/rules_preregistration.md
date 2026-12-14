# Pre-set rules for the Monday engine changes (written 13 Dec 2026, about 11:15 PM, before any run)

Everything below was written down before the scripts that test it were run. The results files
named here are produced afterwards; if a rule fails, we report the failure.

## 1. Workout rules on top of the ranking (`ml/workouts/workout_rules_eval.py` → `workout_rules_eval.json`)

Base engine ("current"): the shipped workout engine as simulated in `workout_need_eval.py`
(learned like-score refit on the tuning lifters, training-need re-rank λ = 0.5, no muscle group
within 48 h, at most 2 exercises per group, compound lift first). Same split as before: the 133
lifters are shuffled with seed 1; the first half tunes, the second half is the test.

New rules ("with rules"):
- **R1 Muscle groups per session.** At most G distinct body parts per session. Ratamess et al.
  2009 (ACSM, p. 695) describe split routines of 1–3 muscle groups per workout for advanced
  lifters, but give no single number. G is therefore **learned**: the median number of distinct
  body parts in a session (sessions with 2+ exercises, first 6 exercises, as the engine builds
  at most 6) of the **tuning** lifters. The 66 coach programs are not on this Mac, so their
  per-day muscle groups cannot be counted; coach day types (`split_templates`) are reported
  next to it as a check.
- **R2 Each major group about twice a week.** Schoenfeld et al. 2016 and Garber et al. 2011
  (2–3 days a week per muscle group). Need for a major group becomes
  max(volume need, frequency need), frequency need = 1 − min(1, sessions this week that trained
  the group / 2). λ stays at 0.5 (chosen earlier by its own pre-set rule); not re-tuned.
- **R3 48 h before the same group.** Garber et al. 2011. Already in the engine; unchanged.
- **R4 Push/pull balance.** Target ratio r* = push slots / pull slots in the coach programs
  (chest + shoulders vs back, from the coach model's goal popularity counts, all goals pooled).
  Checked against the 133 lifters' own ratio. A push exercise is blocked while
  (push sets this week incl. planned + 3) > r* × (pull sets) + S, and the same for pull with
  1/r*. Slack S = one exercise (3 sets). **S is a design choice**; sensitivity at S = 0, 3, 6 sets.

Measures on the test lifters: next-pick top-10 hit rate (blocked candidates cannot be
suggested, so a blocked real pick counts as a miss), and per training week (2+ sessions):
volume coverage (mean over 5 major groups of min(1, sets/10)), frequency coverage (share of the
5 major groups trained in 2+ sessions), push/pull imbalance |log2(push+1)/(pull+1)|, and
distinct groups per session. Paired bootstrap over lifters, 2,000 resamples, 95% intervals.

Pass rules (decide what we may claim):
- P1 "The rules cost little accuracy": top-10 drop (current − with rules) ≤ 0.05, the same
  limit used for the training-need re-rank.
- P2 "The rules make the week more balanced": frequency coverage difference has a 95% interval
  above 0, **and** push/pull imbalance difference has a 95% interval below 0.
- The rules ship either way (they are guideline guardrails); P1 and P2 only decide the claim.

## 2. Healthier meal swap (`ml/meals/swap_eval.py` → `meal_swap_eval.json`)

Swap for a pick p: among p's item-kNN neighbours (the shipped `recipe_neighbours.bin`, ranked
by similarity), restricted to real meals that pass the same "not a meal" tag filter, take the
neighbour with the fewest FSA points that has **at least 1 point fewer** than p (ties: higher
similarity). Only the k most similar neighbours are allowed (the similarity floor).

Like drop of a swap = 1 − (its similarity to p / the similarity of p's most similar neighbour).
k is the **largest** k in {1, 3, 5, 10, all} whose **median** like drop over picks is ≤ X.
**X = 25% is a design choice** (no paper gives one); sensitivity at X = 10% and 50%.

Picks evaluated: the 2,000 most popular recipes that are real meals (what the shipped blend
mostly shows, since popularity carries weight 1.0) and, as a check, all real-meal recipes.
Reported: share of picks with a swap, median like drop, mean FSA points pick vs swap, and the
median change in saturated fat, sugar and salt per 100 g.

Limit, stated now: the HUMMUS user reviews are not on this Mac, so a held-out HR@10 for "main"
vs "swap" cannot be run here. The like side is measured by item-kNN similarity only.

## 3. Meal health weight λ (post hoc, stated as such)

The validation curve already exists in `app/src/main/assets/recsys/meal_model.json`
(`healthTradeoffValidation`, 8,000 validation users, λ = 0, .15, .3, .5, 1.0), so a rule
chosen now is **not** pre-set. We apply the one-standard-error rule (Hastie, Tibshirani &
Friedman 2009, *Elements of Statistical Learning*, §7.10): allowed λ are those whose validation
HR@10 is within one standard error of the best. We report which λ pass and keep the shipped
value only if it passes.
