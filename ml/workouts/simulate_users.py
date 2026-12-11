"""Simulated-user test of the on-device learner (Bayesian linear regression + Thompson sampling,
as in Personalized HeartSteps, Liao et al. 2020). Simulated users are used because no public
multi-user strength-training log exists (same approach as Rosema et al. 2026).

Learner features per candidate exercise: z(pairing with today's anchor lift), z(goal popularity),
z(done before), the exercise's attribute indicators (equipment, body part) and an intercept.
Prior: general weights = trained program weights (rescaled to the 0/1 reward scale), attribute weights = 0.
The learned per-user attribute weights ARE the user's training-style profile ("likes dumbbells +0.3").
Simulated users have hidden likes/dislikes over attributes; each session they see 5 exercises and accept
each with probability sigmoid(true utility).
Usage: python -I simulate_users.py <dir with workout_model.json> <exercises.json>
"""
import sys, json
import numpy as np
OUT, EDB = sys.argv[1:3]
m = json.load(open(f'{OUT}/workout_model.json'))
edb = {x['id']: x for x in json.load(open(EDB))}
ids = sorted(set(m['pairs']) | {j for v in m['pairs'].values() for j, _ in v})
ix = {e: k for k, e in enumerate(ids)}; n = len(ids)
S = np.zeros((n, n))
for a, lst in m['pairs'].items():
    for b, w in lst: S[ix[a], ix[b]] = w
pop = np.array([max(v.get(e, 0) for v in m['goal_popularity'].values()) for e in ids])
attrs = sorted({f"eq:{edb[e]['equipment']}" for e in ids} | {f"bp:{edb[e]['body_part']}" for e in ids})
av = {a: k for k, a in enumerate(attrs)}; nA = len(attrs)
A = np.zeros((n, nA))
for e in ids: A[ix[e], av[f"eq:{edb[e]['equipment']}"]] = 1; A[ix[e], av[f"bp:{edb[e]['body_part']}"]] = 1
W = m['weights']; SCALE = 0.15
g0 = np.array([W['pairing'], W['goal_popularity'], W['done_before']]) * SCALE
rng = np.random.default_rng(42)
EXPLORE = float(sys.argv[3]) if len(sys.argv) > 3 else 0.1  # posterior covariance scale for Thompson sampling
z = lambda x: (x - x.mean()) / (x.std() + 1e-9)
sig = lambda x: 1 / (1 + np.exp(-x))
d = 3 + nA + 1

def feats(anchor, hist):
    return np.hstack([np.stack([z(np.log1p(10 * S[:, anchor])), z(pop), z((hist > 0).astype(float))], 1), A, np.ones((n, 1))])

def run(mode, users=300, sessions=30):
    acc = np.zeros(sessions); prof_err = []
    for u in range(users):
        pref = np.zeros(nA); likes = rng.choice(nA, 2, replace=False); pref[likes] = 1.5
        dis = rng.choice([k for k in range(nA) if k not in likes]); pref[dis] = -2.5
        mu0 = np.hstack([g0, np.zeros(nA), [0.5]])
        P = np.diag([25.0] * 3 + [4.0] * nA + [0.01]); b = P @ mu0; noise = 0.25
        hist = np.zeros(n)
        for s in range(sessions):
            anchor = rng.integers(n); F = feats(anchor, hist)
            if mode == 'learner':
                mean = np.linalg.solve(P, b); wt = rng.multivariate_normal(mean, EXPLORE * np.linalg.inv(P)) if EXPLORE > 0 else mean
            else:
                wt = mu0
            sc = F @ wt; sc[anchor] = -np.inf
            shown = np.argsort(-sc)[:5]
            true_u = 0.4 * z(np.log1p(10 * S[:, anchor]))[shown] + 0.2 * z(pop)[shown] + A[shown] @ pref - 1.0
            got = rng.random(5) < sig(true_u)
            acc[s] += got.mean()
            for k, i in enumerate(shown):
                x = F[i]
                if mode == 'learner':
                    P += np.outer(x, x) / noise; b += x * float(got[k]) / noise
                if got[k]: hist[i] += 1
        if mode == 'learner':
            mean = np.linalg.solve(P, b)[3:3 + nA]
            # does the learned profile rank the hidden liked attributes above the hidden disliked one?
            prof_err.append(float(np.mean([mean[l] > mean[dis] for l in likes])))
    return acc / users, (np.mean(prof_err) if prof_err else None)

fixed, _ = run('fixed'); learn, prof_ok = run('learner')
out = dict(sessions=list(range(1, 31)), trained_weights_no_learning=fixed.round(3).tolist(), learner=learn.round(3).tolist(),
           summary=dict(fixed_first5=round(fixed[:5].mean(), 3), fixed_last5=round(fixed[-5:].mean(), 3),
                        learner_first5=round(learn[:5].mean(), 3), learner_last5=round(learn[-5:].mean(), 3),
                        learned_profile_ranks_likes_above_dislike=round(prof_ok, 3)))
json.dump(out, open(f'{OUT}/simulation_results.json', 'w'), indent=1)
out['explore_scale'] = EXPLORE
json.dump(out, open(f'{OUT}/simulation_results.json', 'w'), indent=1)
print(EXPLORE, out['summary'])
