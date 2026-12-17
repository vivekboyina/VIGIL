import argparse
import base64
import json
import os
from pathlib import Path
import secrets
import shutil
import socket
import subprocess
import tempfile
import time
from urllib.error import HTTPError
from urllib.request import ProxyHandler, build_opener
from zipfile import ZipFile

from fixtures import FixtureServer, ProbeFixture, SmtpFixture
import soak


HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
WINDOWS = os.name == "nt"
OPENER = build_opener(ProxyHandler({}))


def isolated_environment():
    return {name: value for name, value in os.environ.items() if name.upper() in {
        "PATH", "SYSTEMROOT", "WINDIR", "SYSTEMDRIVE", "COMSPEC", "TEMP", "TMP", "TMPDIR", "USERPROFILE",
        "HOME", "LOCALAPPDATA", "APPDATA", "LANG", "LC_ALL",
    }}


def tool(directory, name):
    return str(directory / (name + ".exe" if WINDOWS else name))


def free_port():
    with socket.socket() as server:
        server.bind(("127.0.0.1", 0))
        return server.getsockname()[1]


def stop(process):
    if process and process.poll() is None:
        process.terminate()
        try:
            process.wait(20)
        except subprocess.TimeoutExpired:
            process.kill()
            process.wait(10)


def await_health(url, process):
    deadline = time.monotonic() + 180
    while time.monotonic() < deadline:
        if process.poll() is not None:
            raise RuntimeError(f"Process exited before {url} was healthy")
        try:
            with OPENER.open(url, timeout=4) as reply:
                if reply.status == 200:
                    return
        except (OSError, HTTPError):
            pass
        time.sleep(0.5)
    raise TimeoutError(url)


def record_dependencies(jar):
    names = ("tomcat-embed-core-", "jackson-core-", "postgresql-", "log4j-api-")
    with ZipFile(jar) as artifact:
        jars = [Path(entry).name for entry in artifact.namelist() if entry.startswith("BOOT-INF/lib/")]
    frontend = json.loads((ROOT / "frontend/package-lock.json").read_text(encoding="utf-8"))["packages"]
    print("Packaged libraries:", ", ".join(jar for jar in jars if jar.startswith(names)), flush=True)
    print("Frontend test runner:", frontend["node_modules/vitest"]["version"], flush=True)


def main(args):
    args.jar = args.jar.resolve()
    record_dependencies(args.jar)
    run_root = HERE / "runs"
    run_root.mkdir(exist_ok=True)
    directory = Path(tempfile.mkdtemp(prefix="run-", dir=run_root))
    print(f"Run logs and disposable database: {directory}", flush=True)
    password = secrets.token_hex(24)
    password_file = directory / "initpw"
    database, db_port, api_port, web_port = directory / "database", free_port(), free_port(), free_port()
    api, origin = f"http://127.0.0.1:{api_port}", f"http://127.0.0.1:{web_port}"
    env = isolated_environment()
    env.update(PGHOST="127.0.0.1", PGPORT=str(db_port), PGUSER="vigil_e2e", PGPASSWORD=password)
    processes = {}
    db_running = False

    def pg(name, *options, client=False, capture=False):
        bin_directory = (args.pg_client_bin or args.pg_bin) if client else args.pg_bin
        command = tool(bin_directory, name)
        return subprocess.run([command, *map(str, options)], env=env, timeout=180, check=True,
                              text=True, capture_output=capture).stdout

    def start_database():
        nonlocal db_running
        pg("pg_ctl", "-D", database, "-l", directory / "postgres.log", "-w", "-t", "60",
           "-o", f"-h 127.0.0.1 -p {db_port} -c max_connections=40", "start")
        db_running = True

    def stop_database():
        nonlocal db_running
        pg("pg_ctl", "-D", database, "-m", "fast", "-w", "stop")
        db_running = False

    def start(label, command, extra=None, cwd=HERE):
        with (directory / f"{label}.log").open("w", encoding="utf-8") as log:
            process = subprocess.Popen(command, cwd=cwd, env={**env, **(extra or {})}, stdout=log,
                                       stderr=subprocess.STDOUT)
        return process

    def start_api(label, expiry):
        jvm = ["-Xmx768m"] if args.soak_minutes else []
        processes["api"] = start(label, [args.java, *jvm, "-jar", str(args.jar)], {"JWT_EXPIRATION_SECONDS": str(expiry)})
        await_health(api + "/api/v1/health/db", processes["api"])

    def notification_snapshot(smtp):
        rows = pg("psql", "-XAt", "-v", "ON_ERROR_STOP=1", "-d", "vigil_db", "-c",
                  "select kind, state, attempts, sent_at is not null from notification_event order by kind",
                  client=True, capture=True).splitlines()
        return {"rows": rows, "messages": list(smtp.messages)}

    try:
        password_file.write_text(password, encoding="ascii")
        try:
            pg("initdb", "-D", database, "--locale=C", "--encoding=UTF8", "--auth=scram-sha-256",
               "-U", "vigil_e2e", "--pwfile", password_file)
        finally:
            password_file.unlink(missing_ok=True)
        start_database()
        pg("createdb", "vigil_db", client=True)
        with FixtureServer(ProbeFixture) as relay, FixtureServer(SmtpFixture) as smtp:
            env.update(SERVER_ADDRESS="127.0.0.1", SERVER_PORT=str(api_port), DB_HOST="127.0.0.1",
                       DB_PORT=str(db_port), DB_USER="vigil_e2e", DB_PASSWORD=password,
                       JWT_SECRET=base64.b64encode(secrets.token_bytes(32)).decode(), CORS_ALLOWED_ORIGIN=origin,
                       SCHEDULING_ENABLED="true", PROBE_SOCKS_PORT=str(relay.port), NOTIFICATIONS_MODE="smtp",
                       SMTP_HOST="127.0.0.1", SMTP_PORT=str(smtp.port), SMTP_FROM="vigil@example.test",
                       SMTP_AUTH="false", SMTP_STARTTLS="false", VIGIL_DEV_API_TARGET=api, VITE_APP_BASE_PATH="/",
                       VIGIL_E2E_ORIGIN=origin, VIGIL_E2E_API=api, VIGIL_E2E_CONTROL=str(directory),
                       VIGIL_E2E_BROWSER=args.browser)
            if args.soak_minutes:
                env["SPRING_DATASOURCE_URL"] = (
                    f"jdbc:postgresql://127.0.0.1:{db_port}/vigil_db?connectTimeout=10&socketTimeout=30"
                )
            start_api("backend", 900)
            if args.soak_minutes:
                def snapshot():
                    return pg("psql", "-XAt", "-v", "ON_ERROR_STOP=1", "-d", "vigil_db", "-c",
                              "select count(*), count(*) filter (where outcome <> 'UP'), "
                              "(select count(*) from pg_stat_activity where datname = current_database() "
                              "and pid <> pg_backend_pid()) from check_result", client=True, capture=True)

                soak.run(api, processes["api"], env, snapshot, args.soak_minutes, directory)
                return
            processes["preview"] = start("preview", ["node", "node_modules/vite/bin/vite.js", "preview", "--host",
                                            "127.0.0.1", "--port", str(web_port), "--strictPort"], cwd=ROOT / "frontend")
            await_health(origin + "/api/v1/health", processes["preview"])
            browser = processes["browser"] = start("browser", ["node", "workflows.mjs"])
            actions = {
                "notifications": lambda: notification_snapshot(smtp),
                "stop-db": stop_database,
                "start-db": start_database,
                "stop-api": lambda: stop(processes["api"]),
                "start-api": lambda: start_api("backend-restarted", 900),
                "short-session": lambda: (stop(processes["api"]), start_api("backend-short-session", 25)),
            }
            deadline = time.monotonic() + 720
            handled = set()
            while browser.poll() is None:
                for request in directory.glob("*.request"):
                    if request in handled:
                        continue
                    operation = request.read_text(encoding="utf-8")
                    value = actions[operation]()
                    response = request.with_suffix(".response")
                    temporary = response.with_suffix(".tmp")
                    temporary.write_text(json.dumps(value), encoding="utf-8")
                    temporary.replace(response)
                    handled.add(request)
                if time.monotonic() > deadline:
                    raise TimeoutError("Browser workflows exceeded 12 minutes")
                time.sleep(0.1)
            if browser.returncode:
                raise RuntimeError(f"Browser test failed. See {directory / 'browser.log'}")
            print((directory / "browser.log").read_text(encoding="utf-8"), end="")
    finally:
        for service in ("browser", "preview", "api"):
            stop(processes.get(service))
        if db_running:
            stop_database()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Run VIGIL browser tests against a disposable local stack")
    parser.add_argument("--pg-bin", required=True, type=Path, help="Path to PostgreSQL bin with initdb and pg_ctl")
    parser.add_argument("--pg-client-bin", type=Path, help="Alternate directory for createdb and psql")
    parser.add_argument("--java", default=shutil.which("java"), help="Path to Java 21")
    parser.add_argument("--jar", type=Path, default=ROOT / "backend/target/vigil-backend-0.1.0-SNAPSHOT.jar")
    parser.add_argument("--browser", default="", help="Path to a local Chrome or Chromium executable")
    parser.add_argument("--soak-minutes", type=int, default=0, help="Run a scheduler and API soak instead of Chrome")
    options = parser.parse_args()
    if options.soak_minutes < 0 or not (options.soak_minutes or options.browser):
        parser.error("Supply --browser or a positive --soak-minutes value")
    main(options)
