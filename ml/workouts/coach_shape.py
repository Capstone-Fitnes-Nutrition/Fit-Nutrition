"""Muscle groups per session and push:pull in the Liftosaur coach programs (rules_preregistration.md §6).

Usage: python -I ml/workouts/coach_shape.py <liftosaur>/programs/builtin <results.json>

Same day/exercise parsing as parse_liftosaur.py, plus the number of sets per exercise line
("3x5" -> 3, "1x5, 1x3" -> 2, a bare "5" -> 1). Body parts use the same name rules as the lifter
evaluation (workout_need_eval.body_part), so coach and lifter numbers are counted the same way.
"""
import collections
import glob
import json
import os
import re
import sys
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).parent))
import workout_need_eval as ne  # noqa: E402

MAX_EXERCISES = 6
# Reason: Liftosaur writes "Pull Up", the rules expect "pull-up". Spelling fixes plus five
# exercises the rules don't name, each mapped to the group the lifter rules would give it.
SPELLING = {'pull up': 'pull-up', 'chin up': 'chin-up', 'push up': 'push-up', 'sit up': 'sit-up',
            'step up': 'step-up', 'cable crossover': 'cable cross-over', 'face pull': 'rear delt face pull',
            'push press': 'push press overhead press', 'hip thrust': 'glute hip thrust',
            'pec deck': 'pec deck fly', 'behind the neck press': 'behind the neck shoulder press'}


def normalise(name: str) -> str:
    for a, b in SPELLING.items():
        name = name.replace(a, b)
    return name


def sets_of(rest: str) -> int:
    first = rest.split('/')[0]
    pairs = re.findall(r'(\d+)\s*x\s*\d+', first)
    if pairs:
        return sum(int(a) for a in pairs)
    tokens = [t for t in first.split(',') if re.search(r'\d', t)]
    return max(1, len(tokens))


def parse(folder: str):
    days = collections.defaultdict(list)  # (program, week, day) -> [(name, sets)]
    for f in sorted(glob.glob(os.path.join(folder, '*.md'))):
        txt = open(f, encoding='utf-8').read()
        program = os.path.basename(f)[:-3]
        week = day = 0
        for block in re.findall(r'```liftoscript\n(.*?)```', txt, re.S):
            for line in block.splitlines():
                s = line.strip()
                if s.startswith('# ') and not s.startswith('## '):
                    week += 1
                    day = 0
                    continue
                if s.startswith('## '):
                    day += 1
                    continue
                if not s or s.startswith('//') or '/' not in s or 'used: none' in s:
                    continue
                head, _, rest = s.partition('/')
                head = re.sub(r'^[A-Za-z0-9_]+:\s+', '', head.strip())
                if head.startswith('...'):
                    continue
                name = head.partition(',')[0].strip()
                name = re.sub(r'\[.*$', '', name).strip()
                if not name or not name[0].isupper() or len(name) > 60:
                    continue
                days[(program, max(week, 1), day)].append((normalise(name.lower()), sets_of(rest)))
    return days


def main() -> None:
    folder, out = sys.argv[1], sys.argv[2]
    days = parse(folder)
    programs = sorted({p for p, _, _ in days})
    groups_per_day, per_program_groups = [], collections.defaultdict(list)
    push_slots = pull_slots = push_sets = pull_sets = 0
    per_program = collections.defaultdict(lambda: [0, 0])
    unmapped = collections.Counter()
    for (program, _, _), exercises in days.items():
        parts = [ne.body_part(n) for n, _ in exercises]
        for (n, _), bp in zip(exercises, parts):
            if bp == 'other':
                unmapped[n] += 1
        for (n, k), bp in zip(exercises, parts):
            if bp in ne.PUSH:
                push_slots += 1
                push_sets += k
                per_program[program][0] += k
            elif bp in ne.PULL:
                pull_slots += 1
                pull_sets += k
                per_program[program][1] += k
        if len(exercises) >= 2:
            first = [p for p in parts[:MAX_EXERCISES] if p != 'other']
            if first:
                g = len(set(first))
                groups_per_day.append(g)
                per_program_groups[program].append(g)
    gpd = np.array(groups_per_day)
    ratios = [a / b for a, b in per_program.values() if a > 0 and b > 0]
    top_push = sorted(per_program.items(), key=lambda kv: -kv[1][0])[:8]
    res = dict(
        programs_parsed=len(programs), program_days=len(days), days_with_2plus=int(len(gpd)),
        groups_per_session=dict(
            median=float(np.median(gpd)), p25=float(np.percentile(gpd, 25)),
            p75=float(np.percentile(gpd, 75)), mean=round(float(gpd.mean()), 2),
            median_of_program_medians=float(np.median([np.median(v) for v in per_program_groups.values()])),
            histogram={str(k): int(v) for k, v in sorted(collections.Counter(gpd.tolist()).items())}),
        push_pull=dict(
            push_slots=push_slots, pull_slots=pull_slots,
            slot_ratio=round(push_slots / pull_slots, 3),
            push_sets=push_sets, pull_sets=pull_sets,
            set_ratio_pooled=round(push_sets / pull_sets, 3),
            per_program_median_set_ratio=round(float(np.median(ratios)), 3),
            programs_with_both=len(ratios)),
        biggest_push_set_programs=[[p, a, b] for p, (a, b) in top_push],
        unmapped_top=unmapped.most_common(25),
        note='Body parts from exercise names (workout_need_eval.RULES); push = chest + shoulders, pull = back.')
    with open(out, 'w') as fh:
        json.dump(res, fh, indent=1)
    print(json.dumps({k: v for k, v in res.items() if k != 'unmapped_top'}, indent=1))
    print('unmapped', res['unmapped_top'][:15])


if __name__ == '__main__':
    main()
