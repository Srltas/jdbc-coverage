#!/usr/bin/env python3
"""Measure every day of the coverage history again with the current rules.

Numbers counted under different spec versions cannot be compared, so a bump breaks every
line of the chart. This script rebuilds the past with one set of rules instead.

Usage:
    python3 scripts/remeasure_history.py <site> <jdbc-coverage> <repos> <out>

    <site>           a checkout of gh-pages; only read
    <jdbc-coverage>  the installed tool, app/build/install/jdbc-coverage/bin/jdbc-coverage
    <repos>          directory for the driver sources; reused when it exists
    <out>            a new directory; receives history/ and latest/ to put into gh-pages

Every recorded commit goes through `analyze --history`, the command of the daily run, so
the numbers and the changes come from the tool itself. This script only fetches that
commit and puts the recorded date back on the line. A pinned class that a driver did not
have yet is reported on stderr and its interface counts as not implemented. Repositories
and source roots are read from the daily workflow. Standard library only.
"""

import json
import pathlib
import re
import subprocess
import sys
from concurrent.futures import ThreadPoolExecutor

WORKFLOW = pathlib.Path(__file__).parents[1] / ".github/workflows/daily.yml"
MEASURE_CALL = re.compile(r'^ +measure "(.+)" +(\S+) +(\S+)$', re.MULTILINE)


def run(*command):
    subprocess.run(command, check=True, stdout=subprocess.DEVNULL)


def remeasure(recorded_file, drivers, tool, repos, out):
    slug = recorded_file.stem
    recorded = [json.loads(line) for line in recorded_file.read_text(encoding="utf-8").splitlines()]
    repository, source_root = drivers[recorded[-1]["driverName"]]

    clone = repos / slug
    commits = sorted({row["sourceCommit"] for row in recorded})
    run("git", "init", "-q", clone)
    run("git", "-C", clone, "fetch", "-q", "--depth", "1", f"https://github.com/{repository}.git", *commits)

    measured_file = out / "history" / recorded_file.name
    rows = []
    for day in recorded:
        if rows and rows[-1]["sourceCommit"] == day["sourceCommit"]:
            rows.append({**rows[-1], "date": day["date"], "changes": []})
            continue
        run("git", "-C", clone, "checkout", "-q", "--detach", day["sourceCommit"])
        # The tool dates its line today and merges the changes of runs on the same day,
        # so an earlier line would add its changes to this one.
        measured_file.unlink(missing_ok=True)
        run(tool, "analyze", clone / source_root, "-n", day["driverName"], "--history", out, "--allow-missing-pins")
        measured = json.loads(measured_file.read_text(encoding="utf-8"))
        if measured["sourceCommit"] != day["sourceCommit"]:
            sys.exit(f"{slug} {day['date']}: measured {measured['sourceCommit']} instead of {day['sourceCommit']}")
        rows.append({**measured, "date": day["date"]})

    lines = [json.dumps(row, ensure_ascii=False, separators=(",", ":")) + "\n" for row in rows]
    measured_file.write_text("".join(lines), encoding="utf-8")

    # The report names the directory it was measured in. Keep the daily run's, not this machine's.
    published = json.loads((recorded_file.parents[1] / "latest" / f"{slug}.json").read_text(encoding="utf-8"))
    report_file = out / "latest" / f"{slug}.json"
    report = report_file.read_text(encoding="utf-8")
    report_file.write_text(report.replace(str(clone / source_root), published["sourcePath"]), encoding="utf-8")
    return f"{slug}: {len(rows)} days, {rows[0]['overallPercent']:.1f}% to {rows[-1]['overallPercent']:.1f}%"


def main():
    if len(sys.argv) != 5:
        sys.exit(__doc__)
    site, tool, repos, out = (pathlib.Path(arg).resolve() for arg in sys.argv[1:])
    drivers = {name: (repository, root) for name, repository, root in MEASURE_CALL.findall(WORKFLOW.read_text())}
    out.mkdir(parents=True)
    recorded_files = sorted((site / "history").glob("*.jsonl"))
    with ThreadPoolExecutor(len(recorded_files)) as pool:
        for summary in pool.map(lambda file: remeasure(file, drivers, tool, repos, out), recorded_files):
            print(summary, flush=True)


if __name__ == "__main__":
    main()
