"""Compare paired launch-to-menu measurements. No launcher or game data is read."""
import argparse
import csv
from math import isfinite
from statistics import median


def summarize(rows, target=60.0):
    if not isfinite(target) or target <= 0:
        raise ValueError("Target must be a positive number of seconds")
    controls, trials = [], []
    for line, row in enumerate(rows, 2):
        if len(row) != 2:
            raise ValueError(f"Line {line} needs a control and a trial time")
        try:
            a, b = map(float, row)
        except ValueError:
            raise ValueError(f"Incomplete or invalid measurement on line {line}") from None
        if not (isfinite(a) and isfinite(b) and a > 0 and b > 0):
            raise ValueError(f"Use positive finite times on line {line}")
        controls.append(a)
        trials.append(b)
    if len(trials) < 3:
        raise ValueError("Provide at least three complete pairs")
    savings = [a - b for a, b in zip(controls, trials)]
    return dict(pairs=len(trials), control=median(controls), trial=median(trials),
                saving=median(savings), faster=sum(x > 0 for x in savings),
                minimum=min(trials), maximum=max(trials),
                under=sum(t < target for t in trials))


def read(source, target):
    reader = csv.reader(source)
    if next(reader, None) != ["control_s", "trial_s"]:
        raise ValueError("Expected the header control_s,trial_s")
    return summarize(reader, target)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("csv")
    parser.add_argument("--target", type=float, default=60.0)
    args = parser.parse_args()
    try:
        with open(args.csv, encoding="utf-8-sig", newline="") as src:
            r = read(src, args.target)
    except (OSError, ValueError, csv.Error) as e:
        parser.error(str(e))
    print("Control median {control:.3f} s | Trial median {trial:.3f} s".format(**r))
    print("Trial range {minimum:.3f} to {maximum:.3f} s".format(**r))
    print("Median paired saving {saving:+.3f} s | Faster in {faster}/{pairs} pairs".format(**r))
    print(f"Strictly below {args.target:g} s in {r['under']}/{r['pairs']} trials")
