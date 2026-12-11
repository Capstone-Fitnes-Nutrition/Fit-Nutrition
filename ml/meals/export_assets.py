"""Export the trained meal model for the Android app (offline, no API calls).

Usage: python -I export_assets.py <prepared_dir> <train_out_dir> <assets_out_dir> [max_recipes]
Writes (gzip JSON / little-endian binary):
  recipes.json.gzip      catalogue: id, title, minutes, servings, ingredients, steps, nutrition, FSA points,
                         WHO/Nutri scores (HUMMUS, normalised 0..1), log popularity, attribute indices
  recipe_neighbours.bin  per catalogue recipe: up to 30 (neighbour index uint16/uint32, weight float32)
  flavour_vocab.json     attribute list (display label + kind) and population base rates
  meal_model.json        learned blend weights, feature scaling, quiz weight, health lambda, provenance
"""
import ast, gzip, json, struct, sys
import numpy as np, pandas as pd, scipy.sparse as sp
D, T, OUT = sys.argv[1:4]
MAXR = int(sys.argv[4]) if len(sys.argv) > 4 else 25000
res = json.load(open(f'{T}/meal_results.json'))
items = np.load(f'{T}/catalogue_items.npy', allow_pickle=True)
S = sp.load_npz(f'{T}/knn_topn.npz').tocsr()
base = np.load(f'{T}/attr_base.npy')
vocab = pd.read_csv(f'{D}/vocab.csv', header=None)[0].tolist(); vid = {a: k for k, a in enumerate(vocab)}
tr = pd.concat([pd.read_parquet(f'{D}/train.parquet'), pd.read_parquet(f'{D}/val.parquet')])
pop = tr[tr.label == 1].recipe_id.value_counts()
rc = pd.read_parquet(f'{D}/recipes.parquet')
# keep the most-liked recipes up to MAXR (catalogue order = training index order, re-indexed)
order = sorted(range(len(items)), key=lambda i: -pop.get(items[i], 0))[:MAXR]
keep = {old: new for new, old in enumerate(order)}

def lit(x, default):
    try: return ast.literal_eval(x) if isinstance(x, str) else default
    except Exception: return default
def ingredients(x):
    v = lit(x, {})
    out = []
    for _, lst in (v.items() if isinstance(v, dict) else []):
        for name, qty in lst:
            if not isinstance(name, str): continue
            q = '' if qty is None or (isinstance(qty, float) and qty != qty) else ' '.join(str(qty).replace('time(s)', '').split())
            out.append((q + ' ' + name).strip())
    return out
def num(v):
    return None if pd.isna(v) else round(float(v), 1)
recs = []
for old in order:
    rid = items[old]; r = rc.loc[rid]
    recs.append(dict(
        id=int(rid), title=str(r.title).strip(), minutes=num(r.duration), servings=num(r.servingsPerRecipe),
        ingredients=ingredients(r.ingredients), steps=lit(r.directions, []),
        kcal=num(r['calories [cal]']), protein=num(r['protein [g]']), carbs=num(r['totalCarbohydrate [g]']),
        fat=num(r['totalFat [g]']), satFat=num(r['saturatedFat [g]']), sugar=num(r['sugars [g]']),
        sodiumMg=num(r['sodium [mg]']), fiber=num(r['dietaryFiber [g]']), servingGrams=(num(r['servingSize [g]']) if num(r['servingSize [g]']) and 0 < r['servingSize [g]'] <= 3000 else None),
        fsaPoints=None if pd.isna(r.fsa_points) else int(r.fsa_points),
        # HUMMUS normalised scores (0..1, higher = healthier), shipped as 0..100
        whoScore=num(r.who_score * 100) if not pd.isna(r.who_score) else None,
        nutriScore=num(r.nutri_score * 100) if not pd.isna(r.nutri_score) else None,
        logPop=round(float(np.log1p(pop.get(rid, 0))), 4),
        attrs=sorted({vid[a] for a in r.feat if a in vid}),
        url=f'https://www.food.com/recipe/{int(rid)}'))
with gzip.open(f'{OUT}/recipes.json.gzip', 'wt', encoding='utf-8') as f: json.dump(recs, f, separators=(',', ':'))
# neighbours restricted to the shipped catalogue
with open(f'{OUT}/recipe_neighbours.bin', 'wb') as f:
    f.write(struct.pack('<4sII', b'NBR1', len(order), 30))
    for old in order:
        a, b = S.indptr[old], S.indptr[old + 1]
        pairs = [(keep[j], float(w)) for j, w in zip(S.indices[a:b], S.data[a:b]) if j in keep]
        pairs = sorted(pairs, key=lambda p: -p[1])[:30]
        f.write(struct.pack('<H', len(pairs)))
        for j, w in pairs: f.write(struct.pack('<If', j, w))
def label(a):
    kind, name = a.split(':', 1)
    return dict(key=a, kind='ingredient' if kind == 'ing' else 'tag', label=name.replace('-', ' ').strip().capitalize())
json.dump(dict(attributes=[label(a) for a in vocab], baseRates=[round(float(x), 6) for x in base]),
          open(f'{OUT}/flavour_vocab.json', 'w'))
# Scaling uses the full training catalogue (as in train.py), not only the shipped subset,
# so the shipped weights keep the balance they were tuned with. Null FSA counts as 8, as in training.
lp = np.log1p(np.array([pop.get(i, 0) for i in items], float))
fs = rc.loc[items, 'fsa_points'].fillna(8.0).values.astype(float)
tr_ = res['results'].get('val/health trade-off', {})
# Shipped health boost: test NDCG .0120 vs .0123 without it (popularity .0117), mean FSA of top-10 8.20 vs 8.64.
HEALTH_BOOST = 0.5
json.dump(dict(
    features=['knn', 'profile', 'log_pop', 'health'], weights={**res['blend_weights'], 'health': res['blend_weights']['health'] + HEALTH_BOOST},
    healthBoost=HEALTH_BOOST, tunedWeights=res['blend_weights'],
    scaling=dict(logPopMean=float(lp.mean()), logPopStd=float(lp.std()), fsaMean=float(fs.mean()), fsaStd=float(fs.std())),
    quizWeight=res['best']['quiz_weight'], healthTradeoffValidation=tr_,
    featureTransform=dict(
        knn='sum of neighbour similarity over liked recipes minus 0.5 x over disliked; clip at 0; log1p; then z-score across the catalogue for this user',
        profile='sum over recipe attributes of the user lift, divided by sqrt(attribute count + 1); then z-score across the catalogue for this user',
        log_pop='log1p(training likes), z-scored with logPopMean/logPopStd',
        health='-(FSA points), z-scored with fsaMean/fsaStd'),
    profileSmoothing=5.0, dislikePenalty=0.5,
    provenance='Trained on HUMMUS (Bolz et al., RecSys 2023; Food.com re-crawl), genuine 1-5 ratings only. '
               'Item-kNN after Sarwar et al. 2001; flavour profile after Pazzani & Billsus 2007. FSA points per DH/FSA 2016.'),
    open(f'{OUT}/meal_model.json', 'w'), indent=1)
print('recipes', len(recs))
