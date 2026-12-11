"""Prepare HUMMUS (Bolz et al., RecSys 2023) for training.

Usage: python -I prepare.py <pp_recipes.csv> <pp_reviews.csv> <outdir>
- Keeps only genuine 1-5 star ratings (drops HUMMUS's synthetic 6.0 author marks and imputed 2.5s).
- Liked = 4-5, disliked = 1-2, neutral = 3.
- Time split per user: last liked rating -> test, second-to-last liked -> validation, rest -> train.
- Computes UK FSA front-of-pack traffic-light score (4 healthiest .. 12 least healthy) from nutrients
  per 100 g, using the thresholds in DH/FSA (2016) "Guide to creating a front of pack nutrition label".
"""
import ast, sys, collections
import numpy as np, pandas as pd

REC, REV, OUT = sys.argv[1:4]

rv = pd.read_csv(REV, usecols=['member_id', 'recipe_id', 'rating', 'last_modified_date'])
n_raw = len(rv)
rv = rv[rv.rating.isin([1.0, 2.0, 3.0, 4.0, 5.0])]
rv['date'] = pd.to_datetime(rv.last_modified_date, errors='coerce')
rv = rv.dropna(subset=['date']).sort_values('date').drop_duplicates(['member_id', 'recipe_id'], keep='last')
rv['label'] = np.select([rv.rating >= 4, rv.rating <= 2], [1, -1], 0)

rc = pd.read_csv(REC, usecols=['recipe_id', 'title', 'description', 'duration', 'directions', 'ingredients',
                                'tags', 'servingsPerRecipe', 'servingSize [g]', 'calories [cal]', 'totalFat [g]',
                                'saturatedFat [g]', 'sodium [mg]', 'totalCarbohydrate [g]', 'dietaryFiber [g]',
                                'sugars [g]', 'protein [g]', 'who_score', 'fsa_score', 'nutri_score',
                                'ingredient_food_kg_names', 'number_of_ratings'], low_memory=False)
rc = rc.drop_duplicates('recipe_id').set_index('recipe_id')
rv = rv[rv.recipe_id.isin(rc.index)]

# --- FSA traffic lights (per 100 g; per-portion red rule for portions > 100 g) ---
g = rc['servingSize [g]'].where(rc['servingSize [g]'] > 0)
per100 = lambda col: rc[col] / g * 100
fat, sat, sug = per100('totalFat [g]'), per100('saturatedFat [g]'), per100('sugars [g]')
salt = per100('sodium [mg]') * 2.5 / 1000
def light(v, green, red, portion_v, portion_red):
    pts = np.where(v <= green, 1, np.where(v > red, 3, 2))
    pts = np.where((g > 100) & (portion_v > portion_red), 3, pts)
    return pts
fsa = (light(fat, 3.0, 17.5, rc['totalFat [g]'], 21) + light(sat, 1.5, 5.0, rc['saturatedFat [g]'], 6.0)
       + light(sug, 5.0, 22.5, rc['sugars [g]'], 27) + light(salt, 0.3, 1.5, rc['sodium [mg]'] * 2.5 / 1000, 1.8))
rc['fsa_points'] = np.where(g.notna(), fsa, np.nan)

# clip impossible nutrition (keep row, null the value) -- p99.9 per column
for col in ['calories [cal]', 'protein [g]', 'totalFat [g]', 'totalCarbohydrate [g]', 'sugars [g]', 'sodium [mg]']:
    hi = rc[col].quantile(0.999)
    rc.loc[rc[col] > hi, col] = np.nan

# --- split ---
liked = rv[rv.label == 1]
cnt = rv.member_id.value_counts()
eligible = cnt[cnt >= 5].index
lk = liked[liked.member_id.isin(eligible)]
test = lk.groupby('member_id').tail(1)
rest = lk.drop(test.index)
val = rest.groupby('member_id').tail(1)
train = rv.drop(test.index).drop(val.index)
# Validation/test must come after the user's training data in time (they do: tail by date).

# --- attribute vocabulary for flavour profiles (tags + normalised ingredients) ---
STRUCT = {'preparation','time-to-make','course','main-ingredient','cuisine','dietary','occasion','equipment',
          'number-of-servings','taste-mood','low-in-something','high-in-something','free-of-something','technique',
          'presentation','easy','beginner-cook','3-steps-or-less','5-ingredients-or-less','inexpensive','oven',
          'stove-top','to-go','seasonal','healthy-2','weeknight','served-hot','served-cold','novelty','small-appliance',
          'refrigerator','oamc-freezer-make-ahead','for-1-or-2','for-large-groups','dinner-party','holiday-event',
          'gifts','potluck','picnic','romantic','heirloom-historical','food-processor-blender','no-cook','kosher'}
def lit(x):
    try: return ast.literal_eval(x) if isinstance(x, str) else []
    except Exception: return []
tags = rc.tags.map(lit).map(lambda t: ['tag:' + a for a in t if a not in STRUCT and 'minutes' not in a and 'hours' not in a])
ings = rc.ingredient_food_kg_names.map(lit).map(lambda t: ['ing:' + a for a in t])
rc['feat'] = tags + ings
inuse = set(train.recipe_id)
c = collections.Counter(a for r, A in rc['feat'].items() if r in inuse for a in set(A))
NOISE = {'ing:salt', 'ing:pepper', 'ing:water', 'ing:salt and pepper', 'ing:black pepper', 'ing:sugar', 'ing:butter',
         'ing:oil', 'ing:olive oil', 'ing:flour', 'ing:all-purpose flour', 'ing:eggs', 'ing:egg', 'ing:vegetable oil'}
vocab = [a for a, k in c.most_common() if k >= 300 and a not in NOISE][:300]

stats = dict(raw_reviews=n_raw, genuine=len(rv), users=rv.member_id.nunique(), recipes=rv.recipe_id.nunique(),
             liked=int((rv.label == 1).sum()), disliked=int((rv.label == -1).sum()), neutral=int((rv.label == 0).sum()),
             train=len(train), val=len(val), test=len(test), vocab=len(vocab))
print(stats)
train.to_parquet(f'{OUT}/train.parquet'); val.to_parquet(f'{OUT}/val.parquet'); test.to_parquet(f'{OUT}/test.parquet')
rc.drop(columns=['tags', 'ingredient_food_kg_names']).to_parquet(f'{OUT}/recipes.parquet')
pd.Series(vocab).to_csv(f'{OUT}/vocab.csv', index=False, header=False)
pd.Series(stats).to_json(f'{OUT}/prepare_stats.json')
