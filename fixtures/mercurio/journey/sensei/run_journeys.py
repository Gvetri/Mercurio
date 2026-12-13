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
import shutil
import signal
import ssl
import subprocess
import sys
import time
import zipfile
from pathlib import Path
from urllib.parse import urlparse

CTX = ssl._create_unverified_context()
PROBE = {"X-Journey-Probe": "readiness"}


def health_ok(port: int, timeout_s: float = 60.0) -> bool:
    end = time.time() + timeout_s
    while time.time() < end:
        try:
            c = http.client.HTTPSConnection("127.0.0.1", port, timeout=3, context=CTX)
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


def retarget_port(scenario: Path, port: int, workdir: Path) -> Path:
    """Return a scenario file bound to `port`, so several lanes can run at once."""
    data = json.loads(scenario.read_text())
    if data.get("port") == port:
        return scenario
    data["port"] = port
    out = workdir / "scenarios" / scenario.name
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(data, indent=2))
    return out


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
               record: Path | None, shots: Path, timeout_s: int) -> tuple[int, float, str]:
    args = [str(sensei), "run", str(flow), "--apk", str(apk),
            "--instance", f"journey-{journey}", "--fresh",
            "--shots", str(shots),
            "--timeout", str(timeout_s), "--json", f"/tmp/sensei-{journey}.json"]
    for k, v in env.items():
        args += ["--env", f"{k}={v}"]
    if record:
        args += ["--record", str(record)]
    t0 = time.time()
    p = subprocess.run(args, capture_output=True, text=True, timeout=1200)
    return p.returncode, (time.time() - t0) * 1000, (p.stdout or "") + (p.stderr or "")


def adb(device: str, *args: str, timeout_s: int = 300) -> subprocess.CompletedProcess:
    return subprocess.run(["adb", "-s", device, *args], capture_output=True, text=True,
                          timeout=timeout_s)


def prepare_device(device: str, apk: Path, driver_dir: Path) -> bool:
    """Install the candidate APK, then the Maestro driver APKs when the device lacks them.

    Returns True when the drivers are installed, so the flow run can pass
    --no-reinstall-driver. Maestro's own driver install streams through dadb with no read
    timeout and can hang; this mirrors .github/scripts/journey-run.sh.
    """
    installed = adb(device, "install", "--no-streaming", "-r", str(apk))
    if installed.returncode != 0:
        raise SystemExit(f"adb install failed on {device}: {installed.stdout}{installed.stderr}")
    print(f"   installed {apk.name} on {device}", flush=True)
    have_app = adb(device, "shell", "pm", "path", "dev.mobile.maestro", timeout_s=60)
    have_server = adb(device, "shell", "pm", "path", "dev.mobile.maestro.test", timeout_s=60)
    if have_app.returncode == 0 and have_server.returncode == 0:
        return True
    jar = Path(shutil.which("maestro") or "").resolve().parent.parent / "lib" / "maestro-client.jar"
    if not jar.exists():
        print(f"   drivers absent and {jar} not found; letting Maestro install them", flush=True)
        return False
    driver_dir.mkdir(parents=True, exist_ok=True)
    names = ("maestro-app.apk", "maestro-server.apk")
    with zipfile.ZipFile(jar) as z:
        for name in names:
            (driver_dir / name).write_bytes(z.read(name))
    for name in names:
        r = adb(device, "install", "--no-streaming", "-r", str(driver_dir / name))
        if r.returncode != 0:
            raise SystemExit(f"could not install {name} on {device}: {r.stdout}{r.stderr}")
    print("   installed the Maestro driver APKs", flush=True)
    return True


def run_maestro(flow: Path, env: dict, device: str, timeout_s: int,
                driver_ready: bool = True, cwd: Path | None = None) -> tuple[int, float, str]:
    args = ["maestro", "test", "--device", device]
    if driver_ready:
        args.append("--no-reinstall-driver")
    for k, v in env.items():
        args += ["-e", f"{k}={v}"]
    args.append(str(flow))
    if cwd is not None:
        cwd.mkdir(parents=True, exist_ok=True)
    t0 = time.time()
    p = subprocess.run(args, capture_output=True, text=True, timeout=timeout_s + 240, cwd=cwd)
    return p.returncode, (time.time() - t0) * 1000, (p.stdout or "") + (p.stderr or "")


def verify(repo: Path, cp: str, journey: str, keystore: Path, port: int) -> tuple[int, str]:
    p = subprocess.run(
        ["java", f"-Dfixture.repositoryRoot={repo}", "-cp", cp,
         "org.mercurio.client.fixture.journey.JourneyVerifierKt",
         f"https://127.0.0.1:{port}/__fixture/telemetry", journey, str(keystore)],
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
    ap.add_argument("--exclude", default=None,
                    help="Comma-separated journeys to skip, for a run that must stay clean")
    ap.add_argument("--timeout", type=int, default=30000)
    ap.add_argument("--limit", type=int, default=0)
    ap.add_argument("--record", type=Path, default=None)
    ap.add_argument("--evidence", type=Path, default=Path("artifacts/sensei-journeys"))
    ap.add_argument("--json", type=Path, default=None)
    a = ap.parse_args()
    for name in ("repo", "flows", "scenarios", "apk", "keystore", "classpath_file",
                 "evidence", "record", "json"):
        value = getattr(a, name)
        if isinstance(value, Path):
            setattr(a, name, value.resolve())

    port = urlparse(a.gateway).port or 18443
    a.evidence.mkdir(parents=True, exist_ok=True)
    cp = a.classpath_file.read_text().strip()
    env = {"GATEWAY": a.gateway, "GATEWAY_HOST": a.gateway_host}
    flows = sorted(p for p in a.flows.glob("*.yaml") if p.stem in
                   {q.stem for q in a.scenarios.glob("*.json")})
    if a.only:
        flows = [f for f in flows if f.stem == a.only]
    if a.exclude:
        skip = {name.strip() for name in a.exclude.split(",") if name.strip()}
        flows = [f for f in flows if f.stem not in skip]
    if a.limit:
        flows = flows[:a.limit]
    if not flows:
        print("no flows selected", file=sys.stderr)
        return 2

    a.evidence.mkdir(parents=True, exist_ok=True)
    driver_ready = True
    if a.engine == "maestro":
        driver_ready = prepare_device(a.device, a.apk, a.evidence.parent / "maestro-driver")
    results = []
    for flow in flows:
        journey = flow.stem
        scenario = retarget_port(a.scenarios / f"{journey}.json", port, a.evidence)
        print(f"== {journey} [{a.engine}]", flush=True)
        glog = a.evidence / f"{journey}-gateway.log"
        gw = start_gateway(a.repo, cp, scenario, a.keystore, glog)
        rec = {"journey": journey, "engine": a.engine, "gateway": False, "flow_ok": False,
               "flow_ms": 0, "verify_ok": False, "detail": ""}
        try:
            if not health_ok(port):
                rec["detail"] = "gateway health failed"
                print("   gateway did not become healthy", flush=True)
                results.append(rec)
                continue
            log_text = ""
            endpoint_marker = "journey-gateway-endpoint="
            deadline = time.time() + 6.0
            while time.time() < deadline:
                log_text = glog.read_text(errors="replace") if glog.exists() else ""
                if endpoint_marker in log_text:
                    break
                time.sleep(0.2)
            if endpoint_marker not in log_text:
                rec["detail"] = "port 18443 already in use (stale gateway?)"
                print("   gateway could not bind: a stale gateway owns 18443", flush=True)
                results.append(rec)
                continue
            rec["gateway"] = True
            if a.engine == "sensei":
                rec_dir = (a.record / journey) if a.record else None
                if rec_dir:
                    rec_dir.mkdir(parents=True, exist_ok=True)
                code, ms, out = run_sensei(a.sensei, flow, a.apk, journey, env, rec_dir,
                                           a.evidence / "shots", a.timeout)
            else:
                code, ms, out = run_maestro(flow, env, a.device, 300, driver_ready,
                                            a.evidence / journey)
            rec["flow_ms"] = round(ms)
            rec["flow_ok"] = code == 0
            (a.evidence / f"{journey}-{a.engine}.log").write_text(out)
            vcode, vout = verify(a.repo, cp, journey, a.keystore, port)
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
