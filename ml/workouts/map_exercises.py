"""Normalise Liftosaur program exercises and map them to ExerciseDB ids.

Usage: python -I map_exercises.py <sessions.csv> <liftosaur exercise.ts> <exercisedb exercises.json> <out_csv>
Automatic step: strip week-range suffixes, fill Liftosaur's default equipment, fuzzy-match
"<equipment> <name>" against ExerciseDB names of the same equipment. Hand overrides (MANUAL)
are applied on top and are listed in the output with source=manual.
"""
import sys, re, json, difflib
import pandas as pd
S, TS, EDB, OUT = sys.argv[1:5]
d = pd.read_csv(S)
ts = open(TS).read()
defaults = dict(re.findall(r'name: "([^"]+)",\s*\n(?:.*\n){0,3}?\s*defaultEquipment: "([^"]+)"', ts))
EQ = {'barbell': 'barbell', 'dumbbell': 'dumbbell', 'cable': 'cable', 'leveragemachine': 'leverage machine',
      'leverage machine': 'leverage machine', 'bodyweight': 'body weight', 'ezbar': 'ez barbell', 'ez bar': 'ez barbell',
      'smith': 'smith machine', 'smith machine': 'smith machine', 'kettlebell': 'kettlebell', 'band': 'band',
      'trapbar': 'trap bar', 'trap bar': 'trap bar', 'medicineball': 'medicine ball', 'medicine ball': 'medicine ball'}
d['name'] = d.exercise.str.replace(r'\[.*$', '', regex=True).str.strip()
d['equip'] = d.equipment.fillna('').str.replace(r'\[.*$', '', regex=True).str.strip().str.lower()
d.loc[d.equip == '', 'equip'] = d.loc[d.equip == '', 'name'].map(defaults).fillna('').str.lower()
d['equip'] = d.equip.map(lambda e: EQ.get(e.replace(' ', '') if e.replace(' ', '') in EQ else e, e))
edb = json.load(open(EDB))
edb = pd.DataFrame([{k: x[k] for k in ('id', 'name', 'equipment', 'body_part', 'target')} for x in edb])
# Hand-checked mappings for the most common exercises (ExerciseDB legacy ids).
MANUAL = {
 ('Squat', 'barbell'): 'barbell full squat', ('Bench Press', 'barbell'): 'barbell bench press',
 ('Deadlift', 'barbell'): 'barbell deadlift', ('Overhead Press', 'barbell'): 'barbell standing military press',
 ('Bench Press Close Grip', 'barbell'): 'barbell close-grip bench press', ('Bent Over Row', 'barbell'): 'barbell bent over row',
 ('Good Morning', 'barbell'): 'barbell good morning', ('Lat Pulldown', 'cable'): 'cable pulldown',
 ('Incline Bench Press', 'barbell'): 'barbell incline bench press', ('Bench Press', 'dumbbell'): 'dumbbell bench press',
 ('Bent Over One Arm Row', 'dumbbell'): 'dumbbell one arm bent-over row', ('Seated Row', 'cable'): 'cable seated row',
 ('Skullcrusher', 'ez barbell'): 'ez barbell lying triceps extension', ('Skullcrusher', 'barbell'): 'barbell lying triceps extension',
 ('Pull Up', 'body weight'): 'pull-up', ('Chin Up', 'body weight'): 'chin-up', ('Front Squat', 'barbell'): 'barbell front squat',
 ('Box Squat', 'barbell'): 'barbell box squat', ('Chest Fly', 'dumbbell'): 'dumbbell fly',
 ('Hanging Leg Raise', 'body weight'): 'hanging leg raise', ('Stiff Leg Deadlift', 'barbell'): 'barbell straight leg deadlift',
 ('Lunge', 'barbell'): 'barbell lunge', ('Lunge', 'dumbbell'): 'dumbbell lunge', ('Lunge', 'body weight'): 'walking lunge',
 ('Leg Press', 'leverage machine'): 'sled 45° leg press', ('Overhead Press', 'dumbbell'): 'dumbbell standing overhead press',
 ('Leg Extension', 'leverage machine'): 'lever leg extension', ('Triceps Pushdown', 'cable'): 'cable pushdown',
 ('Lateral Raise', 'dumbbell'): 'dumbbell lateral raise', ('Lateral Raise', 'cable'): 'cable lateral raise',
 ('Bicep Curl', 'dumbbell'): 'dumbbell biceps curl', ('Bicep Curl', 'barbell'): 'barbell curl', ('Bicep Curl', 'ez barbell'): 'ez barbell curl',
 ('Bicep Curl', 'cable'): 'cable curl', ('Lying Leg Curl', 'leverage machine'): 'lever lying leg curl',
 ('Seated Leg Curl', 'leverage machine'): 'lever seated leg curl', ('Ab Wheel', 'body weight'): 'wheel rollout',
 ('Hammer Curl', 'dumbbell'): 'dumbbell hammer curl', ('Incline Bench Press', 'dumbbell'): 'dumbbell incline bench press',
 ('Pendlay Row', 'barbell'): 'barbell pendlay row', ('Romanian Deadlift', 'barbell'): 'barbell romanian deadlift',
 ('Chest Dip', 'body weight'): 'chest dip', ('Triceps Dip', 'body weight'): 'triceps dip',
 ('Seated Calf Raise', 'leverage machine'): 'lever seated calf raise', ('Standing Calf Raise', 'leverage machine'): 'lever standing calf raise',
 ('Standing Calf Raise', 'barbell'): 'barbell standing calf raise', ('Standing Calf Raise', 'dumbbell'): 'dumbbell standing calf raise',
 ('Face Pull', 'cable'): 'cable rear delt row (with rope)', ('Push Press', 'barbell'): 'barbell push press',
 ('Hack Squat', 'leverage machine'): 'sled hack squat', ('Crunch', 'body weight'): 'crunch floor', ('Cable Crunch', 'cable'): 'cable kneeling crunch',
 ('Crunch', 'cable'): 'cable kneeling crunch', ('Upright Row', 'barbell'): 'barbell upright row', ('Shrug', 'barbell'): 'barbell shrug',
 ('Shrug', 'dumbbell'): 'dumbbell shrug', ('Back Extension', 'body weight'): 'hyperextension', ('Plank', 'body weight'): 'front plank with twist',
 ('Side Plank', 'body weight'): 'side bridge v. 2', ('Trap Bar Deadlift', 'trap bar'): 'trap bar deadlift',
 ('Reverse Fly', 'dumbbell'): 'dumbbell rear fly', ('Shoulder Press', 'leverage machine'): 'lever shoulder press',
 ('Chest Press', 'leverage machine'): 'lever chest press', ('T Bar Row', 'barbell'): 'lever t bar row ',
 ('Preacher Curl', 'ez barbell'): 'ez barbell preacher curl', ('Arnold Press', 'dumbbell'): 'dumbbell arnold press',
 ('Kettlebell Swing', 'kettlebell'): 'kettlebell swing', ('Hip Thrust', 'barbell'): 'barbell glute bridge',
 ('Sit Up', 'body weight'): 'sit-up v. 2', ('Incline Curl', 'dumbbell'): 'dumbbell incline curl', ('Pullover', 'dumbbell'): 'dumbbell pullover',
 ('Cable Crossover', 'cable'): 'cable cross-over variation', ('Reverse Crunch', 'body weight'): 'reverse crunch',
 ('Single Leg Deadlift', 'dumbbell'): 'dumbbell single leg deadlift', ('Triceps Extension', 'dumbbell'): 'dumbbell seated triceps extension',
 ('Triceps Extension', 'cable'): 'cable overhead triceps extension (rope attachment)', ('Incline Chest Fly', 'dumbbell'): 'dumbbell incline fly',
 ('Seated Overhead Press', 'barbell'): 'barbell seated overhead press', ('Shoulder Press', 'dumbbell'): 'dumbbell seated shoulder press',
}
# Hand-checked id overrides (used where ExerciseDB's name differs, or the fuzzy match was wrong).
ID_OVERRIDE = {
 ('Overhead Press', 'barbell'): '1456', ('Skullcrusher', 'ez barbell'): '0060', ('Box Squat', 'barbell'): '0043',
 ('Leg Press', 'leverage machine'): '0739', ('Ab Wheel', 'body weight'): '0857', ('Push Press', 'barbell'): None,
 ('Preacher Curl', 'ez barbell'): '0070', ('Sling Shot Bench Press', 'barbell'): '0025', ('Clean', 'barbell'): '0028',
 ('Safety Squat Bar Squat', 'barbell'): '0043', ('Push Up', 'body weight'): '0662', ('Hip Thrust', 'body weight'): '1409',
 ('Hip Thrust', 'barbell'): '1409', ('Bulgarian Split Squat', 'dumbbell'): '0410', ('Pec Deck', 'leverage machine'): '0596',
 ('Back Extension', 'leverage machine'): '0573', ('Hip Abductor', 'leverage machine'): '0597',
 ('Reverse Fly', 'leverage machine'): '0602',
}
name2id = {}
for _, r in edb.iterrows(): name2id.setdefault(r['name'].strip().lower(), r['id'])
keys = d.groupby(['name', 'equip']).size().rename('count').reset_index()
rows = []
for _, k in keys.iterrows():
    key = (k['name'], k.equip); src = 'auto'; score = None
    if key in ID_OVERRIDE:
        eid = ID_OVERRIDE[key]; src = 'manual' if eid else 'unmapped'; score = 1.0
    elif key in MANUAL and MANUAL[key].strip().lower() in name2id:
        eid = name2id[MANUAL[key].strip().lower()]; src = 'manual'; score = 1.0
    else:
        pool = edb[edb.equipment == k.equip] if (edb.equipment == k.equip).any() else edb
        q = f"{k.equip} {k['name']}".lower()
        best = difflib.get_close_matches(q, pool.name.str.lower().tolist(), n=1, cutoff=0.0)
        bname = best[0] if best else None
        score = difflib.SequenceMatcher(None, q, bname).ratio() if bname else 0
        eid = name2id.get(bname) if score >= 0.80 else None
        src = 'auto' if eid else 'unmapped'
    rows.append(dict(name=k['name'], equip=k.equip, count=int(k['count']), exercisedb_id=eid, source=src,
                     match_score=round(score or 0, 2)))
m = pd.DataFrame(rows).sort_values('count', ascending=False)
missing = [k for k, v in MANUAL.items() if v.strip().lower() not in name2id and k not in ID_OVERRIDE]
m['exercisedb_id'] = m.exercisedb_id.astype('string')
m.to_csv(OUT, index=False)
d = d.merge(m[['name', 'equip', 'exercisedb_id', 'source']], on=['name', 'equip'], how='left')
d.to_csv(OUT.replace('.csv', '_sessions.csv'), index=False)
tot = len(d)
print('distinct (name,equip):', len(m), 'entries:', tot)
print('mapped entries: manual %.1f%%, auto %.1f%%, unmapped %.1f%%' % tuple(100 * (d.source == s).mean() for s in ('manual', 'auto', 'unmapped')))
print('manual names not found in ExerciseDB:', missing)
