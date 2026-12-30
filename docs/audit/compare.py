#!/usr/bin/env python3
"""Compare a jdbc-coverage result JSON with the CUBRID classification audit.

Usage:
    python3 docs/audit/compare.py <result.json> [--tsv <audit.tsv>] [--no-expected]

<result.json> must come from `jdbc-coverage analyze ... -o json:<file>` run on the
audited CUBRID commit (see README.md). The script prints:

  * exact mismatches between each method's status and the audit's expected column for
    the result's spec version, such as spec4_expected (skipped with --no-expected, for
    example when checking a spec-2 run, which has no such column),
  * implemented-vs-not agreement with the audited labels (strict and lenient),
  * per-status precision and the list of disagreements.

It exits with 1 when an exact mismatch exists, so it can serve as a check.
Standard library only.
"""

import argparse
import collections
import json
import pathlib
import sys

AUDITED_COMMIT = "ab164c88af72cfd18a65b0640595bc3d270e0cfb"
DEFAULT_TSV = pathlib.Path(__file__).with_name("2026-12-22-cubrid-ab164c88.tsv")

# Audit labels counted as implemented. SPEC_MINIMAL (a feature declined in a way the
# spec permits) is the one label whose reading depends on the definition, so it is
# reported both ways.
STRICT = {"REAL", "REAL_DEFECT", "PARTIAL", "FIXED_ANSWER"}
LENIENT = STRICT | {"SPEC_MINIMAL"}
# Fallback for result files written before the per-method `level` field existed.
IMPLEMENTED_STATUSES = {"FULLY_IMPLEMENTED", "DELEGATES", "PARTIAL", "CONSTANT_ANSWER"}
UP_TO_42 = {"1.0", "2.0", "3.0", "4.0", "4.1", "4.2"}


def load_audit(path):
    with open(path, encoding="utf-8") as f:
        header = f.readline().rstrip("\n").split("\t")
        rows = [dict(zip(header, line.rstrip("\n").split("\t"))) for line in f if line.strip()]
    return {(r["interface"], r["method"]): r for r in rows}


def load_result(path):
    with open(path, encoding="utf-8") as f:
        report = json.load(f)
    methods = {}
    for iface in report["interfaces"]:
        for m in iface["methods"]:
            key = (iface["interfaceName"], m["specMethod"]["matchKey"])
            level = m.get("level")
            implemented = level == "IMPLEMENTED" if level else m["status"] in IMPLEMENTED_STATUSES
            methods[key] = (m["status"], implemented)
    return report, methods


def pct(part, whole):
    return f"{100 * part / whole:.1f}%" if whole else "-"


def main():
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("result")
    ap.add_argument("--tsv", default=str(DEFAULT_TSV))
    ap.add_argument("--no-expected", action="store_true", help="skip the exact status check")
    args = ap.parse_args()

    audit = load_audit(args.tsv)
    report, result = load_result(args.result)

    commit = report.get("sourceCommit")
    if commit != AUDITED_COMMIT:
        print(f"WARNING: result sourceCommit {commit} is not the audited commit {AUDITED_COMMIT}")
    print(f"result: specVersion={report.get('specVersion')} toolVersion={report.get('toolVersion')}")

    missing = sorted(set(audit) - set(result))
    extra = sorted(set(result) - set(audit))
    if missing or extra:
        print(f"WARNING: {len(missing)} audited methods missing from the result, {len(extra)} unaudited methods in it")

    keys = [k for k in audit if k in result]
    mismatches = []
    if not args.no_expected:
        column = report["specVersion"].replace("-", "") + "_expected"
        mismatches = [(k, audit[k][column], result[k][0]) for k in keys if audit[k][column] != result[k][0]]
        print(f"\nexact status check against {column}: {len(keys) - len(mismatches)}/{len(keys)} match")
        for (iface, method), want, got in mismatches:
            print(f"  MISMATCH {iface.split('.')[-1]}.{method}: expected {want}, got {got}")

    scopes = {
        "ALL": lambda r: True,
        "MAIN": lambda r: r["group"] == "MAIN",
        "MAIN<=4.2": lambda r: r["group"] == "MAIN" and r["since"] in UP_TO_42,
    }
    print("\nimplemented-vs-not agreement with the audit")
    for name, sel in scopes.items():
        ks = [k for k in keys if sel(audit[k])]
        n = len(ks)
        tool = sum(result[k][1] for k in ks)
        for label, impl in (("strict", STRICT), ("lenient", LENIENT)):
            truth = sum(audit[k]["audit_label"] in impl for k in ks)
            agree = sum(result[k][1] == (audit[k]["audit_label"] in impl) for k in ks)
            print(f"  {name:10s} {label:7s} n={n}  agree={agree} ({pct(agree, n)})  "
                  f"tool={tool} ({pct(tool, n)})  audit={truth} ({pct(truth, n)})")

    print("\nper-status precision (strict)")
    per = collections.defaultdict(lambda: [0, 0])
    for k in keys:
        status, implemented = result[k]
        per[status][0] += implemented == (audit[k]["audit_label"] in STRICT)
        per[status][1] += 1
    for status, (ok, n) in sorted(per.items()):
        print(f"  {status:20s} {ok}/{n} ({pct(ok, n)})")

    print("\ndisagreements (strict)")
    groups = collections.defaultdict(list)
    for k in keys:
        status, implemented = result[k]
        if implemented != (audit[k]["audit_label"] in STRICT):
            groups[(status, audit[k]["audit_label"])].append(k)
    for (status, label), ks in sorted(groups.items(), key=lambda kv: -len(kv[1])):
        print(f"  {status} vs {label}: {len(ks)}")
        for iface, method in ks:
            print(f"    {iface.split('.')[-1]}.{method}")

    return 1 if mismatches else 0


if __name__ == "__main__":
    sys.exit(main())
