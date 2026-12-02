"""Build and run the four-player Rat Mountain demo on loopback."""

import argparse
import os
from pathlib import Path
import re
import secrets
import socket
import subprocess
import sys
import tempfile
import time

REPO = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(REPO / "tests"))
from run_tests import compile_sources, java_tool, prepare_runtime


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
    ini.write_text(source, encoding="utf-8")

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


def main():
    """Keep a disposable runtime and stop the host gracefully on Ctrl+C."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--accounts", type=Path, help="use a local Java properties file keyed by the four login names")
    args = parser.parse_args()

    loc = REPO / "test-output"
    loc.mkdir(exist_ok=True)
    run = Path(tempfile.mkdtemp(prefix="rat-mountain-", dir=loc))
    runtime = run / "runtime"
    prepare_runtime(runtime)
    mud_port, web_port = free_port(), free_port()
    while web_port == mud_port:
        web_port = free_port()
    configure(runtime, mud_port, web_port)

    if args.accounts:
        accounts = args.accounts.resolve()
    else:
        accounts = run / "accounts.properties"
        with os.fdopen(os.open(accounts, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600), "w") as file:
            for character in ("Michael", "Kobe", "Daniel", "ProfessorN"):
                file.write(f"{character}={secrets.token_urlsafe(12)}\n")

    print(f"Runtime: {runtime}", flush=True)
    classpath = compile_sources(runtime, run)
    subprocess.run([java_tool("javac"), "-encoding", "UTF-8", "-cp", classpath, "-d", str(runtime),
                    str(REPO / "tools/RatMountainHost.java")], check=True)

    command = [java_tool("java"), "-Djava.awt.headless=true", "-Dfile.encoding=UTF-8", "-Xmx512m",
               "-cp", classpath, "RatMountainHost", str(accounts)]
    with (run / "host.log").open("w", encoding="utf-8") as log:
        host = subprocess.Popen(command, cwd=runtime, stdout=log, stderr=subprocess.STDOUT)
        try:
            deadline = time.monotonic() + 120
            while not (runtime / "ready.flag").exists():
                if host.poll() is not None or time.monotonic() >= deadline:
                    raise RuntimeError(f"Rat Mountain failed to start. See {run / 'host.log'}")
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
