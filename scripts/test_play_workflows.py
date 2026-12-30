"""Run with python3 scripts/test_play_workflows.py (PyYAML). No Actions or Gradle calls."""

import subprocess
import tempfile
import unittest
from pathlib import Path

import yaml


def workflow(name):
    path = Path(__file__).resolve().parents[1] / ".github/workflows" / f"play-{name}.yml"
    return yaml.load(path.read_text(), Loader=yaml.BaseLoader)


INTERNAL = workflow("internal")
JOBS = INTERNAL["jobs"]
BASE = "a" * 40
HEAD = "b" * 40


def shell(step, **env):
    return subprocess.run(
        ["bash", "-eo", "pipefail", "-c", step["run"]],
        env={"PATH": "/usr/bin:/bin", **env}, capture_output=True, text=True,
    )


class PlayWorkflows(unittest.TestCase):
    def route(self, caller, channel="", base="", preview="false", reject=False):
        step, = JOBS["route"]["steps"]
        self.assertEqual(step["env"], {
            "CHANNEL": "${{ inputs.channel }}", "BASE": "${{ inputs.base }}", "PREVIEW": "${{ inputs.dry_run }}",
        })
        with tempfile.TemporaryDirectory() as directory:
            output = Path(directory) / "output"
            result = shell(
                step, CHANNEL=channel, BASE=base, PREVIEW=preview, GITHUB_OUTPUT=str(output),
                GITHUB_SHA=HEAD, GITHUB_REPOSITORY="fixture/app",
                GITHUB_WORKFLOW_REF=f"fixture/app/.github/workflows/play-{caller}.yml@refs/heads/main",
            )
            if reject:
                self.assertNotEqual(result.returncode, 0)
                self.assertFalse(output.exists())
            else:
                self.assertEqual(result.returncode, 0, result.stderr)
                self.assertEqual(output.read_text(), f"channel={channel or 'charcoal'}\n")

    def test_existing_callers(self):
        for caller, job, plan, channel in [
            ("nightly", "deliver", "eligibility", "starfield"),
            ("weekly", "submit", "plan", "production"),
        ]:
            jobs = workflow(caller)["jobs"]
            call = jobs[job]
            self.assertEqual(call["uses"], "./.github/workflows/play-internal.yml")
            inputs = call["with"]
            self.assertEqual(inputs["base"], "${{ needs." + plan + ".outputs.base }}")
            self.assertEqual(inputs["channel"], channel)
            self.route(caller, inputs["channel"], BASE, inputs["dry_run"])
            for executing in jobs.values():
                if "runs-on" in executing:
                    self.assertNotEqual(executing["permissions"].get("contents"), "write")

    def test_manual_and_invalid_plans(self):
        self.route("internal")
        self.route("internal", preview="true")
        for caller, channel in [("nightly", "starfield"), ("weekly", "production")]:
            for base in ["", " ", "abc", "0" * 40, HEAD, "A" * 40, BASE + "\n"]:
                self.route(caller, channel, base, reject=True)
            for wrong in ["", "charcoal", "other", channel.upper(), "production" if caller == "nightly" else "starfield"]:
                self.route(caller, wrong, BASE, reject=True)
            self.route(caller, channel, BASE, "true", reject=True)
            self.route(caller, reject=True)
        self.route("internal", "charcoal", BASE, reject=True)
        self.route("internal", base=BASE, reject=True)
        self.route("unknown", reject=True)

    def test_permissions_and_receipts(self):
        self.assertEqual(JOBS["route"]["outputs"]["channel"], "${{ steps.route.outputs.channel }}")
        self.assertIn("route", JOBS["generate-profiles"]["needs"])
        self.assertEqual(JOBS["candidate"]["if"], "${{ needs.route.outputs.channel == 'charcoal' && !inputs.dry_run }}")
        self.assertEqual(JOBS["upload"]["if"],
                         "${{ needs.route.outputs.channel == 'starfield' || needs.route.outputs.channel == 'production' || inputs.dry_run }}")
        for name, access in [("upload", "read"), ("candidate", "write")]:
            job = JOBS[name]
            self.assertIn("route", job["needs"])
            self.assertEqual(job["permissions"]["contents"], access)
            self.assertEqual(job["env"]["PLAY_CHANNEL"], "${{ needs.route.outputs.channel }}")
            self.assertEqual(job["env"]["PLAY_BASE"], "${{ inputs.base }}")
            self.assertEqual(job["outputs"]["confirmed"], "${{ steps.delivery.outputs.receipt != '' }}")
            self.assertEqual(job["outputs"]["build"],
                             "${{ steps.delivery.outputs.receipt && fromJSON(steps.delivery.outputs.receipt).build || '' }}")
        for key in ["confirmed", "build"]:
            self.assertEqual(INTERNAL["on"]["workflow_call"]["outputs"][key]["value"],
                             "${{ jobs.upload.outputs.%s || jobs.candidate.outputs.%s }}" % (key, key))
        self.assertEqual(JOBS["announce"]["if"], "${{ needs.candidate.outputs.confirmed == 'true' }}")

    def test_candidate_credentials_before_reservation(self):
        steps = JOBS["candidate"]["steps"]
        self.assertEqual(steps, JOBS["upload"]["steps"])
        check = steps[0]
        for channel, token, valid in [
            ("charcoal", "", False), ("charcoal", " ", False), ("charcoal", "fixture", True),
            ("production", "", True), ("starfield", "", True),
        ]:
            result = shell(check, PLAY_CHANNEL=channel, TAG_TOKEN=token)
            self.assertEqual(result.returncode == 0, valid, result.stderr)
        reserve, = [s for s in steps if ":mobile:reservePlayCodes" in s.get("run", "")]
        upload, = [s for s in steps if s.get("id") == "delivery"]
        ledger, = [s for s in steps if s.get("id") == "ledger"]
        for step in [check, ledger, reserve, upload]:
            self.assertEqual(step["if"], "${{ !inputs.dry_run }}")
        for step in [check, reserve, upload]:
            self.assertEqual(step["env"]["TAG_TOKEN"], "${{ needs.route.outputs.channel == 'charcoal' && github.token || '' }}")
        for step in [reserve, upload]:
            self.assertEqual(step["env"]["GH_TOKEN"], "${{ steps.ledger.outputs.token }}")
            self.assertIn('-PplayChannel="$PLAY_CHANNEL"', step["run"])

    def test_confirmed_recovery(self):
        jobs = workflow("recovery")["jobs"]
        self.assertEqual(jobs["recover"]["permissions"]["contents"], "read")
        confirm = jobs["confirm-delivery"]
        self.assertEqual(confirm["permissions"]["contents"], "write")
        self.assertIn("inputs.operation == 'confirm-delivery' && inputs.confirmed", confirm["if"])
        delivery, = [s for s in confirm["steps"] if s.get("id") == "delivery"]
        self.assertEqual(delivery["env"]["TAG_TOKEN"],
                         "${{ inputs.confirmed && inputs.operation == 'confirm-delivery' && github.token || '' }}")
        self.assertEqual(delivery["env"]["GH_TOKEN"], "${{ steps.ledger.outputs.token }}")


if __name__ == "__main__":
    unittest.main()
