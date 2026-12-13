#!/usr/bin/env python3
"""Print a side-by-side comparison of two journey runs.

Both inputs are the JSON that `fixtures/mercurio/journey/sensei/run_journeys.py`
writes (`engine`, `results[]`, `passed`, `total`, `flow_ms`), so the numbers are
produced the same way for either driver and the difference is the driver's.

Usage:
    compare-journey-time.py MAESTRO.json SENSEI.json
"""

import json
import sys
from pathlib import Path


def load(path: str) -> dict:
    data = json.loads(Path(path).read_text())
    missing = {"results", "passed", "total", "flow_ms"} - set(data)
    if missing:
        raise SystemExit(f"{path} is not a journey result: missing {sorted(missing)}")
    return data


def wall_seconds(path: str) -> float | None:
    """Read the sibling wall.txt a lane writes next to its result, when present."""
    candidate = Path(path).with_name("wall.txt")
    if not candidate.exists():
        return None
    try:
        return float(candidate.read_text().strip())
    except ValueError:
        return None


def per_journey(data: dict) -> dict[str, float]:
    return {r["journey"]: r["flow_ms"] / 1000.0 for r in data["results"]}


def fmt(seconds: float) -> str:
    return f"{seconds:,.1f}s"


def main() -> int:
    if len(sys.argv) != 3:
        raise SystemExit("usage: compare-journey-time.py <maestro.json> <sensei.json>")
    maestro, sensei = load(sys.argv[1]), load(sys.argv[2])
    m_wall, s_wall = wall_seconds(sys.argv[1]), wall_seconds(sys.argv[2])
    m_flow, s_flow = maestro["flow_ms"] / 1000.0, sensei["flow_ms"] / 1000.0

    print("## Journey suite timing: Maestro + emulator against Sensei + droidsim")
    print()
    print("| Lane | Journeys | Time in flows | Wall clock |")
    print("| --- | --- | --- | --- |")
    print(f"| Maestro + emulator | {maestro['passed']}/{maestro['total']} | {fmt(m_flow)} | "
          f"{fmt(m_wall) if m_wall else 'not recorded'} |")
    print(f"| Sensei + droidsim | {sensei['passed']}/{sensei['total']} | {fmt(s_flow)} | "
          f"{fmt(s_wall) if s_wall else 'not recorded'} |")
    wall_delta = f"{(m_wall - s_wall):,.1f}s" if m_wall and s_wall else "not recorded"
    print(f"| Difference (Maestro - Sensei) | | {fmt(m_flow - s_flow)} | {wall_delta} |")
    print()

    if s_flow:
        ratio = m_flow / s_flow
        if ratio >= 1:
            print(f"Maestro spent {ratio:.2f}x the flow time Sensei spent, so Sensei is "
                  f"{ratio:.2f}x faster on the same {sensei['total']} journeys.")
        else:
            print(f"Sensei spent {1 / ratio:.2f}x the flow time Maestro spent, so Sensei is "
                  f"{1 / ratio:.2f}x slower on the same {sensei['total']} journeys.")
        print()

    m_j, s_j = per_journey(maestro), per_journey(sensei)
    both = sorted(set(m_j) & set(s_j), key=lambda name: m_j[name] - s_j[name], reverse=True)
    if both:
        print("### Fastest wins for Sensei (seconds saved per journey)")
        print()
        print("| Journey | Maestro | Sensei | Saved |")
        print("| --- | --- | --- | --- |")
        for name in both[:10]:
            print(f"| {name} | {fmt(m_j[name])} | {fmt(s_j[name])} | {fmt(m_j[name] - s_j[name])} |")
        print()
        print("### Journeys slower on Sensei")
        print()
        slower = [name for name in both if s_j[name] > m_j[name]]
        if not slower:
            print("none: Sensei was at least as fast on every shared journey.")
            print()
        else:
            print("| Journey | Maestro | Sensei | Cost |")
            print("| --- | --- | --- | --- |")
            for name in sorted(slower, key=lambda n: s_j[n] - m_j[n], reverse=True)[:10]:
                print(f"| {name} | {fmt(m_j[name])} | {fmt(s_j[name])} | "
                      f"{fmt(s_j[name] - m_j[name])} |")
            print()

    only_maestro = sorted(set(m_j) - set(s_j))
    only_sensei = sorted(set(s_j) - set(m_j))
    if only_maestro or only_sensei:
        print("### Journeys not run by both lanes")
        print()
        if only_maestro:
            print(f"- Maestro only: {', '.join(only_maestro)}")
        if only_sensei:
            print(f"- Sensei only: {', '.join(only_sensei)}")
        print()

    return 0


if __name__ == "__main__":
    sys.exit(main())
