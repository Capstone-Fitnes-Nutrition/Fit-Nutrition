"""Parse Liftosaur built-in program markdown files into one row per prescribed exercise.
Usage: python -I parse_liftosaur.py <liftosaur>/programs/builtin out.csv
"""
import sys, re, os, json, glob
d = sys.argv[1]; out = sys.argv[2]
rows = []
for f in sorted(glob.glob(os.path.join(d, '*.md'))):
    txt = open(f, encoding='utf-8').read()
    meta = {}
    m = re.match(r'---\n(.*?)\n---', txt, re.S)
    if m:
        for line in m.group(1).splitlines():
            if ':' in line:
                k, v = line.split(':', 1); meta[k.strip()] = v.strip().strip('"')
    blocks = re.findall(r'```liftoscript\n(.*?)```', txt, re.S)
    week = 0; day = 0
    for b in blocks:
        for line in b.splitlines():
            s = line.strip()
            if s.startswith('# Week') or (s.startswith('# ') and not s.startswith('## ')):
                week += 1; day = 0; continue
            if s.startswith('## '):
                day += 1; continue
            if not s or s.startswith('//'): continue
            if '/' not in s: continue
            if 'used: none' in s: continue
            head = s.split('/')[0].strip()
            if head.startswith('...'): continue
            # strip label "t1: "
            head = re.sub(r'^[A-Za-z0-9_]+:\s+', '', head)
            name, _, equip = head.partition(',')
            name = name.strip(); equip = equip.strip()
            if not name or not name[0].isupper() or len(name) > 60: continue
            rows.append(dict(program=meta.get('id', os.path.basename(f)), author=meta.get('author',''), goal=meta.get('goal',''),
                             frequency=meta.get('frequency',''), week=max(week,1), day=day, exercise=name, equipment=equip))
if out.endswith('.csv'):
    import csv
    with open(out, 'w', newline='') as f:
        w = csv.DictWriter(f, fieldnames=['program', 'author', 'goal', 'frequency', 'week', 'day', 'exercise', 'equipment'])
        w.writeheader(); w.writerows(rows)
else:
    json.dump(rows, open(out, 'w'), indent=0)
print(len(rows))
