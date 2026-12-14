# ml/ – training the FitNutrition recommenders

All model training happens offline in Python. The app only loads the exported files from `app/src/main/assets/recsys/`. Nothing here runs on the phone.

## Setup
```
python3 -m venv .venv && source .venv/bin/activate
pip install -r ml/requirements.txt
```

## Data (not committed; download yourself)
- **HUMMUS** (Bölz et al., RecSys 2023, doi:10.1145/3604915.3609491): https://gitlab.com/felix134/connected-recipe-data-set. You need `pp_recipes.csv` and `pp_reviews.csv`. Licence: educational/scientific use only.
- **Liftosaur built-in programs:** https://github.com/astashov/liftosaur, folder `programs/builtin/` (AGPL-3.0; programs by their named authors). We ship only derived pair statistics.
- **ExerciseDB legacy dump:** https://github.com/hasaneyldrm/exercises-dataset (`exercises.json`). This is metadata only; GIFs are © Gym visual.
- **free-exercise-db** (public domain) and **MoveKit** (CC BY 4.0, https://huggingface.co/datasets/movekit/exercise-database). These are joined to ExerciseDB ids in `workouts/exercisedb_crosswalk.csv`.

## Meals
```
python -I ml/meals/prepare.py pp_recipes.csv pp_reviews.csv build/meals
python -I ml/meals/train.py build/meals build/meals          # compares models, fits the starting weights
python -I ml/meals/export_assets.py build/meals build/meals app/src/main/assets/recsys
```

## Workouts
```
python -I ml/workouts/parse_liftosaur.py <liftosaur>/programs/builtin build/workouts/sessions.csv
python -I ml/workouts/map_exercises.py build/workouts/sessions.csv exercise.ts exercises.json build/workouts/exercise_map.csv
python -I ml/workouts/train_workouts.py build/workouts/exercise_map_sessions.csv exercises.json ml/workouts/exercisedb_crosswalk.csv build/workouts
python -I ml/workouts/simulate_users.py build/workouts exercises.json 0.1
```

## Results

Every number below is copied from a file in `ml/results/`; the last column names it. Nothing
here is rounded up. Numbers not listed here should not be quoted.

### Meals (HUMMUS, held-out test: each user's last liked recipe, 19,773 users, 60,179 recipes)

| Claim | Value | File → key |
|---|---|---|
| Shipped engine (kNN .25 + popularity + health .5): next recipe in top 10 | .0221 | `meal_results.json` → `test/learned blend + health 0.5` |
| Popularity: next recipe in top 10 | .0232 | `meal_results.json` → `test/popularity` |
| Random: next recipe in top 10 | .00017 | `meal_results.json` → `random` |
| Shipped vs popularity: distinct recipes recommended | 14,120 vs 52 | same rows, `coverage` |
| Shipped vs popularity: mean FSA points of the top 10 (lower is healthier) | 8.20 vs 9.95 | same rows, `mean_FSA_top10` |
| Same blend without the health term | HR@10 .0222, FSA 8.64, 13,961 recipes | `test/learned blend` |
| Item-kNN / ALS / BPR alone, HR@10 | .0193 / .0200 / .0037 | `test/itemknn`, `test/als`, `test/bpr` |
| Blend weights chosen on validation, not test | knn .25, popularity 1, profile 0 | `meal_results.json` → `val/blend grid`, `blend_weights` |
| Health weight check (one-SE rule on validation) | all of 0–1.0 pass; .5 kept | `meal_health_weight_check.json` |

The accuracy is a tie with popularity (the gaps are within one standard error, about .001).
What the engine adds is variety and healthier picks.

### Healthier swap (shipped 25,000-recipe catalogue, 2,000 most popular meals)

| Claim | Value | File → key |
|---|---|---|
| Similarity floor picked by the pre-set rule | 5 most similar recipes | `meal_swap_eval.json` → `k` |
| Meals that get a swap | 72.8% | `popular["5"].share_with_swap` |
| Median like drop (similarity vs the closest neighbour) | 14.9% | `popular["5"].median_like_drop` |
| Mean FSA points, pick → swap | 8.69 → 5.56 | `popular["5"].mean_fsa_pick/swap` |
| Median change per 100 g: sat fat / sugar / salt | −78% / −44% / −65% | `popular["5"].median_change_per_100g` |

| Held-out users: HR@10 main list vs every pick swapped | .0221 vs .0069 (−.0152, CI −.0171 to −.0133) | `meal_swap_heldout.json` |
| Held-out users: mean FSA points, main vs swapped | 8.20 vs 5.89 | `meal_swap_heldout.json` |

The swap is far healthier but far less likely to be what the user picks (a 69% HR@10 drop,
which fails the pre-set "little like cost" rule). That is why it is an option shown next to
the main pick, never a replacement.

### Workouts: real lifters (133 lifters, 22,179 next-exercise picks, 118 exercises)

| Claim | Value | File → key |
|---|---|---|
| Shipped (refit) engine, next exercise in top 10, unseen lifters | .677 (95% CI .617–.741) | `workout_engine_eval.json` → `A_by_lifter.refit` |
| Repeat recent / old engine / popularity | .671 / .526 / .387 | `A_by_lifter` |
| Refit vs old engine | +.151 (CI .122 to .184) | `A_paired["refit vs shipped"]` |
| Refit vs repeat recent | +.006 (CI −.059 to .072), a tie | `A_paired["refit vs repeat recent"]` |
| Newest 20% of sessions: refit vs repeat recent | .722 vs .679 (+.042, CI −.022 to .111) | `B_temporal`, `B_temporal_paired` |
| Exercises covered by the top 10: refit vs repeat recent | 92% vs 82% | `A_by_lifter.*.coverage_top10` |
| Blend weights (pairing, goal popularity, done before) | .80, .11, .89 | `workout_engine_eval.json` → `final_refit` |
| Data audit | 395 files, 175 accounts, 133 lifters kept | `workout_engine_eval.json` → `audit` |
| Coach programs | 66 programs, 330 days, 227 exercises (68 program files parsed for the session-shape count) | `workout_results.json`, `coach_session_shape.json` |
| Coach-only blend, next exercise in top 10 (leave programs out) | .478 vs popularity .383 | `workout_results.json` |
| Training-need re-rank: push/pull imbalance | 1.148 → 0.845, for −.049 of top 10 | `workout_need_eval.json` |
| Twice-a-week rule: top-10 cost / groups trained twice a week | +.001 / .385 → .394 | `workout_rules_eval.json` → `paired["R2 twice a week only minus current"]` |
| Strict split rules (on by default, Profile switch): top-10 cost | −.144 (CI −.209 to −.096), .632 → .488 | `workout_rules_eval_coach.json` → `paired["all rules minus current"]` |
| Coach programs: muscle groups per day / push:pull sets | median 3 / 3.293 (median program 1.615) | `coach_session_shape.json` |
| Push:pull 3.293 is driven by Sheiko (762 push vs 8 pull sets); median program ratio 1.615 as a comparison: top-10 .459 vs .488 | 3.293 kept by the pre-set rule | `coach_session_shape.json` → `biggest_push_set_programs`; `workout_rules_eval_coach.json` → `test["all rules, per-program median ratio"]` |

### On-phone learner

| Claim | Value | File → key |
|---|---|---|
| Old app settings (weak prior, exploration on), first 5 sessions | .417 | `workout_engine_eval.json` → `learner_with_refit_prior.learner_app_settings["1-5"]` |
| Tuned settings (strong prior, no exploration) vs fixed weights, first 5 sessions | .645 vs .640 | `learner_with_refit_prior.learner_tuned` / `fixed_weights` |

| Meals, held-out users: tuned prior (10,000) vs trained model alone, HR@10 | .0216 vs .0221 (CI −.0012 to .0003) | `meal_learner_tuning.json` → `test` |
| Meals, earlier weak prior (25), HR@10 | .0103 | `meal_learner_tuning.json` → `test["shipped (c=25, explore=0)"]` |

The learner starts from the trained model and learns slowly from the user's likes and skips.
Exploration is off in both engines because replays on real lifters and on HUMMUS users showed
it made picks worse. On HUMMUS, a weak prior halved the hit rate, so the meal prior is now as
firm as the workout one.

Pre-set pass rules and how they came out: `rules_preregistration.md`, `rules_outcome.md`.
Where every weight and threshold comes from: `weights_provenance.md`.
