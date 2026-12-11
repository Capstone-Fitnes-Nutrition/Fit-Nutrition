"""Train and compare meal recommenders on HUMMUS; fit the on-device starting weights.

Usage: python -I train.py <prepared_dir> <out_dir>
Models: popularity, item-kNN (Sarwar 2001), ALS (Hu, Koren & Volinsky 2008), BPR (Rendle 2009),
flavour profile (content-based user profile, Pazzani & Billsus 2007), learned blend (logistic regression).
Protocol: time split (each user's last liked -> test, previous liked -> validation), hyper-parameters
chosen on validation only, final numbers on test with models refit on train+validation.
Metrics: HR@10, NDCG@10, catalogue coverage, mean FSA points of the top 10 (4 best .. 12 worst), and
pick metrics that read as chances rather than stars (Food.com stars are ~94% positive, so stars only
decide what counts as a pick): top1 = chance the recipe they cooked next is our #1, HR10 = chance it is
in our top 10, pick_vs_random (AUC) = chance we rank it above a random recipe they did not pick,
median_rank = where it lands out of the whole catalogue.
"""
import json, sys, time
import numpy as np, pandas as pd, scipy.sparse as sp
from implicit.als import AlternatingLeastSquares
from implicit.bpr import BayesianPersonalizedRanking
from sklearn.linear_model import LogisticRegression

D, OUT = sys.argv[1:3]
K = 10
rng = np.random.default_rng(0)
tr = pd.read_parquet(f'{D}/train.parquet'); va = pd.read_parquet(f'{D}/val.parquet'); te = pd.read_parquet(f'{D}/test.parquet')
rc = pd.read_parquet(f'{D}/recipes.parquet', columns=['feat', 'fsa_points', 'title'])
vocab = pd.read_csv(f'{D}/vocab.csv', header=None)[0].tolist()

# catalogue = recipes with >= 5 training ratings (what we would ship)
ic = tr.recipe_id.value_counts(); items = ic[ic >= 5].index.values
iid = pd.Series(np.arange(len(items)), index=items)
users = pd.Index(pd.concat([tr.member_id, va.member_id, te.member_id]).unique())
uid = pd.Series(np.arange(len(users)), index=users)
nU, nI = len(users), len(items)
log = {'catalogue_items': int(nI), 'users': int(nU)}
print(log, flush=True)

def mat(df, label):
    d = df[(df.label == label) & df.recipe_id.isin(iid.index)]
    m = sp.csr_matrix((np.ones(len(d), np.float32), (uid[d.member_id].values, iid[d.recipe_id].values)), shape=(nU, nI))
    m.data[:] = 1; return m

vid = {a: k for k, a in enumerate(vocab)}
r, c = [], []
feat = rc.loc[items, 'feat']
for k, A in enumerate(feat):
    for a in set(A):
        if a in vid: r.append(k); c.append(vid[a])
ATTR = sp.csr_matrix((np.ones(len(r), np.float32), (r, c)), shape=(nI, len(vocab)))
nattr = np.asarray(ATTR.sum(1)).ravel() + 1.0
fsa = rc.loc[items, 'fsa_points'].fillna(8.0).values

def knn_matrix(P, shrink, topn, block=2000):
    """Item-item cosine with shrinkage, top-n neighbours per item. Built in item blocks to bound memory."""
    pop = np.asarray(P.sum(0)).ravel()
    PT = P.T.tocsr(); Pc = P.tocsc()
    rows, cols, vals = [], [], []
    for b0 in range(0, nI, block):
        b1 = min(nI, b0 + block)
        C = (PT[b0:b1] @ Pc).tocsr()
        for r in range(b1 - b0):
            i = b0 + r; a, b = C.indptr[r], C.indptr[r + 1]
            if b == a: continue
            idx = C.indices[a:b]; c = C.data[a:b]
            v = c / (np.sqrt(pop[i] * pop[idx]) + 1e-9) * (c / (c + shrink))
            v[idx == i] = 0
            o = np.argsort(-v)[:topn]; o = o[v[o] > 0]
            rows.append(np.full(len(o), i)); cols.append(idx[o]); vals.append(v[o])
        del C
    return sp.csr_matrix((np.concatenate(vals).astype(np.float32), (np.concatenate(rows), np.concatenate(cols))), shape=(nI, nI))

def profile_scores(P, N, base, ub):
    lc = (P[ub] @ ATTR).toarray(); nl = np.asarray(P[ub].sum(1))
    dc = (N[ub] @ ATTR).toarray(); nd = np.asarray(N[ub].sum(1))
    a = 5.0
    lift = np.log((lc + a * base) / (nl + a) / (base + 1e-9))
    dl = np.log((dc + a * base) / (nd + a) / (base + 1e-9))
    prof = lift - 0.5 * np.clip(dl, 0, None) * (nd > 0)
    return np.asarray((ATTR @ prof.T.astype(np.float32)).T / np.sqrt(nattr), dtype=np.float32)

def evaluate(score_fn, eval_df, H, sample=None, extra=None):
    d = eval_df[eval_df.recipe_id.isin(iid.index)]
    if sample: d = d.sample(min(sample, len(d)), random_state=0)
    us = uid[d.member_id].values; ts = iid[d.recipe_id].values
    hits = ndcg = 0.0; rec_items = set(); fsas = []; ranks = []; aucs = []
    for s0 in range(0, len(us), 400):
        ub = us[s0:s0 + 400]; tb = ts[s0:s0 + 400]
        S = score_fn(ub)
        seen = H[ub]
        S[seen.nonzero()] = -np.inf
        # Reason: rank of the recipe they actually picked; ties count half so flat scores aren't flattered.
        t = S[np.arange(len(tb)), tb][:, None]
        above = (S > t).sum(1); ties = (S == t).sum(1) - 1
        rank = 1 + above + 0.5 * ties; cand = np.isfinite(S).sum(1)
        ranks.append(rank); aucs.append(1 - (rank - 1) / np.maximum(cand - 1, 1))
        top = np.argpartition(-S, K, axis=1)[:, :K]
        top = np.take_along_axis(top, np.argsort(-np.take_along_axis(S, top, 1), 1), 1)
        hit = top == tb[:, None]
        hits += hit.any(1).sum(); ndcg += (hit / np.log2(np.arange(2, K + 2))).sum()
        rec_items.update(np.unique(top).tolist()); fsas.append(fsa[top].mean(1))
    n = len(us); ranks = np.concatenate(ranks)
    return dict(n=int(n), top1=round(float((ranks <= 1).mean()), 4), HR10=round(hits / n, 4),
                NDCG10=round(ndcg / n, 4), pick_vs_random=round(float(np.concatenate(aucs).mean()), 4),
                median_rank=int(np.median(ranks)), coverage=len(rec_items),
                mean_FSA_top10=round(float(np.concatenate(fsas).mean()), 2))

def fit_all(hist_df, tune=None):
    P = mat(hist_df, 1); N = mat(hist_df, -1); H = mat(hist_df, 1) + mat(hist_df, -1) + mat(hist_df, 0)
    H.data[:] = 1; H = H.tocsr()
    pop = np.asarray(P.sum(0)).ravel(); lpop = np.log1p(pop).astype(np.float32)
    base = (np.asarray((P @ ATTR).sum(0)).ravel() / max(P.sum(), 1))[None, :]
    return P, N, H, pop, lpop, base

results = {}
t0 = time.time()
# ---------------- tuning on validation ----------------
P, N, H, pop, lpop, base = fit_all(tr)
VS = 8000
results['random'] = {'top1': round(1 / nI, 6), 'HR10': round(K / nI, 5), 'pick_vs_random': 0.5,
                     'median_rank': nI // 2}
results['val/popularity'] = evaluate(lambda ub: np.tile(lpop, (len(ub), 1)), va, H, VS)
import os
FAST = os.environ.get('FAST_TUNE')  # reuse earlier tuning results
best_knn = (0.0129, 50, 50) if FAST else None
for shrink in (() if FAST else (10, 50)):
    for topn in (50, 200):
        S = knn_matrix(P, shrink, topn)
        f = lambda ub, S=S: (P[ub] @ S).toarray() - 0.5 * (N[ub] @ S).toarray()
        rres = evaluate(f, va, H, VS); results[f'val/itemknn s{shrink} n{topn}'] = rres
        if best_knn is None or rres['NDCG10'] > best_knn[0]: best_knn = (rres['NDCG10'], shrink, topn)
print('knn', best_knn, round(time.time() - t0), flush=True)
best_als = (0.0117, 64, 0.1, 5) if FAST else None
for f_ in (() if FAST else (64, 128)):
    for reg in (0.01, 0.1):
        for alpha in (5, 20):
            m = AlternatingLeastSquares(factors=f_, regularization=reg, alpha=alpha, iterations=20, random_state=0)
            m.fit(P, show_progress=False)
            uf, itf = np.asarray(m.user_factors), np.asarray(m.item_factors)
            rres = evaluate(lambda ub: uf[ub] @ itf.T, va, H, VS); results[f'val/als f{f_} r{reg} a{alpha}'] = rres
            if best_als is None or rres['NDCG10'] > best_als[0]: best_als = (rres['NDCG10'], f_, reg, alpha)
print('als', best_als, round(time.time() - t0), flush=True)
best_bpr = (0.0025, 64, 0.01) if FAST else None
for f_ in (() if FAST else (64, 128)):
    for lr in (0.01, 0.05):
        m = BayesianPersonalizedRanking(factors=f_, learning_rate=lr, iterations=100, random_state=0)
        m.fit(P, show_progress=False)
        uf, itf = np.asarray(m.user_factors), np.asarray(m.item_factors)
        rres = evaluate(lambda ub: uf[ub] @ itf.T, va, H, VS); results[f'val/bpr f{f_} lr{lr}'] = rres
        if best_bpr is None or rres['NDCG10'] > best_bpr[0]: best_bpr = (rres['NDCG10'], f_, lr)
print('bpr', best_bpr, round(time.time() - t0), flush=True)
results['val/flavour profile only'] = evaluate(lambda ub: profile_scores(P, N, base, ub), va, H, VS)

# ---------------- learned blend (the phone's starting weights) ----------------
# Features the phone can compute: kNN taste score, flavour-profile match, log popularity, health (-FSA points).
_, shrink, topn = best_knn
S = knn_matrix(P, shrink, topn)
FEATS = ['knn', 'profile', 'log_pop', 'health']
def zrow(x): return (x - x.mean(1, keepdims=True)) / (x.std(1, keepdims=True) + 1e-9)
def feature_block(ub, P, N, S, base, lpop):
    kn = (P[ub] @ S).toarray() - 0.5 * (N[ub] @ S).toarray()
    kn = zrow(np.log1p(np.clip(kn, 0, None)))
    pr = zrow(profile_scores(P, N, base, ub))
    lp = np.tile((lpop - lpop.mean()) / lpop.std(), (len(ub), 1))
    he = np.tile(-(fsa - fsa.mean()) / fsa.std(), (len(ub), 1))
    return np.stack([kn, pr, lp, he], -1).astype(np.float32)
# Blend weights chosen by grid search on validation NDCG@10 (popularity weight fixed at 1 as the scale).
# A logistic regression on sampled negatives was tried first; it converged to ~popularity only
# (see README), because uniform negatives are mostly unpopular items. Direct ranking search fixes that.
import itertools
combos = list(itertools.product([0, .25, .5, 1, 2], [0, .1, .25], [1.0], [0, .15, .3]))
dv = va[va.recipe_id.isin(iid.index)].sample(VS, random_state=3)
us = uid[dv.member_id].values; ts = iid[dv.recipe_id].values
gh = np.zeros(len(combos)); gn = np.zeros(len(combos)); gf = np.zeros(len(combos))
for s0 in range(0, len(us), 300):
    ub, tb = us[s0:s0 + 300], ts[s0:s0 + 300]
    F = feature_block(ub, P, N, S, base, lpop); seen = H[ub].nonzero()
    for c, wc in enumerate(combos):
        Sc = F @ np.array(wc, np.float32); Sc[seen] = -np.inf
        top = np.argpartition(-Sc, K, 1)[:, :K]
        top = np.take_along_axis(top, np.argsort(-np.take_along_axis(Sc, top, 1), 1), 1)
        h = top == tb[:, None]
        gh[c] += h.any(1).sum(); gn[c] += (h / np.log2(np.arange(2, K + 2))).sum(); gf[c] += fsa[top].mean(1).sum()
    del F
results['val/blend grid'] = [dict(w=list(c), HR10=round(gh[k] / len(us), 4), NDCG10=round(gn[k] / len(us), 4),
                                  mean_FSA_top10=round(gf[k] / len(us), 2)) for k, c in enumerate(combos)]
best_c = int(np.argmax(gn))
W = np.array(combos[best_c], np.float32)
w = dict(zip(FEATS, W.tolist()))
print('blend weights', w, results['val/blend grid'][best_c], flush=True)
results['val/learned blend'] = evaluate(lambda ub: feature_block(ub, P, N, S, base, lpop) @ W, va, H, VS)

# health trade-off on validation: add lambda * health on top of the blend
trade = {}
for lam in (0.0, 0.15, 0.3, 0.5, 1.0):
    Wl = W.copy(); Wl[3] += lam
    trade[lam] = evaluate(lambda ub: feature_block(ub, P, N, S, base, lpop) @ Wl, va, H, VS)
results['val/health trade-off'] = {str(k): v for k, v in trade.items()}

# quiz (cold start): user answers = their top-5 liked attributes; rank with quiz profile + popularity
def quiz_scores(ub, wq, P, N, base, lpop):
    lc = (P[ub] @ ATTR).toarray(); nl = np.asarray(P[ub].sum(1))
    lift = np.log((lc + 5 * base) / (nl + 5) / (base + 1e-9))
    q = np.zeros_like(lift); top = np.argsort(-lift, 1)[:, :5]; np.put_along_axis(q, top, 1.0, 1)
    qs = (ATTR @ q.T).T / np.sqrt(nattr); qs = (qs - qs.mean(1, keepdims=True)) / (qs.std(1, keepdims=True) + 1e-9)
    return wq * qs + np.tile((lpop - lpop.mean()) / lpop.std(), (len(ub), 1))
# cold-start evaluation: rank for val item using ONLY quiz answers (no history), excluding nothing
EMPTY = sp.csr_matrix((nU, nI), dtype=np.float32)
qres = {}
for wq in (0.0, 0.05, 0.1, 0.2, 0.4, 0.8):
    qres[wq] = evaluate(lambda ub: quiz_scores(ub, wq, P, N, base, lpop), va, EMPTY, VS)
results['val/cold-start quiz weight'] = {str(k): v for k, v in qres.items()}
best_wq = max(qres, key=lambda k: qres[k]['NDCG10'])
print('quiz', best_wq, qres[best_wq], round(time.time() - t0), flush=True)

# ---------------- final test: refit on train+val ----------------
trv = pd.concat([tr, va])
P, N, H, pop, lpop, base = fit_all(trv)
S = knn_matrix(P, shrink, topn)
results['test/popularity'] = evaluate(lambda ub: np.tile(lpop, (len(ub), 1)), te, H)
results['test/itemknn'] = evaluate(lambda ub: (P[ub] @ S).toarray() - 0.5 * (N[ub] @ S).toarray(), te, H)
_, f_, reg, alpha = best_als
m = AlternatingLeastSquares(factors=f_, regularization=reg, alpha=alpha, iterations=20, random_state=0); m.fit(P, show_progress=False)
uf, itf = np.asarray(m.user_factors), np.asarray(m.item_factors)
results['test/als'] = evaluate(lambda ub: uf[ub] @ itf.T, te, H)
_, f_, lr = best_bpr
m = BayesianPersonalizedRanking(factors=f_, learning_rate=lr, iterations=100, random_state=0); m.fit(P, show_progress=False)
uf, itf = np.asarray(m.user_factors), np.asarray(m.item_factors)
results['test/bpr'] = evaluate(lambda ub: uf[ub] @ itf.T, te, H)
results['test/flavour profile only'] = evaluate(lambda ub: profile_scores(P, N, base, ub), te, H)
results['test/learned blend'] = evaluate(lambda ub: feature_block(ub, P, N, S, base, lpop) @ W, te, H)
for lam in (0.15, 0.5):
    Wl = W.copy(); Wl[3] += lam
    results[f'test/learned blend + health {lam}'] = evaluate(lambda ub: feature_block(ub, P, N, S, base, lpop) @ Wl, te, H)
results['test/cold-start quiz'] = evaluate(lambda ub: quiz_scores(ub, best_wq, P, N, base, lpop), te, EMPTY)
results['test/cold-start popularity'] = evaluate(lambda ub: np.tile(lpop, (len(ub), 1)), te, EMPTY)

out = dict(log=log, best=dict(knn=best_knn, als=best_als, bpr=best_bpr, quiz_weight=best_wq), blend_weights=w,
           results=results, runtime_s=round(time.time() - t0))
json.dump(out, open(f'{OUT}/meal_results.json', 'w'), indent=1, default=float)
# export artefacts for the phone
np.save(f'{OUT}/catalogue_items.npy', items)
sp.save_npz(f'{OUT}/knn_topn.npz', S)
np.save(f'{OUT}/attr_base.npy', base.ravel())
print(json.dumps({k: v for k, v in results.items() if k.startswith('test')}, indent=1, default=float))
