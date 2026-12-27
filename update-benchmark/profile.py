"""Extract the timed ticks from an RSPROT_PROFILE=1 GPU run. All values are in ns."""
import argparse
import csv
import statistics
from pathlib import Path

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("log", type=Path, help="Combined stdout and stderr from run.py")
parser.add_argument("directory", type=Path, help="Directory containing the instrumented tick files")
parser.add_argument("--output", type=Path, required=True)
args = parser.parse_args()
host = []
device = []
case = None
records = []
seen = set()
for line in args.log.read_text().splitlines():
    if line.startswith("Running "):
        case = line.split()[1]
        host.clear()
        device.clear()
    elif line.startswith("host,"):
        host.append(list(map(int, line.split(",")[1:])))
    elif line.startswith("device,"):
        device.append(list(map(int, line.split(",")[1:])))
    elif case and line.startswith(case + "-gpu-1 "):
        path = args.directory / f"{case}-gpu-1.txt"
        rows = list(csv.reader(path.read_text().splitlines()))
        ticks = [int(row[2]) for row in rows if row[0] == "tick"]
        counters = [int(row[1]) for row in rows if row[0] == "residentTicks"]
        if case in seen or not ticks or len(counters) != 2 or counters[1] - counters[0] != len(ticks):
            raise ValueError(f"Expected one fully resident run for {case}")
        if len(host) != len(device) or len(host) < len(ticks) + 8:
            raise ValueError(f"Missing timestamps in {case}. Check the compute queue and RSPROT_PROFILE.")
        # The driver ends with eight untimed capture ticks. These scenarios
        # remain resident from warmup through the last capture.
        start = len(host) - len(ticks) - 8
        for i, tick in enumerate(ticks):
            h, g = host[start + i], device[start + i]
            if len(h) != 6 or len(g) != 5 or sum(h) > tick or sum(g) > h[2]:
                raise ValueError(f"Invalid interval in {case} tick {i}")
            records.append([case, i, tick, tick - sum(h), *h, *g, sum(g)])
        print(case, "median device ms", statistics.median(r[-1] for r in records if r[0] == case) / 1e6)
        seen.add(case)

if not seen:
    raise ValueError("No complete resident profiles")
with args.output.open("w", newline="") as output:
    writer = csv.writer(output, lineterminator="\n")
    writer.writerow([
        "case", "tick", "total_ns", "outside_update_ns", "world_ns", "prepare_ns", "submit_wait_ns",
        "publish_ns", "finish_players_ns", "finish_npcs_ns", "transfer_ns", "changes_ns", "zones_ns",
        "players_interval_ns", "npcs_interval_ns", "device_ns",
    ])
    writer.writerows(records)
