"""Extract the timed ticks from an RSPROT_PROFILE=1 run. All values are in ns."""
import argparse
import csv
import statistics
from pathlib import Path

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("log", type=Path, help="Combined stdout and stderr from run.py")
parser.add_argument("directory", type=Path, help="Directory containing the instrumented tick files")
parser.add_argument("--output", type=Path, required=True)
parser.add_argument("--backend", choices=["gpu", "simd"], default="gpu")
args = parser.parse_args()
gpu = args.backend == "gpu"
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
    elif case and line.startswith(f"{case}-{args.backend}-1 "):
        path = args.directory / f"{case}-{args.backend}-1.txt"
        rows = list(csv.reader(path.read_text().splitlines()))
        ticks = [int(row[2]) for row in rows if row[0] == "tick"]
        counters = [int(row[1]) for row in rows if row[0] == "residentTicks"]
        if case in seen or not ticks or len(counters) != 2 or counters[1] - counters[0] != len(ticks):
            raise ValueError(f"Expected one fully resident run for {case}")
        if (gpu and len(host) != len(device)) or len(host) < len(ticks) + 8:
            raise ValueError(f"Missing timestamps in {case}. Check the compute queue and RSPROT_PROFILE.")
        # The driver ends with eight untimed capture ticks. These scenarios
        # remain resident from warmup through the last capture.
        start = len(host) - len(ticks) - 8
        for i, tick in enumerate(ticks):
            h = host[start + i]
            g = device[start + i] if gpu else []
            if (len(h) != 10 or (gpu and len(g) != 5) or sum(h[:6]) > tick or sum(g) > h[2]
                    or sum(h[6:8]) > h[1] or sum(h[8:10]) > h[3]):
                raise ValueError(f"Invalid interval in {case} tick {i}")
            # Staging and publishing are nested inside preparation and publication.
            # Device work is included in the host's submit/wait interval.
            players = h[6] + h[8] + h[4] + (g[3] if gpu else 0)
            npcs = h[7] + h[9] + h[5] + (g[4] if gpu else 0)
            elapsed = sum(h[:6])
            records.append([case, i, tick, tick - elapsed, *h, players, npcs, elapsed - players - npcs]
                           + ([*g, sum(g)] if gpu else []))
        column = -1 if gpu else 6
        median = statistics.median(r[column] for r in records if r[0] == case)
        print(case, "median device ms" if gpu else "median SIMD dispatch ms", median / 1e6)
        seen.add(case)

if not seen:
    raise ValueError("No complete resident profiles")
with args.output.open("w", newline="") as output:
    writer = csv.writer(output, lineterminator="\n")
    header = [
        "case", "tick", "total_ns", "outside_update_ns", "world_ns", "prepare_ns", "submit_wait_ns" if gpu else "simd_dispatch_ns",
        "publish_ns", "finish_players_ns", "finish_npcs_ns",
        "player_stage_ns", "npc_stage_ns", "player_publish_ns", "npc_publish_ns",
        "players_ns", "npcs_ns", "shared_ns", "transfer_ns", "changes_ns", "zones_ns",
        "players_interval_ns", "npcs_interval_ns", "device_ns",
    ]
    writer.writerow(header if gpu else header[:17])
    writer.writerows(records)
