"""Learn workout recommendation signals from real coach-written programs (Liftosaur library).

Usage: python -I train_workouts.py <exercise_map_sessions.csv> <exercisedb exercises.json> <crosswalk.csv> <out_dir>

Each program is treated like a "user" and each training day like a "basket" of exercises.
Evaluation: leave-one-program-out. For every day of the held-out program, hide one exercise and rank
all candidates given (a) the rest of that day and (b) the program's other days (its "history").
Signals: pairing (item-based CF over training days, Sarwar et al. 2001), popularity by goal,
training-style profile match (attribute lifts, like the meal flavour profile), and "done before".
The blend weights (the phone's starting weights) are a logistic regression fitted across folds.
Also learns split templates (weekly structure by days/week, exercises per day, compound-first order).
"""
import sys, json, collections
import numpy as np, pandas as pd
from sklearn.linear_model import LogisticRegression

SESS, EDB, XW, OUT = sys.argv[1:5]
d = pd.read_csv(SESS, dtype={'exercisedb_id': 'string'})
d['item'] = np.where(d.exercisedb_id.notna(), 'edb:' + d.exercisedb_id.fillna(''), 'lift:' + d['name'] + '|' + d.equip.fillna(''))
edb = {x['id']: x for x in json.load(open(EDB))}
xw = pd.read_csv(XW, dtype={'exercisedb_id': str}).set_index('exercisedb_id')

def attrs(item):
    if not item.startswith('edb:'): return []
    e = edb[item[4:]]; a = ['eq:' + e['equipment'], 'bp:' + e['body_part'], 'tg:' + e['target']]
    if item[4:] in xw.index:
        r = xw.loc[item[4:]]
        mech = r.mk_mechanic if isinstance(r.mk_mechanic, str) else r.mechanic
        if isinstance(mech, str): a.append('mech:' + mech)
    return a

# unique day templates per program
d['day_key'] = d.program + '|' + d.week.astype(str) + '|' + d.day.astype(str)
days = d.groupby('day_key').agg(program=('program', 'first'), goal=('goal', 'first'), freq=('frequency', 'first'),
                                items=('item', lambda s: tuple(dict.fromkeys(s))))
days = days.drop_duplicates(['program', 'items'])
days = days[days['items'].map(len) >= 2]
items = sorted({i for t in days['items'] for i in t}); idx = {i: k for k, i in enumerate(items)}; nI = len(items)
progs = days.program.unique()
print('programs', len(progs), 'unique days', len(days), 'items', nI, flush=True)
A_vocab = sorted({a for i in items for a in attrs(i)}); av = {a: k for k, a in enumerate(A_vocab)}
ATTR = np.zeros((nI, len(A_vocab)), np.float32)
for i in items:
    for a in attrs(i): ATTR[idx[i], av[a]] = 1

def cooc(day_rows):
    X = np.zeros((len(day_rows), nI), np.float32)
    for r, t in enumerate(day_rows):
        X[r, [idx[i] for i in t]] = 1
    C = X.T @ X; pop = np.diag(C).copy()
    S = C / (np.sqrt(np.outer(pop, pop)) + 1e-9) * (C / (C + 2.0)); np.fill_diagonal(S, 0)
    return S, pop

def goal_pop(train_days, goal):
    sub = train_days[train_days.goal == goal]
    if len(sub) == 0: sub = train_days
    p = np.zeros(nI, np.float32)
    for t in sub['items']: p[[idx[i] for i in t]] += 1
    return np.log1p(p)

FEATS = ['pairing', 'goal_popularity', 'style_profile', 'done_before']
def features(S, gp, base, ctx, hist):
    c = [idx[i] for i in ctx]
    pair = np.log1p(10 * S[:, c].sum(1))
    h = np.zeros(nI, np.float32)
    for i in hist: h[idx[i]] += 1
    lc = h @ ATTR; n = h.sum()
    prof = np.log((lc + 3 * base) / (n + 3) / (base + 1e-9))
    style = ATTR @ prof / np.sqrt(ATTR.sum(1) + 1)
    done = (h > 0).astype(np.float32)
    F = np.stack([pair, gp, style, done], 1)
    return F

rows = []  # (fold, features, label, group)
evals = collections.defaultdict(lambda: [0, 0, 0])  # hits, ndcg, n
rng = np.random.default_rng(0)
cases = []
for p in progs:
    tr_days = days[days.program != p]; te_days = days[days.program == p]
    S, pop = cooc(list(tr_days['items']))
    goal = te_days.goal.iloc[0]
    gp = goal_pop(tr_days, goal)
    hall = np.zeros(nI, np.float32)
    for t in tr_days['items']: hall[[idx[i] for i in t]] += 1
    base = (hall @ ATTR) / max(hall.sum(), 1)
    for k, (_, r) in enumerate(te_days.iterrows()):
        t = list(r['items'])
        hist = [i for _, r2 in te_days.iterrows() if r2.name != r.name for i in r2['items']]
        for hidden in t:  # hide each exercise of the day in turn
            ctx = [i for i in t if i != hidden]
            F = features(S, gp, base, ctx, hist)
            cases.append((p, F, idx[hidden], [idx[i] for i in ctx]))
print('test cases', len(cases), flush=True)

def zs(F):  # per-case standardisation so weights are comparable
    return (F - F.mean(0)) / (F.std(0) + 1e-9)

def pick_rank(s, tgt):
    """Rank of the exercise they actually picked (ties count half) and the chance we score it
    above a random exercise they did not pick (AUC)."""
    t = s[tgt]; fin = np.isfinite(s)
    rank = 1 + (s > t).sum() + 0.5 * ((s == t).sum() - 1)
    return rank, 1 - (rank - 1) / max(fin.sum() - 1, 1)

def summarise(h, nd, ranks, aucs):
    n = len(ranks); ranks = np.array(ranks)
    return dict(n=n, top1=round(float((ranks <= 1).mean()), 3), HR10=round(h / n, 3), NDCG10=round(nd / n, 3),
                pick_vs_random=round(float(np.mean(aucs)), 3), median_rank=float(np.median(ranks)))

def rank_eval(scorefn, name):
    h = nd = 0; ranks = []; aucs = []
    for p, F, tgt, ctx in cases:
        s = scorefn(F).astype(float); s[ctx] = -np.inf
        top = np.argsort(-s)[:10]
        if tgt in top: h += 1; nd += 1 / np.log2(list(top).index(tgt) + 2)
        r, a = pick_rank(s, tgt); ranks.append(r); aucs.append(a)
    return summarise(h, nd, ranks, aucs)

res = {}
res['random'] = dict(top1=round(1 / nI, 4), HR10=round(10 / nI, 3), pick_vs_random=0.5, median_rank=nI / 2)
res['popularity (by goal)'] = rank_eval(lambda F: F[:, 1], 'pop')
res['pairing only (item-kNN)'] = rank_eval(lambda F: F[:, 0], 'pair')
res['style profile only'] = rank_eval(lambda F: F[:, 2], 'style')
res['done before only'] = rank_eval(lambda F: F[:, 3] + 1e-3 * F[:, 1], 'done')
# learned blend, cross-validated by program (5 folds over programs)
folds = {p: k % 5 for k, p in enumerate(rng.permutation(progs))}
def train_lr(exclude_fold):
    X, y = [], []
    for p, F, tgt, ctx in cases:
        if folds[p] == exclude_fold: continue
        Z = zs(F); neg = [i for i in range(nI) if i != tgt and i not in ctx]  # every other candidate
        X.append(Z[tgt]); y.append(1)
        for i in neg: X.append(Z[i]); y.append(0)
    return LogisticRegression(max_iter=2000).fit(np.array(X), np.array(y))
models = {f: train_lr(f) for f in range(5)}
h = nd = 0; ranks = []; aucs = []
for p, F, tgt, ctx in cases:
    s = zs(F) @ models[folds[p]].coef_[0]; s = s.astype(float); s[ctx] = -np.inf
    top = np.argsort(-s)[:10]
    if tgt in top: h += 1; nd += 1 / np.log2(list(top).index(tgt) + 2)
    r, a = pick_rank(s, tgt); ranks.append(r); aucs.append(a)
res['learned blend (5-fold by program)'] = summarise(h, nd, ranks, aucs)
final = train_lr(-1)
weights = dict(zip(FEATS, final.coef_[0].round(4).tolist())); weights['intercept'] = round(float(final.intercept_[0]), 4)
print(json.dumps(res, indent=1), weights, flush=True)

# ---------- split templates ----------
def day_type(t):
    bps = [edb[i[4:]]['body_part'] for i in t if i.startswith('edb:')]
    if not bps: return 'unknown'
    up = sum(b in ('chest', 'back', 'shoulders', 'upper arms', 'lower arms', 'neck') for b in bps)
    lo = sum(b in ('upper legs', 'lower legs') for b in bps)
    if up and lo: return 'full body'
    if lo: return 'lower'
    pushish = sum(b in ('chest', 'shoulders') for b in bps); pullish = sum(b in ('back',) for b in bps)
    if pushish and not pullish: return 'upper push'
    if pullish and not pushish: return 'upper pull'
    return 'upper'
days['type'] = days['items'].map(day_type); days['n_ex'] = days['items'].map(len)
def compound_first(t):
    m = [(xw.loc[i[4:]].mk_mechanic if i[4:] in xw.index else None) for i in t if i.startswith('edb:')]
    m = [x for x in m if isinstance(x, str)]
    return (m[0] == 'compound') if m else None
days['compound_first'] = days['items'].map(compound_first)
tmpl = {}
for f, g in days.groupby('freq'):
    tmpl[str(int(f))] = dict(programs=int(g.program.nunique()), day_types=g['type'].value_counts(normalize=True).round(3).to_dict(),
                             exercises_per_day=dict(median=float(g.n_ex.median()), p25=float(g.n_ex.quantile(.25)), p75=float(g.n_ex.quantile(.75))))
cf = days.compound_first.dropna()
tmpl['compound_first_share'] = round(float(cf.mean()), 3)
print(json.dumps(tmpl, indent=1))

# ---------- export (full corpus) ----------
S, pop = cooc(list(days['items']))
edb_items = [i for i in items if i.startswith('edb:')]
pairs = {}
for i in edb_items:
    r = S[idx[i]]; o = [j for j in np.argsort(-r)[:20] if r[j] > 0 and items[j].startswith('edb:')]
    pairs[i[4:]] = [[items[j][4:], round(float(r[j]), 4)] for j in o]
gpop = {}
for g in days.goal.unique():
    v = goal_pop(days, g); gpop[g] = {i[4:]: round(float(v[idx[i]]), 4) for i in edb_items if v[idx[i]] > 0}
json.dump(dict(source='Liftosaur built-in programs (github.com/astashov/liftosaur, AGPL-3.0; programs by their named authors). Derived pair statistics only.',
               pairs=pairs, goal_popularity=gpop, weights=weights, features=FEATS, split_templates=tmpl),
          open(f'{OUT}/workout_model.json', 'w'))
json.dump(dict(results=res, weights=weights, split_templates=tmpl, programs=int(len(progs)), days=int(len(days)), items=nI),
          open(f'{OUT}/workout_results.json', 'w'), indent=1)
