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
The comparison tables are in `ml/results/`.

## Results (held-out test, last liked recipe per user; workouts: leave-one-program-out)

Meals (HUMMUS, 19,773 test users, catalogue 60,179 recipes, random HR@10 = 0.0002):

| Model | HR@10 | NDCG@10 | Distinct recipes recommended | Mean FSA points of top 10 (4 best, 12 worst) |
|---|---|---|---|---|
| Popularity | .0232 | .0117 | 52 | 9.95 |
| Item-kNN (Sarwar 2001) | .0193 | .0109 | 21,866 | 8.32 |
| ALS (Hu 2008) | .0200 | .0099 | 749 | 8.53 |
| BPR (Rendle 2009) | .0037 | .0019 | 31,869 | 7.99 |
| Flavour profile only | .0006 | .0002 | 38,766 | 7.94 |
| **Blend (kNN .25 + popularity 1)** | .0222 | **.0123** | 13,961 | 8.64 |
| **Blend + health 0.5 (shipped)** | .0221 | .0120 | 14,120 | **8.20** |

The blend ranks the hidden recipe better than popularity (NDCG +5%) while recommending 270x more distinct recipes, and the health term makes the top 10 healthier at almost no accuracy cost. The onboarding quiz did not beat popularity for brand-new users (quiz weight 0 chosen on validation), so for cold start the quiz drives filters, explanations and the learner's starting point rather than ranking.

Workouts (68 Liftosaur programs, 1,593 hidden-exercise cases): learned blend HR@10 .478 vs popularity .383 vs random .044. Simulated users (on-phone learner): HR@5 .537 in week 1 to .691 by week 5, vs fixed model .652.

How to read these: we score picks, not stars. Food.com ratings are 94% four or five stars, so a rating only decides whether a recipe counts as one the user picked. Every number is a chance about the recipe the user actually cooked next, hidden from the model: HR@10 = .022 means a 2.2% chance it is in our top 10 out of 60,179 (random: 0.02%, so about 110x random). The training scripts also report `top1` (the chance it is our first suggestion), `pick_vs_random` (the chance we rank it above a random recipe they did not pick; 0.5 is a coin flip) and `median_rank` (where it lands in the whole catalogue). Those three columns fill in on the next training run.

Note: a logistic-regression blend on sampled negatives was tried first; it collapsed to popularity, because uniform negatives are mostly unpopular items. Weights are therefore chosen by grid search on validation NDCG@10.
