"""Run with python3 scripts/test_play_workflows.py (PyYAML). No Actions or Gradle calls."""

import json
import os
import subprocess
import tempfile
import unittest
from pathlib import Path

import yaml


WORKFLOWS = Path(__file__).resolve().parents[1] / ".github/workflows"


def load(name):
    return yaml.load((WORKFLOWS / f"{name}.yml").read_text(), Loader=yaml.BaseLoader)


def workflow(name):
    return load(f"play-{name}")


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

    def test_full_checks_gate_every_upload(self):
        ref = load("delivery-ref")["jobs"]
        self.assertEqual(ref["checks"]["needs"], "validate")
        self.assertEqual(ref["checks"]["if"], "needs.validate.outputs.passed != 'true'")
        self.assertEqual(ref["checks"]["uses"], "./.github/workflows/full-checks.yml")
        full = load("full-checks")["jobs"]
        self.assertEqual(full["passed"]["name"], "Full checks")
        self.assertEqual(set(full["passed"]["needs"]), set(full) - {"passed"})
        for name, jobs in [("internal", ["generate-profiles", "upload", "candidate"]),
                           ("listing", ["publish"]), ("data-safety", ["publish"])]:
            workflow_jobs = workflow(name)["jobs"]
            self.assertEqual(workflow_jobs["ref"]["uses"], "./.github/workflows/delivery-ref.yml")
            for job in jobs:
                self.assertIn("ref", workflow_jobs[job]["needs"])
        for job in [*ref.values(), *full.values(), *JOBS.values()]:
            self.assertNotRegex(job.get("if", ""), r"always\(|cancelled\(|failure\(")
            self.assertNotIn("continue-on-error", job)

    def test_recorded_pass(self):
        step, = [s for s in load("delivery-ref")["jobs"]["validate"]["steps"] if s.get("id") == "validate"]
        name = "deliver / Validate ref / checks / Full checks"
        for title, conclusion, app, passed in [
            (name, "success", "github-actions", True), ("Full checks", "success", "github-actions", True),
            (name, "failure", "github-actions", False), (name, "skipped", "github-actions", False),
            (name, None, "github-actions", False), (name, "success", "other-app", False),
            ("checks / Mobile", "success", "github-actions", False),
        ]:
            with tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                run = {"id": 1, "name": title, "conclusion": conclusion, "app": {"slug": app}}
                (root / "runs.json").write_text(json.dumps({"check_runs": [run]}))
                (root / "gh").write_text(
                    "#!/bin/bash\n"
                    f'case "$*" in *branches/main*) echo {HEAD} ;;\n'
                    f'*commits/{HEAD}/check-runs*) jq -r "${{@: -1}}" {root}/runs.json ;; *) exit 1 ;; esac\n')
                (root / "gh").chmod(0o755)
                output = root / "output"
                result = shell(
                    step, PATH=f"{root}:{os.environ['PATH']}", RUN_REF="refs/heads/main", RUN_SHA=HEAD, EXPECTED_SHA=HEAD,
                    VERSION="3.7.0", SCHEDULED="false", GITHUB_REPOSITORY="fixture/app", GITHUB_OUTPUT=str(output))
                self.assertEqual(result.returncode, 0, result.stderr)
                self.assertEqual(output.read_text(), f"passed={str(passed).lower()}\nsha={HEAD}\n")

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

    def test_baseline_profiles_use_artifact_ids(self):
        producer = JOBS["generate-profiles"]
        self.assertEqual(producer["outputs"], {
            "mobile": "${{ steps.record.outputs.mobile }}",
            "tv": "${{ steps.record.outputs.tv }}",
        })
        upload, = [s for s in producer["steps"] if s.get("id") == "upload"]
        self.assertTrue(upload["uses"].startswith("actions/upload-artifact@"))
        self.assertEqual(upload["with"]["name"], "baseline-profiles-${{ matrix.app }}")
        record, = [s for s in producer["steps"] if s.get("id") == "record"]
        self.assertEqual(record["env"], {
            "ID": "${{ steps.upload.outputs.artifact-id }}",
            "APP": "${{ matrix.app }}",
        })
        self.assertEqual(record["run"], 'echo "$APP=$ID" >> "$GITHUB_OUTPUT"')
        for name in ["upload", "candidate"]:
            downloads = [s for s in JOBS[name]["steps"] if s.get("uses", "").startswith("actions/download-artifact@")]
            self.assertEqual([(s["with"]["artifact-ids"], s["with"]["path"]) for s in downloads], [
                ("${{ needs.generate-profiles.outputs.mobile }}", "mobile/src/main/generated/baselineProfiles"),
                ("${{ needs.generate-profiles.outputs.tv }}", "tv/src/main/generated/baselineProfiles"),
            ], name)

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
