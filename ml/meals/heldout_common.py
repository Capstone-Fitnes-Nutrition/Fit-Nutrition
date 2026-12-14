"""Shared set-up for the held-out meal checks (swap_heldout_eval.py, learner_tune.py).

Rebuilds exactly what train.py builds: the catalogue (recipes with 5+ training ratings), the
item-kNN table with the tuned shrink/top-n, and the four ranking features of the shipped blend.
"""
import json

import numpy as np
import pandas as pd
import scipy.sparse as sp

K = 10
NOT_A_MEAL = {"desserts", "cookies-and-brownies", "condiments-etc", "beverages", "cakes",
              "sauces", "dips", "cocktails", "salad-dressings", "candy", "spreads",
              "savory-sauces", "frozen-desserts", "puddings-and-mousses", "bar-cookies",
              "drop-cookies", "muffins", "breads", "quick-breads", "yeast", "pies-and-tarts", "pies"}


class Data:
    def __init__(self, prepared: str, meal_results: str):
        self.tr = pd.read_parquet(f'{prepared}/train.parquet')
        self.va = pd.read_parquet(f'{prepared}/val.parquet')
        self.te = pd.read_parquet(f'{prepared}/test.parquet')
        rc = pd.read_parquet(f'{prepared}/recipes.parquet', columns=['feat', 'fsa_points'])
        vocab = pd.read_csv(f'{prepared}/vocab.csv', header=None)[0].tolist()
        mr = json.load(open(meal_results))
        _, self.shrink, self.topn = mr['best']['knn']
        bw = mr['blend_weights']
        self.W = np.array([bw['knn'], bw['profile'], bw['log_pop'], bw['health']], np.float32)
        ic = self.tr.recipe_id.value_counts()
        self.items = ic[ic >= 5].index.values
        self.iid = pd.Series(np.arange(len(self.items)), index=self.items)
        users = pd.Index(pd.concat([self.tr.member_id, self.va.member_id, self.te.member_id]).unique())
        self.uid = pd.Series(np.arange(len(users)), index=users)
        self.nU, self.nI = len(users), len(self.items)
        vid = {a: k for k, a in enumerate(vocab)}
        r, c = [], []
        feat = rc.loc[self.items, 'feat']
        self.meal = np.ones(self.nI, bool)
        for k, A in enumerate(feat):
            for a in set(A):
                if a in vid:
                    r.append(k)
                    c.append(vid[a])
                if a.startswith('tag:') and a[4:] in NOT_A_MEAL:
                    self.meal[k] = False
        self.ATTR = sp.csr_matrix((np.ones(len(r), np.float32), (r, c)), shape=(self.nI, len(vocab)))
        self.nattr = np.asarray(self.ATTR.sum(1)).ravel() + 1.0
        self.fsa = rc.loc[self.items, 'fsa_points'].fillna(8.0).values

    def mat(self, df, label):
        d = df[(df.label == label) & df.recipe_id.isin(self.iid.index)]
        m = sp.csr_matrix((np.ones(len(d), np.float32),
                           (self.uid[d.member_id].values, self.iid[d.recipe_id].values)), shape=(self.nU, self.nI))
        m.data[:] = 1
        return m

    def fit(self, hist):
        """History matrices, popularity, attribute base rates and the kNN table for one history."""
        self.P, self.N = self.mat(hist, 1), self.mat(hist, -1)
        H = self.P + self.N + self.mat(hist, 0)
        H.data[:] = 1
        self.H = H.tocsr()
        pop = np.asarray(self.P.sum(0)).ravel()
        self.lpop = np.log1p(pop).astype(np.float32)
        self.base = (np.asarray((self.P @ self.ATTR).sum(0)).ravel() / max(self.P.sum(), 1))[None, :]
        self.S = self.knn(pop)

    def knn(self, pop, block=2000):
        PT, Pc = self.P.T.tocsr(), self.P.tocsc()
        rows, cols, vals = [], [], []
        for b0 in range(0, self.nI, block):
            b1 = min(self.nI, b0 + block)
            C = (PT[b0:b1] @ Pc).tocsr()
            for r in range(b1 - b0):
                i = b0 + r
                a, b = C.indptr[r], C.indptr[r + 1]
                if b == a:
                    continue
                idx, c = C.indices[a:b], C.data[a:b]
                v = c / (np.sqrt(pop[i] * pop[idx]) + 1e-9) * (c / (c + self.shrink))
                v[idx == i] = 0
                o = np.argsort(-v)[:self.topn]
                o = o[v[o] > 0]
                rows.append(np.full(len(o), i))
                cols.append(idx[o])
                vals.append(v[o])
        return sp.csr_matrix((np.concatenate(vals).astype(np.float32),
                              (np.concatenate(rows), np.concatenate(cols))), shape=(self.nI, self.nI))

    def features(self, ub):
        """[users, items, 4]: z-scored kNN, flavour profile, popularity, health (train.py feature_block)."""
        def zrow(x):
            return (x - x.mean(1, keepdims=True)) / (x.std(1, keepdims=True) + 1e-9)
        P, N, base = self.P, self.N, self.base
        kn = (P[ub] @ self.S).toarray() - 0.5 * (N[ub] @ self.S).toarray()
        kn = zrow(np.log1p(np.clip(kn, 0, None)))
        lc = (P[ub] @ self.ATTR).toarray()
        nl = np.asarray(P[ub].sum(1))
        dc = (N[ub] @ self.ATTR).toarray()
        nd = np.asarray(N[ub].sum(1))
        lift = np.log((lc + 5.0 * base) / (nl + 5.0) / (base + 1e-9))
        dl = np.log((dc + 5.0 * base) / (nd + 5.0) / (base + 1e-9))
        prof = lift - 0.5 * np.clip(dl, 0, None) * (nd > 0)
        pr = zrow(np.asarray((self.ATTR @ prof.T.astype(np.float32)).T / np.sqrt(self.nattr), np.float32))
        lp = np.tile((self.lpop - self.lpop.mean()) / self.lpop.std(), (len(ub), 1))
        he = np.tile(-(self.fsa - self.fsa.mean()) / self.fsa.std(), (len(ub), 1))
        return np.stack([kn, pr, lp, he], -1).astype(np.float32)

    def targets(self, df, sample=None, seed=0):
        d = df[df.recipe_id.isin(self.iid.index)]
        if sample:
            d = d.sample(min(sample, len(d)), random_state=seed)
        return self.uid[d.member_id].values, self.iid[d.recipe_id].values


def top_k(S, k=K):
    top = np.argpartition(-S, k, axis=1)[:, :k]
    return np.take_along_axis(top, np.argsort(-np.take_along_axis(S, top, 1), 1), 1)


def boot_mean_diff(a, b, n=2000, seed=0):
    rng = np.random.default_rng(seed)
    d = np.asarray(a, float) - np.asarray(b, float)
    idx = rng.integers(0, len(d), (n, len(d)))
    m = d[idx].mean(1)
    return dict(diff=round(float(d.mean()), 4), ci95=[round(float(np.percentile(m, 2.5)), 4),
                                                       round(float(np.percentile(m, 97.5)), 4)])
