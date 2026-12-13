"""Relative-strength percentiles from OpenPowerlifting, for grounding workout levels in strength.

Usage: python -I ml/workouts/strength_levels_opl.py <openpowerlifting.csv> <out.json>

Data: OpenPowerlifting (public domain, https://www.openpowerlifting.org). We keep each lifter's
first raw (unequipped) meet, adults 18-60 with a recorded bodyweight, and report the best
successful squat, bench and deadlift divided by bodyweight, by sex. First meets are used because
they are the closest the data gets to a newly trained lifter; every lifter here still trained
enough to enter a meet, so these are competitor percentiles, not general-population ones.
"""
import json
import sys

import pandas as pd

LIFTS = {'squat': 'Best3SquatKg', 'bench': 'Best3BenchKg', 'deadlift': 'Best3DeadliftKg'}
PCTS = [0.10, 0.25, 0.50, 0.75, 0.90]


def load(path: str) -> pd.DataFrame:
    cols = ['Name', 'Sex', 'Equipment', 'Age', 'BodyweightKg', 'Date', *LIFTS.values()]
    df = pd.read_csv(path, usecols=cols, low_memory=False)
    df = df[(df.Equipment == 'Raw') & df.Sex.isin(['M', 'F'])]
    df = df[df.Age.between(18, 60) & (df.BodyweightKg > 30)]
    # Reason: a lifter's first meet is the nearest proxy for an early-stage trainee.
    return df.sort_values('Date').drop_duplicates('Name', keep='first')


def percentiles(df: pd.DataFrame) -> dict:
    out = {}
    for sex, g in df.groupby('Sex'):
        out[sex] = {}
        for lift, col in LIFTS.items():
            # failed or missing lifts are negative or empty in OPL
            ratio = (g[col] / g.BodyweightKg)[g[col] > 0]
            out[sex][lift] = {'n': int(ratio.size),
                              **{f'p{int(p * 100)}': round(float(ratio.quantile(p)), 2)
                                 for p in PCTS}}
    return out


def main() -> None:
    src, dst = sys.argv[1], sys.argv[2]
    df = load(src)
    result = {'source': 'OpenPowerlifting (public domain), first raw meet per lifter, ages 18-60',
              'lifters': int(len(df)),
              'bodyweight_ratio_percentiles': percentiles(df)}
    with open(dst, 'w') as f:
        json.dump(result, f, indent=1)
    print(json.dumps(result, indent=1))


if __name__ == '__main__':
    main()
