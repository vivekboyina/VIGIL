import argparse
import base64
import json
from pathlib import Path
import secrets
import ssl
import subprocess
import tempfile
import time
from urllib.error import HTTPError
from urllib.request import Request

from fixtures import FixtureServer, SmtpFixture
from run import HERE, OPENER, await_health, free_port, isolated_environment, stop, tool


class TlsSmtpFixture(SmtpFixture):
    def handle(self):
        self.connection.settimeout(10)
        self.wfile.write(b"220 localhost test SMTP\r\n")
        if not self.rfile.readline(8192).startswith(b"EHLO "):
            return
        self.wfile.write(b"250-localhost\r\n250 STARTTLS\r\n")
        if self.rfile.readline(8192) != b"STARTTLS\r\n":
            return
        self.wfile.write(b"220 TLS ready\r\n")
        with self.server.context.wrap_socket(self.connection, server_side=True) as connection:
            with connection.makefile("rb") as self.rfile, connection.makefile("wb", buffering=0) as self.wfile:
                if not self.rfile.readline(8192).startswith(b"EHLO "):
                    return
                self.wfile.write(b"250-localhost\r\n250 AUTH PLAIN\r\n")
                authentication = self.rfile.readline(8192).split()
                if authentication[:2] != [b"AUTH", b"PLAIN"]:
                    return
                if len(authentication) == 2:
                    self.wfile.write(b"334 \r\n")
                    encoded = self.rfile.readline(8192).strip()
                else:
                    encoded = authentication[2]
                auth = base64.b64decode(encoded)
                if auth.split(b"\0", 2)[1:] != [b"fixture", self.server.password]:
                    self.wfile.write(b"535 Authentication failed\r\n")
                    return
                self.wfile.write(b"235 Authenticated\r\n")
                self.commands()


def main(args):
    runs = HERE / "runs"
    runs.mkdir(exist_ok=True)
    directory = Path(tempfile.mkdtemp(prefix="production-", dir=runs))
    print(f"Production smoke logs: {directory}", flush=True)
    cluster = directory / "database"
    env = isolated_environment()
    db_port, http_port = free_port(), free_port()
    password = secrets.token_hex(24)
    env.update(PGHOST="127.0.0.1", PGPORT=str(db_port), PGUSER="vigil_smoke", PGPASSWORD=password,
               DB_HOST="localhost", DB_PORT=str(db_port), DB_USER="vigil_smoke", DB_PASSWORD=password,
               PORT=str(http_port), SERVER_ADDRESS="127.0.0.1", SPRING_PROFILES_ACTIVE="production",
               JWT_SECRET=base64.b64encode(secrets.token_bytes(32)).decode(),
               CORS_ALLOWED_ORIGIN="https://vigil.example.test")
    api = f"http://127.0.0.1:{http_port}"
    java = Path(args.java).resolve()
    jar = args.jar.resolve()
    client = args.pg_client_bin or args.pg_bin

    def run(command, *extra, capture=False):
        return subprocess.run([command, *map(str, extra)], check=True, env=env, timeout=180, text=True,
                              capture_output=capture).stdout

    def sql(query):
        return run(tool(client, "psql"), "-XAt", "-v", "ON_ERROR_STOP=1", "-d", "vigil_db", "-c",
                   query, capture=True).strip()

    def call(path, expected, method="GET", body=None, headers=None):
        request = Request(api + path, data=json.dumps(body).encode() if body else None, method=method,
                          headers={"Content-Type": "application/json", **(headers or {})})
        try:
            reply = OPENER.open(request, timeout=15)
        except HTTPError as error:
            reply = error
        with reply:
            assert reply.status == expected, (path, reply.status, expected)
            return reply.headers, reply.read()

    passfile = directory / "initpw"
    passfile.write_text(password, encoding="ascii")
    try:
        run(tool(args.pg_bin, "initdb"), "-D", cluster, "--locale=C", "--encoding=UTF8",
            "--auth=scram-sha-256", "-U", "vigil_smoke", "--pwfile", passfile)
    finally:
        passfile.unlink(missing_ok=True)
    cert = cluster / "server.crt"
    private_key = cluster / "server.key"
    run(args.openssl, "req", "-x509", "-newkey", "rsa:2048", "-noenc", "-days", "1", "-subj", "/CN=localhost",
        "-addext", "subjectAltName=DNS:localhost", "-keyout", private_key, "-out", cert, capture=True)
    private_key.chmod(0o600)
    truststore = directory / "smoke-trust.p12"
    run(tool(java.parent, "keytool"), "-importcert", "-noprompt", "-alias", "local-smoke", "-file", cert,
        "-keystore", truststore, "-storetype", "PKCS12", "-storepass", "changeit", capture=True)
    with (cluster / "postgresql.conf").open("a", encoding="ascii") as config:
        config.write("\nssl = on\nssl_cert_file = 'server.crt'\nssl_key_file = 'server.key'\n")
    tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    tls.load_cert_chain(cert, private_key)

    def launch(label, overrides=None):
        with (directory / f"{label}.log").open("w", encoding="utf-8") as logfile:
            return subprocess.Popen([str(java), f"-Djavax.net.ssl.trustStore={truststore}",
                                     "-Djavax.net.ssl.trustStorePassword=changeit", "-jar", str(jar)],
                                    env={**env, **(overrides or {})}, stdout=logfile, stderr=subprocess.STDOUT)

    pg_ctl = tool(args.pg_bin, "pg_ctl")
    run(pg_ctl, "-D", cluster, "-l", directory / "postgres.log", "-w", "-t", "60", "-o",
        f"-h 127.0.0.1 -p {db_port}", "start")
    try:
        run(tool(client, "createdb"), "vigil_db")
        credentials = {"email": "production-smoke@example.test", "password": secrets.token_urlsafe(24)}
        migrations = None
        with FixtureServer(TlsSmtpFixture) as smtp:
            smtp.context = tls
            smtp.password = secrets.token_urlsafe(24).encode("ascii")
            mail_settings = {"NOTIFICATIONS_MODE": "smtp", "SMTP_HOST": "localhost", "SMTP_PORT": str(smtp.port),
                             "SMTP_FROM": "sender@example.test", "SMTP_USERNAME": "fixture",
                             "SMTP_PASSWORD": smtp.password.decode("ascii")}
            for attempt in (1, 2):
                app = launch(f"app-{attempt}", mail_settings if attempt == 2 else None)
                try:
                    await_health(api + "/api/v1/health/db", app)
                    for path in ("/api/v1/health", "/api/v1/health/db", "/actuator/health"):
                        call(path, 200)
                    assert int(sql("select count(*) from pg_stat_ssl join pg_stat_activity using(pid) "
                                   "where datname='vigil_db' and ssl and pid<>pg_backend_pid()")) > 0
                    applied = sql("select version,checksum,success from flyway_schema_history order by installed_rank")
                    if attempt == 1:
                        migrations = applied
                        assert len(applied.splitlines()) >= 2 and all(row.endswith("|t") for row in applied.splitlines())
                        call("/api/v1/auth/register", 201, "POST", credentials)
                        sql("""
                            INSERT INTO monitor (id, owner_id, name, url, interval_seconds, expected_status, enabled)
                            SELECT gen_random_uuid(), id, 'SMTP TLS fixture', 'https://example.test', 60, 200, false
                            FROM app_user;
                            INSERT INTO incident (id, monitor_id, opened_at, opening_reason)
                            SELECT gen_random_uuid(), id, clock_timestamp(), 'STATUS_MISMATCH' FROM monitor;
                            INSERT INTO notification_event (id, incident_id, kind, recipient, state, available_at)
                            SELECT gen_random_uuid(), id, 'OPENED', 'production-smoke@example.test', 'PENDING', clock_timestamp()
                            FROM incident;
                            """)
                    else:
                        assert migrations == applied
                        deadline = time.monotonic() + 30
                        while sql("select state from notification_event") != "SENT" and time.monotonic() < deadline:
                            time.sleep(0.5)
                        assert sql("select state, attempts from notification_event") == "SENT|1"
                        assert len(smtp.messages) == 1
                        assert set(smtp.messages[0]["bodies"]) == {"text/plain", "text/html"}
                    call("/api/v1/auth/login", 200, "POST", credentials)
                    preflight = {"Origin": env["CORS_ALLOWED_ORIGIN"], "Access-Control-Request-Method": "GET"}
                    response, _ = call("/api/v1/monitors", 200, "OPTIONS", headers=preflight)
                    assert response["Access-Control-Allow-Origin"] == env["CORS_ALLOWED_ORIGIN"]
                    call("/api/v1/monitors", 403, "OPTIONS", headers={**preflight, "Origin": "https://other.example.test"})
                finally:
                    stop(app)
        print("PASS verified-TLS PostgreSQL, Flyway migration and restart, persisted login, health endpoints and HTTPS-origin CORS")
        print("PASS authenticated TLS SMTP accepted exactly one queued notification")

        for label, overrides, expected in (
                ("missing-jwt", {"JWT_SECRET": ""}, "JWT_SECRET is required in production"),
                ("missing-db-password", {"DB_PASSWORD": ""}, "DB_PASSWORD is required in production"),
                ("insecure-cors", {"CORS_ALLOWED_ORIGIN": "http://vigil.example.test"}, "must be one HTTPS origin"),
                ("unverified-egress", {"SCHEDULING_ENABLED": "true"}, "verified restricted egress"),
                ("mock-mail", {"NOTIFICATIONS_MODE": "mock"}, "must use off or smtp mode"),
                ("missing-smtp-secret", {"NOTIFICATIONS_MODE": "smtp", "SMTP_HOST": "localhost",
                  "SMTP_FROM": "sender@example.test", "SMTP_USERNAME": "fixture"}, "SMTP_PASSWORD is required")):
            app = launch(label, overrides)
            try:
                assert app.wait(45) != 0, label
                assert expected in (directory / f"{label}.log").read_text(encoding="utf-8"), label
                print(f"PASS rejected {label}", flush=True)
            finally:
                stop(app)
    finally:
        run(pg_ctl, "-D", cluster, "-m", "fast", "-w", "stop")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Test the production profile with isolated TLS PostgreSQL")
    parser.add_argument("--pg-bin", type=Path, required=True)
    parser.add_argument("--pg-client-bin", type=Path)
    parser.add_argument("--java", required=True)
    parser.add_argument("--openssl", default="openssl")
    parser.add_argument("--jar", type=Path, required=True)
    main(parser.parse_args())
