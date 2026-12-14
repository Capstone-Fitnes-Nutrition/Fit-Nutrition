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

---

# Addendum: rules for the downloaded data (written 14 Dec 2026, about 2 AM, before any run)

Florian approved downloading HUMMUS (`pp_recipes.zip`, `pp_reviews.zip`) and the Liftosaur
`programs/builtin` folder. They sit in `ml/data/` (gitignored, never committed). The rules below
were written before the scripts that use them were run.

## 4. Held-out like vs health for "main" vs "swap" (`ml/meals/swap_heldout_eval.py` → `meal_swap_heldout.json`)

Same data, split and models as `train.py` (each user's last liked recipe is the test pick, the
one before it validation; train+validation is the history; item-kNN with the tuned shrink/top-n;
blend weights from `meal_results.json`; shipped health weight 0.5).

- **Main list:** the shipped blend's top 10 for each test user.
- **Swap list:** the same 10, each replaced by its healthier swap where one exists (the §2 rule:
  among the pick's k = 5 most similar item-kNN neighbours that are real meals, the one with the
  fewest FSA points, at least 1 point fewer; otherwise the pick stays).
- Reported: HR@10 and mean FSA points of both lists; how often the user's real next pick is a
  swap; paired bootstrap over users (2,000 resamples, 95% interval) for the HR@10 difference.
- **Claim rule:** we may say "the swap costs little like" only if the HR@10 drop
  (main − swap list) is ≤ 25% of the main list's HR@10 (the same X as the similarity floor).
  Either way the swap ships as an *option* next to the main pick, never in its place.

## 5. Meal learner prior strength and exploration (`ml/meals/learner_tune.py` → `meal_learner_tuning.json`)

Replay on HUMMUS: for each sampled user, the on-phone learner starts from the shipped prior
(mean = blend weights × 0.15, noise variance 0.25) and is updated with every rated training
recipe of that user (features as in `MealEngineV2`: z-scored kNN, profile, popularity, health,
bias; reward 1 for 4–5 stars, 0 for 1–2 stars, 3 stars skipped). It then ranks the catalogue.

- Grid: prior precision c ∈ {1, 5, 25, 125, 625, 10,000} on the kNN, popularity and health
  weights (profile at c × 4/25, bias 0.01, as shipped); exploration (Thompson draw scale)
  ∈ {0, 0.1, 0.3}, 3 seeds each.
- **Tuned on validation only** (4,000 validation users, each user's validation pick), measure
  NDCG@10. Rule: among exploration 0, take the **largest** c (most cautious) whose NDCG@10 is
  within one standard error of the best c (Hastie et al. 2009, §7.10). Exploration stays 0
  unless some scale > 0 beats 0 at the chosen c by more than one standard error.
- The chosen setting is then run once on the test picks and reported next to "no learner".

## 6. Coach programs (`ml/workouts/coach_shape.py` → `coach_session_shape.json`)

From the parsed Liftosaur built-in programs (the same parser and exercise mapping as
`train_workouts.py`):
- **Muscle groups per session:** distinct body parts per program day (days with 2+ exercises,
  first 6 exercises as the engine builds at most 6). Median and p25–p75 over days, and the
  median of per-program medians.
- **Push:pull:** push = chest + shoulders, pull = back, counted as exercise slots and as sets,
  pooled over all programs, and the median of per-program ratios.
- **Rule:** `SessionShape.GROUP_CAP` and `PUSH_PULL_RATIO` switch to the coach values (the coach
  programs are the "what works" source; the lifters are what people do). If the coach median
  group count is 2, the cap stays 2. The ratio is replaced by the coach set-based pooled ratio,
  rounded to 3 decimals. If either value changes, `workout_rules_eval.py` is re-run with it.
