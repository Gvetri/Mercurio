#!/usr/bin/env python3
"""Run deterministic journeys with Sensei (droidsim) or Maestro (emulator).

Mirrors the CI lane: per journey it starts the repository Journey Gateway from the
journey's scenario, checks health, runs the flow on the chosen engine, and runs the
JourneyVerifier against the gateway telemetry before teardown.

Both engines read the same flow files; only the gateway host differs, and it is
injected with ${GATEWAY} / ${GATEWAY_HOST}.
"""
from __future__ import annotations

import argparse
import http.client
import json
import os
import re
import signal
import ssl
import subprocess
import sys
import time
from pathlib import Path

CTX = ssl._create_unverified_context()
PROBE = {"X-Journey-Probe": "readiness"}


def health_ok(timeout_s: float = 60.0) -> bool:
    end = time.time() + timeout_s
    while time.time() < end:
        try:
            c = http.client.HTTPSConnection("127.0.0.1", 18443, timeout=3, context=CTX)
            c.request("GET", "/health", headers=PROBE)
            if c.getresponse().status == 200:
                return True
        except Exception:
            pass
        time.sleep(0.4)
    return False


def start_gateway(repo: Path, cp: str, scenario: Path, keystore: Path, log: Path) -> subprocess.Popen:
    log.parent.mkdir(parents=True, exist_ok=True)
    fh = open(log, "w")
    return subprocess.Popen(
        ["java", f"-Dfixture.repositoryRoot={repo}", "-cp", cp,
         "org.mercurio.client.fixture.journey.JourneyGatewayMainKt", str(scenario), str(keystore)],
        stdout=fh, stderr=subprocess.STDOUT, start_new_session=True,
    )


def stop(proc: subprocess.Popen) -> None:
    try:
        os.killpg(os.getpgid(proc.pid), signal.SIGTERM)
        proc.wait(timeout=10)
    except Exception:
        try:
            proc.kill()
        except Exception:
            pass


def run_sensei(sensei: Path, flow: Path, apk: Path, journey: str, env: dict,
               record: Path | None, timeout_s: int) -> tuple[int, float, str]:
    args = [str(sensei), "run", str(flow), "--apk", str(apk),
            "--instance", f"journey-{journey}", "--fresh",
            "--timeout", str(timeout_s), "--json", f"/tmp/sensei-{journey}.json"]
    for k, v in env.items():
        args += ["--env", f"{k}={v}"]
    if record:
        args += ["--record", str(record)]
    t0 = time.time()
    p = subprocess.run(args, capture_output=True, text=True, timeout=1200)
    return p.returncode, (time.time() - t0) * 1000, (p.stdout or "") + (p.stderr or "")


def run_maestro(flow: Path, env: dict, device: str, timeout_s: int) -> tuple[int, float, str]:
    args = ["maestro", "test", "--device", device, "--no-reinstall-driver"]
    for k, v in env.items():
        args += ["-e", f"{k}={v}"]
    args.append(str(flow))
    t0 = time.time()
    p = subprocess.run(args, capture_output=True, text=True, timeout=timeout_s + 240)
    return p.returncode, (time.time() - t0) * 1000, (p.stdout or "") + (p.stderr or "")


def verify(repo: Path, cp: str, journey: str, keystore: Path) -> tuple[int, str]:
    p = subprocess.run(
        ["java", f"-Dfixture.repositoryRoot={repo}", "-cp", cp,
         "org.mercurio.client.fixture.journey.JourneyVerifierKt",
         "https://127.0.0.1:18443/__fixture/telemetry", journey, str(keystore)],
        capture_output=True, text=True, timeout=300,
    )
    return p.returncode, (p.stdout or "") + (p.stderr or "")


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--engine", choices=["sensei", "maestro"], required=True)
    ap.add_argument("--repo", type=Path, required=True)
    ap.add_argument("--flows", type=Path, required=True)
    ap.add_argument("--scenarios", type=Path, required=True)
    ap.add_argument("--apk", type=Path, required=True)
    ap.add_argument("--keystore", type=Path, required=True)
    ap.add_argument("--classpath-file", type=Path, required=True)
    ap.add_argument("--sensei", type=Path, default=Path("/usr/local/bin/sensei"))
    ap.add_argument("--device", default="emulator-5554")
    ap.add_argument("--gateway", required=True, help="gateway base URL used by the app")
    ap.add_argument("--gateway-host", required=True, help="gateway host:port shown in the UI")
    ap.add_argument("--only", default=None)
    ap.add_argument("--timeout", type=int, default=30000)
    ap.add_argument("--limit", type=int, default=0)
    ap.add_argument("--record", type=Path, default=None)
    ap.add_argument("--evidence", type=Path, default=Path("artifacts/sensei-journeys"))
    ap.add_argument("--json", type=Path, default=None)
    a = ap.parse_args()

    cp = a.classpath_file.read_text().strip()
    env = {"GATEWAY": a.gateway, "GATEWAY_HOST": a.gateway_host}
    flows = sorted(p for p in a.flows.glob("*.yaml") if p.stem in
                   {q.stem for q in a.scenarios.glob("*.json")})
    if a.only:
        flows = [f for f in flows if f.stem == a.only]
    if a.limit:
        flows = flows[:a.limit]
    if not flows:
        print("no flows selected", file=sys.stderr)
        return 2

    a.evidence.mkdir(parents=True, exist_ok=True)
    results = []
    for flow in flows:
        journey = flow.stem
        scenario = a.scenarios / f"{journey}.json"
        print(f"== {journey} [{a.engine}]", flush=True)
        glog = a.evidence / f"{journey}-gateway.log"
        gw = start_gateway(a.repo, cp, scenario, a.keystore, glog)
        rec = {"journey": journey, "engine": a.engine, "gateway": False, "flow_ok": False,
               "flow_ms": 0, "verify_ok": False, "detail": ""}
        try:
            if not health_ok():
                rec["detail"] = "gateway health failed"
                print("   gateway did not become healthy", flush=True)
                results.append(rec)
                continue
            log_text = glog.read_text(errors="replace") if glog.exists() else ""
            if f"journey-gateway-scenario={journey}" not in log_text and "journey-gateway-endpoint=" not in log_text:
                rec["detail"] = "gateway did not announce the scenario"
                print("   gateway did not announce the expected scenario", flush=True)
                results.append(rec)
                continue
            if "journey-gateway-endpoint=" not in log_text:
                rec["detail"] = f"port 18443 already in use (stale gateway?)"
                print("   gateway could not bind: a stale gateway owns 18443", flush=True)
                results.append(rec)
                continue
            rec["gateway"] = True
            if a.engine == "sensei":
                rec_dir = (a.record / journey) if a.record else None
                if rec_dir:
                    rec_dir.mkdir(parents=True, exist_ok=True)
                code, ms, out = run_sensei(a.sensei, flow, a.apk, journey, env, rec_dir, a.timeout)
            else:
                code, ms, out = run_maestro(flow, env, a.device, 300)
            rec["flow_ms"] = round(ms)
            rec["flow_ok"] = code == 0
            (a.evidence / f"{journey}-{a.engine}.log").write_text(out)
            vcode, vout = verify(a.repo, cp, journey, a.keystore)
            rec["verify_ok"] = vcode == 0
            (a.evidence / f"{journey}-verify.log").write_text(vout)
            if code != 0:
                tail = [l for l in out.strip().splitlines() if l.strip()][-3:]
                rec["detail"] = " | ".join(tail)[:400]
            elif vcode != 0:
                rec["detail"] = "verifier failed"
            print(f"   flow={'ok' if code == 0 else 'FAIL'} {ms:.0f} ms verify={'ok' if vcode == 0 else 'FAIL'}", flush=True)
        finally:
            stop(gw)
            time.sleep(0.5)
        results.append(rec)

    passed = sum(1 for r in results if r["flow_ok"] and r["verify_ok"])
    total_ms = sum(int(r["flow_ms"]) for r in results)
    print(f"\n== {a.engine}: {passed}/{len(results)} journeys passed, {total_ms/1000:.1f} s in flows")
    if a.json:
        a.json.write_text(json.dumps({"engine": a.engine, "results": results,
                                      "passed": passed, "total": len(results),
                                      "flow_ms": total_ms}, indent=2))
    return 0 if passed == len(results) else 1


if __name__ == "__main__":
    sys.exit(main())
