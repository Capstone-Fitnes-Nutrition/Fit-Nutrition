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

| Model | Top 1 | HR@10 | NDCG@10 | Pick vs random | Median rank (of 60,179) | Distinct recipes recommended | Mean FSA points of top 10 (4 best, 12 worst) |
|---|---|---|---|---|---|---|---|
| Random | .00002 | .0002 | | .500 | 30,090 | | |
| Popularity | .0039 | .0232 | .0117 | .822 | 3,561 | 52 | 9.95 |
| Item-kNN (Sarwar 2001) | .0046 | .0193 | .0109 | .548 | 30,214 | 21,866 | 8.32 |
| ALS (Hu 2008) | .0030 | .0200 | .0099 | .663 | 12,426 | 749 | 8.53 |
| BPR (Rendle 2009) | .0013 | .0055 | .0019 | .682 | 14,597 | 31,869 | 7.99 |
| Flavour profile only | .0000 | .0006 | .0002 | .572 | 23,934 | 38,766 | 7.94 |
| **Blend (kNN .25 + popularity 1)** | **.0052** | .0222 | **.0123** | **.823** | **3,478** | 13,961 | 8.64 |
| **Blend + health 0.5 (shipped)** | .0049 | .0221 | .0120 | .804 | 4,000 | 14,120 | **8.20** |

Top 1 and HR@10 are the chance the recipe the user actually cooked next is our first suggestion or in our top 10. Pick vs random is the chance we rank it above a random recipe they did not pick (ties count half). Item-kNN only scores recipes near something the user liked, so most of the catalogue ties at zero; that is why its pick-vs-random is close to a coin flip while its top 1 is good, and why the blend adds popularity.

The blend ranks the hidden recipe better than popularity (NDCG +5%) while recommending 270x more distinct recipes, and the health term makes the top 10 healthier at almost no accuracy cost. The onboarding quiz did not beat popularity for brand-new users (quiz weight 0 chosen on validation), so for cold start the quiz drives filters, explanations and the learner's starting point rather than ranking.

Workouts (68 Liftosaur programs, 1,593 hidden-exercise cases, 227 candidate exercises):

| Model | Top 1 | HR@10 | Pick vs random | Median rank (of 227) |
|---|---|---|---|---|
| Random | .004 | .044 | .500 | 113.5 |
| Popularity (by goal) | .134 | .383 | .807 | 18.5 |
| Pairing only (item-kNN) | .171 | .462 | .846 | 13 |
| Style profile only | .009 | .191 | .558 | 88.5 |
| Done before only | .110 | .380 | .838 | 18 |
| **Learned blend (shipped)** | .156 | **.478** | **.851** | **12** |

Simulated users (on-phone learner): HR@5 .537 in week 1 to .691 by week 5, vs fixed model .652.

How to read these: we score picks, not stars. Food.com ratings are 94% four or five stars, so a rating only decides whether a recipe counts as one the user picked. Every number is a chance about the recipe the user actually cooked next, hidden from the model: HR@10 = .022 means a 2.2% chance it is in our top 10 out of 60,179 (random: 0.02%, so about 110x random). The training scripts also report `top1` (the chance it is our first suggestion), `pick_vs_random` (the chance we rank it above a random recipe they did not pick; 0.5 is a coin flip) and `median_rank` (where it lands in the whole catalogue).

Ceiling (choice model over 3,000 test users): the typical user's real next pick gets about 2.9x the chance of a random recipe (mean about 17x, pulled up by users whose next pick is close to their history). Only 11% of next picks are linked to anything the user liked before. Even an oracle that knows whether the pick is linked only reaches 2.9x for the median user (about 400x for linked users), so a much higher median is not reachable from Food.com reviews alone; the app's own repeat and skip logs are the way up.

Note: a logistic-regression blend on sampled negatives was tried first; it collapsed to popularity, because uniform negatives are mostly unpopular items. Weights are therefore chosen by grid search on validation NDCG@10.
