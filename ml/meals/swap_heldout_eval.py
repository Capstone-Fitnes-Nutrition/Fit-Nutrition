"""Held-out like vs health of the main pick list and its healthier-swap list (rules_preregistration.md §4).

Usage: python -I ml/meals/swap_heldout_eval.py <prepared_dir> <meal_results.json> <out.json>

History = train + validation, test pick = each user's last liked recipe (as train.py's test).
Main list: shipped blend (kNN .25, popularity 1, health .5) top 10. Swap list: each pick replaced
by its swap (k = 5 most similar kNN neighbours that are real meals, fewest FSA points, at least
1 point fewer), otherwise the pick stays.
"""
import json
import sys
from pathlib import Path

import numpy as np
import pandas as pd

sys.path.insert(0, str(Path(__file__).parent))
from heldout_common import Data, K, boot_mean_diff, top_k  # noqa: E402

HEALTH = 0.5
SWAP_K = 5
X = 0.25


def swap_table(d: Data):
    """swap[i] = healthier neighbour of i, or i itself when there is none."""
    swap = np.arange(d.nI)
    S = d.S.tocsr()
    for i in range(d.nI):
        a, b = S.indptr[i], S.indptr[i + 1]
        if a == b:
            continue
        nb, w = S.indices[a:b], S.data[a:b]
        o = np.argsort(-w)[:SWAP_K]
        best = None
        for j, wj in zip(nb[o], w[o]):
            if not d.meal[j] or d.fsa[j] > d.fsa[i] - 1:
                continue
            if best is None or d.fsa[j] < d.fsa[best[0]] or (d.fsa[j] == d.fsa[best[0]] and wj > best[1]):
                best = (j, wj)
        if best is not None:
            swap[i] = best[0]
    return swap


def main() -> None:
    prepared, mr, out = sys.argv[1:4]
    d = Data(prepared, mr)
    d.fit(pd.concat([d.tr, d.va]))
    swap = swap_table(d)
    W = d.W.copy()
    W[3] += HEALTH
    us, ts = d.targets(d.te)
    hit_main, hit_swap, hit_slot, fsa_main, fsa_swap, swapped = [], [], [], [], [], []
    for s0 in range(0, len(us), 400):
        ub, tb = us[s0:s0 + 400], ts[s0:s0 + 400]
        Sc = d.features(ub) @ W
        Sc[d.H[ub].nonzero()] = -np.inf
        top = top_k(Sc)
        sw = swap[top]
        hit_main += (top == tb[:, None]).any(1).tolist()
        hit_swap += (sw == tb[:, None]).any(1).tolist()
        hit_slot += ((sw == tb[:, None]) & (sw != top)).any(1).tolist()
        fsa_main += d.fsa[top].mean(1).tolist()
        fsa_swap += d.fsa[sw].mean(1).tolist()
        swapped += (sw != top).mean(1).tolist()
    hm, hs = float(np.mean(hit_main)), float(np.mean(hit_swap))
    res = dict(
        test_users=len(us), catalogue=int(d.nI), knn=dict(shrink=d.shrink, topn=d.topn), swap_k=SWAP_K,
        health_weight=HEALTH, X=X,
        main=dict(HR10=round(hm, 4), mean_FSA_top10=round(float(np.mean(fsa_main)), 2)),
        swap_list=dict(HR10=round(hs, 4), mean_FSA_top10=round(float(np.mean(fsa_swap)), 2),
                       share_of_slots_swapped=round(float(np.mean(swapped)), 3)),
        real_pick_is_a_swap=round(float(np.mean(hit_slot)), 4),
        HR10_swap_minus_main=boot_mean_diff(hit_swap, hit_main),
        relative_HR10_drop=round((hm - hs) / hm, 3) if hm else None)
    res['claim_little_like_cost'] = bool(res['relative_HR10_drop'] is not None and res['relative_HR10_drop'] <= X)
    with open(out, 'w') as fh:
        json.dump(res, fh, indent=1)
    print(json.dumps(res, indent=1))


if __name__ == '__main__':
    main()
