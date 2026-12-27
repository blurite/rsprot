"""Run with Java 21 on PATH. See BENCHMARKS.md for classpath preparation."""
import argparse
import math
import statistics
import subprocess
from pathlib import Path

here = Path(__file__).resolve().parent
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("directory", type=Path, help="Contains stock.cp and current.cp")
parser.add_argument("--library", type=Path, default=here.parent / "update-native/build")
parser.add_argument("--modes", nargs="+", default=["stock", "cpu", "simd", "gpu"])
parser.add_argument("--cases", nargs="+", default=["full", "mixed", "churn", "dynamic", "resize", "packed", "transition", "visibility"])
parser.add_argument("--warm", type=int, default=128)
parser.add_argument("--samples", type=int, default=64)
parser.add_argument("--workers", type=int, nargs="+", default=[1, 4])
parser.add_argument("--cores", default="4,1,2,3")
args = parser.parse_args()
directory = args.directory
if args.warm % 8 or args.samples % 8:
    parser.error("Use whole eight-tick cycles")

def run(case, backend, workers):
    reference = backend == "stock"
    cp = (directory / ("stock.cp" if reference else "current.cp")).read_text().strip()
    warm, samples = args.warm, args.samples
    if case in ("dynamic", "resize", "packed", "transition", "visibility"):
        warm, samples = 8, 8
    output = directory / f"{case}-{backend}-{workers}.txt"
    prefix = []
    if args.cores:
        prefix = ["taskset", "-c", ",".join(args.cores.split(",")[:workers])]
    cmd = prefix + [
        "java", "-Xms2g", "-Xmx3g", "-Xbatch", f"-XX:ActiveProcessorCount={workers}",
        f"-Dnet.rsprot.nativeDirectory={args.library.resolve()}",
        "-Dnet.rsprot.updateBackend=" + ("cpu" if reference else backend),
        "-cp", cp, "UpdateBenchmarkKt", case, str(workers), str(warm), str(samples)
    ]
    result = subprocess.run(cmd, stdout=subprocess.PIPE, text=True, check=True)
    output.write_text(result.stdout)
    rows = [line.split(",") for line in result.stdout.splitlines() if line.startswith("tick,")]
    if len(rows) != samples:
        raise RuntimeError(f"Missing samples in {output}")
    ns = sorted(int(r[2]) for r in rows)
    print(output.stem, statistics.median(ns) / 1e6, ns[math.ceil(.95 * samples)-1] / 1e6, flush=True)
    compare(case, output)

def compare(case, output):
    def trace(path):
        lines = path.read_text().splitlines()
        digests = [s for s in lines if s.startswith("digest,")]
        if len(digests) != 2:
            raise RuntimeError(f"Missing binary captures in {path}")
        return digests, [s.split(",")[-1] for s in lines if s.startswith("tick,")]
    if trace(output) != trace(directory / f"{case}-stock-1.txt"):
        raise RuntimeError(f"Packet digest or length mismatch in {output}")

for mode in args.modes:
    for case in args.cases:
        for workers in args.workers:
            if mode == "gpu" and workers > 1:
                continue
            run(case, mode, workers)
