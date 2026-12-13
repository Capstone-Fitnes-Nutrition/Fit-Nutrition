"""Test the shipped workout model on real lifters' logs (public Strong and Hevy app exports).

Usage: python -I ml/workouts/eval_real_logs.py <logs_dir> <workout_model.json> <crosswalk.csv> <out.json>

<logs_dir> holds strong/ and hevy/, each with index.tsv (repo, path, blob sha, private) and
files/<sha>.csv. One GitHub account counts as one lifter. Raw rows never leave this script:
the output holds only counts and metrics.

Protocol (time-respecting): for every session with 3+ exercises the model knows, hide each of
those exercises in turn and rank all candidates given the rest of the session (pairing) and the
lifter's earlier sessions only (done before). The shipped model was trained on coach programs
alone, so every lifter here is unseen: this is an external test, not a refit.
A second part adds pairings learned from real lifters, scored with 5-fold cross-validation by
lifter, to see whether real logs improve on the coach-only prior.
"""
import collections
import csv
import difflib
import io
import json
import re
import sys
from pathlib import Path

import numpy as np
from sklearn.linear_model import LogisticRegression

EQUIP = {'barbell': 'barbell', 'dumbbell': 'dumbbell', 'cable': 'cable', 'machine': 'lever',
         'smith machine': 'smith', 'kettlebell': 'kettlebell', 'band': 'band',
         'ez bar': 'ez barbell', 'bodyweight': '', 'weighted': 'weighted', 'assisted': 'assisted'}
# Reason: Strong and Hevy names differ from ExerciseDB's for the most common lifts, and fuzzy
# matching alone misses them ("Squat (Barbell)" vs "barbell full squat"). Checked by hand.
ALIASES = {
    'squat (barbell)': '0043', 'back squat': '0043', 'front squat (barbell)': '0042',
    'bench press (barbell)': '0025', 'bench press (dumbbell)': '0289',
    'incline bench press (barbell)': '0047', 'incline bench press (dumbbell)': '0314',
    'deadlift (barbell)': '0032', 'sumo deadlift (barbell)': '0117',
    'romanian deadlift (barbell)': '0085', 'romanian deadlift (dumbbell)': '1459',
    'overhead press (barbell)': '1456', 'military press': '1456',
    'overhead press (dumbbell)': '0426', 'shoulder press (dumbbell)': '0405',
    'seated overhead press (dumbbell)': '0405', 'shoulder press (machine)': '0603',
    'arnold press (dumbbell)': '2137',
    'triceps pushdown (cable - straight bar)': '0201', 'tricep pushdown (rope)': '0201',
    'triceps pushdown': '0201', 'triceps rope pushdown': '0201',
    'triceps extension (cable)': '0194', 'triceps extension (dumbbell)': '2188',
    'skullcrusher (barbell)': '0060', 'skull crusher (barbell)': '0060',
    'pull up': '0652', 'pull-up': '0652', 'chin up': '1326', 'chin-up': '1326',
    'bicep curl (barbell)': '0031', 'bicep curl (dumbbell)': '0294', 'biceps curl (dumbbell)': '0294',
    'hammer curl (dumbbell)': '0313', 'preacher curl (barbell)': '0070',
    'ez bar biceps curl': '0447', 'bicep curl (cable)': '0868', 'concentration curl': '0297',
    'bent over row (barbell)': '0027', 'bent over one arm row (dumbbell)': '0292',
    'dumbbell row': '0292', 'pendlay row (barbell)': '3017',
    'seated row (cable)': '0861', 'seated cable row - v grip (cable)': '0861',
    'lat pulldown (cable)': '0198', 'lat pulldown (machine)': '0198',
    'leg press': '0739', 'leg press (machine)': '0739', 'leg extension (machine)': '0585',
    'lying leg curl (machine)': '0586', 'seated leg curl (machine)': '0599',
    'standing calf raise (machine)': '0605', 'seated calf raise (machine)': '0594',
    'cable crunch': '0175', 'crunch': '0274', 'hanging leg raise': '0472',
    'chest fly (dumbbell)': '0308', 'pec deck (machine)': '0596', 'cable crossover': '0155',
    'incline cable chest fly': '0171', 'chest press (machine)': '0577',
    'push up': '0662', 'push-up': '0662', 'hip abductor (machine)': '0597',
    'lateral raise (dumbbell)': '0334', 'lateral raise (cable)': '0178',
    'front raise (dumbbell)': '0310', 'reverse fly (dumbbell)': '0378',
    'reverse fly (machine)': '0602', 'face pull (cable)': '0203',
    'shrug (barbell)': '0095', 'shrug (dumbbell)': '0406', 'upright row (barbell)': '0120',
    'hip thrust (barbell)': '1409', 'goblet squat (kettlebell)': '1760',
    'goblet squat (dumbbell)': '1760', 'lunge (dumbbell)': '0336', 'walking lunge': '1460',
    'walking lunge (dumbbell)': '1460', 'bulgarian split squat': '0410',
    'triceps dip': '0814', 'dip': '0814', 'chest dip': '0251', 'back extension': '0489',
    'bench press - close grip (barbell)': '0030', 'bench press': '0025',
    'seated row (machine)': '0861', 'butterfly (pec deck)': '0596', 'face pull': '0203',
    'back squat (barbell)': '0043', 'barbell back squat': '0043', 'incline bench press': '0047',
    'lateral raise (dambıl)': '0334', 'decline bench press (barbell)': None,
    'decline bench press (smith machine)': None, 'calf extension (machine)': None,
    'front raise (barbell)': None, 'reverse curl (dumbbell)': None,
    'standing calf raise (bodyweight)': None,
    'good morning (barbell)': '0044', 'kettlebell swing': '0549', 'thruster (barbell)': '3305',
}
GENERAL_GOAL = 'strength_and_hypertrophy'
MATCH_CUTOFF = 0.86


def norm(name: str) -> str:
    """'Bench Press (Barbell)' -> 'barbell bench press', the ExerciseDB word order."""
    name = name.strip().lower()
    m = re.match(r'^(.*?)\s*\(([^)]*)\)\s*$', name)
    if m:
        base, eq = m.group(1), m.group(2)
        name = f'{EQUIP.get(eq, eq)} {base}'.strip()
    return re.sub(r'[^a-z0-9 ]+', ' ', name).replace('  ', ' ').strip()


def read_rows(path: Path):
    text = path.read_text(errors='ignore')
    head = text.split('\n', 1)[0]
    delim = ';' if head.count(';') > head.count(',') else ','
    return list(csv.DictReader(io.StringIO(text), delimiter=delim))


def load_sessions(logs: Path) -> dict:
    """lifter -> {session key -> ordered unique exercise names}, duplicate exports merged."""
    lifters = collections.defaultdict(lambda: collections.defaultdict(dict))
    owner_of = {}  # Reason: the same export is often committed to several accounts (forks)
    for app, ex_col, when_col in (('strong', 'Exercise Name', 'Date'),
                                  ('hevy', 'exercise_title', 'start_time')):
        for line in (logs / app / 'index.tsv').read_text().splitlines():
            repo, _, sha, private = line.split('\t')
            f = logs / app / 'files' / f'{sha}.csv'
            if private == 'true' or not f.exists():
                continue
            owner = owner_of.setdefault(sha, repo.split('/')[0].lower())
            for r in read_rows(f):
                ex, when = (r.get(ex_col) or '').strip(), (r.get(when_col) or '').strip()
                if ex and when:
                    lifters[owner][when][ex] = None
    # drop a session already seen under another account (the same log exported twice)
    seen, out = set(), {}
    for o in sorted(lifters):
        keep = {}
        for k, v in lifters[o].items():
            fp = (k[:10], tuple(v))
            if fp not in seen:
                seen.add(fp)
                keep[k] = list(v)
        if keep:
            out[o] = keep
    return out


def build_mapper(model: dict, crosswalk: Path):
    names = {}
    with open(crosswalk) as fh:
        for r in csv.DictReader(fh):
            names[r['exercisedb_id']] = r['exercisedb_name']
    cands = sorted(set(model['pairs']) | {k for g in model['goal_popularity'].values() for k in g})
    by_name = {names[c]: c for c in cands if c in names}
    cache = {}

    def to_id(raw: str):
        if raw not in cache and raw.strip().lower() in ALIASES:  # None = checked, no match
            cache[raw] = ALIASES[raw.strip().lower()]
        if raw not in cache:
            hit = difflib.get_close_matches(norm(raw), by_name, n=1, cutoff=MATCH_CUTOFF)
            cache[raw] = by_name[hit[0]] if hit else None
        return cache[raw]
    return cands, to_id, cache


def pair_matrix_from_model(model, idx):
    S = np.zeros((len(idx), len(idx)))
    for a, nbrs in model['pairs'].items():
        for b, w in nbrs:
            if a in idx and b in idx:
                S[idx[a], idx[b]] = w
    return S


def pair_matrix_from_days(days, n):
    """Same shrunk cosine co-occurrence as train_workouts.cooc (Sarwar 2001)."""
    X = np.zeros((len(days), n))
    for r, d in enumerate(days):
        X[r, d] = 1
    C = X.T @ X
    pop = np.diag(C).copy()
    S = C / (np.sqrt(np.outer(pop, pop)) + 1e-9) * (C / (C + 2.0))
    np.fill_diagonal(S, 0)
    return S


def make_cases(lifters_ids):
    """(lifter, hidden, context, earlier history) for each hideable exercise."""
    cases = []
    for lifter, sessions in lifters_ids.items():
        seen = collections.Counter()
        for _, ids in sorted(sessions.items()):
            if len(ids) >= 3:
                for h in ids:
                    cases.append((lifter, h, [i for i in ids if i != h], dict(seen)))
            seen.update(ids)
    return cases


def zs(F):
    return (F - F.mean(0)) / (F.std(0) + 1e-9)


def features(S, gp, n, ctx, hist):
    """The shipped model's features; style profile is left at 0 (its weight is 0.011)."""
    pair = np.log1p(10 * S[:, ctx].sum(1))
    done = np.zeros(n)
    done[list(hist)] = 1
    return np.stack([pair, gp, np.zeros(n), done], 1)


def score_cases(cases, n, S_of, gp, w_of):
    """Ranks of the hidden exercise for each scorer; S_of / w_of give a lifter's pairs and
    blend weights, so held-out lifters only ever see what was learned without them."""
    out = collections.defaultdict(list)
    for lifter, hid, ctx, hist in cases:
        F = features(S_of(lifter), gp, n, ctx, hist)
        scorers = {'popularity': F[:, 1], 'pairing only': F[:, 0],
                   'done before only': F[:, 3] + 1e-3 * F[:, 1], 'blend': zs(F) @ w_of(lifter)}
        for name, s in scorers.items():
            s = s.astype(float).copy()
            s[ctx] = -np.inf
            t = s[hid]
            rank = 1 + (s > t).sum() + 0.5 * ((s == t).sum() - 1)
            out[name].append((lifter, rank))
    return out


def fit_weights(cases, n, S, gp):
    """Logistic regression over every candidate, like train_workouts.train_lr."""
    X, y = [], []
    for _, hid, ctx, hist in cases:
        Z = zs(features(S, gp, n, ctx, hist))
        keep = [i for i in range(n) if i not in ctx]
        X.append(Z[keep])
        y.append(np.array([i == hid for i in keep], int))
    lr = LogisticRegression(max_iter=2000).fit(np.concatenate(X), np.concatenate(y))
    return lr.coef_[0]


def summarise(ranks, n_cands, rng):
    lifters = sorted({l for l, _ in ranks})
    per = collections.defaultdict(list)
    for l, r in ranks:
        per[l].append(r)
    r = np.array([x for _, x in ranks])
    hr = float((r <= 10).mean())
    boots = []
    for _ in range(1000):  # bootstrap over lifters, since one lifter's cases are not independent
        pick = rng.choice(lifters, len(lifters))
        rr = np.concatenate([per[l] for l in pick])
        boots.append((rr <= 10).mean())
    return dict(cases=len(r), top1=round(float((r <= 1).mean()), 3), HR10=round(hr, 3),
                HR10_95ci=[round(float(np.percentile(boots, 2.5)), 3),
                           round(float(np.percentile(boots, 97.5)), 3)],
                pick_vs_random=round(float(np.mean(1 - (r - 1) / (n_cands - 1))), 3),
                median_rank=float(np.median(r)))


def main() -> None:
    logs, model_path, xw, out = Path(sys.argv[1]), sys.argv[2], Path(sys.argv[3]), sys.argv[4]
    model = json.load(open(model_path))
    cands, to_id, cache = build_mapper(model, xw)
    idx = {c: k for k, c in enumerate(cands)}
    n = len(cands)
    raw = load_sessions(logs)
    lifters = {}
    for o, sessions in raw.items():
        mapped = {k: list(dict.fromkeys(idx[to_id(e)] for e in v if to_id(e) in idx))
                  for k, v in sessions.items()}
        if any(len(v) >= 3 for v in mapped.values()):
            lifters[o] = mapped
    w = np.array([model['weights'][f] for f in model['features']])
    gp = np.zeros(n)
    for k, v in model['goal_popularity'][GENERAL_GOAL].items():
        gp[idx[k]] = v
    rng = np.random.default_rng(0)
    cases = make_cases(lifters)

    S_coach = pair_matrix_from_model(model, idx)
    external = score_cases(cases, n, lambda _: S_coach, gp, lambda _: w)

    # Part 2: coach pairs plus pairs learned from real lifters in the other 4 folds
    folds = {l: k % 5 for k, l in enumerate(rng.permutation(sorted(lifters)))}
    S_fold = {}
    for f in range(5):
        days = [v for l, s in lifters.items() if folds[l] != f for v in s.values() if len(v) >= 2]
        S_real = pair_matrix_from_days(days, n)
        S_fold[f] = S_coach / (S_coach.max() + 1e-9) + S_real / (S_real.max() + 1e-9)
    combined = score_cases(cases, n, lambda l: S_fold[folds[l]], gp, lambda _: w)

    # Part 3: also refit the blend weights on the other folds' lifters
    w_fold = {f: fit_weights([c for c in cases if folds[c[0]] != f], n, S_fold[f], gp)
              for f in range(5)}
    refit = score_cases(cases, n, lambda l: S_fold[folds[l]], gp, lambda l: w_fold[folds[l]])
    S_all = S_coach / (S_coach.max() + 1e-9)
    days_all = [v for s in lifters.values() for v in s.values() if len(v) >= 2]
    S_real_all = pair_matrix_from_days(days_all, n)
    S_all = S_all + S_real_all / (S_real_all.max() + 1e-9)
    w_final = fit_weights(cases, n, S_all, gp)

    unmapped = collections.Counter()
    for s in raw.values():
        for v in s.values():
            for e in v:
                if to_id(e) is None:
                    unmapped[e] += 1
    res = {
        'source': 'Public Strong and Hevy exports on GitHub; one account = one lifter; '
                  'aggregates only',
        'lifters_with_logs': len(raw),
        'lifters_tested': len(lifters),
        'sessions_tested': sum(1 for s in lifters.values() for v in s.values() if len(v) >= 3),
        'candidates': n,
        'distinct_exercise_names': len(cache),
        'names_mapped': sum(v is not None for v in cache.values()),
        'external_test_shipped_model': {k: summarise(v, n, rng) for k, v in external.items()},
        'random': {'top1': round(1 / n, 4), 'HR10': round(10 / n, 3), 'pick_vs_random': 0.5},
        'coach_plus_real_pairs_5fold_by_lifter': {
            k: summarise(v, n, rng) for k, v in combined.items()
            if k in ('pairing only', 'blend')},
        'coach_plus_real_pairs_and_refit_weights_5fold_by_lifter': summarise(
            refit['blend'], n, rng),
        'shipped_weights': dict(zip(model['features'], w.round(4).tolist())),
        'refit_weights_all_lifters': dict(zip(model['features'], w_final.round(4).tolist())),
        'refit_weights_by_fold': {f: v.round(4).tolist() for f, v in w_fold.items()},
        'top_unmapped_names': unmapped.most_common(25),
    }
    with open(out, 'w') as fh:
        json.dump(res, fh, indent=1)
    print(json.dumps(res, indent=1))


if __name__ == '__main__':
    main()
