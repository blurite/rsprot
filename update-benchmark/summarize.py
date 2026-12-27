"""Validate a complete run and export the measured samples and parity digests."""
import argparse
import csv
import math
import statistics
from pathlib import Path

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("directory", type=Path)
parser.add_argument("--output", type=Path)
args = parser.parse_args()
output = args.output or args.directory
output.mkdir(parents=True, exist_ok=True)
cases = ("full", "mixed", "churn", "transition", "dynamic", "resize", "packed", "visibility")
modes = ("stock-1", "cpu-1", "simd-1", "gpu-1", "stock-4", "cpu-4", "simd-4")
samples = []
captures = []
summary = []
for case in cases:
    for mode in modes:
        path = args.directory / f"{case}-{mode}.txt"
        rows = list(csv.reader(path.read_text().splitlines()))
        digests = [row[1] for row in rows if row[0] == "digest"]
        ticks = [row[1:] for row in rows if row[0] == "tick"]
        if len(digests) != 2 or not ticks:
            raise ValueError(f"Incomplete run in {path}")
        if [int(row[0]) for row in ticks] != list(range(len(ticks))):
            raise ValueError(f"Missing ticks in {path}")
        trace = digests, [tick[2] for tick in ticks]
        if mode == "stock-1":
            reference = trace
        if trace != reference:
            raise ValueError(f"Packet or membership difference in {path}")
        backend, workers = mode.split("-")
        counts = [int(row[1]) for row in rows if row[0] == "assembledObservers"]
        if backend != "stock" and len(counts) != 2:
            raise ValueError(f"Missing assembly counters in {path}")
        shared = counts[1] - counts[0] if counts else 0
        uploads = [int(row[1]) for row in rows if row[0] == "uploadedBytes"]
        if backend == "gpu" and len(uploads) != 2:
            raise ValueError(f"Missing transfer counters in {path}")
        uploaded = uploads[1] - uploads[0] if uploads else 0
        counts = [int(row[1]) for row in rows if row[0] == "residentTicks"]
        if backend in ("gpu", "simd") and len(counts) != 2:
            raise ValueError(f"Missing resident counters in {path}")
        resident = counts[1] - counts[0] if counts else 0
        player_counts = [int(row[1]) for row in rows if row[0] == "residentPlayerOnlyTicks"]
        if backend in ("gpu", "simd") and len(player_counts) != 2:
            raise ValueError(f"Missing player-only counters in {path}")
        player_only = player_counts[1] - player_counts[0] if player_counts else 0
        if backend in ("gpu", "simd"):
            if player_only != (6 if case == "dynamic" else 0):
                raise ValueError(f"Unexpected player-only ticks in {path}: {player_only}")
            expected = {"dynamic": 0, "transition": 7}.get(case, len(ticks))
            if resident != expected:
                raise ValueError(f"Expected {expected} resident ticks in {path}, saw {resident}")
        key = [case, backend, workers]
        captures.append(key + [len(ticks), resident, player_only, shared, uploaded, *digests])
        samples.extend(key + tick for tick in ticks)
        values = sorted(int(t[1]) / 1e6 for t in ticks)
        median = statistics.median(values)
        p95 = values[math.ceil(.95 * len(values)) - 1]
        if backend == "stock":
            baseline = median
        summary.append(key + [f"{median:.3f}", f"{p95:.3f}", f"{baseline / median:.2f}"])
for name, header, data in (
    ("samples", ["tick", "nanoseconds", "bytes"], samples),
    ("parity", ["samples", "resident_ticks", "resident_player_only_ticks", "fast_observer_ticks", "device_copy_bytes", "before_sha256", "after_sha256"], captures),
    ("timings", ["median_ms", "p95_ms", "speedup"], summary),
):
    with (output / (name + ".csv")).open("w", newline="") as stream:
        writer = csv.writer(stream, lineterminator="\n")
        writer.writerow(["case", "backend", "workers", *header])
        writer.writerows(data)
print(f"Validated {len(captures)} runs and {len(samples)} measured ticks.")
