"""Hash every tick of an untimed replay. Use a distinct directory for the output."""
import argparse
import csv
import subprocess
from pathlib import Path

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("directory", type=Path, help="Contains stock.cp and current.cp")
parser.add_argument("backend", choices=["stock", "cpu", "simd", "gpu"])
parser.add_argument("--library", type=Path, default=Path(__file__).resolve().parents[1] / "update-native/build")
parser.add_argument("--output", type=Path, required=True)
args = parser.parse_args()
args.output.mkdir(parents=True, exist_ok=True)
reference = args.backend == "stock"
cp = (args.directory / ("stock.cp" if reference else "current.cp")).read_text().strip()
rows = []
for case in ("full", "mixed", "churn", "dynamic", "transition", "visibility", "resize", "packed"):
    samples = 64 if case in ("full", "mixed", "churn") else 8
    cmd = [
        "java", "-Xms2g", "-Xmx3g", "-XX:ActiveProcessorCount=1",
        f"-Djava.library.path={args.library.resolve()}",
        "-Dnet.rsprot.updateBackend=" + ("cpu" if reference else args.backend),
        "-Dnet.rsprot.verifyEveryTick=true", "-cp", cp, "UpdateBenchmarkKt", case, "1", "8", str(samples),
    ]
    result = subprocess.run(cmd, stdout=subprocess.PIPE, text=True, check=True)
    ticks = [line.split(",") for line in result.stdout.splitlines() if line.startswith("capture,")]
    if len(ticks) != samples:
        raise RuntimeError(f"Expected {samples} captures for {case}, got {len(ticks)}")
    for i, (_, tick, digest) in enumerate(ticks):
        if int(tick) != i or len(digest) != 64:
            raise RuntimeError(f"Malformed {case} capture {i}")
        rows.append([case, tick, digest])

output = args.output / f"{args.backend}.csv"
with output.open("w", newline="") as stream:
    writer = csv.writer(stream, lineterminator="\n")
    writer.writerow(["case", "tick", "sha256"])
    writer.writerows(rows)
if not reference:
    with (args.output / "stock.csv").open() as stream:
        stock = list(csv.reader(stream))[1:]
    if len(stock) != len(rows):
        raise RuntimeError("Stock capture count differs")
    for expected, actual in zip(stock, rows):
        if expected != actual:
            raise RuntimeError(f"Packet or observer difference in {actual[0]} tick {actual[1]}")
    print(f"{len(rows)} {args.backend} captures matched stock.")
