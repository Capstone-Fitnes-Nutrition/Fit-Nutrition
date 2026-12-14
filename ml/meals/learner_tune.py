"""Tune the meal learner's prior strength and exploration on validation (rules_preregistration.md §5).

Usage: python -I ml/meals/learner_tune.py <prepared_dir> <meal_results.json> <out.json>

Replays the on-phone Bayesian linear learner (BayesianLinearLearner, noise variance 0.25) per
user: prior mean = shipped weights (kNN .25, profile 0, popularity 1, health .5) x 0.15 plus a
bias of 0.5; prior precision c on kNN/popularity/health, c x 4/25 on profile, 0.01 on bias (the
shipped c is 25). Every rated history recipe updates it (4-5 stars reward 1, 1-2 stars reward 0,
3 stars skipped), with the same features the ranking uses. Thompson draws use covariance
scale x P^-1 as on the phone. Tuned on 4,000 validation picks (history = train), then the chosen
setting runs once on the test picks (history = train + validation).
"""
import json
import sys
from pathlib import Path

import numpy as np
import pandas as pd

sys.path.insert(0, str(Path(__file__).parent))
from heldout_common import Data, K, boot_mean_diff, top_k  # noqa: E402

PRIOR_SCALE, BIAS_PRIOR, NOISE = 0.15, 0.5, 0.25
SHIPPED_C = 25.0
CS = [1.0, 5.0, 25.0, 125.0, 625.0, 10000.0]
EXPLORE = [0.1, 0.3]
SEEDS = [0, 1, 2]
VAL_USERS = 4000
HEALTH = 0.5


def prior(d: Data, c: float):
    W = d.W.copy()
    W[3] += HEALTH
    mean = np.append(W * PRIOR_SCALE, BIAS_PRIOR)
    prec = np.array([c, c * 4 / 25, c, c, 0.01])
    return mean, prec


def posteriors(d: Data, ub, F, c):
    """Posterior precision and mean per user in the batch."""
    mean0, prec0 = prior(d, c)
    P0 = np.diag(prec0)
    b0 = prec0 * mean0
    Ps, mus = [], []
    for row, u in enumerate(ub):
        liked = d.P[u].indices
        disliked = d.N[u].indices
        items = np.concatenate([liked, disliked])
        r = np.concatenate([np.ones(len(liked)), np.zeros(len(disliked))])
        X = np.concatenate([F[row, items], np.ones((len(items), 1), np.float32)], 1).astype(float)
        P = P0 + X.T @ X / NOISE
        b = b0 + X.T @ r / NOISE
        Ps.append(P)
        mus.append(np.linalg.solve(P, b))
    return np.array(Ps), np.array(mus)


def ndcg_hits(Sc, tb):
    top = top_k(Sc)
    h = top == tb[:, None]
    return (h / np.log2(np.arange(2, K + 2))).sum(1), h.any(1).astype(float)


def run(d: Data, us, ts, configs):
    """configs: name -> (c, explore, seed). Returns per-user NDCG and HR arrays per config."""
    out = {n: ([], []) for n in configs}
    out['no learner (shipped blend)'] = ([], [])
    W = d.W.copy()
    W[3] += HEALTH
    for s0 in range(0, len(us), 300):
        ub, tb = us[s0:s0 + 300], ts[s0:s0 + 300]
        F = d.features(ub)
        seen = d.H[ub].nonzero()
        base = F @ W
        base[seen] = -np.inf
        n_, h_ = ndcg_hits(base, tb)
        out['no learner (shipped blend)'][0].extend(n_)
        out['no learner (shipped blend)'][1].extend(h_)
        cache = {}
        for name, (c, explore, seed) in configs.items():
            if c not in cache:
                cache[c] = posteriors(d, ub, F, c)
            Ps, mus = cache[c]
            w = mus.copy()
            if explore > 0:
                rng = np.random.default_rng(seed * 100003 + s0)
                for i in range(len(ub)):
                    L = np.linalg.cholesky(Ps[i])
                    w[i] = mus[i] + np.sqrt(explore) * np.linalg.solve(L.T, rng.standard_normal(5))
            Sc = np.einsum('uif,uf->ui', F, w[:, :4].astype(np.float32))
            Sc[seen] = -np.inf
            n_, h_ = ndcg_hits(Sc, tb)
            out[name][0].extend(n_)
            out[name][1].extend(h_)
    return {n: (np.array(a), np.array(b)) for n, (a, b) in out.items()}


def summary(nd, hr):
    return dict(NDCG10=round(float(nd.mean()), 5), NDCG10_se=round(float(nd.std(ddof=1) / np.sqrt(len(nd))), 5),
                HR10=round(float(hr.mean()), 4))


def main() -> None:
    prepared, mr, out = sys.argv[1:4]
    d = Data(prepared, mr)
    res = dict(prior_scale=PRIOR_SCALE, bias_prior=BIAS_PRIOR, noise_variance=NOISE, shipped_c=SHIPPED_C,
               grid_c=CS, grid_explore=EXPLORE, seeds=SEEDS, validation={}, test={})
    # ---- validation ----
    d.fit(d.tr)
    us, ts = d.targets(d.va, VAL_USERS, seed=3)
    configs = {f'c={c} explore=0': (c, 0.0, 0) for c in CS}
    configs.update({f'c={c} explore={e} seed={s}': (c, e, s) for c in CS for e in EXPLORE for s in SEEDS})
    val = run(d, us, ts, configs)
    for n, (nd, hr) in val.items():
        res['validation'][n] = summary(nd, hr)
    zero = {c: val[f'c={c} explore=0'][0] for c in CS}
    best = max(CS, key=lambda c: zero[c].mean())
    se = zero[best].std(ddof=1) / np.sqrt(len(zero[best]))
    chosen_c = max(c for c in CS if zero[c].mean() >= zero[best].mean() - se)
    explore_means = {e: np.mean([val[f'c={chosen_c} explore={e} seed={s}'][0].mean() for s in SEEDS])
                     for e in EXPLORE}
    better = [e for e, m in explore_means.items() if m > zero[chosen_c].mean() + se]
    chosen_e = max(better, key=lambda e: explore_means[e]) if better else 0.0
    res['rule'] = dict(best_c=best, best_NDCG10=round(float(zero[best].mean()), 5), one_se=round(float(se), 5),
                       chosen_c=chosen_c, explore_means_at_chosen_c={str(k): round(float(v), 5)
                                                                    for k, v in explore_means.items()},
                       chosen_explore=chosen_e)
    print(json.dumps(res['rule'], indent=1), flush=True)
    # ---- test, once ----
    d.fit(pd.concat([d.tr, d.va]))
    us, ts = d.targets(d.te)
    test_cfg = {'chosen': (chosen_c, chosen_e, 0)}
    if chosen_c != SHIPPED_C or chosen_e != 0.0:
        test_cfg['shipped (c=25, explore=0)'] = (SHIPPED_C, 0.0, 0)
    te = run(d, us, ts, test_cfg)
    for n, (nd, hr) in te.items():
        res['test'][n] = summary(nd, hr)
    res['test']['chosen minus no learner HR10'] = boot_mean_diff(te['chosen'][1], te['no learner (shipped blend)'][1])
    with open(out, 'w') as fh:
        json.dump(res, fh, indent=1)
    print(json.dumps(res['test'], indent=1))


if __name__ == '__main__':
    main()
