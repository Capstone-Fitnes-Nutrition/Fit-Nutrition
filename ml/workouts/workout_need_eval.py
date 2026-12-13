"""Test a "training need" re-rank for workouts: what you should do first, what you'll do second.

Usage: python -I ml/workouts/workout_need_eval.py <logs_dir> <coach_workout_model.json>
           <crosswalk.csv> <exercise_attributes.json> <results.json>

The engine's learned score predicts what a lifter will do. The need term adds
lambda * z(need), where need = 1 - min(1, sets this muscle group had in the last 7 days / 10),
for the five major groups (ACSM 2026: 10+ sets per muscle a week). Lambda is chosen on half
the lifters (largest guideline gain with a top-10 drop of at most 0.05) and reported on the
other half. The like-model is refit on the tuning half only, so the test half is unseen.

Main measure, per training week: mean over the five groups of min(1, weekly sets / 10). The
engine builds a session at each real session time with the same number of exercises, under the
app's rules (no group within 48 h, at most 2 per group, compound first); every exercise counts
as 3 sets for both the engine and the lifter, so only the choice of exercises differs.
"""
import collections
import csv
import json
import sys
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).parent))
import evaluate_workout_engine as ev  # noqa: E402
from real_logs import load_lifters  # noqa: E402

MAJOR = ['chest', 'back', 'shoulders', 'upper legs', 'upper arms']
PUSH, PULL = {'chest', 'shoulders'}, {'back'}
WEEKLY_TARGET, SETS_PER_EXERCISE, MAX_PER_GROUP = 10.0, 3, 2
LAMBDAS = [0.0, 0.25, 0.5, 1.0, 2.0, 4.0]
DAY = np.timedelta64(1, 'D')
rng = np.random.default_rng(1)

# Reason: ExerciseDB body parts are not on this machine; these name rules give the same
# body-part labels for the 118 model exercises (printed in the results for checking).
RULES = [('calf', 'lower legs'), ('wrist', 'lower arms'),
         ('leg curl', 'upper legs'), ('leg extension', 'upper legs'),
         ('triceps', 'upper arms'), ('pushdown', 'upper arms'), ('kickback', 'upper arms'),
         ('skull', 'upper arms'), ('close-grip bench', 'upper arms'),
         ('close grip', 'shoulders'), ('curl', 'upper arms'),
         ('crunch', 'waist'), ('sit-up', 'waist'), ('plank', 'waist'), ('leg raise', 'waist'),
         ('side bend', 'waist'), ('rollerout', 'waist'), ('side bridge', 'waist'),
         ('squat', 'upper legs'), ('lunge', 'upper legs'), ('leg press', 'upper legs'),
         ('deadlift', 'upper legs'), ('good morning', 'upper legs'), ('glute', 'upper legs'),
         ('step-up', 'upper legs'), ('hip abduction', 'upper legs'), ('swing', 'upper legs'),
         ('thruster', 'upper legs'), ('rear', 'shoulders'), ('reverse fly', 'shoulders'),
         ('shoulder press', 'shoulders'), ('overhead press', 'shoulders'),
         ('military', 'shoulders'), ('raise', 'shoulders'), ('upright row', 'shoulders'),
         ('arnold', 'shoulders'), ('clean and press', 'shoulders'),
         ('row', 'back'), ('pulldown', 'back'), ('pull-up', 'back'), ('chin-up', 'back'),
         ('back extension', 'back'), ('hyperextension', 'back'), ('shrug', 'back'),
         ('bench press', 'chest'), ('chest', 'chest'), ('fly', 'chest'), ('cross-over', 'chest'),
         ('push-up', 'chest'), ('pullover', 'chest'), ('dip', 'upper arms')]


def body_part(name: str) -> str:
    return next((bp for key, bp in RULES if key in name), 'other')


def need_vector(weekly, groups, n):
    """need per candidate from weekly sets per group; minor groups get 0."""
    return np.array([1 - min(1.0, weekly.get(groups[i], 0) / WEEKLY_TARGET)
                     if groups[i] in MAJOR else 0.0 for i in range(n)])


def guideline(weekly):
    return float(np.mean([min(1.0, weekly.get(g, 0) / WEEKLY_TARGET) for g in MAJOR]))


def push_pull(weekly):
    push = sum(weekly.get(g, 0) for g in PUSH) + 1
    pull = sum(weekly.get(g, 0) for g in PULL) + 1
    return abs(np.log2(push / pull))


def trailing(log, ts, groups, days=7):
    """Sets per group in the `days` before ts; log is a list of (ts, id, sets)."""
    out = collections.Counter()
    for t, i, k in log:
        if ts - days * DAY <= t < ts:
            out[groups[i]] += k
    return out


def build_session(k, S, gp, w, lam, groups, compound, hist, log, ts, n):
    """Greedy session like WorkoutEngineV2: 48 h rest, max 2 per group, compound first."""
    recent = {groups[i] for t, i, _ in log if ts - 2 * DAY < t < ts}
    weekly = trailing(log, ts, groups)
    picked, per = [], collections.Counter()
    pool = [i for i in range(n) if groups[i] not in recent] or list(range(n))
    while len(picked) < k and pool:
        F = ev.features(S, gp, n, picked, hist)
        cur = weekly + collections.Counter({groups[i]: SETS_PER_EXERCISE for i in picked})
        s = ev.zs(F) @ w + lam * ev.zs(need_vector(cur, groups, n)[:, None])[:, 0]
        order = [i for i in np.argsort(-s) if i in pool and per[groups[i]] < MAX_PER_GROUP]
        if not order:
            break
        nxt = next((i for i in order if compound[i]), order[0]) if not picked else order[0]
        picked.append(nxt)
        per[groups[nxt]] += 1
        pool.remove(nxt)
    return picked


def weeks_eval(lifter, S, gp, w, lam, groups, compound, n):
    """Per ISO week: (guideline, push/pull) for the engine and for the lifter's own sessions."""
    eng_log, real_log, hist = [], [], collections.Counter()
    weeks = collections.defaultdict(lambda: [collections.Counter(), collections.Counter(), 0])
    for (ts, ids) in lifter.sessions:
        ts = np.datetime64(ts.tz_localize(None))
        if len(ids) >= 2:
            pick = build_session(min(len(ids), 6), S, gp, w, lam, groups, compound, hist,
                                 eng_log, ts, n)
            wk = weeks[str(ts.astype('datetime64[W]'))]
            for i in pick:
                eng_log.append((ts, i, SETS_PER_EXERCISE))
                wk[0][groups[i]] += SETS_PER_EXERCISE
            for i in ids[:6]:
                wk[1][groups[i]] += SETS_PER_EXERCISE
            wk[2] += 1
        hist.update(ids)
    return [(guideline(e), guideline(r), push_pull(e), push_pull(r))
            for e, r, c in weeks.values() if c >= 2]


def pick_accuracy(lifters, names, S, gp, w, lam, groups, n):
    """Next-pick top-10 with the need term, need from the lifter's real logged sets."""
    hits = []
    for m in names:
        L, log, hist = lifters[m], [], collections.Counter()
        for (ts, ids), sets in zip(L.sessions, L.sets):
            ts = np.datetime64(ts.tz_localize(None))
            if len(ids) >= 2:
                weekly = trailing(log, ts, groups)
                for j, t in enumerate(ids):
                    cur = weekly + collections.Counter({groups[i]: sets.get(i, 3)
                                                        for i in ids[:j]})
                    F = ev.features(S, gp, n, ids[:j], hist)
                    s = ev.zs(F) @ w + lam * ev.zs(need_vector(cur, groups, n)[:, None])[:, 0]
                    hits.append((m, ev.rank_of(s, t, ids[:j])[0] <= 10))
            log += [(ts, i, sets.get(i, 3)) for i in ids]
            hist.update(ids)
    return hits


def boot_diff(per_a, per_b):
    """Paired bootstrap over lifters of mean(a) - mean(b); per_x: lifter -> list."""
    names = list(per_a)
    def mean(p, pick):
        return np.mean(np.concatenate([p[k] for k in pick]))
    d = [mean(per_a, pk) - mean(per_b, pk) for pk in (rng.choice(names, len(names))
                                                     for _ in range(2000))]
    return dict(diff=round(float(mean(per_a, names) - mean(per_b, names)), 3),
                ci95=[round(float(np.percentile(d, q)), 3) for q in (2.5, 97.5)])


def main() -> None:
    logs, model_path, xw, attrs_path, out = sys.argv[1:6]
    model = json.load(open(model_path))
    cands = sorted(set(model['pairs']) | {k for g in model['goal_popularity'].values() for k in g})
    idx = {c: k for k, c in enumerate(cands)}
    n = len(cands)
    with open(xw) as fh:
        id_name = {r['exercisedb_id']: r['exercisedb_name'] for r in csv.DictReader(fh)}
    facts = json.load(open(attrs_path))['exercises']
    groups = [body_part(id_name.get(c, '')) for c in cands]
    compound = [facts.get(c, {}).get('mechanic') == 'compound' for c in cands]
    lifters, _, _ = load_lifters(Path(logs), {id_name[c]: c for c in cands if c in id_name})
    for L in lifters.values():
        L.sessions = [(t, [idx[i] for i in ids]) for t, ids in L.sessions]
        L.sets = [{idx[i]: k for i, k in st.items()} for st in L.sets]
    gp = np.zeros(n)
    for k, v in model['goal_popularity'][ev.GENERAL_GOAL].items():
        gp[idx[k]] = v
    S_coach = np.zeros((n, n))
    for a, nb in model['pairs'].items():
        for b_, v in nb:
            S_coach[idx[a], idx[b_]] = S_coach[idx[b_], idx[a]] = max(S_coach[idx[a], idx[b_]], v)
    S_coach /= S_coach.max()
    names = list(rng.permutation(sorted(lifters)))
    tune, test = names[:len(names) // 2], names[len(names) // 2:]
    S, w, alpha = ev.refit(tune, lifters, S_coach, gp, n)

    def weeks(nm, lam):
        return {m: weeks_eval(lifters[m], S, gp, w, lam, groups, compound, n) for m in nm}

    def hr(nm, lam):
        return float(np.mean([h for _, h in pick_accuracy(lifters, nm, S, gp, w, lam, groups, n)]))

    grid = []
    for lam in LAMBDAS:
        wk = [x[0] for v in weeks(tune, lam).values() for x in v]
        grid.append(dict(lam=lam, guideline=round(float(np.mean(wk)), 3), HR10=round(hr(tune, lam), 3)))
    ok = [g for g in grid if g['HR10'] >= grid[0]['HR10'] - 0.05]
    lam = max(ok, key=lambda g: g['guideline'])['lam']

    w_best, w_none = weeks(test, lam), weeks(test, 0.0)
    keep = [m for m in test if w_best[m]]
    per = lambda src, k: {m: np.array([x[k] for x in src[m]]) for m in keep}  # noqa: E731
    hits_best = pick_accuracy(lifters, test, S, gp, w, lam, groups, n)
    hits_none = pick_accuracy(lifters, test, S, gp, w, 0.0, groups, n)
    ph = lambda hits: {m: np.array([h for l, h in hits if l == m], float)  # noqa: E731
                       for m in test if any(l == m for l, _ in hits)}
    res = dict(
        groups={id_name.get(c, c): g for c, g in zip(cands, groups)},
        like_model=dict(alpha=alpha, weights=[round(float(x), 3) for x in w]),
        tuning_lifters=len(tune), test_lifters=len(keep),
        test_weeks=int(sum(len(w_best[m]) for m in keep)),
        grid_on_tuning_lifters=grid, lambda_chosen=lam,
        test=dict(
            guideline_engine_with_need=round(float(np.mean([x[0] for m in keep for x in w_best[m]])), 3),
            guideline_engine_without=round(float(np.mean([x[0] for m in keep for x in w_none[m]])), 3),
            guideline_lifters_own=round(float(np.mean([x[1] for m in keep for x in w_best[m]])), 3),
            push_pull_engine_with_need=round(float(np.mean([x[2] for m in keep for x in w_best[m]])), 3),
            push_pull_engine_without=round(float(np.mean([x[2] for m in keep for x in w_none[m]])), 3),
            push_pull_lifters_own=round(float(np.mean([x[3] for m in keep for x in w_best[m]])), 3),
            HR10_with_need=round(float(np.mean([h for _, h in hits_best])), 3),
            HR10_without=round(float(np.mean([h for _, h in hits_none])), 3)),
        paired=dict(
            guideline_need_vs_without=boot_diff(per(w_best, 0), per(w_none, 0)),
            guideline_need_vs_lifters=boot_diff(per(w_best, 0), per(w_best, 1)),
            push_pull_need_minus_without=boot_diff(per(w_best, 2), per(w_none, 2)),
            HR10_need_minus_without=boot_diff(ph(hits_best), ph(hits_none))))
    with open(out, 'w') as fh:
        json.dump(res, fh, indent=1)
    print(json.dumps({k: v for k, v in res.items() if k != 'groups'}, indent=1))


if __name__ == '__main__':
    main()
