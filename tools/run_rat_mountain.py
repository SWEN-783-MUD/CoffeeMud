"""Build and run the four-player Rat Mountain demo on loopback."""

import argparse
import os
from pathlib import Path
import re
import secrets
import shutil
import socket
import subprocess
import sys
import tempfile
import time

REPO = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(REPO / "tests"))
from run_tests import compile_sources, java_tool, prepare_runtime


def allow_loopback_connections(config):
    """Let a local playtester open and reconnect all four Siplet sessions."""
    setting = "WHITELISTIPSCONN=127[.]0[.]0[.]1"
    config, replaced = re.subn(r"^WHITELISTIPSCONN=.*$", setting, config, flags=re.MULTILINE)
    return config if replaced else config.rstrip() + "\n" + setting + "\n"


def free_port():
    """Ask Windows or Linux for a loopback port."""
    with socket.socket() as listener:
        listener.bind(("127.0.0.1", 0))
        return listener.getsockname()[1]


def configure(runtime, mud_port, web_port):
    """Enable the public Siplet service on the demo's loopback ports."""
    ini = runtime / "coffeemud.ini"
    source = ini.read_text(encoding="utf-8")
    source = re.sub(r"^PORT=.*$", f"PORT={mud_port}", source, flags=re.MULTILINE)
    source = re.sub(r"^MUD_NAME=.*$", "MUD_NAME=Rat Mountain Odyssey", source, flags=re.MULTILINE)
    source = re.sub(r"^RUNWEBSERVERS=.*$", "RUNWEBSERVERS=pub", source, flags=re.MULTILINE)
    ini.write_text(allow_loopback_connections(source), encoding="utf-8")

    pub = runtime / "web/pub.ini"
    source = re.sub(r"^PORT=.*$", f"PORT={web_port}", pub.read_text(encoding="utf-8"), flags=re.MULTILINE)
    pub.write_text(source + "\nBIND=127.0.0.1\n", encoding="utf-8")

    siplet = runtime / "web/pub/siplet/index.html"
    source = siplet.read_text(encoding="utf-8")
    connection = f"""<script>
const connectRatMountain = setInterval(() => {{
    if (typeof AddNewSipletTab !== "function" || !window.sipfs || !window.windowArea)
        return;

    clearInterval(connectRatMountain);
    const protocol = location.protocol === "https:" ? "wss:" : "ws:";
    AddNewSipletTab(protocol + "//" + location.host + "/WebSock?port={mud_port}");
}}, 100);
</script>
"""
    source = source.replace("</BODY>", connection + "</BODY>")
    (siplet.parent / "rat-mountain.html").write_text(source, encoding="utf-8")


def reuse_runtime(runtime, accounts):
    """Start a fresh run with an existing build, accounts and loopback ports."""
    runtime = runtime.resolve()
    runs = (REPO / "test-output").resolve()
    if not runtime.is_relative_to(runs) or not (runtime / "RatMountainHost.class").is_file():
        raise ValueError("Choose a compiled Rat Mountain runtime under test-output.")

    run = runtime.parent
    accounts = accounts.resolve() if accounts else run / "accounts.properties"
    if not accounts.is_file():
        raise ValueError(f"Cannot read the account file at {accounts}.")

    ini = runtime / "coffeemud.ini"
    config = ini.read_text(encoding="utf-8")
    web_config = (runtime / "web/pub.ini").read_text(encoding="utf-8")
    mud_setting = re.search(r"^PORT=(\d+)$", config, re.MULTILINE)
    web_setting = re.search(r"^PORT=(\d+)$", web_config, re.MULTILINE)
    if mud_setting is None or web_setting is None:
        raise ValueError("The existing runtime must have one MUD port and one Siplet port.")
    mud_port = int(mud_setting[1])
    web_port = int(web_setting[1])

    # Refuse to touch a running demo. A closed port can be reused immediately
    # when the process that owned it has stopped.
    for port in (mud_port, web_port):
        with socket.socket() as probe:
            probe.settimeout(0.5)
            if probe.connect_ex(("127.0.0.1", port)) == 0:
                raise ValueError(f"Rat Mountain already has a listener on port {port}.")

    db = Path(tempfile.mkdtemp(prefix="fakedb-restart-", dir=runtime / "resources"))
    shutil.copyfile(REPO / "guides/database/fakedb.schema", db / "fakedb.schema")
    config = re.sub(r"^DBSERVICE=.*$", f"DBSERVICE=jdbc:fakedb:resources/{db.name}", config, flags=re.MULTILINE)
    config = re.sub(r"^LOGNAME=.*$", f"LOGNAME={db.name}", config, flags=re.MULTILINE)
    ini.write_text(allow_loopback_connections(config), encoding="utf-8")

    # Ignore readiness and shutdown markers left by the previous process.
    for name in ("ready.flag", "shutdown.flag"):
        marker = runtime / name
        if marker.exists():
            marker.rename(run / f"{name}.{db.name}")

    classpath = os.pathsep.join(str(path) for path in (runtime, runtime / "lib/js.jar", runtime / "lib/jzlib.jar"))
    return runtime, accounts, mud_port, web_port, classpath, run / f"host-{db.name}.log"


def build_runtime(accounts):
    """Prepare and compile a new disposable host."""
    loc = REPO / "test-output"
    loc.mkdir(exist_ok=True)
    run = Path(tempfile.mkdtemp(prefix="rat-mountain-", dir=loc))
    runtime = run / "runtime"
    prepare_runtime(runtime)
    mud_port, web_port = free_port(), free_port()
    while web_port == mud_port:
        web_port = free_port()
    configure(runtime, mud_port, web_port)

    if accounts:
        accounts = accounts.resolve()
    else:
        accounts = run / "accounts.properties"
        with os.fdopen(os.open(accounts, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600), "w") as file:
            for character in ("Michael", "Kobe", "Daniel", "ProfessorN"):
                file.write(f"{character}={secrets.token_urlsafe(12)}\n")

    print(f"Runtime: {runtime}", flush=True)
    classpath = compile_sources(runtime, run)
    subprocess.run([java_tool("javac"), "-encoding", "UTF-8", "-cp", classpath, "-d", str(runtime),
                    str(REPO / "tools/RatMountainHost.java")], check=True)
    return runtime, accounts, mud_port, web_port, classpath, run / "host.log"


def main():
    """Keep a disposable runtime and stop the host gracefully on Ctrl+C."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--accounts", type=Path, help="use a local Java properties file keyed by the four login names")
    parser.add_argument("--reuse-runtime", type=Path, help="start a fresh demo from an existing build on its original ports")
    args = parser.parse_args()

    if args.reuse_runtime:
        try:
            instance = reuse_runtime(args.reuse_runtime, args.accounts)
        except (OSError, ValueError) as error:
            parser.error(str(error))
    else:
        instance = build_runtime(args.accounts)
    runtime, accounts, mud_port, web_port, classpath, log_path = instance

    command = [java_tool("java"), "-Djava.awt.headless=true", "-Dfile.encoding=UTF-8", "-Xmx512m",
               "-cp", classpath, "RatMountainHost", str(accounts)]
    with log_path.open("w", encoding="utf-8") as log:
        host = subprocess.Popen(command, cwd=runtime, stdout=log, stderr=subprocess.STDOUT)
        try:
            deadline = time.monotonic() + 120
            while not (runtime / "ready.flag").exists():
                if host.poll() is not None or time.monotonic() >= deadline:
                    raise RuntimeError(f"Rat Mountain failed to start. See {log_path}")
                time.sleep(0.2)

            print(f"Siplet: http://127.0.0.1:{web_port}/siplet/rat-mountain.html", flush=True)
            print(f"Telnet: 127.0.0.1:{mud_port}", flush=True)
            print(f"Local login file: {accounts}", flush=True)
            return host.wait()
        except KeyboardInterrupt:
            return 0
        finally:
            if host.poll() is None:
                (runtime / "shutdown.flag").touch()
                try:
                    host.wait(timeout=20)
                except subprocess.TimeoutExpired:
                    host.terminate()


if __name__ == "__main__":
    sys.exit(main())
