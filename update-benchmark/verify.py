"""Hash every tick of an untimed replay. Use a distinct directory for the output."""
import argparse
import csv
import subprocess
import time
from pathlib import Path

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("directory", type=Path, help="Contains stock.cp and current.cp")
parser.add_argument("backend", choices=["stock", "standard", "cpu", "simd", "gpu"])
parser.add_argument("--library", type=Path, default=Path(__file__).resolve().parents[1] / "update-native/build")
parser.add_argument("--output", type=Path, required=True)
parser.add_argument("--against", choices=["stock", "standard"], default="standard",
                    help="Use stock only for an explicit comparison with the upstream checkout")
parser.add_argument("--workers", type=int, choices=(1, 4), default=1)
parser.add_argument("--bundled", action="store_true", help="Require packaged natives and ignore loose libraries")
parser.add_argument("--smoke", action="store_true", help="Small scenes with one eight-tick cycle and no warmup")
parser.add_argument("--one-cycle", action="store_true", help="Check the first eight ticks per case on slow drivers")
args = parser.parse_args()
if args.workers != 1 and args.backend in ("stock", "standard", "gpu"):
    parser.error("Use one worker for the reference and GPU")
args.output.mkdir(parents=True, exist_ok=True)
reference = args.backend in ("stock", "standard")
baseline = args.against
cp = (args.directory / ("stock.cp" if args.backend == "stock" else "current.cp")).read_text().strip()
rows = []
for case in ("full", "mixed", "churn", "dynamic", "transition", "visibility", "resize", "packed"):
    start = time.monotonic()
    samples = 64 if not (args.smoke or args.one_cycle) and case in ("full", "mixed", "churn") else 8
    cmd = [
        "java", "-Xms2g", "-Xmx3g", f"-XX:ActiveProcessorCount={args.workers}",
        "-Dnet.rsprot.requireBundled=true" if args.bundled else f"-Dnet.rsprot.nativeDirectory={args.library.resolve()}",
        "-Dnet.rsprot.updateBackend=" + ("cpu" if reference else args.backend),
        f"-Dnet.rsprot.standardReplay={str(args.backend == 'standard').lower()}",
        f"-Dnet.rsprot.smokeReplay={str(args.smoke).lower()}",
        "-Dnet.rsprot.verifyEveryTick=true", "-cp", cp, "UpdateBenchmarkKt", case, str(args.workers), "8", str(samples),
    ]
    result = subprocess.run(cmd, stdout=subprocess.PIPE, text=True, check=True)
    ticks = [line.split(",") for line in result.stdout.splitlines() if line.startswith("capture,")]
    if args.backend == "standard" or (args.bundled and args.backend in ("simd", "gpu")):
        def delta(name):
            values = [int(row.split(",")[1]) for row in result.stdout.splitlines() if row.startswith(name + ",")]
            if len(values) != 2:
                raise RuntimeError(f"Missing {name} counters for {case}")
            return values[1] - values[0]

        expected = {"transition": 7, "dynamic": 0}.get(case, samples)
        if args.backend == "standard":
            if any(delta(field) for field in ("assembledTicks", "residentTicks", "residentPlayerOnlyTicks", "uploadedBytes")):
                raise RuntimeError(f"Standard Kotlin replay used joint or native assembly for {case}")
        elif delta("residentTicks") != expected or delta("residentPlayerOnlyTicks") != (6 if case == "dynamic" else 0):
            raise RuntimeError(f"Unexpected resident coverage for {case} on {args.backend}")
        if args.backend == "gpu" and delta("uploadedBytes") <= 0:
            raise RuntimeError(f"No GPU transfers for {case}")
    if len(ticks) != samples:
        raise RuntimeError(f"Expected {samples} captures for {case}, got {len(ticks)}")
    for i, (_, tick, digest) in enumerate(ticks):
        if int(tick) != i or len(digest) != 64:
            raise RuntimeError(f"Malformed {case} capture {i}")
        rows.append([case, tick, digest])

    print(f"{args.backend} / {args.workers} / {case}: {samples} captures in {time.monotonic() - start:.1f}s", flush=True)

name = args.backend if args.workers == 1 else f"{args.backend}-{args.workers}"
output = args.output / f"{name}.csv"
with output.open("w", newline="") as stream:
    writer = csv.writer(stream, lineterminator="\n")
    writer.writerow(["case", "tick", "sha256"])
    writer.writerows(rows)
if not reference:
    with (args.output / f"{baseline}.csv").open() as stream:
        expected_rows = list(csv.reader(stream))[1:]
    if args.one_cycle:
        expected_rows = [row for row in expected_rows if int(row[1]) < 8]
    if len(expected_rows) != len(rows):
        raise RuntimeError(f"{baseline} capture count differs")
    for expected, actual in zip(expected_rows, rows):
        if expected != actual:
            raise RuntimeError(
                f"{name} differs from {baseline} in {actual[0]} tick {actual[1]}: "
                f"expected {expected[2]}, got {actual[2]}"
            )
    print(f"{len(rows)} {name} captures matched {baseline}.")
