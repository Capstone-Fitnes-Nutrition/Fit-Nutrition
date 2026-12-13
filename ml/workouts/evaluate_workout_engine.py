"""Evaluate the workout engine on real lifters, and fit a candidate refit of its model.

Usage: python -I ml/workouts/evaluate_workout_engine.py <logs_dir> <workout_model.json>
           <crosswalk.csv> <results.json> <refit_model.json>

What it does, following common recommender-evaluation practice:
- Next-exercise prediction in logged order, the way the app builds a session: for each position,
  rank all candidates given the exercises already done this session and only *earlier* sessions.
  Full ranking over every candidate, no sampled negatives.
- Two splits: (A) 5-fold by lifter, so test lifters are never seen in training; (B) temporal,
  each lifter's last 20% of sessions held out.
- Simple baselines that are hard to beat in the gym: popularity, "done before", "repeat recent".
- Micro and per-lifter (macro) metrics, 95% bootstrap intervals over lifters, and paired
  bootstrap tests between models.
- Mixing weight for real-lifter pairs chosen on an inner validation split of training lifters.
- A replay of the on-phone Bayesian learner (Thompson sampling) against fixed weights.
"""
import collections
import csv
import json
import sys
from pathlib import Path

import numpy as np
from sklearn.linear_model import LogisticRegression

sys.path.insert(0, str(Path(__file__).parent))
from real_logs import load_lifters  # noqa: E402

GENERAL_GOAL = 'strength_and_hypertrophy'
PRIOR_SCALE, GENERAL_PRECISION, EQUIP_PRECISION = 0.15, 25.0, 4.0
BIAS_PRIOR, BIAS_PRECISION, NOISE = 0.5, 0.01, 0.25   # same as WorkoutEngineV2 / the learner
EQUIP_WORDS = ['ez barbell', 'smith', 'barbell', 'dumbbell', 'cable', 'lever', 'band',
               'kettlebell', 'sled', 'weighted']
ALPHAS = [0.0, 0.5, 1.0, 2.0, 4.0]
rng = np.random.default_rng(0)


def zs(F):
    return (F - F.mean(0)) / (F.std(0) + 1e-9)


def cooc(days, n):
    """Shrunk cosine co-occurrence over sessions, as in train_workouts.py (Sarwar 2001)."""
    X = np.zeros((len(days), n))
    for r, d in enumerate(days):
        X[r, d] = 1
    C = X.T @ X
    pop = np.diag(C).copy()
    S = C / (np.sqrt(np.outer(pop, pop)) + 1e-9) * (C / (C + 2.0))
    np.fill_diagonal(S, 0)
    return S / (S.max() + 1e-9)


def make_cases(lifters, names, select):
    """(lifter, position, target, context, history counts, recent counts) in logged order.
    select(lifter, session index, n sessions) says which sessions are test sessions."""
    cases = []
    for name in names:
        sess = lifters[name].sessions
        hist = collections.Counter()
        for k, (_, ids) in enumerate(sess):
            if select(name, k, len(sess)) and len(ids) >= 2:
                recent = collections.Counter(i for _, v in sess[max(0, k - 5):k] for i in v)
                for j, t in enumerate(ids):
                    cases.append((name, j, t, ids[:j], dict(hist), dict(recent)))
            hist.update(ids)
    return cases


def features(S, gp, n, ctx, hist):
    pair = np.log1p(10 * S[:, ctx].sum(1)) if ctx else np.zeros(n)
    done = np.zeros(n)
    done[list(hist)] = 1
    return np.stack([pair, gp, done], 1)


def fit_lr(cases, S, gp, n):
    X, y = [], []
    for _, _, t, ctx, hist, _ in cases:
        keep = [i for i in range(n) if i not in ctx]
        X.append(zs(features(S, gp, n, ctx, hist))[keep])
        y.append(np.array([i == t for i in keep], int))
    return LogisticRegression(max_iter=3000).fit(np.concatenate(X), np.concatenate(y)).coef_[0]


def rank_of(s, t, ctx):
    s = s.astype(float).copy()
    s[ctx] = -np.inf
    return 1 + (s > s[t]).sum() + 0.5 * ((s == s[t]).sum() - 1), np.argsort(-s)[:10]


def score_all(cases, n, gp, models):
    """models: name -> (S, w). Returns name -> list of (lifter, position, rank, top10)."""
    out = collections.defaultdict(list)
    for name, j, t, ctx, hist, recent in cases:
        base = {'popularity': gp,
                'done before': features(np.zeros((n, n)), gp, n, ctx, hist)[:, 2] + 1e-3 * gp,
                'repeat recent': np.array([recent.get(i, 0) for i in range(n)]) + 1e-3 * gp}
        for m, (S, w) in models.items():
            base[m] = zs(features(S, gp, n, ctx, hist)) @ w
        for m, s in base.items():
            r, top = rank_of(s, t, ctx)
            out[m].append((name, j, r, top))
    return out


def metrics(rows, n):
    r = np.array([x[2] for x in rows])
    per = collections.defaultdict(list)
    for x in rows:
        per[x[0]].append(x[2])
    lifters = list(per)
    boot = [np.mean(np.concatenate([np.array(per[l]) <= 10 for l in rng.choice(lifters, len(lifters))]))
            for _ in range(1000)]
    hit = r <= 10
    return dict(cases=len(r), lifters=len(lifters),
                top1=round(float((r <= 1).mean()), 3), HR10=round(float(hit.mean()), 3),
                HR10_95ci=[round(float(np.percentile(boot, q)), 3) for q in (2.5, 97.5)],
                HR10_per_lifter=round(float(np.mean([np.mean(np.array(v) <= 10)
                                                     for v in per.values()])), 3),
                NDCG10=round(float(np.mean(np.where(hit, 1 / np.log2(r + 1), 0))), 3),
                MRR=round(float(np.mean(1 / r)), 3), median_rank=float(np.median(r)),
                coverage_top10=len({i for x in rows for i in x[3]}) / n)


def paired(rows_a, rows_b):
    """Bootstrap over lifters of HR@10(a) - HR@10(b) on the same cases."""
    per = collections.defaultdict(lambda: [0, 0, 0])
    for (l, _, ra, _), (_, _, rb, _) in zip(rows_a, rows_b):
        per[l][0] += ra <= 10
        per[l][1] += rb <= 10
        per[l][2] += 1
    lifters = list(per)
    diffs = []
    for _ in range(2000):
        pick = [per[l] for l in rng.choice(lifters, len(lifters))]
        tot = sum(p[2] for p in pick)
        diffs.append((sum(p[0] for p in pick) - sum(p[1] for p in pick)) / tot)
    point = (sum(p[0] for p in per.values()) - sum(p[1] for p in per.values())) / sum(
        p[2] for p in per.values())
    return dict(diff=round(point, 3), ci95=[round(float(np.percentile(diffs, q)), 3)
                                             for q in (2.5, 97.5)],
                share_below_0=round(float(np.mean(np.array(diffs) <= 0)), 4))


def by_position(rows):
    buckets = collections.defaultdict(list)
    for x in rows:
        buckets['first pick' if x[1] == 0 else 'second' if x[1] == 1 else 'third+'].append(x[2])
    return {k: round(float(np.mean(np.array(v) <= 10)), 3) for k, v in buckets.items()}


def refit(train_names, lifters, S_coach, gp, n, select=lambda *_: True):
    """Pick alpha on an inner 80/20 split of training lifters, then fit on all of them.
    select(lifter, session index, n sessions) limits training to some sessions (temporal)."""
    def days_of(names):
        return [ids for m in names for k, (_, ids) in enumerate(lifters[m].sessions)
                if len(ids) >= 2 and select(m, k, len(lifters[m].sessions))]
    names = list(rng.permutation(train_names))
    cut = int(0.8 * len(names))
    tr_cases = make_cases(lifters, names[:cut], select)
    va_cases = make_cases(lifters, names[cut:], select)
    S_real = cooc(days_of(names[:cut]), n)
    best = None
    for a in ALPHAS:
        S = S_coach + a * S_real
        w = fit_lr(tr_cases, S, gp, n)
        hr = np.mean([x[2] <= 10 for x in score_all(va_cases, n, gp, {'m': (S, w)})['m']])
        if best is None or hr > best[1]:
            best = (a, hr)
    S = S_coach + best[0] * cooc(days_of(train_names), n)
    w = fit_lr(make_cases(lifters, train_names, select), S, gp, n)
    return S, w, best[0]


# ---------------- on-phone learner replay ----------------
def equip_of(name):
    return next((e for e in EQUIP_WORDS if name.startswith(e)), 'body weight')


def learner_x(S, gp, E, ctx, hist, n):
    F = zs(features(S, gp, n, ctx, hist))
    return np.hstack([F, E, np.ones((n, 1))])


def replay(lifter, S, gp, E, w, n, cfg, learn):
    """Ranks per (session index, rank). Logged exercises reward 1.0 (completed). With
    cfg['negatives'], the first five suggestions the lifter did not do that session reward 0.0
    (treated as skipped; on a split routine some were only saved for another day)."""
    gen, eqp, explore = cfg['general_precision'], cfg['equipment_precision'], cfg['explore']
    mu0 = np.concatenate([w * PRIOR_SCALE, np.zeros(E.shape[1]), [BIAS_PRIOR]])
    P = np.diag([gen] * 3 + [eqp] * E.shape[1] + [BIAS_PRECISION])
    b = P @ mu0
    hist, out = collections.Counter(), []
    for k, (_, ids) in enumerate(lifter.sessions):
        if len(ids) >= 2:
            mean = np.linalg.solve(P, b)
            wt = (rng.multivariate_normal(mean, explore * np.linalg.inv(P))
                  if learn and explore > 0 else (mean if learn else mu0))
            updates = []
            for j, t in enumerate(ids):
                X = learner_x(S, gp, E, ids[:j], hist, n)
                r, top = rank_of(X @ wt, t, ids[:j])
                out.append((k, r))
                updates.append((X[t], 1.0))
                if j == 0 and cfg['negatives']:
                    updates += [(X[i], 0.0) for i in top[:5] if i not in ids]
            if learn:
                for x, y in updates:
                    P += np.outer(x, x) / NOISE
                    b += x * y / NOISE
        hist.update(ids)
    return out


SHIPPED_CFG = dict(general_precision=GENERAL_PRECISION, equipment_precision=EQUIP_PRECISION,
                   explore=0.1, negatives=True)
GRID = [dict(general_precision=g, equipment_precision=e, explore=x, negatives=neg)
        for g, e in ((25.0, 4.0), (100.0, 25.0), (1000.0, 100.0), (10000.0, 1000.0))
        for x in (0.0, 0.1) for neg in (True, False)]


def bucket(k):
    return '1-5' if k < 5 else '6-15' if k < 15 else '16-30' if k < 30 else '31+'


def learner_eval(lifters, names_tune, names_test, S, gp, E, w, n):
    """Tune the learner's prior strength, exploration and negatives on one half of the lifters;
    report fixed weights, the app's current settings and the tuned settings on the other half."""
    def run(names, cfg, learn):
        acc = collections.defaultdict(list)
        for m in names:
            for k, r in replay(lifters[m], S, gp, E, w, n, cfg, learn):
                acc[bucket(k)].append(r <= 10)
        return {b: round(float(np.mean(v)), 3) for b, v in sorted(acc.items())}, \
            float(np.mean([x for v in acc.values() for x in v]))
    grid = [(cfg, run(names_tune, cfg, True)[1]) for cfg in GRID]
    best = max(grid, key=lambda g: g[1])[0]
    return dict(grid_on_tuning_lifters=[dict(**c, HR10=round(h, 3)) for c, h in grid],
                chosen=best, test_lifters=len(names_test),
                fixed_weights=run(names_test, SHIPPED_CFG, False)[0],
                learner_app_settings=run(names_test, SHIPPED_CFG, True)[0],
                learner_tuned=run(names_test, best, True)[0])


# ---------------- main ----------------
def export_refit(model, S, w, idx, alpha, n_lifters, out_path, top_n=15):
    ids = list(idx)
    pairs = {}
    for a in ids:
        row = S[idx[a]]
        nb = [(ids[j], round(float(row[j]), 4)) for j in np.argsort(-row)[:top_n] if row[j] > 0]
        if nb:
            pairs[a] = nb
    out = dict(model)
    out['source'] = (model['source'] + f' Plus pairings and weights refit on {n_lifters} real '
                     'lifters (public Strong and Hevy exports, aggregate statistics only); '
                     f'real-pair mixing weight {alpha}.')
    out['pairs'] = pairs
    out['weights'] = dict(zip(['pairing', 'goal_popularity', 'done_before'],
                              [round(float(x), 4) for x in w]))
    out['weights']['style_profile'] = 0.0
    with open(out_path, 'w') as f:
        json.dump(out, f, separators=(',', ':'))


def main() -> None:
    logs, model_path, xw, res_path, refit_path = sys.argv[1:6]
    model = json.load(open(model_path))
    cands = sorted(set(model['pairs']) | {k for g in model['goal_popularity'].values() for k in g})
    idx = {c: k for k, c in enumerate(cands)}
    n = len(cands)
    with open(xw) as fh:
        id_name = {r['exercisedb_id']: r['exercisedb_name'] for r in csv.DictReader(fh)}
    lifters, audit, fuzzy = load_lifters(Path(logs), {id_name[c]: c for c in cands if c in id_name})
    for L in lifters.values():
        L.sessions = [(ts, [idx[i] for i in ids]) for ts, ids in L.sessions]
    gp = np.zeros(n)
    for k, v in model['goal_popularity'][GENERAL_GOAL].items():
        gp[idx[k]] = v
    S_coach = np.zeros((n, n))
    for a, nb in model['pairs'].items():
        for b_, v in nb:
            S_coach[idx[a], idx[b_]] = S_coach[idx[b_], idx[a]] = max(S_coach[idx[a], idx[b_]], v)
    S_coach /= S_coach.max()
    w_ship = np.array([model['weights'][f] for f in ('pairing', 'goal_popularity', 'done_before')])
    names = sorted(lifters)
    res = {'audit': audit, 'fuzzy_matches_to_check': fuzzy, 'candidates': n}

    # A: 5-fold by lifter
    folds = {m: k % 5 for k, m in enumerate(rng.permutation(names))}
    rowsA, fold_info = collections.defaultdict(list), []
    for f in range(5):
        tr = [m for m in names if folds[m] != f]
        S, w, a = refit(tr, lifters, S_coach, gp, n)
        fold_info.append(dict(alpha=a, weights=[round(float(x), 3) for x in w]))
        cases = make_cases(lifters, [m for m in names if folds[m] == f], lambda *_: True)
        for k, v in score_all(cases, n, gp, {'shipped': (S_coach, w_ship), 'refit': (S, w)}).items():
            rowsA[k] += v
    res['A_by_lifter'] = {k: metrics(v, n) for k, v in rowsA.items()}
    res['A_by_lifter_folds'] = fold_info
    res['A_by_position_HR10'] = {k: by_position(v) for k, v in rowsA.items()}
    best_base = max(('popularity', 'done before', 'repeat recent'),
                    key=lambda k: res['A_by_lifter'][k]['HR10'])
    res['A_paired'] = {'refit vs shipped': paired(rowsA['refit'], rowsA['shipped']),
                       f'refit vs {best_base}': paired(rowsA['refit'], rowsA[best_base]),
                       f'shipped vs {best_base}': paired(rowsA['shipped'], rowsA[best_base])}
    first = lambda rows: [x for x in rows if x[1] == 0]  # noqa: E731
    res['A_paired']['refit vs shipped, first pick only'] = paired(first(rowsA['refit']),
                                                                  first(rowsA['shipped']))

    # robustness on A
    rob = {}
    for app in ('strong', 'hevy'):
        keep = lambda rows: [x for x in rows if lifters[x[0]].app == app]  # noqa: E731
        rob[f'{app} only'] = paired(keep(rowsA['refit']), keep(rowsA['shipped']))
    heavy = set(sorted(names, key=lambda m: -sum(len(i) for _, i in lifters[m].sessions))[:10])
    keep = lambda rows: [x for x in rows if x[0] not in heavy]  # noqa: E731
    rob['without the 10 heaviest loggers'] = paired(keep(rowsA['refit']), keep(rowsA['shipped']))
    res['A_robustness_refit_vs_shipped'] = rob

    # B: temporal, last 20% of each lifter's sessions
    longs = [m for m in names if sum(len(i) >= 2 for _, i in lifters[m].sessions) >= 5]
    early = lambda m, k, t: k < int(0.8 * t)  # noqa: E731
    S, w, a = refit(longs, lifters, S_coach, gp, n, early)
    cases = make_cases(lifters, longs, lambda m, k, t: not early(m, k, t))
    rowsB = score_all(cases, n, gp, {'shipped': (S_coach, w_ship), 'refit': (S, w)})
    res['B_temporal'] = {k: metrics(v, n) for k, v in rowsB.items()}
    res['B_temporal_paired'] = {'refit vs shipped': paired(rowsB['refit'], rowsB['shipped']),
                                f'refit vs {best_base}': paired(rowsB['refit'], rowsB[best_base])}

    # learner replay: tune explore on half the lifters, report on the other half
    half = list(rng.permutation(names))
    tune, test = half[:len(half) // 2], half[len(half) // 2:]
    E = np.zeros((n, len(EQUIP_WORDS) + 1))
    for c in cands:
        e = equip_of(id_name.get(c, ''))
        E[idx[c], (EQUIP_WORDS + ['body weight']).index(e)] = 1
    S_t, w_t, _ = refit(tune, lifters, S_coach, gp, n)
    res['learner_with_shipped_prior'] = learner_eval(lifters, tune, test, S_coach, gp, E, w_ship, n)
    res['learner_with_refit_prior'] = learner_eval(lifters, tune, test, S_t, gp, E, w_t, n)

    # final candidate model on all lifters
    S, w, a = refit(names, lifters, S_coach, gp, n)
    export_refit(model, S, w, idx, a, len(names), refit_path)
    res['final_refit'] = dict(alpha=a, weights=dict(zip(['pairing', 'goal_popularity',
                                                         'done_before'],
                                                        [round(float(x), 4) for x in w])))
    with open(res_path, 'w') as fh:
        json.dump(res, fh, indent=1, default=str)
    print(json.dumps({k: v for k, v in res.items() if k != 'fuzzy_matches_to_check'},
                     indent=1, default=str))


if __name__ == '__main__':
    main()
