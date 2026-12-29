"""Host side of scripts/prove.sh --putemu. Only the app changes the file."""

from __future__ import annotations

import http.client
import json
import re
import subprocess
import sys
from contextlib import contextmanager


SITUATION = {"files": [
    {"id": 11, "name": "Quiet Hours.mp4"},
    {"id": 12, "name": "Films", "files": []},
]}

# These change the account even as a GET. The proof starts signed in, so it needs no code.
GET_WRITES = ("auth.code.create", "files.put-mp4-to-my-folders", "files.start-from.delete")


class World:
    def __init__(self, info: dict):
        self.address = info["url"]
        match = re.fullmatch(r"http://127\.0\.0\.1:([1-9]\d{0,4})", self.address)
        if not match:
            raise ValueError("Expected a loopback putemu server")
        self.port = int(match[1])
        self.token = info["token"]
        self.secret = info["secret"]

    def request(self, path: str, payload: dict | None = None) -> dict:
        token = self.secret if path.startswith("/_putemu/") else self.token
        conn = http.client.HTTPConnection("127.0.0.1", self.port, timeout=10)
        try:
            body = json.dumps(payload) if payload is not None else None
            conn.request("POST" if body else "GET", path, body, {
                "Authorization": f"Bearer {token}", "Content-Type": "application/json",
            })
            response = conn.getresponse()
            if response.status != 200:
                raise RuntimeError(f"{path}: HTTP {response.status}")
            return json.load(response)
        finally:
            conn.close()

    def check_location(self, trashed: bool) -> None:
        expected = [(11, 12, "Quiet Hours.mp4")]
        for path, rows in [
            ("/v2/files/list?parent_id=0", [(12, 0, "Films")]),
            ("/v2/files/list?parent_id=12", [] if trashed else expected),
            ("/v2/trash/list", expected if trashed else []),
        ]:
            page = self.request(path)
            items = [(f["id"], f["parent_id"], f["name"]) for f in page["files"]]
            if page["cursor"] or items != rows:
                raise AssertionError(f"{path}: expected {rows}, got {items}")

    def check_log(self, step: str) -> None:
        log = self.request("/_putemu/log")
        if log["dropped"]:
            raise AssertionError("Incomplete putemu log")
        mutations = []
        for entry in log["requests"]:
            operation = entry["operation"]
            if entry["unknown"] or entry["unknown_options"] or entry["status"] == 501:
                raise AssertionError(f"Unexpected putemu operation or options: {operation} {entry['unknown_options']}")
            # A POST with a cursor only reads the next page.
            reads = entry["method"] in ("GET", "HEAD") or operation.endswith(".continue")
            if not reads or operation in GET_WRITES:
                mutations.append((operation, entry["status"]))
        expected = [("files.move", 200), ("files.delete", 200), ("trash.restore", 403), ("trash.restore", 200)]
        count = {"move": 1, "trash": 2, "refuse": 3, "restore": 4, "reopen": 4}[step]
        if mutations != expected[:count]:
            raise AssertionError(f"{step}: unexpected writes {mutations}")
        if step == "reopen":
            media = [(r["operation"], r["status"]) for r in log["requests"]
                     if r["file"] == 11 and r["operation"] in ("files.stream", "media.content")]
            if media != [("files.stream", 302), ("media.content", 206)]:
                raise AssertionError(f"Expected a redirected local media range request, got {media}")

    def check_fault(self) -> None:
        fault, = self.request("/_putemu/fault")["faults"]
        if fault["operation"] != "trash.restore" or fault["acted"] != 1:
            raise AssertionError("Expected one refused restore")


@contextmanager
def fresh_world():
    with subprocess.Popen(["putemu", "start", "--json", "--port", "0"], stdout=subprocess.PIPE) as server:
        try:
            root = World(json.loads(server.stdout.readline()))
            world = World(root.request("/_putemu/world", {"situation": SITUATION}))
            try:
                yield world
            finally:
                world.request("/_putemu/close", {})
        finally:
            server.terminate()


def prove(adb: str, serial: str, package: str) -> None:
    namespace = {"io.put.putio.mobile.debug": "io.putdotio.android", "io.put.putio.debug": "io.putdotio.android.tv"}
    test = namespace[package] + ".PutemuFilesProofTest#files"

    def device(*args: str, data: str | None = None) -> str:
        return subprocess.run([adb, "-s", serial, *args], input=data, check=True, text=True,
                              stdout=subprocess.PIPE, timeout=120).stdout

    if not re.fullmatch(r"putio-(phone|tv)-eph-\d+-\d+", device("emu", "avd", "name").splitlines()[0]):
        raise RuntimeError("Expected an ephemeral proof emulator")
    with fresh_world() as world:
        port = f"tcp:{world.port}"
        device("reverse", "--no-rebind", port, port)
        try:
            device("shell", "setprop", "debug.putio.local_server", world.address)
            device("shell", "-T", 'read -r token && setprop debug.putio.local_token "$token"', data=world.token + "\n")
            for step in ("move", "trash", "refuse", "restore", "reopen"):
                if step == "refuse":
                    world.request("/_putemu/fault", {"operation": "trash.restore", "effect": {"status": 403}, "times": 1})
                device("shell", "am", "force-stop", package)
                result = device("shell", "am", "instrument", "-w", "-r", "-e", "class", test,
                                "-e", "putemu.address", world.address, "-e", "putemu.step", step,
                                package + ".test/androidx.test.runner.AndroidJUnitRunner")
                if "OK (1 test)" not in result or "INSTRUMENTATION_STATUS_CODE: 0" not in result.splitlines():
                    safe = re.sub(r"https?://\S+", "<url>", result.replace(world.token, "<token>"))
                    error = AssertionError(f"{step}: instrumentation failed\n{safe}")
                    try:
                        world.check_log(step)
                    except AssertionError as failure:
                        raise error from failure
                    raise error
                if step == "refuse":
                    world.check_fault()
                world.check_location(trashed=step in ("trash", "refuse"))
                world.check_log(step)
                print(f"putemu: {step} passed", flush=True)
        finally:
            device("shell", "am", "force-stop", package)
            device("shell", 'setprop debug.putio.local_token ""; setprop debug.putio.local_server ""')
            device("reverse", "--remove", port)


if __name__ == "__main__":
    prove(*sys.argv[1:])
