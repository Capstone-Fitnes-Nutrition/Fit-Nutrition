"""Test the workout guideline rules on top of the shipped engine (pass rules: ml/results/rules_preregistration.md).

Usage: python -I ml/workouts/workout_rules_eval.py <logs_dir> <coach_workout_model.json>
           <crosswalk.csv> <exercise_attributes.json> <results.json> [coach_session_shape.json]

With the optional 6th argument the cap G and the push:pull ratio come from the parsed coach
programs (rules_preregistration.md §6) instead of the tuning lifters and the coach model's
goal-popularity counts; the earlier values are then run too, as a comparison.

Rules tested (all on top of the current engine: learned like-score, training-need re-rank
lambda 0.5, no group within 48 h, at most 2 per group, compound first):
- R1 at most G distinct body parts per session, G learned from the tuning lifters
- R2 each major group about twice a week (Schoenfeld et al. 2016; Garber et al. 2011):
     need = max(volume need, 1 - min(1, sessions this week with the group / 2))
- R4 push/pull balance against the coach programs' push:pull ratio, with a slack of S sets
"""
import collections
import json
import sys
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).parent))
import evaluate_workout_engine as ev  # noqa: E402
import workout_need_eval as ne  # noqa: E402
from real_logs import load_lifters  # noqa: E402

LAMBDA = 0.5
SETS = ne.SETS_PER_EXERCISE
DAY = ne.DAY
SLACKS = [0, 3, 6]
rng = np.random.default_rng(7)


class Rules:
    """Which rules are on, and their numbers."""

    def __init__(self, cap=None, freq=False, ratio=None, slack=3):
        self.cap, self.freq, self.ratio, self.slack = cap, freq, ratio, slack


def week_state(log, ts, groups):
    """Sets per group and sessions per group in the 7 days before ts."""
    sets, sessions = collections.Counter(), collections.defaultdict(set)
    for t, i, k in log:
        if ts - 7 * DAY <= t < ts:
            sets[groups[i]] += k
            sessions[groups[i]].add(t)
    return sets, collections.Counter({g: len(v) for g, v in sessions.items()})


def need_vec(sets, sess, groups, n, freq):
    out = np.zeros(n)
    for i in range(n):
        g = groups[i]
        if g in ne.MAJOR:
            v = 1 - min(1.0, sets.get(g, 0) / ne.WEEKLY_TARGET)
            if freq:
                v = max(v, 1 - min(1.0, sess.get(g, 0) / 2.0))
            out[i] = v
    return out


def allowed(i, picked, sets, groups, rules):
    """R1 and R4 for candidate i given this session's picks and the week's sets (incl. planned)."""
    g = groups[i]
    if rules.cap is not None:
        have = {groups[j] for j in picked if groups[j] != 'other'}
        if g != 'other' and g not in have and len(have) >= rules.cap:
            return False
    if rules.ratio is not None:
        push = sum(sets.get(x, 0) for x in ne.PUSH)
        pull = sum(sets.get(x, 0) for x in ne.PULL)
        if g in ne.PUSH and push + SETS > rules.ratio * pull + rules.slack:
            return False
        if g in ne.PULL and pull + SETS > push / rules.ratio + rules.slack:
            return False
    return True


def build_session(k, S, gp, w, groups, compound, hist, log, ts, n, rules):
    recent = {groups[i] for t, i, _ in log if ts - 2 * DAY < t < ts}
    sets, sess = week_state(log, ts, groups)
    picked, per = [], collections.Counter()
    pool = [i for i in range(n) if groups[i] not in recent] or list(range(n))
    while len(picked) < k and pool:
        cur = sets + collections.Counter({groups[i]: SETS for i in picked})
        cur_sess = sess + collections.Counter({g: 1 for g in {groups[i] for i in picked}})
        F = ev.features(S, gp, n, picked, hist)
        s = ev.zs(F) @ w + LAMBDA * ev.zs(need_vec(cur, cur_sess, groups, n, rules.freq)[:, None])[:, 0]
        order = [i for i in np.argsort(-s) if i in pool and per[groups[i]] < ne.MAX_PER_GROUP]
        ok = [i for i in order if allowed(i, picked, cur, groups, rules)] or order
        if not ok:
            break
        nxt = next((i for i in ok if compound[i]), ok[0]) if not picked else ok[0]
        picked.append(nxt)
        per[groups[nxt]] += 1
        pool.remove(nxt)
    return picked


def week_measures(week_sets, week_sess):
    vol = float(np.mean([min(1.0, week_sets.get(g, 0) / ne.WEEKLY_TARGET) for g in ne.MAJOR]))
    freq = float(np.mean([week_sess.get(g, 0) >= 2 for g in ne.MAJOR]))
    return vol, freq, ne.push_pull(week_sets)


def weeks_eval(lifter, S, gp, w, groups, compound, n, rules):
    """Per ISO week with 2+ sessions: engine (vol, freq, pp) and lifter's own, plus groups per session."""
    log, hist = [], collections.Counter()
    weeks = collections.defaultdict(lambda: [collections.Counter(), collections.Counter(),
                                             collections.Counter(), collections.Counter(), 0])
    gps = []
    for ts, ids in lifter.sessions:
        ts = np.datetime64(ts.tz_localize(None))
        if len(ids) >= 2:
            pick = build_session(min(len(ids), 6), S, gp, w, groups, compound, hist, log, ts, n, rules)
            wk = weeks[str(ts.astype('datetime64[W]'))]
            for i in pick:
                log.append((ts, i, SETS))
                wk[0][groups[i]] += SETS
            for g in {groups[i] for i in pick}:
                wk[1][g] += 1
            for i in ids[:6]:
                wk[2][groups[i]] += SETS
            for g in {groups[i] for i in ids[:6]}:
                wk[3][g] += 1
            wk[4] += 1
            gps.append(len({groups[i] for i in pick if groups[i] != 'other'}))
        hist.update(ids)
    out = [week_measures(a, b) + week_measures(c, d) for a, b, c, d, cnt in weeks.values() if cnt >= 2]
    return out, gps


def pick_accuracy(lifters, names, S, gp, w, groups, n, rules):
    hits = []
    for m in names:
        L, log, hist = lifters[m], [], collections.Counter()
        for (ts, ids), sets in zip(L.sessions, L.sets):
            ts = np.datetime64(ts.tz_localize(None))
            if len(ids) >= 2:
                wsets, wsess = week_state(log, ts, groups)
                for j, t in enumerate(ids):
                    cur = wsets + collections.Counter({groups[i]: sets.get(i, 3) for i in ids[:j]})
                    cur_sess = wsess + collections.Counter({g: 1 for g in {groups[i] for i in ids[:j]}})
                    F = ev.features(S, gp, n, ids[:j], hist)
                    s = ev.zs(F) @ w + LAMBDA * ev.zs(
                        need_vec(cur, cur_sess, groups, n, rules.freq)[:, None])[:, 0]
                    blocked = [i for i in range(n) if not allowed(i, ids[:j], cur, groups, rules)]
                    if t in blocked:
                        hits.append((m, False))
                        continue
                    s = s.copy()
                    s[blocked] = -np.inf
                    hits.append((m, ev.rank_of(s, t, ids[:j])[0] <= 10))
            log += [(ts, i, sets.get(i, 3)) for i in ids]
            hist.update(ids)
    return hits


def boot(per_a, per_b):
    names = [k for k in per_a if len(per_a[k]) and len(per_b.get(k, []))]

    def mean(p, pick):
        return np.mean(np.concatenate([p[k] for k in pick]))
    d = [mean(per_a, pk) - mean(per_b, pk) for pk in (rng.choice(names, len(names)) for _ in range(2000))]
    return dict(diff=round(float(mean(per_a, names) - mean(per_b, names)), 3),
                ci95=[round(float(np.percentile(d, q)), 3) for q in (2.5, 97.5)])


def coach_push_pull(model, groups_of):
    """Push and pull exercise slots in the coach programs: goal popularity is log1p(day count)."""
    push = pull = 0.0
    for pop in model['goal_popularity'].values():
        for ex, v in pop.items():
            g = groups_of(ex)
            c = float(np.expm1(v))
            push += c if g in ne.PUSH else 0.0
            pull += c if g in ne.PULL else 0.0
    return push, pull


def main() -> None:
    logs, model_path, xw, attrs_path, out = sys.argv[1:6]
    shape = json.load(open(sys.argv[6])) if len(sys.argv) > 6 else None
    import csv
    model = json.load(open(model_path))
    cands = sorted(set(model['pairs']) | {k for g in model['goal_popularity'].values() for k in g})
    idx = {c: k for k, c in enumerate(cands)}
    n = len(cands)
    with open(xw) as fh:
        id_name = {r['exercisedb_id']: r['exercisedb_name'] for r in csv.DictReader(fh)}
    facts = json.load(open(attrs_path))['exercises']
    groups = [ne.body_part(id_name.get(c, '')) for c in cands]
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
    # Same split as workout_need_eval.py (seed 1, first half tunes).
    names = list(np.random.default_rng(1).permutation(sorted(lifters)))
    tune, test = names[:len(names) // 2], names[len(names) // 2:]
    S, w, alpha = ev.refit(tune, lifters, S_coach, gp, n)

    # R1: learned groups per session on the tuning lifters.
    per_session = [len({groups[i] for i in ids[:6] if groups[i] != 'other'})
                   for m in tune for _, ids in lifters[m].sessions if len(ids) >= 2]
    cap = int(np.median(per_session))
    # R4: coach push:pull, checked against the lifters' own sets.
    cpush, cpull = coach_push_pull(model, lambda ex: ne.body_part(id_name.get(ex, '')))
    ratio = cpush / cpull
    lpush = sum(k for m in names for st in lifters[m].sets for i, k in st.items() if groups[i] in ne.PUSH)
    lpull = sum(k for m in names for st in lifters[m].sets for i, k in st.items() if groups[i] in ne.PULL)
    old_cap, old_ratio = cap, ratio
    if shape:
        cap = int(shape['groups_per_session']['median'])
        ratio = shape['push_pull']['set_ratio_pooled']

    configs = {
        'current': Rules(),
        'R1 groups cap only': Rules(cap=cap),
        'R2 twice a week only': Rules(freq=True),
        'R4 push/pull only': Rules(ratio=ratio, slack=3),
        'all rules': Rules(cap=cap, freq=True, ratio=ratio, slack=3),
        'all rules, slack 0': Rules(cap=cap, freq=True, ratio=ratio, slack=0),
        'all rules, slack 6': Rules(cap=cap, freq=True, ratio=ratio, slack=6),
        'all rules, cap +1': Rules(cap=cap + 1, freq=True, ratio=ratio, slack=3),
    }
    if shape:
        configs['all rules, earlier values (lifter cap, coach-model ratio)'] = Rules(
            cap=old_cap, freq=True, ratio=old_ratio, slack=3)
        configs['all rules, per-program median ratio'] = Rules(
            cap=cap, freq=True, ratio=shape['push_pull']['per_program_median_set_ratio'], slack=3)
    res = dict(
        split=dict(tuning_lifters=len(tune), test_lifters=len(test), seed=1),
        like_model=dict(alpha=alpha, weights=[round(float(x), 3) for x in w]),
        learned=dict(
            groups_per_session_median_tuning_lifters=old_cap,
            groups_per_session_p25_p75=[float(np.percentile(per_session, 25)), float(np.percentile(per_session, 75))],
            sessions_counted=len(per_session),
            ratamess_2009_range_1_to_3=bool(1 <= cap <= 3),
            coach_model_goal_popularity_ratio=round(old_ratio, 3),
            coach_push_slots=round(cpush, 1), coach_pull_slots=round(cpull, 1),
            lifters_push_sets=int(lpush), lifters_pull_sets=int(lpull),
            lifters_push_pull_ratio=round(lpush / lpull, 3),
            source='coach programs (coach_session_shape.json)' if shape else 'tuning lifters + coach model',
            used_cap=cap, used_ratio=round(ratio, 3),
            coach_day_types_note='split_templates in the coach model: share of full-body days is '
                                 '.887 (3 days/week), .468 (4), .493 (5), .214 (6)'),
        test={}, paired={})
    per_hits, per_weeks = {}, {}
    for name, rules in configs.items():
        hits = pick_accuracy(lifters, test, S, gp, w, groups, n, rules)
        wk = {m: weeks_eval(lifters[m], S, gp, w, groups, compound, n, rules) for m in test}
        keep = [m for m in test if wk[m][0]]
        allw = [x for m in keep for x in wk[m][0]]
        gps = [g for m in test for g in wk[m][1]]
        res['test'][name] = dict(
            HR10=round(float(np.mean([h for _, h in hits])), 3),
            volume_coverage=round(float(np.mean([x[0] for x in allw])), 3),
            frequency_coverage=round(float(np.mean([x[1] for x in allw])), 3),
            push_pull_imbalance=round(float(np.mean([x[2] for x in allw])), 3),
            groups_per_session_median=float(np.median(gps)),
            weeks=len(allw))
        if name == 'current':
            own = dict(volume_coverage=round(float(np.mean([x[3] for x in allw])), 3),
                       frequency_coverage=round(float(np.mean([x[4] for x in allw])), 3),
                       push_pull_imbalance=round(float(np.mean([x[5] for x in allw])), 3))
            res['test']['lifters own sessions'] = own
        per_hits[name] = {m: np.array([h for l, h in hits if l == m], float) for m in test}
        per_weeks[name] = {m: np.array([x for x in wk[m][0]]) for m in keep}
        print(name, res['test'][name], flush=True)

    def col(name, k):
        return {m: v[:, k] for m, v in per_weeks[name].items() if len(v)}
    for name in configs:
        if name == 'current':
            continue
        res['paired'][name + ' minus current'] = dict(
            HR10=boot(per_hits[name], per_hits['current']),
            frequency_coverage=boot(col(name, 1), col('current', 1)),
            push_pull_imbalance=boot(col(name, 2), col('current', 2)),
            volume_coverage=boot(col(name, 0), col('current', 0)))
    p = res['paired']['all rules minus current']
    res['pass_rules'] = dict(
        P1_top10_drop_at_most_0_05=bool(-p['HR10']['diff'] <= 0.05),
        P2_more_balanced=bool(p['frequency_coverage']['ci95'][0] > 0 and p['push_pull_imbalance']['ci95'][1] < 0))
    with open(out, 'w') as fh:
        json.dump(res, fh, indent=1)
    print(json.dumps({k: v for k, v in res.items() if k != 'test'}, indent=1))


if __name__ == '__main__':
    main()
