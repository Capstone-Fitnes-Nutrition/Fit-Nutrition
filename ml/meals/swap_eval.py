"""Healthier meal swap: pick the similarity floor k by the pre-set rule (ml/results/rules_preregistration.md §2).

Usage: python -I ml/meals/swap_eval.py <assets/recsys dir> <results.json>

Runs on the shipped app assets only (25,000-recipe catalogue and its item-kNN neighbour table).
Swap for pick p: among p's k most similar neighbours that are real meals, the one with the fewest
FSA points, at least 1 point fewer than p (ties: higher similarity).
Like drop = 1 - similarity(swap, p) / similarity(p's most similar neighbour, p).
k = the largest k in K whose median like drop is <= X. X = 25% (design choice); also 10% and 50%.
"""
import gzip
import json
import struct
import sys
from pathlib import Path

import numpy as np

K = [1, 3, 5, 10, 30]  # 30 = every stored neighbour ("all")
X_MAIN, X_SENS = 0.25, [0.10, 0.25, 0.50]
TOP_POPULAR = 2000
NOT_A_MEAL = {"desserts", "cookies-and-brownies", "condiments-etc", "beverages", "cakes",
              "sauces", "dips", "cocktails", "salad-dressings", "candy", "spreads",
              "savory-sauces", "frozen-desserts", "puddings-and-mousses", "bar-cookies",
              "drop-cookies", "muffins", "breads", "quick-breads", "yeast", "pies-and-tarts", "pies"}
SALT_PER_SODIUM_MG = 2.5 / 1000.0


def load(assets: Path):
    recipes = json.loads(gzip.open(assets / 'recipes.json.gzip').read())
    keys = [a['key'] for a in json.load(open(assets / 'flavour_vocab.json'))['attributes']]
    buf = (assets / 'recipe_neighbours.bin').read_bytes()
    assert buf[:4] == b'NBR1'
    count, _ = struct.unpack_from('<ii', buf, 4)
    pos, nbrs = 12, []
    for _ in range(count):
        (n,) = struct.unpack_from('<H', buf, pos)
        pos += 2
        row = [struct.unpack_from('<if', buf, pos + 8 * k) for k in range(n)]
        pos += 8 * n
        nbrs.append(sorted(row, key=lambda x: -x[1]))
    meal = [not any(keys[a].startswith('tag:') and keys[a][4:] in NOT_A_MEAL for a in r.get('attrs', []))
            for r in recipes]
    return recipes, nbrs, meal


def per100(r, field, scale=1.0):
    g, v = r.get('servingGrams'), r.get(field)
    if not g or v is None:
        return None
    return v * scale * 100.0 / g


def swap_for(i, k, recipes, nbrs, meal):
    own = recipes[i].get('fsaPoints')
    if own is None or not nbrs[i]:
        return None
    best = None
    for j, w in nbrs[i][:k]:
        f = recipes[j].get('fsaPoints')
        if not meal[j] or f is None or f > own - 1:
            continue
        if best is None or f < best[1] or (f == best[1] and w > best[2]):
            best = (j, f, w)
    if best is None:
        return None
    return best[0], 1.0 - best[2] / nbrs[i][0][1]


def summarise(picks, k, recipes, nbrs, meal):
    found, drops, fsa_p, fsa_s = 0, [], [], []
    nut = {'satFat': [], 'sugar': [], 'salt': []}
    for i in picks:
        s = swap_for(i, k, recipes, nbrs, meal)
        if s is None:
            continue
        j, drop = s
        found += 1
        drops.append(drop)
        fsa_p.append(recipes[i]['fsaPoints'])
        fsa_s.append(recipes[j]['fsaPoints'])
        for name, field, scale in (('satFat', 'satFat', 1.0), ('sugar', 'sugar', 1.0),
                                   ('salt', 'sodiumMg', SALT_PER_SODIUM_MG)):
            a, b = per100(recipes[i], field, scale), per100(recipes[j], field, scale)
            if a and b is not None and a > 0:
                nut[name].append((b - a) / a)
    return dict(
        k=k, picks=len(picks), with_swap=found, share_with_swap=round(found / len(picks), 3),
        median_like_drop=round(float(np.median(drops)), 3) if drops else None,
        mean_fsa_pick=round(float(np.mean(fsa_p)), 2) if fsa_p else None,
        mean_fsa_swap=round(float(np.mean(fsa_s)), 2) if fsa_s else None,
        median_change_per_100g={n: round(float(np.median(v)), 3) for n, v in nut.items() if v})


def main() -> None:
    assets, out = Path(sys.argv[1]), sys.argv[2]
    recipes, nbrs, meal = load(assets)
    meals = [i for i in range(len(recipes)) if meal[i] and nbrs[i]]
    popular = sorted(meals, key=lambda i: -recipes[i].get('logPop', 0.0))[:TOP_POPULAR]
    res = dict(catalogue=len(recipes), real_meals_with_neighbours=len(meals),
               stored_neighbours_max=max(len(n) for n in nbrs), X_main=X_MAIN,
               popular={}, all_meals={}, chosen_k={})
    for k in K:
        res['popular'][str(k)] = summarise(popular, k, recipes, nbrs, meal)
        res['all_meals'][str(k)] = summarise(meals, k, recipes, nbrs, meal)
    for x in X_SENS:
        ok = [k for k in K if (res['popular'][str(k)]['median_like_drop'] or 0) <= x]
        res['chosen_k'][f'X={x}'] = max(ok) if ok else None
    res['k'] = res['chosen_k'][f'X={X_MAIN}']
    with open(out, 'w') as fh:
        json.dump(res, fh, indent=1)
    print(json.dumps(res, indent=1))


if __name__ == '__main__':
    main()
