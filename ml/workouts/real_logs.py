"""Load the public Strong and Hevy exports as ordered sessions per lifter, mapped to the model's
ExerciseDB ids. Shared by the workout evaluation scripts.

One GitHub account counts as one lifter. The same export committed to several accounts (forks)
counts once, and a session already seen under another account is dropped.
"""
import collections
import csv
import difflib
import io
import re
import sys
from dataclasses import dataclass, field
from pathlib import Path

import pandas as pd

sys.path.insert(0, str(Path(__file__).parent))
from eval_real_logs import ALIASES, MATCH_CUTOFF, norm  # noqa: E402

APPS = (('strong', 'Exercise Name', 'Date'), ('hevy', 'exercise_title', 'start_time'))
MAX_EXERCISES_PER_SESSION = 15  # Reason: longer "sessions" are logging artefacts (a day merged)


@dataclass
class Lifter:
    app: str
    sessions: list = field(default_factory=list)  # (timestamp, [ids in logged order]), by time
    sets: list = field(default_factory=list)  # per session: {id: logged sets}, same order


def _rows(path: Path):
    text = path.read_text(errors='ignore')
    head = text.split('\n', 1)[0]
    delim = ';' if head.count(';') > head.count(',') else ','
    return csv.DictReader(io.StringIO(text), delimiter=delim)


def load_raw(logs: Path):
    """owner -> (app, {time string -> ordered exercise names}) plus audit counts."""
    raw = collections.defaultdict(lambda: collections.defaultdict(dict))
    app_of, owner_of = {}, {}
    files = 0
    for app, ex_col, when_col in APPS:
        for line in (logs / app / 'index.tsv').read_text().splitlines():
            repo, _, sha, private = line.split('\t')
            f = logs / app / 'files' / f'{sha}.csv'
            if private == 'true' or not f.exists():
                continue
            owner = owner_of.setdefault(sha, repo.split('/')[0].lower())
            if owner_of[sha] != repo.split('/')[0].lower():
                continue
            files += 1
            app_of.setdefault(owner, app)
            for r in _rows(f):
                ex, when = (r.get(ex_col) or '').strip(), (r.get(when_col) or '').strip()
                if ex and when:  # each row is one set
                    raw[owner][when][ex] = raw[owner][when].get(ex, 0) + 1
    return raw, app_of, files


def build_mapper(candidate_names: dict):
    """candidate_names: ExerciseDB name -> id. Returns to_id(raw name) and its cache."""
    cache = {}

    def to_id(name: str):
        if name not in cache:
            key = name.strip().lower()
            if key in ALIASES and (ALIASES[key] is None
                                   or ALIASES[key] in candidate_names.values()):
                cache[name] = ALIASES[key]  # None: checked by hand, no matching exercise
            else:
                hit = difflib.get_close_matches(norm(name), candidate_names, n=1,
                                                cutoff=MATCH_CUTOFF)
                cache[name] = candidate_names[hit[0]] if hit else None
        return cache[name]
    return to_id, cache


def load_lifters(logs: Path, candidate_names: dict):
    """Lifters with time-ordered mapped sessions, and an audit of what was kept."""
    raw, app_of, files = load_raw(logs)
    to_id, cache = build_mapper(candidate_names)
    seen, lifters = set(), {}
    audit = collections.Counter(files=files, accounts=len(raw))
    for owner in sorted(raw):
        stamps = pd.to_datetime(pd.Series(list(raw[owner])), errors='coerce', utc=True,
                                format='mixed')
        sessions = []
        for when, ts in zip(raw[owner], stamps):
            names = list(raw[owner][when])
            audit['sessions_logged'] += 1
            audit['exercise_entries'] += len(names)
            if pd.isna(ts):
                audit['sessions_bad_date'] += 1
                continue
            if len(names) > MAX_EXERCISES_PER_SESSION:
                audit['sessions_too_long'] += 1
                continue
            fp = (ts.floor('min'), tuple(names))
            if fp in seen:
                audit['sessions_duplicate'] += 1
                continue
            seen.add(fp)
            ids = list(dict.fromkeys(i for i in map(to_id, names) if i is not None))
            audit['exercise_entries_mapped'] += sum(to_id(n) is not None for n in names)
            sets = collections.Counter()
            for nm, k in raw[owner][when].items():
                if to_id(nm) is not None:
                    sets[to_id(nm)] += k
            sessions.append((ts, ids, dict(sets)))
        sessions.sort(key=lambda s: s[0])
        if sum(len(ids) >= 2 for _, ids, _ in sessions) >= 1:
            lifters[owner] = Lifter(app_of[owner], [(t, i) for t, i, _ in sessions],
                                    [st for _, _, st in sessions])
    audit['lifters_kept'] = len(lifters)
    audit['distinct_names'] = len(cache)
    audit['distinct_names_mapped'] = sum(v is not None for v in cache.values())
    fuzzy = sorted((n, cache[n]) for n in cache
                   if cache[n] is not None and n.strip().lower() not in ALIASES)
    return lifters, dict(audit), fuzzy
