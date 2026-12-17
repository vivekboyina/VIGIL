import http.client
import json
import os
from pathlib import Path
import re
import secrets
import subprocess
import time
from urllib.parse import urlsplit


def process_resources(pid, env):
    if os.name == "nt":
        report = subprocess.check_output(["powershell.exe", "-NoProfile", "-NonInteractive", "-Command",
            f"$p = Get-Process -Id {pid}; Write-Output ($p.WorkingSet64.ToString() + '|' + $p.Threads.Count)"],
            env=env, text=True, timeout=35)
        working_set, threads = map(int, report.strip().split("|"))
        return working_set // 1024, threads
    report = Path(f"/proc/{pid}/status").read_text()
    return int(re.search(r"^VmRSS:\s+(\d+)", report, re.M)[1]), int(re.search(r"^Threads:\s+(\d+)", report, re.M)[1])


def run(api, process, env, snapshot, minutes, directory):
    port = urlsplit(api).port
    calls = 0

    def request(path, expected, token=None, body=None):
        nonlocal calls
        headers = {"Content-Type": "application/json"}
        if token:
            headers["Authorization"] = "Bearer " + token
        connection = http.client.HTTPConnection("127.0.0.1", port, timeout=15)
        try:
            connection.request("POST" if body else "GET", "/api/v1" + path,
                               json.dumps(body) if body else None, headers)
            reply = connection.getresponse()
            data = reply.read()
            if reply.status != expected:
                raise RuntimeError(f"{path} returned {reply.status}, expected {expected}")
            calls += 1
            return json.loads(data)
        finally:
            connection.close()

    credentials = {"email": "soak@example.test", "password": secrets.token_urlsafe(24)}
    request("/auth/register", 201, body=credentials)
    token = request("/auth/login", 200, body=credentials)["accessToken"]
    for index in range(24):
        request("/monitors", 201, token, {"name": f"Soak {index + 1}", "url": "http://8.8.8.8/up",
                                          "expectedStatus": 204, "intervalSeconds": 60})

    started = time.monotonic()
    deadline = started + minutes * 60
    sample_at = started + 60
    renew_at = started + 600
    samples = []

    def sample():
        working_set, threads = process_resources(process.pid, env)
        checks, failed, connections = map(int, snapshot().split("|"))
        metrics = {"elapsed_seconds": round(time.monotonic() - started), "resident_kib": working_set,
                   "process_threads": threads, "database_sessions": connections,
                   "checks": checks, "failed_checks": failed, "http_calls": calls}
        samples.append(metrics)
        (directory / "soak.json").write_text(json.dumps(samples, indent=2), encoding="utf-8")
        print(metrics, flush=True)

    while time.monotonic() < deadline:
        if time.monotonic() >= renew_at:
            token = request("/auth/login", 200, body=credentials)["accessToken"]
            renew_at += 600
        request("/dashboard", 200, token)
        request("/monitors?limit=25", 200, token)
        if time.monotonic() >= sample_at:
            sample()
            sample_at += 60
        time.sleep(3)
    sample()
    if samples[-1]["failed_checks"] or samples[-1]["checks"] < 24 * max(1, minutes - 2):
        raise RuntimeError("The scheduler did not persist the expected successful observations")
