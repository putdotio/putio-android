#!/usr/bin/env python3
"""Check that the What's new check rejects release notes Play would refuse."""

import contextlib
import io
import pathlib
import runpy
import tempfile
import unittest

checker = runpy.run_path(str(pathlib.Path(__file__).with_name("check-whats-new.py")))


def check(notes):
    with tempfile.TemporaryDirectory() as directory:
        root = pathlib.Path(directory, "whats-new")
        for version, text in notes.items():
            path = root / version / "en-US.txt"
            path.parent.mkdir(parents=True)
            path.write_text(text, encoding="utf-8")
        with contextlib.redirect_stderr(io.StringIO()):
            return checker["main"](str(root))


class WhatsNewCheckTest(unittest.TestCase):
    def test_accepts_no_files_and_notes_up_to_the_play_limit(self):
        for notes in ({}, {"3.8.0": "Faster TV search.\n"}, {"3.8.0": f"\n  {'a' * 500}  \n"}):
            with self.subTest(notes=notes):
                self.assertEqual(0, check(notes))

    def test_rejects_blank_notes_and_notes_over_the_play_limit(self):
        for notes in ({"3.8.0": ""}, {"3.8.0": " \n\t\n"}, {"3.8.0": "a" * 501},
                      {"3.7.0": "Faster TV search.", "3.8.0": f"{'a' * 250}\n{'a' * 250}"}):
            with self.subTest(notes=notes):
                self.assertEqual(1, check(notes))


if __name__ == "__main__":
    unittest.main()
